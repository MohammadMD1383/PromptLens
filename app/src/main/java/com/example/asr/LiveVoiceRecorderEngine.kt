package com.example.asr

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

enum class VoiceCaptureMode {
    SHENAVA_STREAMING,
    RAW_WAV_16KHZ
}

data class VoiceEngineState(
    val isListening: Boolean = false,
    /** The model is still loading. Audio is already being recorded and is transcribed once it is ready. */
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
 *
 * Capture and transcription run separately. Capture opens the microphone as soon as [start] is
 * called and queues 16kHz mono PCM. Transcription reads that queue once the model is loaded, so
 * speech from before the model was ready is transcribed too and nothing waits for the load.
 *
 * Call the public functions from one thread. The callbacks run on a background thread.
 *
 * @param onFinalSegment receives a finished piece of text. The second argument is the photo token
 *   the words were spoken before, or null when they belong at the end of the transcript.
 * @param preloadMarker a file that exists only while [preload] is loading a model.
 */
class LiveVoiceRecorderEngine(
    private val onFinalSegment: (text: String, beforePhotoToken: Int?) -> Unit,
    private val onUtteranceReset: () -> Unit = {},
    private val onSessionStopped: () -> Unit = {},
    private val preloadMarker: File? = null,
    private val loadModel: (InstalledSherpaModelFiles) -> SpeechModel? = {
        SherpaModelLoader.load(it, SAMPLE_RATE)
    },
    private val openMicrophone: () -> PcmSource? = {
        MicrophoneSource.open(SAMPLE_RATE, CHUNK_SAMPLES)
    },
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    companion object {
        private const val TAG = "ShenavaVoiceEngine"
        const val SAMPLE_RATE = 16_000
        const val CHUNK_SAMPLES = 1600 // 100 ms chunks at 16 kHz
        private const val MAX_LIVE_BACKLOG_CHUNKS = 5
    }

    private sealed interface QueueItem {
        class Audio(val samples: FloatArray, val rms: Float) : QueueItem
        class Photo(val token: Int) : QueueItem
    }

    private class Session {
        // Unlimited on purpose: a 10 second model load queues about 640 KB.
        val queue = Channel<QueueItem>(Channel.UNLIMITED)
        val queuedAudio = AtomicInteger(0)

        @Volatile var stopRequested = false
        @Volatile var discarded = false
        @Volatile var modelReady = false
        lateinit var captureJob: Job
        var transcribeJob: Job? = null
    }

    private class PendingPhoto(val session: Session, val token: Int)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    /** Held while the model is loading, in use, or being released. */
    private val modelMutex = Mutex()

    @Volatile private var cachedModel: SpeechModel? = null
    @Volatile private var cachedModelKey: String? = null

    @Volatile private var current: Session? = null

    /** Guards the two collections below, and makes delivering text and switching sessions atomic. */
    private val lock = Any()

    /** Sessions whose speech has not been fully transcribed. */
    private val undelivered = mutableSetOf<Session>()

    /** Photos taken while earlier speech was still waiting to be transcribed, oldest first. */
    private val pendingPhotos = ArrayDeque<PendingPhoto>()

    private val _state = MutableStateFlow(VoiceEngineState())
    val state: StateFlow<VoiceEngineState> = _state.asStateFlow()

    /** Loads the model in the background so that the first recording has live text immediately. */
    fun preload(files: InstalledSherpaModelFiles) {
        val key = files.cacheKey()
        scope.launch {
            modelMutex.withLock {
                if (cachedModelKey == key) return@withLock
                // The native runtime can abort the whole process on an unusable model file. A marker
                // left behind means that happened, so don't repeat it on every app launch.
                val crashedBefore = runCatching { preloadMarker?.readText() == key }.getOrDefault(false)
                if (crashedBefore) {
                    Log.w(TAG, "Skipping preload: the last attempt with this model did not finish")
                    return@withLock
                }
                runCatching { preloadMarker?.writeText(key) }
                ensureModelLoaded(files)
            }
        }
    }

    fun start(
        preferredMode: VoiceCaptureMode,
        modelFiles: InstalledSherpaModelFiles?,
        wavOutputFile: File?
    ) {
        if (_state.value.isListening) return

        val previous = current
        val session = Session()
        val transcribeWith = modelFiles.takeIf { preferredMode == VoiceCaptureMode.SHENAVA_STREAMING }

        synchronized(lock) {
            current = session
            _state.update {
                it.copy(
                    isListening = true,
                    isLoadingModel = transcribeWith != null && cachedModelKey != transcribeWith.cacheKey(),
                    captureMode = if (transcribeWith != null) {
                        VoiceCaptureMode.SHENAVA_STREAMING
                    } else {
                        VoiceCaptureMode.RAW_WAV_16KHZ
                    },
                    amplitude = 0.05f,
                    activeModelLabel = modelFiles?.displayName.orEmpty(),
                    needsModelDownload = preferredMode == VoiceCaptureMode.SHENAVA_STREAMING && modelFiles == null,
                    statusNote = when {
                        transcribeWith != null -> "در حال ضبط (شنوا ریزه)…"
                        modelFiles == null -> "ضبط صدا (برای تبدیل به متن، مدل شنوا ریزه را دانلود کنید)"
                        else -> "ضبط صدای خام WAV 16kHz"
                    }
                )
            }
        }

        session.captureJob = scope.launch {
            previous?.captureJob?.join() // The microphone and the WAV file have one user at a time.
            capture(session, wavOutputFile)
        }
        // A raw recording still has to wait for earlier speech, so awaiting the last session is enough.
        session.transcribeJob = if (transcribeWith != null) {
            synchronized(lock) { undelivered.add(session) }
            scope.launch {
                previous?.transcribeJob?.join() // Keeps text in the order it was spoken.
                transcribe(session, transcribeWith)
            }
        } else {
            session.queue.close()
            previous?.transcribeJob
        }
    }

    /** Stops the microphone. Speech that is still queued keeps being transcribed in the background. */
    fun stop() {
        current?.stopRequested = true
        _state.update { it.copy(isListening = false, amplitude = 0f, statusNote = "میکروفون خاموش") }
    }

    suspend fun stopAndAwaitFlush() {
        stop()
        val session = current ?: return
        session.captureJob.join()
        session.transcribeJob?.join()
    }

    /** Stops the microphone and drops all text that has not been delivered yet. */
    fun stopAndDiscard() {
        stop()
        synchronized(lock) {
            pendingPhotos.clear()
            for (session in undelivered) {
                session.discarded = true
                session.transcribeJob?.cancel()
            }
            undelivered.clear()
        }
        _state.update { it.copy(partialText = "", isLoadingModel = false) }
    }

    /**
     * Records that a photo was taken now. Returns false when the transcript is up to date, so the
     * caller can place the photo after [VoiceEngineState.partialText]. Returns true when earlier
     * speech is still waiting to be transcribed; it is then delivered with this token.
     */
    fun markPhotoIfBehind(token: Int): Boolean = synchronized(lock) {
        val session = current ?: return false
        if (session.transcribeJob?.isActive != true) return false
        val upToDate = pendingPhotos.isEmpty() &&
            session.modelReady &&
            session.queuedAudio.get() <= MAX_LIVE_BACKLOG_CHUNKS
        if (upToDate) return false
        pendingPhotos.addLast(PendingPhoto(session, token))
        // Fails when the microphone is already off; the session's last text then goes before the token.
        session.queue.trySend(QueueItem.Photo(token))
        true
    }

    /** Frees the loaded model, after any transcription that still uses it. */
    suspend fun invalidateCachedModel() {
        modelMutex.withLock { releaseModel() }
    }

    fun release() {
        stop()
        scope.coroutineContext.cancelChildren()
        scope.launch { modelMutex.withLock { releaseModel() } }
    }

    private suspend fun capture(session: Session, wavOutputFile: File?) {
        var microphone: PcmSource? = null
        var wav: WavFileWriter? = null
        var failure: String? = null
        try {
            if (session.stopRequested) return
            microphone = openMicrophone()
            if (microphone == null) {
                failure = "میکروفون آماده نشد"
                return
            }
            wav = wavOutputFile?.let { WavFileWriter(it, SAMPLE_RATE) }
            microphone.start()

            val buffer = ShortArray(CHUNK_SAMPLES)
            while (!session.stopRequested) {
                currentCoroutineContext().ensureActive()
                val count = microphone.read(buffer)
                if (count < 0) error("AudioRecord error $count")
                if (count == 0) continue

                wav?.write(buffer, count)
                val samples = FloatArray(count) { buffer[it] / 32768f }
                var sumSq = 0.0
                for (sample in samples) sumSq += sample * sample
                val rms = sqrt(sumSq / count).toFloat()
                if (!session.stopRequested) {
                    _state.update { it.copy(amplitude = (rms * 4.5f).coerceIn(0.05f, 1f)) }
                }

                session.queuedAudio.incrementAndGet()
                session.queue.trySend(QueueItem.Audio(samples, rms))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Recording loop error", e)
            failure = "خطا در ضبط صدا: ${e.localizedMessage ?: "میکروفون در دسترس نیست"}"
        } finally {
            runCatching { microphone?.close() }
            runCatching { wav?.close() }.onFailure { Log.e(TAG, "Could not finish the WAV file", it) }
            session.queue.close()
            synchronized(lock) {
                if (current === session) {
                    _state.update {
                        it.copy(isListening = false, amplitude = 0f, statusNote = failure ?: "میکروفون خاموش")
                    }
                    onSessionStopped()
                }
            }
        }
    }

    private suspend fun transcribe(session: Session, files: InstalledSherpaModelFiles) {
        try {
            modelMutex.withLock {
                val model = ensureModelLoaded(files)
                _state.update { it.copy(isLoadingModel = false) }
                if (model == null) {
                    showRawOnly(session, "مدل بارگذاری نشد؛ ضبط WAV فعال است")
                    return
                }
                session.modelReady = true
                val decoder = model.newDecoder()
                try {
                    for (item in session.queue) {
                        when (item) {
                            is QueueItem.Audio -> {
                                val waiting = session.queuedAudio.decrementAndGet()
                                val catchingUp = waiting > MAX_LIVE_BACKLOG_CHUNKS
                                val finished = decoder.accept(item.samples, item.rms, catchingUp)
                                if (finished != null) deliver(session, finished)
                                showPartial(session, decoder.partialText)
                            }

                            is QueueItem.Photo -> {
                                deliver(session, decoder.flush(), reachedPhoto = item.token)
                                showPartial(session, "")
                            }
                        }
                    }
                    deliver(session, decoder.flush())
                } finally {
                    runCatching { decoder.close() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Transcription error", e)
            showRawOnly(session, "تبدیل صدا به متن متوقف شد؛ ضبط WAV فعال است")
        } finally {
            session.queue.cancel()
            synchronized(lock) {
                undelivered.remove(session)
                pendingPhotos.removeAll { it.session === session || undelivered.isEmpty() }
                if (!session.discarded) onUtteranceReset()
            }
            showPartial(session, "")
        }
    }

    private fun showRawOnly(session: Session, note: String) = synchronized(lock) {
        if (current === session && !session.stopRequested) {
            _state.update { it.copy(captureMode = VoiceCaptureMode.RAW_WAV_16KHZ, statusNote = note) }
        }
    }

    private fun showPartial(session: Session, text: String) {
        if (!session.discarded) _state.update { if (it.partialText == text) it else it.copy(partialText = text) }
    }

    private fun deliver(session: Session, text: String, reachedPhoto: Int? = null) {
        synchronized(lock) {
            if (session.discarded) return
            // Whatever is transcribed now was spoken before every photo that is still pending.
            if (text.isNotEmpty()) onFinalSegment(text, pendingPhotos.firstOrNull()?.token)
            onUtteranceReset()
            if (reachedPhoto != null) pendingPhotos.removeAll { it.token == reachedPhoto }
        }
    }

    private fun InstalledSherpaModelFiles.cacheKey(): String =
        "$encoderPath|$decoderPath|$joinerPath|$tokensPath|$isStreamingPreferred"

    /** Call with [modelMutex] held. */
    private fun ensureModelLoaded(files: InstalledSherpaModelFiles): SpeechModel? {
        val key = files.cacheKey()
        cachedModel?.let { if (cachedModelKey == key) return it }
        releaseModel()
        val model = loadModel(files)
        runCatching { preloadMarker?.delete() } // Still here, so the load did not abort the process.
        cachedModel = model
        cachedModelKey = key.takeIf { model != null }
        return model
    }

    /** Call with [modelMutex] held. */
    private fun releaseModel() {
        val model = cachedModel
        cachedModel = null
        cachedModelKey = null
        runCatching { model?.release() }
    }
}
