package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.PromptLensViewModel
import com.example.ui.UiEvent
import com.example.ui.components.RecoverDraftDialog
import com.example.ui.screens.CaptureStudioScreen
import com.example.ui.screens.ModelSettingsScreen
import com.example.ui.screens.ReportDetailScreen
import com.example.ui.screens.ReportsHomeScreen
import com.example.ui.theme.PromptLensTheme
import kotlinx.coroutines.launch

sealed interface AppScreen {
    data object Reports : AppScreen
    data object CaptureStudio : AppScreen
    data object ModelSettings : AppScreen
    data class ReportDetail(val reportId: String) : AppScreen
}

class MainActivity : ComponentActivity() {
    private val viewModel: PromptLensViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        publishCaptureShortcut()
        val reopenedFromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !reopenedFromRecents) handleIntent(intent)
        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                PromptLensTheme(dynamicColor = prefs.useDynamicColor) {
                    PromptLensApp(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        when (intent.action) {
            ACTION_NEW_CAPTURE -> viewModel.requestCapture()
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (intent.action == Intent.ACTION_SEND) {
                    listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                } else {
                    IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                }
                // Other apps can send any address here. Only take content they hand over, never a
                // path or a provider address that points into this app's own files.
                val shared = uris.filter {
                    it.scheme == "content" && it.authority?.startsWith(packageName) != true
                }
                viewModel.importShared(shared, intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
            }
        }
    }

    private fun publishCaptureShortcut() {
        val shortcut = ShortcutInfoCompat.Builder(this, "new_capture")
            .setShortLabel(getString(R.string.nav_capture))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_shortcut_capture))
            .setIntent(
                Intent(this, MainActivity::class.java).setAction(ACTION_NEW_CAPTURE)
            )
            .build()
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(this, shortcut) }
    }

    companion object {
        const val ACTION_NEW_CAPTURE = "com.example.action.NEW_CAPTURE"
    }
}

/** Lets the open page survive rotation and theme changes. */
private val AppScreenSaver = Saver<AppScreen, String>(
    save = { screen ->
        when (screen) {
            AppScreen.Reports -> "reports"
            AppScreen.CaptureStudio -> "capture"
            AppScreen.ModelSettings -> "settings"
            is AppScreen.ReportDetail -> "report:${screen.reportId}"
        }
    },
    restore = { saved ->
        when {
            saved == "capture" -> AppScreen.CaptureStudio
            saved == "settings" -> AppScreen.ModelSettings
            saved.startsWith("report:") -> AppScreen.ReportDetail(saved.removePrefix("report:"))
            else -> AppScreen.Reports
        }
    }
)

