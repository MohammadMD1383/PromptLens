package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.asr.ModelDownloadState
import com.example.asr.VoiceCaptureMode
import com.example.asr.VoiceEngineState
import com.example.data.local.AsrLanguageMode
import com.example.data.local.ReportType
import com.example.ui.CaptureSessionState
import com.example.ui.components.CaptureShutterMicDock
import com.example.ui.components.ExpressiveSegmentedPill
import com.example.ui.components.ExpressiveWaveformCanvas
import com.example.ui.components.InlineTranscriptView
import com.example.ui.components.PhotoIndexTag
import com.example.ui.components.durationLabel
import com.example.ui.components.icon
import com.example.ui.components.shortLabel
import com.example.ui.components.toPersianDigits
import com.example.ui.theme.PhotoScrim
import com.example.ui.theme.RecordingRed
import java.io.File

/** Why there is no live camera picture, and what the button under the message does. */
data class CameraNotice(
    val title: String,
    val body: String,
    val actionLabel: String? = null,
    val onAction: () -> Unit = {}
)

class StudioActions(
    val onClose: () -> Unit = {},
    val onToggleTorch: () -> Unit = {},
    val onFlipCamera: () -> Unit = {},
    val onZoomChange: (Float) -> Unit = {},
    val onTypeChange: (ReportType) -> Unit = {},
    val onLanguageChange: (AsrLanguageMode) -> Unit = {},
    val onVoiceModeChange: (VoiceCaptureMode) -> Unit = {},
    val onAddNote: (String) -> Unit = {},
    val onRemovePhoto: (String) -> Unit = {},
    val onPickFromGallery: () -> Unit = {},
    val onTakePhoto: () -> Unit = {},
    val onToggleMic: () -> Unit = {},
    val onDownloadModel: () -> Unit = {},
    val onCancelDownload: () -> Unit = {},
    val onFinish: () -> Unit = {}
)

/** Everything drawn over the viewfinder. Holds no camera or recorder code. */
@Composable
fun StudioControls(
    session: CaptureSessionState,
    voice: VoiceEngineState,
    partialText: String,
    hasInstalledModel: Boolean,
    downloadState: ModelDownloadState,
    cameraNotice: CameraNotice?,
    torchEnabled: Boolean,
    zoomRatio: Float,
    isSaving: Boolean,
    actions: StudioActions,
    modifier: Modifier = Modifier
) {
    var showOptions by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        // A phone on its side is too short to stack everything, so the controls move beside
        // the picture.
        val sideBySide = maxWidth > maxHeight && maxHeight < 600.dp

        if (cameraNotice == null) EdgeShades(sideBySide)

        val top = @Composable {
            StudioTopBar(session, voice.isListening, cameraNotice == null, torchEnabled, actions)
        }
        val middle = @Composable { boxModifier: Modifier ->
            BoxWithConstraints(boxModifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (cameraNotice != null) {
                    CameraNoticeView(cameraNotice, compact = maxHeight < 240.dp)
                } else {
                    ZoomPicker(zoomRatio, actions.onZoomChange, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        val bottom = @Composable {
            TranscriptPanel(
                session = session,
                voice = voice,
                partialText = partialText,
                hasInstalledModel = hasInstalledModel,
                downloadState = downloadState,
                onOpenOptions = { showOptions = true },
                actions = actions
            )
            Filmstrip(session, actions.onRemovePhoto)
            ActionRow(session, voice, isSaving, actions)
        }

        if (sideBySide) {
            Row(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    top()
                    middle(Modifier.weight(1f))
                }
                Column(
                    Modifier.width(360.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)
                ) { bottom() }
            }
        } else {
            Column(
                Modifier
                    .fillMaxHeight()
                    .widthIn(max = ContentMaxWidth)
                    .align(Alignment.TopCenter)
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                top()
                middle(Modifier.weight(1f))
                bottom()
            }
        }
    }

    if (showOptions) {
        RecordingOptionsSheet(session, actions, onDismiss = { showOptions = false })
    }
}

/** Darkens the picture behind the controls so white icons stay readable on a bright scene. */
@Composable
private fun EdgeShades(sideBySide: Boolean) {
    val shade = Color(0xCC0D0F0A)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(200.dp)
                .background(Brush.verticalGradient(listOf(shade, Color.Transparent)))
        )
        if (!sideBySide) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(360.dp)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, shade)))
            )
        }
    }
}

