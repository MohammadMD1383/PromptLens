package com.example.asr

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.example.data.local.AsrLanguageMode
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.sqrt

enum class VoiceCaptureMode {
    SHENAVA_STREAMING,
    RAW_WAV_16KHZ
}

data class VoiceEngineState(
    val isListening: Boolean = false,
    val isLoadingModel: Boolean = false,
    val captureMode: VoiceCaptureMode = VoiceCaptureMode.SHENAVA_STREAMING,
    val partialText: String = "",
    val amplitude: Float = 0f,
    val statusNote: String = "",
    val activeModelLabel: String = "",
    val needsModelDownload: Boolean = false
)

/**
 * 100% manual, continuous, zero-beep on-device voice engine.
 * Captures raw 16kHz mono PCM directly via Android AudioRecord and streams samples straight
 * into Shenava Rizeh (Zipformer2 Transducer) via sherpa-onnx — never touching Android's
 * SpeechRecognizer (so there are zero ding-ding chimes, zero silence timeouts, and zero dropped words).
 */
class LiveVoiceRecorderEngine(
    @Suppress("UNUSED_PARAMETER") private val context: Context,
    private val onFinalSegment: (String) -> Unit,
    private val onUtteranceReset: () -> Unit = {},
    private val onSessionStopped: () -> Unit = {}
) {
    companion object {
        private const val TAG = "ShenavaVoiceEngine"
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_SAMPLES = 1600 // 100 ms chunks at 16 kHz
        private const val SILENCE_RMS_THRESHOLD = 0.035f
        private const val LONG_SEGMENT_SAMPLES = SAMPLE_RATE * 25 // 25s soft flush window during silence
        private const val OFFLINE_MAX_WINDOW_SAMPLES = SAMPLE_RATE * 14 // 14s window for offline-only weights
    }

    private sealed class LoadedBackend(val cacheKey: String) {
        class Online(cacheKey: String, val recognizer: OnlineRecognizer) : LoadedBackend(cacheKey)
        class Offline(cacheKey: String, val recognizer: OfflineRecognizer) : LoadedBackend(cacheKey)

        fun release() {
            runCatching {
                when (this) {
                    is Online -> recognizer.release()
                    is Offline -> recognizer.release()
                }
            }
        }
    }

    private val backendMutex = Mutex()
    private var cachedBackend: LoadedBackend? = null

    @Volatile
    private var isActiveSession = false

    private var recordJob: Job? = null

    private val _state = MutableStateFlow(VoiceEngineState())
    val state: StateFlow<VoiceEngineState> = _state.asStateFlow()

    fun start(
        @Suppress("UNUSED_PARAMETER") languageMode: AsrLanguageMode,
        preferredMode: VoiceCaptureMode,
        modelFiles: InstalledSherpaModelFiles?,
        wavOutputFile: File?,
        scope: CoroutineScope
    ) {
        if (isActiveSession) return
        isActiveSession = true

        val useShenava = preferredMode == VoiceCaptureMode.SHENAVA_STREAMING && modelFiles != null
        val effectiveMode = if (useShenava) VoiceCaptureMode.SHENAVA_STREAMING else VoiceCaptureMode.RAW_WAV_16KHZ

        _state.value = _state.value.copy(
            isListening = true,
            isLoadingModel = useShenava && cachedBackend?.cacheKey != modelFiles?.cacheKey(),
            captureMode = effectiveMode,
            partialText = "",
            amplitude = 0.05f,
            activeModelLabel = modelFiles?.displayName.orEmpty(),
            needsModelDownload = preferredMode == VoiceCaptureMode.SHENAVA_STREAMING && modelFiles == null,
            statusNote = when {
                useShenava -> "در حال آماده‌سازی شنوا ریزه…"
                modelFiles == null -> "ضبط صدا (برای تبدیل به متن، مدل شنوا ریزه را دانلود کنید)"
                else -> "ضبط صدای خام WAV 16kHz"
            }
        )

        val previousJob = recordJob
        recordJob = scope.launch(Dispatchers.IO) {
            runCatching { previousJob?.join() }
            if (!isActiveSession) return@launch
            try {
                if (useShenava && modelFiles != null) {
                    val backend = ensureBackendLoaded(modelFiles)
                    _state.value = _state.value.copy(isLoadingModel = false)
                    if (!isActiveSession) return@launch

                    if (backend != null) {
                        when (backend) {
                            is LoadedBackend.Online -> {
                                _state.value = _state.value.copy(
                                    statusNote = "در حال ضبط استریمینگ (شنوا ریزه)…"
                                )
                                runOnlineStreamingLoop(backend.recognizer, wavOutputFile)
                            }

                            is LoadedBackend.Offline -> {
                                _state.value = _state.value.copy(
                                    statusNote = "در حال ضبط محلی (شنوا ریزه)…"
                                )
                                runOfflineChunkedLoop(backend.recognizer, wavOutputFile)
                            }
                        }
                    } else {
                        _state.value = _state.value.copy(
                            captureMode = VoiceCaptureMode.RAW_WAV_16KHZ,
                            statusNote = "مدل بارگذاری نشد؛ ضبط WAV فعال است"
                        )
                        runRawWavLoop(wavOutputFile)
                    }
                } else {
                    runRawWavLoop(wavOutputFile)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Recording loop error", e)
                _state.value = _state.value.copy(
                    isLoadingModel = false,
                    statusNote = "خطا در ضبط صدا: ${e.localizedMessage ?: "میکروفون در دسترس نیست"}"
                )
            } finally {
                val endedUnexpectedly = isActiveSession
                isActiveSession = false
                _state.value = _state.value.copy(
                    isListening = false,
                    isLoadingModel = false,
                    partialText = "",
                    amplitude = 0f,
                    statusNote = if (endedUnexpectedly) _state.value.statusNote else "میکروفون خاموش"
                )
                onUtteranceReset()
                onSessionStopped()
            }
        }
    }

    fun stop() {
        isActiveSession = false
        // Let the IO loop exit cleanly so it flushes the final spoken syllable & writes WAV header.
        _state.value = _state.value.copy(
            isListening = false,
            isLoadingModel = false,
            amplitude = 0f,
            statusNote = "میکروفون خاموش"
        )
    }

    suspend fun stopAndAwaitFlush() {
        isActiveSession = false
        runCatching { recordJob?.join() }
        _state.value = _state.value.copy(
            isListening = false,
            isLoadingModel = false,
            partialText = "",
            amplitude = 0f,
            statusNote = "میکروفون خاموش"
        )
    }

    fun invalidateCachedModel() {
        cachedBackend?.release()
        cachedBackend = null
    }

    fun release() {
        isActiveSession = false
        recordJob?.cancel()
        recordJob = null
        cachedBackend?.release()
        cachedBackend = null
    }

    private fun InstalledSherpaModelFiles.cacheKey(): String =
        "$encoderPath|$decoderPath|$joinerPath|$tokensPath|$isStreamingPreferred"

    private suspend fun ensureBackendLoaded(files: InstalledSherpaModelFiles): LoadedBackend? {
        return backendMutex.withLock {
            val key = files.cacheKey()
            val existing = cachedBackend
            if (existing != null && existing.cacheKey == key) {
                return@withLock existing
            }
            existing?.release()
            cachedBackend = null

            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

            // 1. Try true real-time OnlineRecognizer first (cache-aware streaming Zipformer2).
            val onlineAttempt = runCatching {
                val config = OnlineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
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
                LoadedBackend.Online(key, OnlineRecognizer(assetManager = null, config = config))
            }

            if (onlineAttempt.isSuccess) {
                val loaded = onlineAttempt.getOrThrow()
                cachedBackend = loaded
                return@withLock loaded
            } else {
                Log.i(TAG, "OnlineRecognizer init fell back to OfflineRecognizer: ${onlineAttempt.exceptionOrNull()?.message}")
            }

            // 2. Fallback to OfflineRecognizer for non-streaming encoder weights (e.g., earlier downloads).
            val offlineAttempt = runCatching {
                val config = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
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
                LoadedBackend.Offline(key, OfflineRecognizer(assetManager = null, config = config))
            }

            if (offlineAttempt.isSuccess) {
                val loaded = offlineAttempt.getOrThrow()
                cachedBackend = loaded
                return@withLock loaded
            }

            Log.e(TAG, "Failed to load Shenava Rizeh model", offlineAttempt.exceptionOrNull())
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(): AudioRecord? {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_SAMPLES * 4)

        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer * 2
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            candidate?.release()
        }
        return null
    }

    /**
     * Real-time continuous streaming loop: AudioRecord -> FloatArray -> OnlineStream -> Zipformer2.
     * Zero silence timeouts, zero audio dropouts, zero system chimes.
     */
    private suspend fun runOnlineStreamingLoop(
        recognizer: OnlineRecognizer,
        wavOutputFile: File?
    ) = withContext(Dispatchers.IO) {
        val recorder = createAudioRecord()
        if (recorder == null) {
            _state.value = _state.value.copy(statusNote = "میکروفون آماده نشد")
            return@withContext
        }

        val stream = recognizer.createStream()
        val shortBuf = ShortArray(CHUNK_SAMPLES)
        val floatBuf = FloatArray(CHUNK_SAMPLES)
        val byteBuf = ByteArray(CHUNK_SAMPLES * 2)
        var wavFos: FileOutputStream? = null
        var totalPcmBytes = 0L

        var samplesInCurrentSegment = 0
        var consecutiveQuietChunks = 0
        var lastDisplayedText = ""

        try {
            if (wavOutputFile != null) {
                wavOutputFile.parentFile?.mkdirs()
                wavFos = FileOutputStream(wavOutputFile).also { it.write(ByteArray(44)) }
            }

            recorder.startRecording()

            while (isActive && isActiveSession) {
                val readCount = recorder.read(shortBuf, 0, shortBuf.size)
                if (readCount <= 0) continue

                var sumSq = 0.0
                for (i in 0 until readCount) {
                    val s = shortBuf[i]
                    val normalized = s / 32768.0f
                    floatBuf[i] = normalized
                    sumSq += normalized * normalized
                    if (wavFos != null) {
                        byteBuf[i * 2] = (s.toInt() and 0xFF).toByte()
                        byteBuf[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
                    }
                }
                if (wavFos != null) {
                    wavFos.write(byteBuf, 0, readCount * 2)
                    totalPcmBytes += readCount * 2L
                }

                val rms = sqrt(sumSq / readCount).toFloat()
                val visualAmp = (rms * 4.5f).coerceIn(0.05f, 1f)
                _state.value = _state.value.copy(amplitude = visualAmp)

                val chunk = if (readCount == floatBuf.size) floatBuf else floatBuf.copyOf(readCount)
                stream.acceptWaveform(chunk, SAMPLE_RATE)
                while (recognizer.isReady(stream)) {
                    recognizer.decode(stream)
                }

                val currentText = recognizer.getResult(stream).text.trim()
                if (currentText != lastDisplayedText) {
                    lastDisplayedText = currentText
                    _state.value = _state.value.copy(partialText = currentText)
                }

                samplesInCurrentSegment += readCount
                if (rms < SILENCE_RMS_THRESHOLD) {
                    consecutiveQuietChunks++
                } else {
                    consecutiveQuietChunks = 0
                }

                // Soft memory rollover ONLY during a natural quiet pause on very long (>25s) takes,
                // without ever stopping AudioRecord or dropping a single frame.
                if (samplesInCurrentSegment >= LONG_SEGMENT_SAMPLES &&
                    consecutiveQuietChunks >= 12 &&
                    lastDisplayedText.isNotEmpty()
                ) {
                    onFinalSegment(lastDisplayedText)
                    onUtteranceReset()
                    recognizer.reset(stream)
                    lastDisplayedText = ""
                    samplesInCurrentSegment = 0
                    consecutiveQuietChunks = 0
                    _state.value = _state.value.copy(partialText = "")
                }
            }

            // Flush final tail frames so the very last word spoken before manual stop is never clipped.
            val tailSilence = FloatArray(SAMPLE_RATE / 3) // 330ms trailing silence for transducer lookahead
            stream.acceptWaveform(tailSilence, SAMPLE_RATE)
            stream.inputFinished()
            while (recognizer.isReady(stream)) {
                recognizer.decode(stream)
            }
            val finalText = recognizer.getResult(stream).text.trim()
            if (finalText.isNotEmpty()) {
                onFinalSegment(finalText)
            } else if (lastDisplayedText.isNotEmpty()) {
                onFinalSegment(lastDisplayedText)
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            runCatching { stream.release() }
            runCatching { wavFos?.close() }
            if (wavOutputFile != null && totalPcmBytes > 0L) {
                runCatching { writeWavHeader(wavOutputFile, totalPcmBytes, SAMPLE_RATE, 1, 16) }
            }
        }
    }

    /**
     * Seamless continuous AudioRecord loop for non-streaming Shenava Rizeh ONNX weights.
     * Buffers raw PCM continuously with zero gaps/beeps and decodes active segments smoothly.
     */
    private suspend fun runOfflineChunkedLoop(
        recognizer: OfflineRecognizer,
        wavOutputFile: File?
    ) = withContext(Dispatchers.IO) {
        val recorder = createAudioRecord()
        if (recorder == null) {
            _state.value = _state.value.copy(statusNote = "میکروفون آماده نشد")
            return@withContext
        }

        val shortBuf = ShortArray(CHUNK_SAMPLES)
        val byteBuf = ByteArray(CHUNK_SAMPLES * 2)
        var wavFos: FileOutputStream? = null
        var totalPcmBytes = 0L

        val segmentSamples = ArrayList<Float>(SAMPLE_RATE * 10)
        var hasSpeechInBuffer = false
        var consecutiveQuietChunks = 0
        var chunksSinceLastDecode = 0

        fun decodeBuffer(samples: FloatArray): String {
            if (samples.size < SAMPLE_RATE / 4) return ""
            val s = recognizer.createStream()
            return try {
                s.acceptWaveform(samples, SAMPLE_RATE)
                recognizer.decode(s)
                recognizer.getResult(s).text.trim()
            } finally {
                runCatching { s.release() }
            }
        }

        try {
            if (wavOutputFile != null) {
                wavOutputFile.parentFile?.mkdirs()
                wavFos = FileOutputStream(wavOutputFile).also { it.write(ByteArray(44)) }
            }

            recorder.startRecording()

            while (isActive && isActiveSession) {
                val readCount = recorder.read(shortBuf, 0, shortBuf.size)
                if (readCount <= 0) continue

                var sumSq = 0.0
                for (i in 0 until readCount) {
                    val s = shortBuf[i]
                    val f = s / 32768.0f
                    segmentSamples.add(f)
                    sumSq += f * f
                    if (wavFos != null) {
                        byteBuf[i * 2] = (s.toInt() and 0xFF).toByte()
                        byteBuf[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
                    }
                }
                if (wavFos != null) {
                    wavFos.write(byteBuf, 0, readCount * 2)
                    totalPcmBytes += readCount * 2L
                }

                val rms = sqrt(sumSq / readCount).toFloat()
                _state.value = _state.value.copy(amplitude = (rms * 4.5f).coerceIn(0.05f, 1f))

                if (rms >= SILENCE_RMS_THRESHOLD) {
                    hasSpeechInBuffer = true
                    consecutiveQuietChunks = 0
                } else {
                    consecutiveQuietChunks++
                }
                chunksSinceLastDecode++

                // If purely silent without speech, keep only a short 0.5s pre-roll buffer.
                if (!hasSpeechInBuffer && segmentSamples.size > SAMPLE_RATE / 2) {
                    val keepFrom = segmentSamples.size - SAMPLE_RATE / 2
                    val trimmed = segmentSamples.subList(keepFrom, segmentSamples.size).toList()
                    segmentSamples.clear()
                    segmentSamples.addAll(trimmed)
                    continue
                }

                // Live preview decode every ~1.2s while speaking.
                if (hasSpeechInBuffer && chunksSinceLastDecode >= 12) {
                    chunksSinceLastDecode = 0
                    val previewText = decodeBuffer(segmentSamples.toFloatArray())
                    if (previewText.isNotEmpty()) {
                        _state.value = _state.value.copy(partialText = previewText)
                    }
                }

                // Commit segment cleanly on a ~1.1s pause or max window size without stopping mic.
                val shouldCommit = hasSpeechInBuffer && (
                    (consecutiveQuietChunks >= 11 && segmentSamples.size >= SAMPLE_RATE) ||
                        segmentSamples.size >= OFFLINE_MAX_WINDOW_SAMPLES
                    )
                if (shouldCommit) {
                    val text = decodeBuffer(segmentSamples.toFloatArray())
                    if (text.isNotEmpty()) {
                        onFinalSegment(text)
                    }
                    onUtteranceReset()
                    segmentSamples.clear()
                    hasSpeechInBuffer = false
                    consecutiveQuietChunks = 0
                    chunksSinceLastDecode = 0
                    _state.value = _state.value.copy(partialText = "")
                }
            }

            if (hasSpeechInBuffer && segmentSamples.isNotEmpty()) {
                val finalText = decodeBuffer(segmentSamples.toFloatArray())
                if (finalText.isNotEmpty()) {
                    onFinalSegment(finalText)
                }
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            runCatching { wavFos?.close() }
            if (wavOutputFile != null && totalPcmBytes > 0L) {
                runCatching { writeWavHeader(wavOutputFile, totalPcmBytes, SAMPLE_RATE, 1, 16) }
            }
        }
    }

    private suspend fun runRawWavLoop(outFile: File?) = withContext(Dispatchers.IO) {
        val recorder = createAudioRecord()
        if (recorder == null) {
            _state.value = _state.value.copy(statusNote = "میکروفون آماده نشد")
            return@withContext
        }

        val pcmBuffer = ShortArray(CHUNK_SAMPLES)
        val byteBuffer = ByteArray(CHUNK_SAMPLES * 2)
        var totalPcmBytes = 0L
        var fos: FileOutputStream? = null

        try {
            if (outFile != null) {
                outFile.parentFile?.mkdirs()
                fos = FileOutputStream(outFile).also { it.write(ByteArray(44)) }
            }
            recorder.startRecording()
            while (isActive && isActiveSession) {
                val readSamples = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                if (readSamples > 0) {
                    var sumSq = 0.0
                    for (i in 0 until readSamples) {
                        val sample = pcmBuffer[i]
                        sumSq += sample.toDouble() * sample.toDouble()
                        if (fos != null) {
                            byteBuffer[i * 2] = (sample.toInt() and 0xFF).toByte()
                            byteBuffer[i * 2 + 1] = ((sample.toInt() shr 8) and 0xFF).toByte()
                        }
                    }
                    fos?.write(byteBuffer, 0, readSamples * 2)
                    totalPcmBytes += readSamples * 2L
                    val rms = sqrt(sumSq / readSamples)
                    val normalized = (abs(rms) / 7000.0).toFloat().coerceIn(0.05f, 1f)
                    _state.value = _state.value.copy(amplitude = normalized)
                }
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            runCatching { fos?.close() }
            if (outFile != null && totalPcmBytes > 0L) {
                runCatching { writeWavHeader(outFile, totalPcmBytes, SAMPLE_RATE, 1, 16) }
            }
        }
    }

    private fun writeWavHeader(
        file: File,
        pcmDataSize: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        if (!file.exists() || file.length() < 44L) return
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val totalDataLen = pcmDataSize + 36
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.writeBytes("RIFF")
            raf.writeIntLE(totalDataLen.toInt())
            raf.writeBytes("WAVE")
            raf.writeBytes("fmt ")
            raf.writeIntLE(16)
            raf.writeShortLE(1)
            raf.writeShortLE(channels)
            raf.writeIntLE(sampleRate)
            raf.writeIntLE(byteRate)
            raf.writeShortLE(channels * bitsPerSample / 8)
            raf.writeShortLE(bitsPerSample)
            raf.writeBytes("data")
            raf.writeIntLE(pcmDataSize.toInt())
        }
    }

    private fun RandomAccessFile.writeIntLE(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 24) and 0xFF)
    }

    private fun RandomAccessFile.writeShortLE(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
    }
}
