package com.example.asr

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.example.data.local.AsrLanguageMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.sqrt

enum class VoiceCaptureMode {
    LIVE_SPEECH_ASR,
    RAW_WAV_16KHZ
}

data class VoiceEngineState(
    val isListening: Boolean = false,
    val captureMode: VoiceCaptureMode = VoiceCaptureMode.LIVE_SPEECH_ASR,
    val partialText: String = "",
    val amplitude: Float = 0f,
    val statusNote: String = "",
    val recognizerAvailable: Boolean = true
)

class LiveVoiceRecorderEngine(
    private val context: Context,
    private val onFinalSegment: (String) -> Unit,
    private val onUtteranceEnded: () -> Unit = {}
) {
    companion object {
        private const val TAG = "LiveVoiceEngine"
        private const val SAMPLE_RATE = 16_000
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var activeLanguage: AsrLanguageMode = AsrLanguageMode.BILINGUAL
    private var isActiveSession = false
    private var activeWavFile: File? = null
    private var wavJob: Job? = null
    private var lastSubmittedUtterance: String = ""

    private val _state = MutableStateFlow(
        VoiceEngineState(
            recognizerAvailable = SpeechRecognizer.isRecognitionAvailable(context)
        )
    )
    val state: StateFlow<VoiceEngineState> = _state.asStateFlow()

    fun start(
        languageMode: AsrLanguageMode,
        preferredMode: VoiceCaptureMode,
        wavOutputFile: File?,
        scope: CoroutineScope
    ) {
        activeLanguage = languageMode
        activeWavFile = wavOutputFile
        isActiveSession = true
        lastSubmittedUtterance = ""

        val canUseLiveSpeech = SpeechRecognizer.isRecognitionAvailable(context)
        val effectiveMode = if (preferredMode == VoiceCaptureMode.LIVE_SPEECH_ASR && canUseLiveSpeech) {
            VoiceCaptureMode.LIVE_SPEECH_ASR
        } else {
            VoiceCaptureMode.RAW_WAV_16KHZ
        }

        _state.value = _state.value.copy(
            isListening = true,
            captureMode = effectiveMode,
            partialText = "",
            recognizerAvailable = canUseLiveSpeech,
            statusNote = when (effectiveMode) {
                VoiceCaptureMode.LIVE_SPEECH_ASR -> "در حال شنیدن زنده (${languageMode.shortCode})…"
                VoiceCaptureMode.RAW_WAV_16KHZ -> "ضبط WAV 16kHz"
            }
        )

        if (effectiveMode == VoiceCaptureMode.LIVE_SPEECH_ASR) {
            mainHandler.post { startSpeechRecognizerInternal() }
        } else if (wavOutputFile != null) {
            startRawWavRecording(wavOutputFile, scope)
        }
    }

    fun switchLanguage(languageMode: AsrLanguageMode) {
        activeLanguage = languageMode
        if (_state.value.isListening && _state.value.captureMode == VoiceCaptureMode.LIVE_SPEECH_ASR) {
            mainHandler.post {
                flushPartialBeforeStopping()
                stopSpeechRecognizerOnly()
                if (isActiveSession) {
                    startSpeechRecognizerInternal()
                }
            }
        }
    }

    fun stop() {
        val wasListening = isActiveSession || _state.value.isListening
        isActiveSession = false
        mainHandler.removeCallbacksAndMessages(null)
        if (wasListening) {
            flushPartialBeforeStopping()
        }
        mainHandler.post { stopSpeechRecognizerOnly() }
        wavJob?.cancel()
        wavJob = null
        _state.value = _state.value.copy(
            isListening = false,
            partialText = "",
            amplitude = 0f,
            statusNote = "میکروفون خاموش"
        )
        if (wasListening) {
            onUtteranceEnded()
        }
    }

    fun release() {
        stop()
    }

    private fun flushPartialBeforeStopping() {
        val partial = _state.value.partialText.trim()
        if (partial.isNotEmpty() && partial != lastSubmittedUtterance) {
            lastSubmittedUtterance = partial
            onFinalSegment(partial)
        }
    }

    private fun finishSpeechSessionManually(statusNote: String) {
        isActiveSession = false
        mainHandler.removeCallbacksAndMessages(null)
        stopSpeechRecognizerOnly()
        _state.value = _state.value.copy(
            isListening = false,
            partialText = "",
            amplitude = 0f,
            statusNote = statusNote
        )
        onUtteranceEnded()
    }

    private fun startSpeechRecognizerInternal() {
        if (!isActiveSession) return
        try {
            stopSpeechRecognizerOnly()
            val recognizer = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context) &&
                activeLanguage == AsrLanguageMode.ENGLISH
            ) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            speechRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (!isActiveSession) return
                    _state.value = _state.value.copy(
                        isListening = true,
                        statusNote = "در حال شنیدن (${activeLanguage.shortCode})…"
                    )
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    if (!isActiveSession) return
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                    _state.value = _state.value.copy(amplitude = normalized)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _state.value = _state.value.copy(amplitude = 0.08f)
                }

                override fun onError(error: Int) {
                    if (!isActiveSession) return
                    val partial = _state.value.partialText.trim()
                    if (partial.isNotEmpty() && partial != lastSubmittedUtterance) {
                        lastSubmittedUtterance = partial
                        onFinalSegment(partial)
                    }
                    // Never auto-restart on silence, ambient noise, or recognizer timeouts:
                    // stop cleanly so the device never enters an endless ding-ding beep loop.
                    val note = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "دسترسی میکروفون لازم است"
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "برای ادامه ضبط دوباره میکروفون را بزنید"
                        else -> {
                            Log.w(TAG, "SpeechRecognizer stopped with error=$error")
                            "ضبط متوقف شد — برای ادامه میکروفون را بزنید"
                        }
                    }
                    finishSpeechSessionManually(note)
                }

                override fun onResults(results: Bundle?) {
                    if (!isActiveSession) return
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    if (best.isNotEmpty() && best != lastSubmittedUtterance) {
                        lastSubmittedUtterance = best
                        onFinalSegment(best)
                    } else {
                        flushPartialBeforeStopping()
                    }
                    // Stop cleanly after the utterance completes; user manually taps mic to resume.
                    finishSpeechSessionManually("متوقف شد — برای ادامه میکروفون را بزنید")
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!isActiveSession) return
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = matches?.firstOrNull()?.trim().orEmpty()
                    if (partial.isNotEmpty()) {
                        _state.value = _state.value.copy(partialText = partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLanguage.localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, activeLanguage.localeTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 20_000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 6_000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 5_000L)
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start SpeechRecognizer", e)
            finishSpeechSessionManually("موتور تشخیص گفتار در دسترس نیست")
        }
    }

    private fun stopSpeechRecognizerOnly() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    @SuppressLint("MissingPermission")
    private fun startRawWavRecording(outFile: File, scope: CoroutineScope) {
        wavJob?.cancel()
        wavJob = scope.launch(Dispatchers.IO) {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer * 2
                )
            } catch (e: Exception) {
                Log.e(TAG, "AudioRecord init failed", e)
                _state.value = _state.value.copy(
                    isListening = false,
                    statusNote = "خطا در دسترسی به میکروفون"
                )
                return@launch
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                _state.value = _state.value.copy(
                    isListening = false,
                    statusNote = "میکروفون آماده نشد"
                )
                return@launch
            }

            var totalPcmBytes = 0L
            try {
                outFile.parentFile?.mkdirs()
                FileOutputStream(outFile).use { fos ->
                    // Reserve 44-byte WAV header
                    fos.write(ByteArray(44))
                    val pcmBuffer = ShortArray(minBuffer / 2)
                    val byteBuffer = ByteArray(pcmBuffer.size * 2)
                    recorder.startRecording()

                    while (isActive && isActiveSession) {
                        val readSamples = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                        if (readSamples > 0) {
                            var sumSq = 0.0
                            for (i in 0 until readSamples) {
                                val sample = pcmBuffer[i]
                                sumSq += (sample.toDouble() * sample.toDouble())
                                byteBuffer[i * 2] = (sample.toInt() and 0xFF).toByte()
                                byteBuffer[i * 2 + 1] = ((sample.toInt() shr 8) and 0xFF).toByte()
                            }
                            fos.write(byteBuffer, 0, readSamples * 2)
                            totalPcmBytes += readSamples * 2L
                            val rms = sqrt(sumSq / readSamples)
                            val normalized = (abs(rms) / 9000.0).toFloat().coerceIn(0.05f, 1f)
                            _state.value = _state.value.copy(amplitude = normalized)
                        }
                    }
                }
                writeWavHeader(outFile, totalPcmBytes, SAMPLE_RATE, 1, 16)
            } catch (e: Exception) {
                Log.e(TAG, "WAV recording error", e)
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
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
