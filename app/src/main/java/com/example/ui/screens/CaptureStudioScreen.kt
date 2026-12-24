package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.util.Log
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Keyboard
import android.os.Build
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.asr.ModelDownloadState
import com.example.asr.VoiceCaptureMode
import com.example.data.local.AsrLanguageMode
import com.example.data.local.ReportType
import com.example.export.AgentPromptFormatter
import com.example.ui.PromptLensViewModel
import com.example.ui.components.CaptureShutterMicDock
import com.example.ui.components.DiscardCaptureDialog
import com.example.ui.components.ExpressiveWaveformCanvas
import com.example.ui.components.InlineTranscriptView
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RecorderCrimson
import com.example.ui.theme.SoftSageAccent
import com.example.ui.theme.StudioScrim
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.WarmGreenContainerDark
import com.example.ui.theme.WarmGreenOnContainerDark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors

@Composable
fun CaptureStudioScreen(
    viewModel: PromptLensViewModel,
    onCloseDiscard: () -> Unit,
    onSessionFinished: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val session by viewModel.captureSession.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceEngineState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val installedModels by viewModel.installedModels.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
    val hasInstalledShenava = remember(installedModels) { installedModels.any { it.isInstalled } }

    val studioDarkScheme = remember(prefs.useDynamicColor, context) {
        if (prefs.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            dynamicDarkColorScheme(context)
        } else {
            null
        }
    }
    val studioAccent = studioDarkScheme?.primary ?: SoftSageAccent
    val studioAccentContainer = studioDarkScheme?.primaryContainer ?: WarmGreenContainerDark
    val studioOnAccentContainer = studioDarkScheme?.onPrimaryContainer ?: WarmGreenOnContainerDark
    val studioOnAccent = studioDarkScheme?.onPrimary ?: Color(0xFF0E2916)

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var pendingManualMicStart by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        hasAudioPermission = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        // Only start recording if the user explicitly tapped the microphone button.
        if (hasAudioPermission && pendingManualMicStart) {
            pendingManualMicStart = false
            viewModel.startVoiceRecordingIfNeeded(true)
        } else {
            pendingManualMicStart = false
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.attachGalleryPhotoToSession(uri)
        }
    }

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var torchEnabled by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var showShutterFlash by remember { mutableStateOf(false) }
    var showManualInput by remember { mutableStateOf(false) }
    var manualDraft by remember { mutableStateOf("") }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val captureExecutor = remember { Executors.newSingleThreadExecutor() }

    val flashAlpha by animateFloatAsState(
        targetValue = if (showShutterFlash) 0.55f else 0f,
        animationSpec = tween(110),
        label = "shutter_flash"
    )

    // Strictly manual mic: only request missing permissions on entry; NEVER auto-start recording.
    LaunchedEffect(Unit) {
        if (!hasCameraPermission || !hasAudioPermission) {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
        }
    }

    LaunchedEffect(showShutterFlash) {
        if (showShutterFlash) {
            delay(110L)
            showShutterFlash = false
        }
    }

    val hostView = LocalView.current
    val hostActivity = remember(context) { context.findHostActivity() }

    // Keep the screen permanently awake while the capture studio is open (ignores 15s OS timeout).
    DisposableEffect(hostView, hostActivity) {
        val previousKeepScreenOn = hostView.keepScreenOn
        hostView.keepScreenOn = true
        hostActivity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            hostView.keepScreenOn = previousKeepScreenOn
            hostActivity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Safely release microphone & restore muted earcon streams if the app is backgrounded.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.stopVoiceRecordingIfActive()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopVoiceRecordingIfActive()
            captureExecutor.shutdown()
        }
    }

    var confirmDiscard by remember { mutableStateOf(false) }

    fun discardAndClose() {
        viewModel.discardSession()
        onCloseDiscard()
    }

    fun requestClose() {
        if (session.hasContent || voiceState.isListening) confirmDiscard = true else discardAndClose()
    }

    BackHandler(onBack = ::requestClose)

    if (confirmDiscard) {
        DiscardCaptureDialog(
            onKeepRecording = { confirmDiscard = false },
            onSave = {
                confirmDiscard = false
                scope.launch { onSessionFinished(viewModel.finishAndSaveSession()) }
            },
            onDiscard = ::discardAndClose
        )
    }

    fun triggerCapturePhoto() {
        val capture = imageCapture
        val activePreview = previewViewRef
        if (capture == null && activePreview == null) {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
            return
        }

        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        showShutterFlash = true

        // Synchronously anchor [Image #N] right at the user's exact spoken word (0ms wait).
        val slot = viewModel.reserveInstantPhotoSlot()

        // While the microphone is actively listening, grab the live viewfinder frame directly so
        // capture is instantaneous (~15ms), completely silent (zero camera shutter click into the mic),
        // and never waits for or interrupts SpeechRecognizer.
        if (voiceState.isListening) {
            val frameBitmap = activePreview?.bitmap
            if (frameBitmap != null) {
                viewModel.saveBitmapForSlot(slot, frameBitmap)
                return
            }
        }

        if (capture != null) {
            val outputOptions = ImageCapture.OutputFileOptions.Builder(slot.file).build()
            capture.takePicture(
                outputOptions,
                captureExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        viewModel.completePhotoSlot(slot)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Log.w("CaptureStudio", "ImageCapture failed; falling back to viewfinder frame", exception)
                        ContextCompat.getMainExecutor(context).execute {
                            val fallbackBitmap = activePreview?.bitmap
                            if (fallbackBitmap != null) {
                                viewModel.saveBitmapForSlot(slot, fallbackBitmap)
                            } else {
                                viewModel.failPhotoSlot(slot.tokenIndex)
                            }
                        }
                    }
                }
            )
        } else {
            val fallbackBitmap = activePreview?.bitmap
            if (fallbackBitmap != null) {
                viewModel.saveBitmapForSlot(slot, fallbackBitmap)
            } else {
                viewModel.failPhotoSlot(slot.tokenIndex)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E100D))
            .imePadding()
    ) {
        // 1. Live CameraX Viewfinder
        if (hasCameraPermission && cameraError == null) {
            val previewView = remember {
                PreviewView(context).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }.also { previewViewRef = it }
            }

            DisposableEffect(lensFacing, lifecycleOwner) {
                val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                val executor = ContextCompat.getMainExecutor(context)
                var providerRef: ProcessCameraProvider? = null

                cameraProviderFuture.addListener({
                    try {
                        val provider = cameraProviderFuture.get()
                        providerRef = provider
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val captureUseCase = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                            .setJpegQuality(86)
                            .build()
                        val selector = CameraSelector.Builder()
                            .requireLensFacing(lensFacing)
                            .build()

                        provider.unbindAll()
                        val camera = provider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            preview,
                            captureUseCase
                        )
                        imageCapture = captureUseCase
                        boundCamera = camera
                        camera.cameraControl.enableTorch(torchEnabled)
                        camera.cameraControl.setZoomRatio(zoomRatio)
                    } catch (e: Exception) {
                        Log.e("CaptureStudio", "CameraX bind failed", e)
                        cameraError = "پیش‌نمایش دوربین روی این دستگاه فعال نشد؛ می‌توانید اسکرین‌شات را از گالری ضمیمه کنید."
                    }
                }, executor)

                onDispose {
                    runCatching { providerRef?.unbindAll() }
                }
            }

            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF121411)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = StudioSurface,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .padding(24.dp)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.camera_permission_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Text(
                            text = cameraError ?: stringResource(R.string.camera_permission_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                        if (!hasCameraPermission || !hasAudioPermission) {
                            Button(
                                onClick = {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.CAMERA,
                                            Manifest.permission.RECORD_AUDIO
                                        )
                                    )
                                },
                                shape = RoundedCornerShape(20.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = studioAccent,
                                    contentColor = studioOnAccent
                                ),
                                modifier = Modifier.testTag("grant_studio_permissions_btn")
                            ) {
                                Text(stringResource(R.string.grant_permissions))
                            }
                        }
                    }
                }
            }
        }

        // Subtle Pixel Camera gradient scrims
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xB30E100D), Color.Transparent)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xE60E100D))
                    )
                )
        )

        if (flashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flashAlpha))
            )
        }

        // 2. Minimalist Pixel Camera Top HUD
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = StudioScrim,
                    shape = CircleShape,
                    modifier = Modifier.size(44.dp)
                ) {
                    IconButton(
                        onClick = ::requestClose,
                        modifier = Modifier.testTag("studio_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "بستن و لغو",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Google Recorder-style minimal timer pill
                Surface(
                    color = StudioScrim,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (voiceState.isListening) RecorderCrimson else Color.White.copy(alpha = 0.4f)
                                )
                        )
                        Text(
                            text = AgentPromptFormatter.formatDuration(session.elapsedMs),
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                            color = Color.White
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = StudioScrim,
                        shape = CircleShape,
                        modifier = Modifier.size(44.dp)
                    ) {
                        IconButton(
                            onClick = {
                                torchEnabled = !torchEnabled
                                boundCamera?.cameraControl?.enableTorch(torchEnabled)
                            }
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                                contentDescription = "فلاش دوربین",
                                tint = if (torchEnabled) studioAccent else Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Surface(
                        color = StudioScrim,
                        shape = CircleShape,
                        modifier = Modifier.size(44.dp)
                    ) {
                        IconButton(
                            onClick = {
                                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                    CameraSelector.LENS_FACING_FRONT
                                } else {
                                    CameraSelector.LENS_FACING_BACK
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Cameraswitch,
                                contentDescription = "تغییر دوربین",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Quiet mode chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = if (session.reportType == ReportType.BUG) RecorderCrimson else studioAccentContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .clickable {
                                val next = if (session.reportType == ReportType.BUG) ReportType.FEATURE else ReportType.BUG
                                viewModel.setSessionReportType(next)
                            }
                            .testTag("studio_type_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (session.reportType == ReportType.BUG) Icons.Outlined.BugReport else Icons.Outlined.Lightbulb,
                                contentDescription = null,
                                tint = if (session.reportType == ReportType.BUG) Color.White else studioOnAccentContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = session.reportType.labelFa,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (session.reportType == ReportType.BUG) Color.White else studioOnAccentContainer
                            )
                        }
                    }

                    Surface(
                        color = StudioScrim,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .clickable {
                                val nextLang = when (session.languageMode) {
                                    AsrLanguageMode.BILINGUAL -> AsrLanguageMode.PERSIAN
                                    AsrLanguageMode.PERSIAN -> AsrLanguageMode.ENGLISH
                                    AsrLanguageMode.ENGLISH -> AsrLanguageMode.BILINGUAL
                                }
                                viewModel.setSessionLanguage(nextLang)
                            }
                            .testTag("studio_language_toggle")
                    ) {
                        Text(
                            text = session.languageMode.shortCode,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.sp,
                            color = studioAccent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Surface(
                    color = StudioScrim,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.clickable {
                        zoomRatio = if (zoomRatio < 1.5f) 2f else 1f
                        boundCamera?.cameraControl?.setZoomRatio(zoomRatio)
                    }
                ) {
                    Text(
                        text = "${zoomRatio.toInt()}x",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 3. Minimalist Bottom Transcript Sheet + Filmstrip + Pixel Camera Controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = StudioScrim,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ExpressiveWaveformCanvas(
                            amplitude = voiceState.amplitude,
                            isActive = voiceState.isListening,
                            activeColor = studioAccent,
                            modifier = Modifier
                                .weight(1f)
                                .height(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))

                        Surface(
                            color = Color.White.copy(alpha = 0.1f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.clickable {
                                val next = if (session.preferredVoiceMode == VoiceCaptureMode.SHENAVA_STREAMING) {
                                    VoiceCaptureMode.RAW_WAV_16KHZ
                                } else {
                                    VoiceCaptureMode.SHENAVA_STREAMING
                                }
                                viewModel.setVoiceCaptureMode(next, hasAudioPermission)
                            }
                        ) {
                            Text(
                                text = if (session.preferredVoiceMode == VoiceCaptureMode.SHENAVA_STREAMING) {
                                    if (hasInstalledShenava) "Shenava" else "WAV"
                                } else {
                                    "WAV"
                                },
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = studioAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        IconButton(
                            onClick = { showManualInput = !showManualInput },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("studio_toggle_keyboard_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Keyboard,
                                contentDescription = "افزودن متن دستی",
                                tint = if (showManualInput) studioAccent else Color.White.copy(alpha = 0.78f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // If Shenava Rizeh is not downloaded yet, offer an instant 1-tap download right here.
                    if (!hasInstalledShenava) {
                        val activeDl = downloadState as? ModelDownloadState.Downloading
                        Surface(
                            color = Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (activeDl != null) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "در حال دانلود شنوا ریزه (${activeDl.fileIndex}/${activeDl.totalFiles})…",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = studioAccent
                                        )
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "لغو دانلود",
                                            tint = Color.White.copy(alpha = 0.7f),
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clickable { viewModel.cancelDownload() }
                                        )
                                    }
                                    if (activeDl.totalBytes > 0L) {
                                        LinearProgressIndicator(
                                            progress = { activeDl.progressFraction },
                                            color = studioAccent,
                                            trackColor = Color.White.copy(alpha = 0.16f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(CircleShape)
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            color = studioAccent,
                                            trackColor = Color.White.copy(alpha = 0.16f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(CircleShape)
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (downloadState is ModelDownloadState.Error) {
                                            "خطا در دانلود؛ دوباره تلاش کنید"
                                        } else {
                                            "برای تبدیل زنده صدا بدون بوق، مدل شنوا ریزه را دانلود کنید"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.82f),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        color = studioAccent,
                                        contentColor = studioOnAccent,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .clickable { viewModel.downloadRecommendedShenavaModel() }
                                            .testTag("studio_inline_download_shenava_btn")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.CloudDownload,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = "دانلود",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (voiceState.isLoadingModel) {
                        Text(
                            text = "در حال بارگذاری مدل شنوا ریزه…",
                            style = MaterialTheme.typography.labelSmall,
                            color = studioAccent
                        )
                    }

                    val livePartialDelta = remember(voiceState.partialText, session.consumedPartialPrefix) {
                        PromptLensViewModel.extractUnconsumedPartial(
                            fullText = voiceState.partialText,
                            consumedPrefix = session.consumedPartialPrefix
                        )
                    }
                    val transcriptScroll = rememberScrollState()
                    LaunchedEffect(session.transcriptText, livePartialDelta) {
                        transcriptScroll.animateScrollTo(transcriptScroll.maxValue)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 38.dp, max = 96.dp)
                            .verticalScroll(transcriptScroll)
                    ) {
                        if (session.transcriptText.isBlank() && livePartialDelta.isBlank()) {
                            Text(
                                text = "میکروفون را بزنید و راحت صحبت کنید؛ بدون بوق و قطع‌وصل، هر لحظه می‌توانید شاتر را بزنید.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.68f)
                            )
                        } else {
                            InlineTranscriptView(
                                transcriptWithTokens = session.transcriptText,
                                partialText = livePartialDelta,
                                textColor = Color.White,
                                tokenContainerColor = studioAccentContainer,
                                tokenContentColor = studioOnAccentContainer
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showManualInput,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = manualDraft,
                                onValueChange = { manualDraft = it },
                                placeholder = {
                                    Text(
                                        "یادداشت دستی…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.5f)
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = studioAccent,
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("studio_manual_note_input")
                            )
                            Surface(
                                color = studioAccent,
                                shape = CircleShape,
                                modifier = Modifier.size(44.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        if (manualDraft.isNotBlank()) {
                                            viewModel.appendManualNote(manualDraft)
                                            manualDraft = ""
                                        }
                                    },
                                    modifier = Modifier.testTag("studio_manual_note_send")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Send,
                                        contentDescription = "افزودن متن",
                                        tint = studioOnAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Minimalist Filmstrip
            AnimatedVisibility(visible = session.photos.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(session.photos, key = { it.id }) { photo ->
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(StudioSurface)
                        ) {
                            AsyncImage(
                                model = File(photo.filePath),
                                contentDescription = "عکس ${photo.tokenIndex}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                color = StudioScrim,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = "#${photo.tokenIndex}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 9.sp,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(3.dp)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(StudioScrim)
                                    .clickable { viewModel.removeSessionPhoto(photo.id) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "حذف عکس",
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Minimalist Bottom Bar matching reference: Gallery | Unified [Shutter + Mic] Pill | Prompt Done
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = StudioScrim,
                    shape = CircleShape,
                    modifier = Modifier.size(48.dp)
                ) {
                    IconButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("studio_gallery_picker_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = stringResource(R.string.attach_gallery_cd),
                            tint = Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                CaptureShutterMicDock(
                    isRecording = voiceState.isListening,
                    isCapturing = session.isCapturingPhoto,
                    photoCount = session.totalPhotoBadgeCount,
                    audioAmplitude = voiceState.amplitude,
                    onCaptureClick = { triggerCapturePhoto() },
                    onMicToggleClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (!hasAudioPermission) {
                            pendingManualMicStart = true
                            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        } else {
                            viewModel.toggleVoiceRecording(true)
                        }
                    },
                    captureContentDesc = stringResource(R.string.capture_photo_cd),
                    micContentDesc = if (voiceState.isListening) "توقف میکروفون" else "شروع ضبط صدا"
                )

                Button(
                    onClick = {
                        scope.launch {
                            val savedId = viewModel.finishAndSaveSession()
                            onSessionFinished(savedId)
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = studioAccent,
                        contentColor = studioOnAccent
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("studio_finish_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "پرامپت",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

