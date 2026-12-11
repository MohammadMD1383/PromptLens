package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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

@Composable
private fun PromptLensApp(viewModel: PromptLensViewModel) {
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val installedModels by viewModel.installedModels.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()

    var currentScreen by remember { mutableStateOf<AppScreen>(AppScreen.Reports) }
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

    when (val screen = currentScreen) {
        is AppScreen.CaptureStudio -> {
            CaptureStudioScreen(
                viewModel = viewModel,
                onCloseDiscard = { currentScreen = AppScreen.Reports },
                onSessionFinished = { savedReportId ->
                    currentScreen = AppScreen.ReportDetail(savedReportId)
                }
            )
        }

        is AppScreen.ReportDetail -> {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0)
            ) { _ ->
                ReportDetailScreen(
                    reportId = screen.reportId,
                    viewModel = viewModel,
                    onBack = { currentScreen = AppScreen.Reports },
                    onShowMessage = ::showMessage
                )
            }
        }

        else -> {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWideScreen = maxWidth >= 700.dp

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    floatingActionButton = {
                        if (!isWideScreen && currentScreen is AppScreen.Reports) {
                            // Authentic Google Keep / Recorder Extended FAB in warm deep green
                            ExtendedFloatingActionButton(
                                onClick = ::launchCaptureStudio,
                                shape = RoundedCornerShape(18.dp),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                icon = {
                                    Icon(
                                        imageVector = Icons.Filled.Videocam,
                                        contentDescription = null
                                    )
                                },
                                text = { Text(stringResource(R.string.nav_capture)) },
                                modifier = Modifier.testTag("nav_tab_capture_cta")
                            )
                        }
                    },
                    bottomBar = {
                        if (!isWideScreen) {
                            // Official Material 3 NavigationBar (exact Google first-party style)
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                NavigationBarItem(
                                    selected = currentScreen is AppScreen.Reports,
                                    onClick = { currentScreen = AppScreen.Reports },
                                    icon = {
                                        Icon(
                                            imageVector = if (currentScreen is AppScreen.Reports) Icons.Filled.Description else Icons.Outlined.Description,
                                            contentDescription = null
                                        )
                                    },
                                    label = { Text(stringResource(R.string.nav_reports)) },
                                    modifier = Modifier.testTag("nav_tab_reports")
                                )
                                NavigationBarItem(
                                    selected = currentScreen is AppScreen.ModelSettings,
                                    onClick = { currentScreen = AppScreen.ModelSettings },
                                    icon = {
                                        Icon(
                                            imageVector = if (currentScreen is AppScreen.ModelSettings) Icons.Filled.Memory else Icons.Outlined.Memory,
                                            contentDescription = null
                                        )
                                    },
                                    label = { Text(stringResource(R.string.nav_models)) },
                                    modifier = Modifier.testTag("nav_tab_models")
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (isWideScreen) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                header = {
                                    FloatingActionButton(
                                        onClick = ::launchCaptureStudio,
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        shape = RoundedCornerShape(18.dp),
                                        modifier = Modifier
                                            .padding(top = 12.dp)
                                            .testTag("rail_capture_fab")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Videocam,
                                            contentDescription = stringResource(R.string.nav_capture)
                                        )
                                    }
                                },
                                modifier = Modifier.statusBarsPadding()
                            ) {
                                NavigationRailItem(
                                    selected = currentScreen is AppScreen.Reports,
                                    onClick = { currentScreen = AppScreen.Reports },
                                    icon = {
                                        Icon(
                                            imageVector = if (currentScreen is AppScreen.Reports) Icons.Filled.Description else Icons.Outlined.Description,
                                            contentDescription = null
                                        )
                                    },
                                    label = { Text(stringResource(R.string.nav_reports)) }
                                )
                                NavigationRailItem(
                                    selected = currentScreen is AppScreen.ModelSettings,
                                    onClick = { currentScreen = AppScreen.ModelSettings },
                                    icon = {
                                        Icon(
                                            imageVector = if (currentScreen is AppScreen.ModelSettings) Icons.Filled.Memory else Icons.Outlined.Memory,
                                            contentDescription = null
                                        )
                                    },
                                    label = { Text(stringResource(R.string.nav_models)) }
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                        ) {
                            AnimatedContent(
                                targetState = currentScreen,
                                transitionSpec = {
                                    fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                                        fadeOut(spring(stiffness = Spring.StiffnessMediumLow))
                                },
                                label = "main_tab_switch"
                            ) { tab ->
                                when (tab) {
                                    is AppScreen.Reports -> {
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

                                    is AppScreen.ModelSettings -> {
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
                                            onSetDefaultReporter = viewModel::setDefaultReporterName
                                        )
                                    }

                                    else -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
