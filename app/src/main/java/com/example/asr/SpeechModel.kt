package com.example.asr

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

private const val TAG = "ShenavaVoiceEngine"
private const val SILENCE_RMS_THRESHOLD = 0.035f

/** A loaded speech model. Loading one takes seconds, so the engine keeps it between recordings. */
interface SpeechModel {
    fun newDecoder(): SpeechDecoder
    fun release()
}

/** Turns consecutive audio chunks into text. Not thread safe. */
interface SpeechDecoder {
    /** Text recognised so far in the segment that is still open. */
    val partialText: String

    /**
     * Feeds one chunk. Returns the segment's text when the decoder chose to close it, else null.
     * [catchingUp] is true when more audio is already waiting, so optional work can be skipped.
     */
    fun accept(samples: FloatArray, rms: Float, catchingUp: Boolean): String?

    /** Closes the open segment and returns its text. The decoder can be fed again afterwards. */
    fun flush(): String

    fun close()
}

object SherpaModelLoader {

    fun load(files: InstalledSherpaModelFiles, sampleRate: Int): SpeechModel? {
        val paths = listOf(files.encoderPath, files.decoderPath, files.joinerPath, files.tokensPath)
        if (paths.any { !File(it).exists() }) return null

        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        // 1. Try true real-time OnlineRecognizer first (cache-aware streaming Zipformer2).
        runCatching {
            val config = OnlineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = sampleRate, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = files.encoderPath,
                        decoder = files.decoderPath,
                        joiner = files.joinerPath
                    ),
                    tokens = files.tokensPath,
                    numThreads = threads,
                    debug = false,
                    provider = "cpu"
                ),
                decodingMethod = "greedy_search",
                enableEndpoint = false // NEVER auto-cut or auto-stop on silence!
            )
            OnlineSpeechModel(OnlineRecognizer(assetManager = null, config = config), sampleRate)
        }.onSuccess { return it }
            .onFailure { Log.i(TAG, "OnlineRecognizer init fell back to OfflineRecognizer: ${it.message}") }

        // 2. Fallback to OfflineRecognizer for non-streaming encoder weights (e.g., earlier downloads).
        return runCatching {
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = sampleRate, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    transducer = OfflineTransducerModelConfig(
                        encoder = files.encoderPath,
                        decoder = files.decoderPath,
                        joiner = files.joinerPath
                    ),
                    tokens = files.tokensPath,
                    numThreads = threads,
                    debug = false,
                    provider = "cpu"
                ),
                decodingMethod = "greedy_search"
            )
            OfflineSpeechModel(OfflineRecognizer(assetManager = null, config = config), sampleRate)
        }.onFailure { Log.e(TAG, "Failed to load Shenava Rizeh model", it) }
            .getOrNull()
    }
}

private class OnlineSpeechModel(
    private val recognizer: OnlineRecognizer,
    private val sampleRate: Int
) : SpeechModel {
    override fun newDecoder(): SpeechDecoder = OnlineSpeechDecoder(recognizer, sampleRate)
    override fun release() = recognizer.release()
}

/** Real-time decoding with a cache-aware streaming encoder. */
private class OnlineSpeechDecoder(
    private val recognizer: OnlineRecognizer,
    private val sampleRate: Int
) : SpeechDecoder {
    private var stream: OnlineStream? = null
    private var samplesInSegment = 0
    private var consecutiveQuietChunks = 0

    override var partialText = ""
        private set

    override fun accept(samples: FloatArray, rms: Float, catchingUp: Boolean): String? {
        val active = stream ?: recognizer.createStream().also { stream = it }
        active.acceptWaveform(samples, sampleRate)
        decodeReady(active)
        partialText = recognizer.getResult(active).text.trim()

        samplesInSegment += samples.size
        if (rms < SILENCE_RMS_THRESHOLD) consecutiveQuietChunks++ else consecutiveQuietChunks = 0

        // Soft memory rollover ONLY during a natural quiet pause on very long (>25s) takes.
        if (samplesInSegment < sampleRate * 25 || consecutiveQuietChunks < 12 || partialText.isEmpty()) {
            return null
        }
        val text = partialText
        recognizer.reset(active)
        resetSegment()
        return text
    }

    override fun flush(): String {
        val active = stream ?: return ""
        // Trailing silence gives the transducer its lookahead, so the last word is never clipped.
        active.acceptWaveform(FloatArray(sampleRate / 3), sampleRate)
        active.inputFinished()
        decodeReady(active)
        val text = recognizer.getResult(active).text.trim().ifEmpty { partialText }
        close()
        return text
    }

    override fun close() {
        stream?.release()
        stream = null
        resetSegment()
    }

    private fun decodeReady(active: OnlineStream) {
        while (recognizer.isReady(active)) recognizer.decode(active)
    }

    private fun resetSegment() {
        partialText = ""
        samplesInSegment = 0
        consecutiveQuietChunks = 0
    }
}

private class OfflineSpeechModel(
    private val recognizer: OfflineRecognizer,
    private val sampleRate: Int
) : SpeechModel {
    override fun newDecoder(): SpeechDecoder = OfflineSpeechDecoder(recognizer, sampleRate)
    override fun release() = recognizer.release()
}

/** Decodes speech in windows closed by a pause, for weights that cannot stream. */
private class OfflineSpeechDecoder(
    private val recognizer: OfflineRecognizer,
    private val sampleRate: Int
) : SpeechDecoder {
    private val maxWindowSamples = sampleRate * 14
    private var segment = FloatArray(sampleRate * 15)
    private var segmentSize = 0
    private var hasSpeech = false
    private var consecutiveQuietChunks = 0
    private var chunksSinceLastDecode = 0

    override var partialText = ""
        private set

    override fun accept(samples: FloatArray, rms: Float, catchingUp: Boolean): String? {
        if (segmentSize + samples.size > segment.size) {
            segment = segment.copyOf((segmentSize + samples.size) * 2)
        }
        samples.copyInto(segment, segmentSize)
        segmentSize += samples.size

        if (rms >= SILENCE_RMS_THRESHOLD) {
            hasSpeech = true
            consecutiveQuietChunks = 0
        } else {
            consecutiveQuietChunks++
        }
        chunksSinceLastDecode++

        if (!hasSpeech) {
            // If purely silent without speech, keep only a short 0.5s pre-roll buffer.
            val preRoll = sampleRate / 2
            if (segmentSize > preRoll) {
                segment.copyInto(segment, 0, segmentSize - preRoll, segmentSize)
                segmentSize = preRoll
            }
            return null
        }

        // Commit cleanly on a ~1.1s pause or at the max window size.
        if ((consecutiveQuietChunks >= 11 && segmentSize >= sampleRate) || segmentSize >= maxWindowSamples) {
            return flush()
        }

        // Live preview decode every ~1.2s while speaking.
        if (!catchingUp && chunksSinceLastDecode >= 12) {
            chunksSinceLastDecode = 0
            decodeSegment().takeIf { it.isNotEmpty() }?.let { partialText = it }
        }
        return null
    }

    override fun flush(): String {
        val text = if (hasSpeech) decodeSegment() else ""
        close()
        return text
    }

    override fun close() {
        partialText = ""
        segmentSize = 0
        hasSpeech = false
        consecutiveQuietChunks = 0
        chunksSinceLastDecode = 0
    }

    private fun decodeSegment(): String {
        if (segmentSize < sampleRate / 4) return ""
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(segment.copyOf(segmentSize), sampleRate)
            recognizer.decode(stream)
            recognizer.getResult(stream).text.trim()
        } finally {
            runCatching { stream.release() }
        }
    }
}