@Composable
private fun overPhotoColors(): IconButtonColors = IconButtonDefaults.filledIconButtonColors(
    containerColor = PhotoScrim,
    contentColor = Color.White
)

@Composable
private fun StudioTopBar(
    session: CaptureSessionState,
    isListening: Boolean,
    hasCamera: Boolean,
    torchEnabled: Boolean,
    actions: StudioActions
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.fillMaxWidth()) {
            FilledIconButton(
                onClick = actions.onClose,
                shapes = IconButtonDefaults.shapes(),
                colors = overPhotoColors(),
                modifier = Modifier
                    .size(48.dp)
                    .align(Alignment.CenterStart)
                    .testTag("studio_close_button")
            ) { Icon(Icons.Filled.Close, contentDescription = "بستن و لغو") }

            Surface(
                color = PhotoScrim,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.Center)
                    .semantics { stateDescription = if (isListening) "در حال ضبط" else "ضبط متوقف است" }
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (isListening) RecordingRed else Color.White.copy(alpha = 0.5f))
                    )
                    Text(
                        durationLabel(session.elapsedMs),
                        style = MaterialTheme.typography.titleMediumEmphasized
                    )
                }
            }

            if (hasCamera) {
                Row(
                    Modifier.align(Alignment.CenterEnd),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilledIconButton(
                        onClick = actions.onToggleTorch,
                        shapes = IconButtonDefaults.shapes(),
                        colors = if (torchEnabled) {
                            IconButtonDefaults.filledIconButtonColors()
                        } else {
                            overPhotoColors()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            if (torchEnabled) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                            contentDescription = if (torchEnabled) "خاموش کردن چراغ" else "روشن کردن چراغ"
                        )
                    }
                    FilledIconButton(
                        onClick = actions.onFlipCamera,
                        shapes = IconButtonDefaults.shapes(),
                        colors = overPhotoColors(),
                        modifier = Modifier.size(48.dp)
                    ) { Icon(Icons.Outlined.Cameraswitch, contentDescription = "تغییر دوربین") }
                }
            }
        }

        ExpressiveSegmentedPill(
            items = ReportType.entries,
            selectedItem = session.reportType,
            labelProvider = { if (it == ReportType.BUG) "باگ" else "فیچر" },
            onSelect = actions.onTypeChange,
            iconProvider = { it.icon },
            testTagPrefix = "studio_type",
            modifier = Modifier.widthIn(max = 240.dp)
        )
    }
}

@Composable
private fun ZoomPicker(zoomRatio: Float, onZoomChange: (Float) -> Unit, modifier: Modifier) {
    Surface(color = PhotoScrim, shape = CircleShape, modifier = modifier) {
        Row {
            listOf(1f, 2f).forEach { zoom ->
                val label = zoom.toInt().toPersianDigits()
                IconToggleButton(
                    checked = zoomRatio == zoom,
                    onCheckedChange = { onZoomChange(zoom) },
                    colors = IconButtonDefaults.iconToggleButtonColors(
                        contentColor = Color.White,
                        checkedContainerColor = Color.White,
                        checkedContentColor = Color.Black
                    ),
                    modifier = Modifier.semantics { contentDescription = "بزرگ‌نمایی $label برابر" }
                ) { Text("$label×", style = MaterialTheme.typography.labelLargeEmphasized) }
            }
        }
    }
}