@Composable
private fun PromptLensApp(viewModel: PromptLensViewModel) {
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val installedModels by viewModel.installedModels.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()

    val recoverableDraft by viewModel.recoverableDraft.collectAsStateWithLifecycle()

    var currentScreen by rememberSaveable(stateSaver = AppScreenSaver) {
        mutableStateOf<AppScreen>(AppScreen.Reports)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    fun launchCaptureStudio() {
        viewModel.startFreshCaptureSession()
        currentScreen = AppScreen.CaptureStudio
    }

    fun showDeletedWithUndo(reportId: String) {
        scope.launch {
            var undone = false
            try {
                snackbarHostState.currentSnackbarData?.dismiss()
                undone = snackbarHostState.showSnackbar(
                    message = "گزارش حذف شد",
                    actionLabel = "برگرداندن",
                    duration = SnackbarDuration.Long
                ) == SnackbarResult.ActionPerformed
            } finally {
                if (undone) viewModel.undoDelete(reportId) else viewModel.confirmDelete(reportId)
            }
        }
    }

    LaunchedEffect(viewModel) {
        // Restored after the system killed the app: the recording itself is gone from memory, and
        // the recovery prompt below offers what was saved of it.
        if (currentScreen is AppScreen.CaptureStudio && !viewModel.captureSession.value.sessionStarted) {
            currentScreen = AppScreen.Reports
        }
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.OpenReport -> currentScreen = AppScreen.ReportDetail(event.reportId)
                is UiEvent.ReportDeleted -> showDeletedWithUndo(event.reportId)
                is UiEvent.Message -> showMessage(event.text)
                UiEvent.StartCapture ->
                    if (currentScreen !is AppScreen.CaptureStudio) launchCaptureStudio()
            }
        }
    }

    val draft = recoverableDraft
    if (draft != null && currentScreen !is AppScreen.CaptureStudio) {
        RecoverDraftDialog(
            draft = draft,
            onRecover = viewModel::recoverDraft,
            onDiscard = viewModel::discardDraft
        )
    }

    val slideSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val fadeSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    // Keeps the home list's scroll position, search and filter while another page is open.
    val pageStates = rememberSaveableStateHolder()

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = {
                if (targetState == AppScreen.CaptureStudio || initialState == AppScreen.CaptureStudio) {
                    // The camera only fades: a moving live picture stutters.
                    fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)
                } else {
                    // New pages arrive from the left, the forward direction in Persian.
                    val direction = if (targetState == AppScreen.Reports) 1 else -1
                    (slideInHorizontally(slideSpec) { direction * it / 5 } + fadeIn(fadeSpec)) togetherWith
                        (slideOutHorizontally(slideSpec) { -direction * it / 5 } + fadeOut(fadeSpec))
                }
            },
            label = "page"
        ) { screen ->
            when (screen) {
                AppScreen.Reports -> pageStates.SaveableStateProvider("reports") {
                    ReportsHomeScreen(
                        reports = reports,
                        installedModels = installedModels,
                        selectedModelId = prefs.selectedModelId,
                        defaultAgent = prefs.defaultAgent,
                        onStartCapture = ::launchCaptureStudio,
                        onOpenReport = { id -> currentScreen = AppScreen.ReportDetail(id) },
                        onOpenModelHub = { currentScreen = AppScreen.ModelSettings },
                        onDeleteReport = viewModel::deleteReport,
                        onSetReportDone = viewModel::setReportDone,
                        onShowMessage = ::showMessage
                    )
                }

                AppScreen.CaptureStudio -> CaptureStudioScreen(
                    viewModel = viewModel,
                    onCloseDiscard = { currentScreen = AppScreen.Reports },
                    onSessionFinished = { savedReportId ->
                        currentScreen = AppScreen.ReportDetail(savedReportId)
                    }
                )

                AppScreen.ModelSettings -> {
                    BackHandler { currentScreen = AppScreen.Reports }
                    ModelSettingsScreen(
                        preferences = prefs,
                        installedModels = installedModels,
                        downloadState = downloadState,
                        onDownloadModel = viewModel::downloadModel,
                        onCancelDownload = viewModel::cancelDownload,
                        onDeleteModel = viewModel::deleteModel,
                        onSelectModel = viewModel::selectModel,
                        onSetDefaultAgent = viewModel::setDefaultAgent,
                        onSetDefaultLanguage = viewModel::setDefaultLanguage,
                        onSetAutoStartRecording = viewModel::setAutoStartRecording,
                        onSetNormalizePersian = viewModel::setNormalizePersianHalfSpace,
                        onSetIncludeAudioInZip = viewModel::setIncludeAudioInZip,
                        onSetDynamicColor = viewModel::setUseDynamicColor,
                        onSetDefaultReporter = viewModel::setDefaultReporterName,
                        onBack = { currentScreen = AppScreen.Reports }
                    )
                }

                is AppScreen.ReportDetail -> ReportDetailScreen(
                    reportId = screen.reportId,
                    viewModel = viewModel,
                    onBack = { currentScreen = AppScreen.Reports },
                    onShowMessage = ::showMessage
                )
            }
        }

        // Sits above the record button and the report toolbar, so neither gets covered.
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 104.dp)
        )
    }
}
