package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.PromptLensViewModel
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: PromptLensViewModel = viewModel()
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                PromptLensTheme(dynamicColor = prefs.useDynamicColor) {
                    PromptLensApp(viewModel = viewModel)
                }
            }
        }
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
                        onDeleteReport = { id ->
                            viewModel.deleteReport(id)
                            showMessage("گزارش حذف شد")
                        },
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
