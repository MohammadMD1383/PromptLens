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
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class SessionPhotoDraft(
    val id: String = UUID.randomUUID().toString(),
    val tokenIndex: Int,
    val filePath: String,
    val capturedAtMs: Long,
    val spokenContext: String,
    val caption: String = ""
)

data class CaptureSessionState(
    val reportId: String = UUID.randomUUID().toString(),
    val reportType: ReportType = ReportType.BUG,
    val priority: ReportPriority = ReportPriority.NORMAL,
    val languageMode: AsrLanguageMode = AsrLanguageMode.BILINGUAL,
    val preferredVoiceMode: VoiceCaptureMode = VoiceCaptureMode.LIVE_SPEECH_ASR,
    val transcriptText: String = "",
    val photos: List<SessionPhotoDraft> = emptyList(),
    val elapsedMs: Long = 0L,
    val audioFilePath: String? = null,
    val isCapturingPhoto: Boolean = false,
    val lastCapturedToken: Int? = null,
    val sessionStarted: Boolean = false
)

class PromptLensViewModel(application: Application) : AndroidViewModel(application) {

    private val db = PromptLensDatabase.getInstance(application)
    val reportRepository = ReportRepository(application, db.reportDao())
    private val prefsRepository = PreferencesRepository(application)
    private val modelManager = ShenavaModelManager(application)

    private var timerJob: Job? = null
    private var downloadJob: Job? = null

    val reports: StateFlow<List<ReportWithPhotos>> = reportRepository.allReports
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val preferences: StateFlow<AppPreferences> = prefsRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppPreferences())

    val installedModels: StateFlow<List<InstalledModelStatus>> = modelManager.installedModels
    val downloadState: StateFlow<ModelDownloadState> = modelManager.downloadState

    private val _captureSession = MutableStateFlow(CaptureSessionState())
    val captureSession: StateFlow<CaptureSessionState> = _captureSession.asStateFlow()

    private val voiceEngine = LiveVoiceRecorderEngine(application) { finalSegment ->
        appendSpokenSegment(finalSegment)
    }
    val voiceEngineState: StateFlow<VoiceEngineState> = voiceEngine.state

    fun observeReport(reportId: String): Flow<ReportWithPhotos?> =
        reportRepository.observeReport(reportId)

    fun startFreshCaptureSession() {
        stopRecordingAndTimer()
        val prefs = preferences.value
        val newId = UUID.randomUUID().toString()
        _captureSession.value = CaptureSessionState(
            reportId = newId,
            reportType = ReportType.BUG,
            priority = ReportPriority.NORMAL,
            languageMode = prefs.defaultLanguage,
            preferredVoiceMode = VoiceCaptureMode.LIVE_SPEECH_ASR,
            transcriptText = "",
            photos = emptyList(),
            elapsedMs = 0L,
            audioFilePath = null,
            sessionStarted = true
        )
    }

    fun startVoiceRecordingIfNeeded(hasAudioPermission: Boolean) {
        if (!hasAudioPermission) return
        if (voiceEngineState.value.isListening) return
        val session = _captureSession.value
        val wavFile = if (session.preferredVoiceMode == VoiceCaptureMode.RAW_WAV_16KHZ ||
            !voiceEngineState.value.recognizerAvailable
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
        voiceEngine.switchLanguage(mode)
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
        appendSpokenSegment(clean)
    }

    private fun appendSpokenSegment(segment: String) {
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

    fun prepareNextPhotoFile(): Pair<Int, File> {
        val session = _captureSession.value
        val nextIndex = (session.photos.maxOfOrNull { it.tokenIndex } ?: 0) + 1
        _captureSession.update { it.copy(isCapturingPhoto = true) }
        return nextIndex to reportRepository.createPhotoFile(session.reportId, nextIndex)
    }

    fun onPhotoCaptureFailed() {
        _captureSession.update { it.copy(isCapturingPhoto = false) }
    }

    fun onPhotoCaptured(tokenIndex: Int, photoFile: File) {
        val partialNow = voiceEngineState.value.partialText.trim()
        _captureSession.update { current ->
            // Flush any live partial phrase right before the inline [Image #N] marker so the
            // screenshot aligns to the exact spoken word!
            val baseText = buildString {
                if (current.transcriptText.isNotBlank()) {
                    append(current.transcriptText.trimEnd())
                }
                if (partialNow.isNotEmpty() && !current.transcriptText.endsWith(partialNow)) {
                    if (isNotEmpty()) append(' ')
                    append(partialNow)
                }
            }
            val token = "[Image #$tokenIndex]"
            val updatedTranscript = if (baseText.isBlank()) {
                "$token "
            } else {
                "$baseText $token "
            }
            val snippet = TranscriptNormalizer.extractLastContextSnippet(baseText)
            val draft = SessionPhotoDraft(
                tokenIndex = tokenIndex,
                filePath = photoFile.absolutePath,
                capturedAtMs = current.elapsedMs,
                spokenContext = snippet
            )
            current.copy(
                transcriptText = updatedTranscript,
                photos = current.photos + draft,
                isCapturingPhoto = false,
                lastCapturedToken = tokenIndex
            )
        }
    }

    fun attachGalleryPhotoToSession(uri: Uri) {
        viewModelScope.launch {
            val session = _captureSession.value
            val nextIndex = (session.photos.maxOfOrNull { it.tokenIndex } ?: 0) + 1
            val copied = reportRepository.copyUriToReportPhoto(session.reportId, nextIndex, uri)
            copied.onSuccess { file ->
                onPhotoCaptured(nextIndex, file)
            }
        }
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
        stopRecordingAndTimer()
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
        val selectedModel = modelManager.catalog.firstOrNull { it.id == prefs.selectedModelId }
        val modelInstalled = modelManager.isModelInstalled(prefs.selectedModelId)
        val engineLabel = if (modelInstalled && selectedModel != null) {
            "${selectedModel.name} + Live ASR"
        } else {
            "On-Device Live ASR (${session.languageMode.shortCode})"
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

    fun downloadModel(descriptor: AsrModelDescriptor) {
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            modelManager.downloadModel(descriptor)
            if (modelManager.isModelInstalled(descriptor.id)) {
                prefsRepository.setSelectedModelId(descriptor.id)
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
