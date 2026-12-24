package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.PromptLensViewModel
import com.example.ui.components.DiscardCaptureDialog
import com.example.ui.theme.PromptLensTheme
import java.util.concurrent.Executors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

    val hostActivity = remember(context) { context.findHostActivity() }
    // Android stops showing the prompt after a second refusal. Only its settings page helps then.
    var cameraPromptBlocked by remember { mutableStateOf(false) }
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
        cameraPromptBlocked = !hasCameraPermission && hostActivity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(hostActivity, Manifest.permission.CAMERA)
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
    var cameraError by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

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
            // The user may come back from the settings page with the permission turned on.
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                hasAudioPermission = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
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
        if (isSaving) return
        if (session.hasContent || voiceState.isListening) confirmDiscard = true else discardAndClose()
    }

    fun saveAndClose() {
        if (isSaving) return
        isSaving = true
        scope.launch { onSessionFinished(viewModel.finishAndSaveSession()) }
    }

    BackHandler(onBack = ::requestClose)

    if (confirmDiscard) {
        DiscardCaptureDialog(
            onKeepRecording = { confirmDiscard = false },
            onSave = {
                confirmDiscard = false
                saveAndClose()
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
            .background(Color(0xFF12140F))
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
                        previewViewRef = null
                        cameraError = "می‌توانید صدا ضبط کنید و عکس‌ها را از گالری اضافه کنید."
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
        }

        val livePartial = remember(voiceState.partialText, session.consumedPartialPrefix) {
            PromptLensViewModel.extractUnconsumedPartial(
                fullText = voiceState.partialText,
                consumedPrefix = session.consumedPartialPrefix
            )
        }
        // Always dark, like a camera app, so the picture stands out and the screen doesn't glare.
        PromptLensTheme(darkTheme = true, dynamicColor = prefs.useDynamicColor) {
            StudioControls(
                session = session,
                voice = voiceState,
                partialText = livePartial,
                hasInstalledModel = hasInstalledShenava,
                downloadState = downloadState,
                cameraNotice = when {
                    !hasCameraPermission -> CameraNotice(
                        title = stringResource(R.string.camera_permission_title),
                        body = stringResource(R.string.camera_permission_desc),
                        actionLabel = if (cameraPromptBlocked) {
                            "باز کردن تنظیمات گوشی"
                        } else {
                            stringResource(R.string.grant_permissions)
                        },
                        onAction = {
                            if (cameraPromptBlocked) {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null)
                                    )
                                )
                            } else {
                                permissionLauncher.launch(
                                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                )
                            }
                        }
                    )
                    cameraError != null -> CameraNotice("دوربین در دسترس نیست", cameraError.orEmpty())
                    else -> null
                },
                torchEnabled = torchEnabled,
                zoomRatio = zoomRatio,
                isSaving = isSaving,
                actions = StudioActions(
                    onClose = ::requestClose,
                    onToggleTorch = {
                        torchEnabled = !torchEnabled
                        boundCamera?.cameraControl?.enableTorch(torchEnabled)
                    },
                    onFlipCamera = {
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                            CameraSelector.LENS_FACING_FRONT
                        } else {
                            CameraSelector.LENS_FACING_BACK
                        }
                    },
                    onZoomChange = {
                        zoomRatio = it
                        boundCamera?.cameraControl?.setZoomRatio(it)
                    },
                    onTypeChange = viewModel::setSessionReportType,
                    onLanguageChange = viewModel::setSessionLanguage,
                    onVoiceModeChange = { viewModel.setVoiceCaptureMode(it, hasAudioPermission) },
                    onAddNote = viewModel::appendManualNote,
                    onRemovePhoto = viewModel::removeSessionPhoto,
                    onPickFromGallery = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onTakePhoto = ::triggerCapturePhoto,
                    onToggleMic = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (!hasAudioPermission) {
                            pendingManualMicStart = true
                            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        } else {
                            viewModel.toggleVoiceRecording(true)
                        }
                    },
                    onDownloadModel = viewModel::downloadRecommendedShenavaModel,
                    onCancelDownload = viewModel::cancelDownload,
                    onFinish = ::saveAndClose
                )
            )
        }

        if (flashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flashAlpha))
            )
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