@Composable
private fun CameraNoticeView(notice: CameraNotice, compact: Boolean) {
    Column(
        Modifier
            .widthIn(max = 420.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!compact) {
            Icon(
                Icons.Outlined.PhotoCamera,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp)
            )
        }
        Text(
            notice.title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        // On a very short screen the button has to stay visible, so the explanation goes.
        if (!compact || notice.actionLabel == null) {
            Text(
                notice.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        if (notice.actionLabel != null) {
            Button(
                onClick = notice.onAction,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .testTag("grant_studio_permissions_btn")
            ) { Text(notice.actionLabel) }
        }
    }
}

@Composable
private fun TranscriptPanel(
    session: CaptureSessionState,
    voice: VoiceEngineState,
    partialText: String,
    hasInstalledModel: Boolean,
    downloadState: ModelDownloadState,
    onOpenOptions: () -> Unit,
    actions: StudioActions
) {
    var showNoteField by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    val writesText = hasInstalledModel && session.preferredVoiceMode == VoiceCaptureMode.SHENAVA_STREAMING

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExpressiveWaveformCanvas(
                    amplitude = voice.amplitude,
                    isActive = voice.isListening,
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                )
                IconToggleButton(
                    checked = showNoteField,
                    onCheckedChange = { showNoteField = it },
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .testTag("studio_toggle_keyboard_btn")
                ) { Icon(Icons.Outlined.Keyboard, contentDescription = "نوشتن یادداشت") }
                IconButton(
                    onClick = onOpenOptions,
                    modifier = Modifier.testTag("studio_language_toggle")
                ) { Icon(Icons.Outlined.Tune, contentDescription = "زبان و نوع ضبط") }
            }

            val scroll = rememberScrollState()
            LaunchedEffect(session.transcriptText, partialText) { scroll.animateScrollTo(scroll.maxValue) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp, max = 112.dp)
                    .verticalScroll(scroll)
            ) {
                if (session.transcriptText.isBlank() && partialText.isBlank()) {
                    Text(
                        text = when {
                            // Recording already runs while the model loads. Nobody has to wait.
                            voice.isListening && voice.isLoadingModel ->
                                "در حال ضبط. صحبت کنید؛ متن تا چند لحظهٔ دیگر نمایش داده می‌شود."
                            voice.isLoadingModel -> "در حال آماده شدن مدل گفتار…"
                            voice.isListening && writesText -> "می‌شنوم. صحبت کنید…"
                            voice.isListening -> "صدا ضبط می‌شود و به متن تبدیل نمی‌شود."
                            else -> "میکروفون را بزنید و مشکل را توضیح دهید. هر جا عکس بگیرید، همان‌جا وسط متن قرار می‌گیرد."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    InlineTranscriptView(
                        transcriptWithTokens = session.transcriptText,
                        partialText = partialText
                    )
                }
            }

            if (!hasInstalledModel) {
                ModelDownloadRow(downloadState, actions, Modifier.padding(top = 12.dp))
            }

            AnimatedVisibility(visible = showNoteField) {
                val send = {
                    if (note.isNotBlank()) {
                        actions.onAddNote(note)
                        note = ""
                    }
                }
                Row(
                    Modifier.padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        placeholder = { Text("یادداشت شما…") },
                        singleLine = true,
                        shape = CircleShape,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_manual_note_input")
                    )
                    FilledIconButton(
                        onClick = send,
                        shapes = IconButtonDefaults.shapes(),
                        enabled = note.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("studio_manual_note_send")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "افزودن یادداشت به متن",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelDownloadRow(
    downloadState: ModelDownloadState,
    actions: StudioActions,
    modifier: Modifier = Modifier
) {
    val downloading = downloadState as? ModelDownloadState.Downloading
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = when {
                    downloading != null -> "در حال دانلود مدل گفتار…"
                    downloadState is ModelDownloadState.Error -> "دانلود کامل نشد. دوباره تلاش کنید."
                    else -> "برای تبدیل زندهٔ صدا به متن، مدل گفتار لازم است."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (downloadState is ModelDownloadState.Error) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            if (downloading != null) {
                if (downloading.totalBytes > 0L) {
                    LinearWavyProgressIndicator(
                        progress = { downloading.progressFraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
        if (downloading != null) {
            IconButton(onClick = actions.onCancelDownload) {
                Icon(Icons.Filled.Close, contentDescription = "لغو دانلود")
            }
        } else {
            FilledTonalButton(
                onClick = actions.onDownloadModel,
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.testTag("studio_inline_download_shenava_btn")
            ) {
                Icon(Icons.Outlined.CloudDownload, contentDescription = null, Modifier.size(18.dp))
                Text("دانلود", Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun Filmstrip(session: CaptureSessionState, onRemovePhoto: (String) -> Unit) {
    AnimatedVisibility(visible = session.photos.isNotEmpty()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(session.photos, key = { it.id }) { photo ->
                Box(
                    Modifier
                        .animateItem()
                        .size(76.dp)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    AsyncImage(
                        model = File(photo.filePath),
                        contentDescription = "عکس ${photo.tokenIndex.toPersianDigits()}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    PhotoIndexTag(photo.tokenIndex, Modifier.align(Alignment.BottomStart))
                    // The button is 48dp to touch. Only the small circle inside it is drawn.
                    IconButton(
                        onClick = { onRemovePhoto(photo.id) },
                        modifier = Modifier.align(Alignment.TopEnd).size(48.dp)
                    ) {
                        Box(
                            Modifier.size(24.dp).background(PhotoScrim, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "حذف عکس ${photo.tokenIndex.toPersianDigits()}",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionRow(
    session: CaptureSessionState,
    voice: VoiceEngineState,
    isSaving: Boolean,
    actions: StudioActions
) {
    val hasContent = session.transcriptText.isNotBlank() ||
        session.totalPhotoBadgeCount > 0 ||
        session.elapsedMs > 0L ||
        voice.isListening

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilledTonalIconButton(
            onClick = actions.onPickFromGallery,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier
                .size(56.dp)
                .testTag("studio_gallery_picker_btn")
        ) {
            Icon(
                Icons.Outlined.PhotoLibrary,
                contentDescription = stringResource(R.string.attach_gallery_cd)
            )
        }

        CaptureShutterMicDock(
            isRecording = voice.isListening,
            isCapturing = session.isCapturingPhoto,
            photoCount = session.totalPhotoBadgeCount,
            audioAmplitude = voice.amplitude,
            onCaptureClick = actions.onTakePhoto,
            onMicToggleClick = actions.onToggleMic,
            captureContentDesc = stringResource(R.string.capture_photo_cd),
            micContentDesc = if (voice.isListening) "توقف ضبط صدا" else "شروع ضبط صدا",
            isMicLoading = voice.isLoadingModel && !voice.isListening
        )

        Button(
            onClick = actions.onFinish,
            enabled = hasContent && !isSaving,
            contentPadding = PaddingValues(horizontal = 18.dp),
            modifier = Modifier
                .height(56.dp)
                .testTag("studio_finish_button")
        ) {
            if (isSaving) {
                LoadingIndicator(Modifier.size(32.dp))
            } else {
                Text("پایان", style = MaterialTheme.typography.titleMediumEmphasized)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordingOptionsSheet(
    session: CaptureSessionState,
    actions: StudioActions,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("زبان گفتار", style = MaterialTheme.typography.titleMediumEmphasized)
            ExpressiveSegmentedPill(
                items = AsrLanguageMode.entries,
                selectedItem = session.languageMode,
                labelProvider = { it.shortLabel },
                onSelect = actions.onLanguageChange,
                testTagPrefix = "studio_lang"
            )
            Text(
                "نوع ضبط",
                style = MaterialTheme.typography.titleMediumEmphasized,
                modifier = Modifier.padding(top = 12.dp)
            )
            ExpressiveSegmentedPill(
                items = VoiceCaptureMode.entries,
                selectedItem = session.preferredVoiceMode,
                labelProvider = {
                    if (it == VoiceCaptureMode.SHENAVA_STREAMING) "متن زنده" else "فقط صدا"
                },
                onSelect = actions.onVoiceModeChange,
                testTagPrefix = "studio_voice_mode"
            )
            Text(
                if (session.preferredVoiceMode == VoiceCaptureMode.SHENAVA_STREAMING) {
                    "حرف‌های شما هم‌زمان نوشته می‌شود."
                } else {
                    "فقط فایل صدا ذخیره می‌شود و متنی ساخته نمی‌شود."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
