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
import com.example.data.local.AppPreferences
import com.example.data.local.AsrLanguageMode
import com.example.data.local.CapturedPhotoEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.PromptLensDatabase
import com.example.data.local.ReportEntity
import com.example.data.local.ReportPriority
import com.example.data.local.ReportRepository
import com.example.data.local.ReportType
import com.example.data.local.ReportWithPhotos
import com.example.data.local.TargetAgent
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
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
    val elapsedMs: Long = 0L,
    val audioFilePath: String? = null,
    val isCapturingPhoto: Boolean = false,
    val lastCapturedToken: Int? = null,
    val sessionStarted: Boolean = false
) {
    val totalPhotoBadgeCount: Int
        get() = photos.size + pendingCaptureCount
}

class PromptLensViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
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
    }

    private val db = PromptLensDatabase.getInstance(application)
    val reportRepository = ReportRepository(application, db.reportDao())
    private val prefsRepository = PreferencesRepository(application)
    private val modelManager = ShenavaModelManager(application)

    private var timerJob: Job? = null
    private var downloadJob: Job? = null
    private val pendingPhotoJobs = java.util.concurrent.CopyOnWriteArrayList<Job>()

    val reports: StateFlow<List<ReportWithPhotos>> = reportRepository.allReports
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val preferences: StateFlow<AppPreferences> = prefsRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppPreferences())

    val installedModels: StateFlow<List<InstalledModelStatus>> = modelManager.installedModels
    val downloadState: StateFlow<ModelDownloadState> = modelManager.downloadState

    private val _captureSession = MutableStateFlow(CaptureSessionState())
    val captureSession: StateFlow<CaptureSessionState> = _captureSession.asStateFlow()

    private val voiceEngine = LiveVoiceRecorderEngine(
        context = application,
        onFinalSegment = { finalSegment ->
            appendFinalUtteranceSegment(finalSegment)
        },
        onUtteranceReset = {
            _captureSession.update { it.copy(consumedPartialPrefix = "") }
        },
        onSessionStopped = {
            timerJob?.cancel()
            timerJob = null
        }
    )
    val voiceEngineState: StateFlow<VoiceEngineState> = voiceEngine.state

    fun stopVoiceRecordingIfActive() {
        if (voiceEngineState.value.isListening) {
            stopRecordingAndTimer()
        }
    }

    fun observeReport(reportId: String): Flow<ReportWithPhotos?> =
        reportRepository.observeReport(reportId)

    fun startFreshCaptureSession() {
        stopRecordingAndTimer()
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
        _captureSession.update { it.copy(consumedPartialPrefix = "") }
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
            languageMode = session.languageMode,
            preferredMode = session.preferredVoiceMode,
            modelFiles = modelFiles,
            wavOutputFile = wavFile,
            scope = viewModelScope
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

    private fun appendFinalUtteranceSegment(fullSegment: String) {
        _captureSession.update { current ->
            val delta = extractUnconsumedPartial(fullSegment, current.consumedPartialPrefix)
            if (delta.isEmpty()) {
                current.copy(consumedPartialPrefix = "")
            } else {
                val joined = if (current.transcriptText.isBlank()) {
                    delta
                } else {
                    "${current.transcriptText.trimEnd()} $delta"
                }
                current.copy(
                    transcriptText = joined,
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
        val rawPartial = voiceEngineState.value.partialText.trim()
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
        val session = _captureSession.value
        val prefs = preferences.value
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
            audioFilePath = session.audioFilePath?.takeIf { File(it).exists() },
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
                spokenContext = draft.spokenContext,
                capturedAtMs = draft.capturedAtMs
            )
        }
        reportRepository.saveReportWithPhotos(reportEntity, photoEntities)
        return session.reportId
    }

    fun discardSession() {
        stopRecordingAndTimer()
        pendingPhotoJobs.toList().forEach { it.cancel() }
        pendingPhotoJobs.clear()
        val reportId = _captureSession.value.reportId
        viewModelScope.launch {
            runCatching {
                File(File(getApplication<Application>().filesDir, "reports"), reportId)
                    .deleteRecursively()
            }
        }
        _captureSession.value = CaptureSessionState()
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

    // --- Report detail edits ---

    fun updateReport(report: ReportEntity) {
        viewModelScope.launch {
            reportRepository.updateReport(report)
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
            val updatedTranscript = tokenPattern.replace(report.transcriptWithTokens, " ")
                .replace(Regex("""[ \t]{2,}"""), " ")
                .trim()
            reportRepository.updateReport(report.copy(transcriptWithTokens = updatedTranscript))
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
                val base = reportWithPhotos.report.transcriptWithTokens.trimEnd()
                val appended = if (base.isBlank()) "[Image #$nextIdx]" else "$base [Image #$nextIdx]"
                reportRepository.updateReport(
                    reportWithPhotos.report.copy(transcriptWithTokens = appended)
                )
            }
        }
    }

    fun deleteReport(reportId: String) {
        viewModelScope.launch {
            reportRepository.deleteReport(reportId)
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
                voiceEngine.invalidateCachedModel()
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
