package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.asr.AsrModelDescriptor
import com.example.asr.InstalledModelStatus
import com.example.asr.LiveVoiceRecorderEngine
import com.example.asr.ModelDownloadState
import com.example.asr.ShenavaModelManager
import com.example.asr.TranscriptNormalizer
import com.example.asr.VoiceCaptureMode
import com.example.asr.VoiceEngineState
import com.example.asr.WavHeaderRepair
import com.example.data.local.AppPreferences
import com.example.data.local.AsrLanguageMode
import com.example.data.local.CaptureDraft
import com.example.data.local.CaptureDraftStore
import com.example.data.local.CapturedPhotoEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.PromptLensDatabase
import com.example.data.local.ReportEntity
import com.example.data.local.ReportPriority
import com.example.data.local.ReportRepository
import com.example.data.local.ReportType
import com.example.data.local.ReportWithPhotos
import com.example.data.local.TargetAgent
import com.example.media.MarkupStroke
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class SessionPhotoDraft(
    val id: String = UUID.randomUUID().toString(),
    val tokenIndex: Int,
    val filePath: String,
    val capturedAtMs: Long,
    val spokenContext: String,
    val caption: String = ""
)

data class ReservedPhotoSlot(
    val tokenIndex: Int,
    val file: File,
    val capturedAtMs: Long,
    val spokenContext: String
)

data class CaptureSessionState(
    val reportId: String = UUID.randomUUID().toString(),
    val reportType: ReportType = ReportType.BUG,
    val priority: ReportPriority = ReportPriority.NORMAL,
    val languageMode: AsrLanguageMode = AsrLanguageMode.BILINGUAL,
    val preferredVoiceMode: VoiceCaptureMode = VoiceCaptureMode.SHENAVA_STREAMING,
    val transcriptText: String = "",
    val consumedPartialPrefix: String = "",
    val photos: List<SessionPhotoDraft> = emptyList(),
    val nextTokenIndex: Int = 1,
    val pendingCaptureCount: Int = 0,
    /** Photos taken before the words around them were transcribed. Their context is set on save. */
    val photosAwaitingContext: Set<Int> = emptySet(),
    val elapsedMs: Long = 0L,
    val audioFilePath: String? = null,
    val isCapturingPhoto: Boolean = false,
    val lastCapturedToken: Int? = null,
    val sessionStarted: Boolean = false
) {
    val totalPhotoBadgeCount: Int
        get() = photos.size + pendingCaptureCount

    /** True once closing the recorder would throw something away. */
    val hasContent: Boolean
        get() = transcriptText.isNotBlank() || totalPhotoBadgeCount > 0 || elapsedMs > 0L
}

/** One-time events for the screen host. */
sealed interface UiEvent {
    data class OpenReport(val reportId: String) : UiEvent
    data class ReportDeleted(val reportId: String) : UiEvent
    data class Message(val text: String) : UiEvent
    data object StartCapture : UiEvent
}

class PromptLensViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val DRAFT_SAVE_INTERVAL_MS = 2000L
        private const val MAX_SHARED_IMAGES = 20

        /**
         * Strips the already-committed portion of an active SpeechRecognizer utterance so tapping
         * the shutter mid-sentence never duplicates earlier words when speech continues.
         */
        fun extractUnconsumedPartial(fullText: String, consumedPrefix: String): String {
            val cleanFull = fullText.trim()
            if (cleanFull.isEmpty()) return ""
            val cleanConsumed = consumedPrefix.trim()
            if (cleanConsumed.isEmpty()) return cleanFull

            val consumedCompact = buildString {
                for (ch in cleanConsumed) {
                    if (!ch.isWhitespace() && ch != '\u200C') append(ch.lowercaseChar())
                }
            }
            if (consumedCompact.isEmpty()) return cleanFull

            var matchedCompact = 0
            var totalCompactSeen = 0
            var cutIdx = -1
            for (i in cleanFull.indices) {
                val ch = cleanFull[i]
                if (!ch.isWhitespace() && ch != '\u200C') {
                    val lower = ch.lowercaseChar()
                    if (totalCompactSeen < consumedCompact.length && lower == consumedCompact[totalCompactSeen]) {
                        matchedCompact++
                    }
                    totalCompactSeen++
                    if (totalCompactSeen == consumedCompact.length) {
                        cutIdx = i + 1
                        break
                    }
                }
            }

            // Still refining the exact same or shorter prefix (no new spoken words yet)
            if (cutIdx == -1) {
                val ratio = if (totalCompactSeen == 0) 0f else matchedCompact.toFloat() / totalCompactSeen
                return if (ratio >= 0.6f) "" else cleanFull
            }

            val similarity = matchedCompact.toFloat() / consumedCompact.length
            if (similarity < 0.6f) {
                return cleanFull
            }

            // Advance past any partial word split so we cut cleanly on a word boundary
            var endIdx = cutIdx
            while (endIdx < cleanFull.length && !cleanFull[endIdx].isWhitespace()) {
                endIdx++
            }
            return cleanFull.substring(endIdx).trim()
        }

        /**
         * Inserts [text] in front of photo [token], or of the next remaining photo if that one was
         * removed. Appends when [token] is null or no such photo is left.
         */
        fun insertSpokenText(transcript: String, text: String, token: Int?): String {
            val anchor = token?.let {
                PHOTO_TOKEN.findAll(transcript).firstOrNull { match -> match.groupValues[1].toInt() >= token }
            }
            val before = transcript.substring(0, anchor?.range?.first ?: transcript.length).trimEnd()
            val after = anchor?.let { transcript.substring(it.range.first) }
            return listOfNotNull(before.ifEmpty { null }, text, after).joinToString(" ")
        }

        private val PHOTO_TOKEN = Regex("""\[Image #(\d{1,9})]""")
    }

    private val db = PromptLensDatabase.getInstance(application)
    val reportRepository = ReportRepository(application, db.reportDao())
    private val prefsRepository = PreferencesRepository(application)
    private val modelManager = ShenavaModelManager(application)

    private var timerJob: Job? = null
    private var downloadJob: Job? = null
    private val pendingPhotoJobs = java.util.concurrent.CopyOnWriteArrayList<Job>()

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events: Flow<UiEvent> = _events.receiveAsFlow()

    /** Deleted reports stay on disk until the chance to undo has passed. */
    private val pendingDeletes = MutableStateFlow<Set<String>>(emptySet())

    val reports: StateFlow<List<ReportWithPhotos>> = reportRepository.allReports
        .combine(pendingDeletes) { all, hidden -> all.filterNot { it.report.id in hidden } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val preferences: StateFlow<AppPreferences> = prefsRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppPreferences())

    val installedModels: StateFlow<List<InstalledModelStatus>> = modelManager.installedModels
    val downloadState: StateFlow<ModelDownloadState> = modelManager.downloadState

    private val _captureSession = MutableStateFlow(CaptureSessionState())
    val captureSession: StateFlow<CaptureSessionState> = _captureSession.asStateFlow()

    private val voiceEngine = LiveVoiceRecorderEngine(
        onFinalSegment = ::appendFinalUtteranceSegment,
        onUtteranceReset = {
            _captureSession.update { it.copy(consumedPartialPrefix = "") }
        },
        onSessionStopped = {
            timerJob?.cancel()
            timerJob = null
        },
        preloadMarker = File(application.noBackupFilesDir, "asr_preload_in_progress")
    )
    val voiceEngineState: StateFlow<VoiceEngineState> = voiceEngine.state

    private val draftStore = CaptureDraftStore(File(application.filesDir, "reports"))
    private val draftMutex = Mutex()
    private var lastWrittenDraft: CaptureDraft? = null

    private val _recoverableDraft = MutableStateFlow<CaptureDraft?>(null)

    /** A recording that was never saved because the app was closed or crashed. */
    val recoverableDraft: StateFlow<CaptureDraft?> = _recoverableDraft.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            findRecoverableDraft()
            _captureSession
                .map { session -> session.reportId.takeIf { session.sessionStarted } }
                .distinctUntilChanged()
                .collectLatest { activeId ->
                    while (activeId != null) {
                        delay(DRAFT_SAVE_INTERVAL_MS)
                        writeDraft(activeId)
                    }
                }
        }
    }

    private suspend fun findRecoverableDraft() {
        draftMutex.withLock {
            var draft = draftStore.findLatest()
            while (draft != null && reportRepository.getReport(draft.reportId) != null) {
                // The report was saved, and the app closed just before the draft was removed.
                draftStore.delete(draft.reportId)
                draft = draftStore.findLatest()
            }
            _recoverableDraft.value = draft
        }
    }

    private suspend fun writeDraft(reportId: String) = draftMutex.withLock {
        val session = _captureSession.value
        if (!session.sessionStarted || session.reportId != reportId || !session.hasContent) return@withLock
        val unsaved = extractUnconsumedPartial(voiceEngineState.value.partialText, session.consumedPartialPrefix)
        val draft = CaptureDraft(
            reportId = session.reportId,
            reportType = session.reportType.name,
            priority = session.priority.name,
            languageMode = session.languageMode.name,
            transcript = "${session.transcriptText.trimEnd()} $unsaved".trim(),
            elapsedMs = session.elapsedMs,
            audioFilePath = session.audioFilePath,
            photos = session.photos.map {
                CaptureDraft.Photo(it.id, it.tokenIndex, it.filePath, it.capturedAtMs, it.spokenContext, it.caption)
            }
        )
        if (draft != lastWrittenDraft) {
            runCatching { draftStore.write(draft) }.onSuccess { lastWrittenDraft = draft }
        }
    }

    fun requestCapture() {
        _events.trySend(UiEvent.StartCapture)
    }

    fun recoverDraft() {
        val draft = _recoverableDraft.value ?: return
        _recoverableDraft.value = null
        viewModelScope.launch {
            draft.audioFilePath?.let { path ->
                withContext(Dispatchers.IO) { runCatching { WavHeaderRepair.repair(File(path)) } }
            }
            val reportId = saveSession(
                CaptureSessionState(
                    reportId = draft.reportId,
                    reportType = ReportType.fromRaw(draft.reportType),
                    priority = ReportPriority.fromRaw(draft.priority),
                    languageMode = AsrLanguageMode.fromRaw(draft.languageMode),
                    transcriptText = draft.transcript,
                    photos = draft.photos.map {
                        SessionPhotoDraft(it.id, it.tokenIndex, it.filePath, it.capturedAtMs, it.spokenContext, it.caption)
                    },
                    elapsedMs = draft.elapsedMs,
                    audioFilePath = draft.audioFilePath
                )
            )
            _events.send(UiEvent.OpenReport(reportId))
        }
    }

    fun discardDraft() {
        val draft = _recoverableDraft.value ?: return
        _recoverableDraft.value = null
        viewModelScope.launch(Dispatchers.IO) {
            draftMutex.withLock { draftStore.deleteWithMedia(draft.reportId) }
        }
    }

    init {
        // Load the speech model before the user reaches the recorder, and again when it changes.
        viewModelScope.launch {
            combine(
                prefsRepository.preferencesFlow.map { it.selectedModelId },
                modelManager.installedModels.map { models ->
                    models.filter { it.isInstalled }.map { it.descriptor.id }
                }
            ) { selectedId, installedIds -> selectedId to installedIds }
                .distinctUntilChanged()
                .collect { (selectedId, _) -> preloadModel(selectedId) }
        }
    }

    private suspend fun preloadModel(selectedModelId: String) {
        withContext(Dispatchers.IO) { modelManager.resolveBestInstalledModel(selectedModelId) }
            ?.let(voiceEngine::preload)
    }

    fun stopVoiceRecordingIfActive() {
        if (voiceEngineState.value.isListening) {
            stopRecordingAndTimer()
        }
    }

    fun observeReport(reportId: String): Flow<ReportWithPhotos?> =
        reportRepository.observeReport(reportId)

    fun startFreshCaptureSession() {
        discardRecordingAndTimer()
        pendingPhotoJobs.clear()
        val prefs = preferences.value
        val newId = UUID.randomUUID().toString()
        _captureSession.value = CaptureSessionState(
            reportId = newId,
            reportType = ReportType.BUG,
            priority = ReportPriority.NORMAL,
            languageMode = prefs.defaultLanguage,
            preferredVoiceMode = VoiceCaptureMode.SHENAVA_STREAMING,
            transcriptText = "",
            consumedPartialPrefix = "",
            photos = emptyList(),
            nextTokenIndex = 1,
            pendingCaptureCount = 0,
            elapsedMs = 0L,
            audioFilePath = null,
            sessionStarted = true
        )
    }

    fun startVoiceRecordingIfNeeded(hasAudioPermission: Boolean) {
        if (!hasAudioPermission) return
        if (voiceEngineState.value.isListening) return
        val session = _captureSession.value
        val prefs = preferences.value
        val modelFiles = modelManager.resolveBestInstalledModel(prefs.selectedModelId)
        val wavFile = if (session.preferredVoiceMode == VoiceCaptureMode.RAW_WAV_16KHZ ||
            modelFiles == null ||
            prefs.includeAudioInZip
        ) {
            reportRepository.createAudioFile(session.reportId).also { file ->
                _captureSession.update { it.copy(audioFilePath = file.absolutePath) }
            }
        } else {
            null
        }
        voiceEngine.start(
            preferredMode = session.preferredVoiceMode,
            modelFiles = modelFiles,
            wavOutputFile = wavFile
        )
        startElapsedTimer()
    }

    fun toggleVoiceRecording(hasAudioPermission: Boolean) {
        if (voiceEngineState.value.isListening) {
            stopRecordingAndTimer()
        } else {
            startVoiceRecordingIfNeeded(hasAudioPermission)
        }
    }

    fun setVoiceCaptureMode(mode: VoiceCaptureMode, hasAudioPermission: Boolean) {
        val wasListening = voiceEngineState.value.isListening
        if (wasListening) stopRecordingAndTimer()
        _captureSession.update { it.copy(preferredVoiceMode = mode) }
        if (wasListening && hasAudioPermission) {
            startVoiceRecordingIfNeeded(true)
        }
    }

    fun setSessionLanguage(mode: AsrLanguageMode) {
        _captureSession.update { it.copy(languageMode = mode) }
    }

    fun setSessionReportType(type: ReportType) {
        _captureSession.update { it.copy(reportType = type) }
    }

    fun updateSessionTranscript(newText: String) {
        _captureSession.update { it.copy(transcriptText = newText) }
    }

    fun appendManualNote(note: String) {
        val clean = note.trim()
        if (clean.isEmpty()) return
        appendRawSegment(clean)
    }

    private fun appendFinalUtteranceSegment(fullSegment: String, beforePhotoToken: Int?) {
        _captureSession.update { current ->
            val delta = extractUnconsumedPartial(fullSegment, current.consumedPartialPrefix)
            if (delta.isEmpty()) {
                current.copy(consumedPartialPrefix = "")
            } else {
                current.copy(
                    transcriptText = insertSpokenText(current.transcriptText, delta, beforePhotoToken),
                    consumedPartialPrefix = ""
                )
            }
        }
    }

    private fun appendRawSegment(segment: String) {
        val clean = segment.trim()
        if (clean.isEmpty()) return
        _captureSession.update { current ->
            val joined = if (current.transcriptText.isBlank()) {
                clean
            } else {
                "${current.transcriptText.trimEnd()} $clean"
            }
            current.copy(transcriptText = joined)
        }
    }

    /**
     * Synchronously inserts [Image #N] at the exact spoken word the instant the user taps
     * the shutter button — never waiting for speech to end or disk I/O to finish.
     */
    fun reserveInstantPhotoSlot(): ReservedPhotoSlot {
        // While speech is still queued, the engine delivers the words before this photo later.
        val isTranscriptBehind = voiceEngine.markPhotoIfBehind(_captureSession.value.nextTokenIndex)
        val rawPartial = if (isTranscriptBehind) "" else voiceEngineState.value.partialText.trim()
        var reserved: ReservedPhotoSlot? = null
        _captureSession.update { current ->
            val tokenIndex = current.nextTokenIndex
            val delta = extractUnconsumedPartial(rawPartial, current.consumedPartialPrefix)
            val baseText = buildString {
                if (current.transcriptText.isNotBlank()) {
                    append(current.transcriptText.trimEnd())
                }
                if (delta.isNotEmpty()) {
                    if (isNotEmpty()) append(' ')
                    append(delta)
                }
            }
            val token = "[Image #$tokenIndex]"
            val updatedTranscript = if (baseText.isBlank()) {
                "$token "
            } else {
                "$baseText $token "
            }
            val snippet = TranscriptNormalizer.extractLastContextSnippet(baseText)
            val photoFile = reportRepository.createPhotoFile(current.reportId, tokenIndex)
            reserved = ReservedPhotoSlot(
                tokenIndex = tokenIndex,
                file = photoFile,
                capturedAtMs = current.elapsedMs,
                spokenContext = snippet
            )
            current.copy(
                transcriptText = updatedTranscript,
                consumedPartialPrefix = if (rawPartial.isNotEmpty()) rawPartial else current.consumedPartialPrefix,
                nextTokenIndex = tokenIndex + 1,
                pendingCaptureCount = current.pendingCaptureCount + 1,
                photosAwaitingContext = if (isTranscriptBehind) {
                    current.photosAwaitingContext + tokenIndex
                } else {
                    current.photosAwaitingContext
                },
                isCapturingPhoto = true,
                lastCapturedToken = tokenIndex
            )
        }
        return reserved!!
    }

    fun saveBitmapForSlot(slot: ReservedPhotoSlot, bitmap: Bitmap) {
        val job = viewModelScope.launch(Dispatchers.IO) {
            val savedOk = runCatching {
                slot.file.parentFile?.mkdirs()
                FileOutputStream(slot.file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
            }.isSuccess
            runCatching { bitmap.recycle() }
            if (savedOk && slot.file.exists() && slot.file.length() > 0L) {
                completePhotoSlot(slot)
            } else {
                failPhotoSlot(slot.tokenIndex)
            }
        }
        pendingPhotoJobs.add(job)
        job.invokeOnCompletion { pendingPhotoJobs.remove(job) }
    }

    fun completePhotoSlot(slot: ReservedPhotoSlot) {
        _captureSession.update { current ->
            val draft = SessionPhotoDraft(
                tokenIndex = slot.tokenIndex,
                filePath = slot.file.absolutePath,
                capturedAtMs = slot.capturedAtMs,
                spokenContext = slot.spokenContext
            )
            val updatedPhotos = (current.photos + draft).sortedBy { it.tokenIndex }
            val nextPending = (current.pendingCaptureCount - 1).coerceAtLeast(0)
            current.copy(
                photos = updatedPhotos,
                pendingCaptureCount = nextPending,
                isCapturingPhoto = nextPending > 0
            )
        }
    }

    fun failPhotoSlot(tokenIndex: Int) {
        _captureSession.update { current ->
            val tokenPattern = Regex("""\s*\[Image #$tokenIndex]\s*""")
            val cleanedText = tokenPattern.replace(current.transcriptText, " ").trim()
            val nextPending = (current.pendingCaptureCount - 1).coerceAtLeast(0)
            current.copy(
                transcriptText = cleanedText,
                pendingCaptureCount = nextPending,
                isCapturingPhoto = nextPending > 0
            )
        }
    }

    fun attachGalleryPhotoToSession(uri: Uri) {
        val slot = reserveInstantPhotoSlot()
        val job = viewModelScope.launch(Dispatchers.IO) {
            val copied = reportRepository.copyUriToReportPhoto(
                _captureSession.value.reportId,
                slot.tokenIndex,
                uri
            )
            copied.onSuccess { file ->
                completePhotoSlot(slot.copy(file = file))
            }.onFailure {
                failPhotoSlot(slot.tokenIndex)
            }
        }
        pendingPhotoJobs.add(job)
        job.invokeOnCompletion { pendingPhotoJobs.remove(job) }
    }

    fun removeSessionPhoto(photoId: String) {
        val photo = _captureSession.value.photos.firstOrNull { it.id == photoId } ?: return
        _captureSession.update { current ->
            val tokenPattern = Regex("""\s*\[Image #${photo.tokenIndex}]\s*""")
            val cleanedText = tokenPattern.replace(current.transcriptText, " ").trim()
            current.copy(
                transcriptText = cleanedText,
                photos = current.photos.filterNot { it.id == photoId }
            )
        }
        viewModelScope.launch {
            runCatching { File(photo.filePath).delete() }
        }
    }

    suspend fun finishAndSaveSession(): String {
        timerJob?.cancel()
        timerJob = null
        voiceEngine.stopAndAwaitFlush()
        pendingPhotoJobs.toList().joinAll()
        val reportId = saveSession(_captureSession.value)
        _captureSession.update { it.copy(sessionStarted = false) }
        return reportId
    }

    private suspend fun saveSession(session: CaptureSessionState): String {
        val prefs = preferences.value
        val audioFile = session.audioFilePath?.let(::File)?.takeIf { it.length() > WavHeaderRepair.HEADER_BYTES }
        val normalized = TranscriptNormalizer.normalize(
            raw = session.transcriptText,
            enablePersianHalfSpace = prefs.normalizePersianHalfSpace
        )
        val fallbackTitle = if (session.reportType == ReportType.BUG) {
            "گزارش باگ جدید (${session.photos.size} تصویر)"
        } else {
            "درخواست فیچر جدید (${session.photos.size} تصویر)"
        }
        val title = TranscriptNormalizer.buildSmartTitle(normalized, fallbackTitle)
        val installedFiles = modelManager.resolveBestInstalledModel(prefs.selectedModelId)
        val engineLabel = if (installedFiles != null) {
            "${installedFiles.displayName} (On-Device)"
        } else {
            "Raw 16kHz WAV (${session.languageMode.shortCode})"
        }

        val now = System.currentTimeMillis()
        val reportEntity = ReportEntity(
            id = session.reportId,
            title = title,
            type = session.reportType.name,
            priority = session.priority.name,
            targetAgent = prefs.defaultAgent.name,
            languageMode = session.languageMode.name,
            asrModelUsed = engineLabel,
            transcriptWithTokens = normalized,
            reporterName = prefs.defaultReporterName,
            audioFilePath = audioFile?.absolutePath,
            durationMs = session.elapsedMs,
            createdAt = now,
            updatedAt = now
        )
        val photoEntities = session.photos.map { draft ->
            CapturedPhotoEntity(
                id = draft.id,
                reportId = session.reportId,
                tokenIndex = draft.tokenIndex,
                filePath = draft.filePath,
                caption = draft.caption,
                spokenContext = if (draft.tokenIndex in session.photosAwaitingContext) {
                    TranscriptNormalizer.extractLastContextSnippet(
                        session.transcriptText.substringBefore("[Image #${draft.tokenIndex}]")
                    )
                } else {
                    draft.spokenContext
                },
                capturedAtMs = draft.capturedAtMs
            )
        }
        reportRepository.saveReportWithPhotos(reportEntity, photoEntities)
        withContext(Dispatchers.IO) {
            draftMutex.withLock { draftStore.delete(session.reportId) }
        }
        return session.reportId
    }

    fun discardSession() {
        discardRecordingAndTimer()
        pendingPhotoJobs.toList().forEach { it.cancel() }
        pendingPhotoJobs.clear()
        val reportId = _captureSession.value.reportId
        _captureSession.value = CaptureSessionState()
        viewModelScope.launch(Dispatchers.IO) {
            draftMutex.withLock { draftStore.deleteWithMedia(reportId) }
        }
    }

    private fun startElapsedTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(500L)
                _captureSession.update { it.copy(elapsedMs = it.elapsedMs + 500L) }
            }
        }
    }

    private fun stopRecordingAndTimer() {
        timerJob?.cancel()
        timerJob = null
        voiceEngine.stop()
    }

    private fun discardRecordingAndTimer() {
        timerJob?.cancel()
        timerJob = null
        voiceEngine.stopAndDiscard()
    }

    // --- Report detail edits ---

    fun editReport(reportId: String, transform: (ReportEntity) -> ReportEntity) {
        viewModelScope.launch {
            reportRepository.editReport(reportId, transform)
        }
    }

    fun setReportDone(reportId: String, isDone: Boolean) {
        viewModelScope.launch {
            reportRepository.setReportDone(reportId, isDone)
        }
    }

    fun savePhotoMarkup(photo: CapturedPhotoEntity, strokes: List<MarkupStroke>) {
        viewModelScope.launch {
            reportRepository.saveMarkup(photo, strokes)
                .onSuccess { _events.send(UiEvent.Message("علامت‌گذاری ذخیره شد")) }
                .onFailure { _events.send(UiEvent.Message("علامت‌گذاری ذخیره نشد")) }
        }
    }

    fun removePhotoMarkup(photo: CapturedPhotoEntity) {
        viewModelScope.launch {
            reportRepository.removeMarkup(photo)
            _events.send(UiEvent.Message("تصویر اصلی برگردانده شد"))
        }
    }

    /**
     * Takes screenshots and text shared from another app. They join the open recording if there is
     * one, and otherwise become a new report.
     */
    fun importShared(uris: List<Uri>, text: String) {
        val images = uris.take(MAX_SHARED_IMAGES)
        if (_captureSession.value.sessionStarted) {
            if (text.isNotBlank()) appendManualNote(text)
            images.forEach(::attachGalleryPhotoToSession)
            return
        }
        viewModelScope.launch {
            // The preferences state may not be loaded yet when a share is what opened the app.
            val prefs = prefsRepository.preferencesFlow.first()
            val reportId = UUID.randomUUID().toString()
            val photos = mutableListOf<CapturedPhotoEntity>()
            images.forEach { uri ->
                val index = photos.size + 1
                reportRepository.copyUriToReportPhoto(reportId, index, uri).onSuccess { file ->
                    photos += CapturedPhotoEntity(
                        id = UUID.randomUUID().toString(),
                        reportId = reportId,
                        tokenIndex = index,
                        filePath = file.absolutePath,
                        capturedAtMs = CapturedPhotoEntity.NOT_IN_RECORDING
                    )
                }
            }
            if (photos.isEmpty() && text.isBlank()) {
                _events.send(UiEvent.Message("تصویر اشتراک‌گذاری‌شده خوانده نشد"))
                return@launch
            }
            val tokens = photos.joinToString(" ") { "[Image #${it.tokenIndex}]" }
            val transcript = "${text.trim()} $tokens".trim()
            reportRepository.saveReportWithPhotos(
                ReportEntity(
                    id = reportId,
                    title = TranscriptNormalizer.buildSmartTitle(transcript, "گزارش جدید (${photos.size} تصویر)"),
                    targetAgent = prefs.defaultAgent.name,
                    languageMode = prefs.defaultLanguage.name,
                    asrModelUsed = "None (shared from another app)",
                    transcriptWithTokens = transcript,
                    reporterName = prefs.defaultReporterName
                ),
                photos
            )
            _events.send(UiEvent.OpenReport(reportId))
            val skipped = uris.size - photos.size
            if (skipped > 0) _events.send(UiEvent.Message("$skipped تصویر اضافه نشد"))
        }
    }

    fun updatePhotoCaption(photoId: String, caption: String) {
        viewModelScope.launch {
            reportRepository.updatePhotoCaption(photoId, caption.trim())
        }
    }

    fun deletePhotoFromReport(report: ReportEntity, photo: CapturedPhotoEntity) {
        viewModelScope.launch {
            reportRepository.deletePhoto(photo)
            val tokenPattern = Regex("""\s*\[Image #${photo.tokenIndex}]\s*""")
            reportRepository.editReport(report.id) { current ->
                val updatedTranscript = tokenPattern.replace(current.transcriptWithTokens, " ")
                    .replace(Regex("""[ \t]{2,}"""), " ")
                    .trim()
                current.copy(transcriptWithTokens = updatedTranscript)
            }
        }
    }

    fun attachGalleryPhotoToReport(reportWithPhotos: ReportWithPhotos, uri: Uri) {
        viewModelScope.launch {
            val nextIdx = (reportWithPhotos.photos.maxOfOrNull { it.tokenIndex } ?: 0) + 1
            val copied = reportRepository.copyUriToReportPhoto(reportWithPhotos.report.id, nextIdx, uri)
            copied.onSuccess { file ->
                reportRepository.addPhotoToExistingReport(
                    reportId = reportWithPhotos.report.id,
                    tokenIndex = nextIdx,
                    file = file
                )
                reportRepository.editReport(reportWithPhotos.report.id) { current ->
                    val base = current.transcriptWithTokens.trimEnd()
                    current.copy(transcriptWithTokens = "$base [Image #$nextIdx]".trimStart())
                }
            }.onFailure {
                _events.send(UiEvent.Message("تصویر خوانده نشد"))
            }
        }
    }

    /** Hides the report and offers an undo. [confirmDelete] removes it for good. */
    fun deleteReport(reportId: String) {
        pendingDeletes.update { it + reportId }
        _events.trySend(UiEvent.ReportDeleted(reportId))
    }

    fun undoDelete(reportId: String) {
        pendingDeletes.update { it - reportId }
    }

    fun confirmDelete(reportId: String) {
        if (reportId !in pendingDeletes.value) return
        viewModelScope.launch {
            reportRepository.deleteReport(reportId)
            pendingDeletes.update { it - reportId }
        }
    }

    // --- Model Hub & Preferences ---

    fun downloadRecommendedShenavaModel() {
        val recommended = modelManager.catalog.firstOrNull { it.isRecommended }
            ?: modelManager.catalog.firstOrNull()
            ?: return
        downloadModel(recommended)
    }

    fun downloadModel(descriptor: AsrModelDescriptor) {
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            modelManager.downloadModel(descriptor)
            if (modelManager.isModelInstalled(descriptor.id)) {
                prefsRepository.setSelectedModelId(descriptor.id)
                // The files may have been replaced under the same paths, so load them again.
                voiceEngine.invalidateCachedModel()
                preloadModel(descriptor.id)
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        modelManager.clearDownloadStatus()
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch {
            voiceEngine.invalidateCachedModel()
            modelManager.deleteModel(modelId)
        }
    }

    fun selectModel(modelId: String) {
        viewModelScope.launch { prefsRepository.setSelectedModelId(modelId) }
    }

    fun setDefaultAgent(agent: TargetAgent) {
        viewModelScope.launch { prefsRepository.setDefaultAgent(agent) }
    }

    fun setDefaultLanguage(mode: AsrLanguageMode) {
        viewModelScope.launch { prefsRepository.setDefaultLanguage(mode) }
    }

    fun setAutoStartRecording(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setAutoStartRecording(enabled) }
    }

    fun setNormalizePersianHalfSpace(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setNormalizePersianHalfSpace(enabled) }
    }

    fun setIncludeAudioInZip(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setIncludeAudioInZip(enabled) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setUseDynamicColor(enabled) }
    }

    fun setDefaultReporterName(name: String) {
        viewModelScope.launch { prefsRepository.setDefaultReporterName(name) }
    }

    override fun onCleared() {
        super.onCleared()
        stopRecordingAndTimer()
        voiceEngine.release()
    }
}
