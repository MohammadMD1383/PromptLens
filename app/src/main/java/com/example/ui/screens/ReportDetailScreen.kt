package com.example.ui.screens

import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.CapturedPhotoEntity
import com.example.data.local.ReportPriority
import com.example.data.local.ReportType
import com.example.data.local.TargetAgent
import com.example.export.AgentPromptFormatter
import com.example.export.ReportExporter
import com.example.ui.PromptLensViewModel
import com.example.ui.components.ExpressiveSegmentedPill
import com.example.ui.components.InlineTranscriptView
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SoftSageAccent
import com.example.ui.theme.StudioScrim
import com.example.ui.theme.TerminalInnerSurface
import com.example.ui.theme.TerminalSurface
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportDetailScreen(
    reportId: String,
    viewModel: PromptLensViewModel,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val reportFlow = remember(reportId) { viewModel.observeReport(reportId) }
    val reportWithPhotos by reportFlow.collectAsStateWithLifecycle(initialValue = null)
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    BackHandler(onBack = onBack)

    val data = reportWithPhotos
    if (data == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("در حال بارگذاری…", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    val report = data.report
    val photos = data.sortedPhotos

    var selectedAgent by remember(report.id, report.targetAgent) {
        mutableStateOf(TargetAgent.fromRaw(report.targetAgent))
    }
    var titleText by remember(report.id, report.title) { mutableStateOf(report.title) }
    var moduleTag by remember(report.id, report.moduleTag) { mutableStateOf(report.moduleTag) }
    var reporterName by remember(report.id, report.reporterName) { mutableStateOf(report.reporterName) }
    var transcriptDraft by remember(report.id, report.transcriptWithTokens) {
        mutableStateOf(report.transcriptWithTokens)
    }
    var isEditingTranscript by remember { mutableStateOf(false) }
    var inspectedPhoto by remember { mutableStateOf<CapturedPhotoEntity?>(null) }
    var isExportingZip by remember { mutableStateOf(false) }

    var isPlayingAudio by remember { mutableStateOf(false) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(report.audioFilePath) {
        onDispose {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
        }
    }

    val addPhotoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachGalleryPhotoToReport(data, uri)
            onShowMessage("اسکرین‌شات جدید اضافه و داخل متن لینک شد")
        }
    }

    val previewData = remember(data, titleText, moduleTag, reporterName, transcriptDraft, selectedAgent) {
        data.copy(
            report = report.copy(
                title = titleText.ifBlank { report.title },
                moduleTag = moduleTag,
                reporterName = reporterName,
                transcriptWithTokens = transcriptDraft,
                targetAgent = selectedAgent.name
            )
        )
    }
    val formattedPrompt = remember(previewData, selectedAgent) {
        AgentPromptFormatter.formatPrompt(previewData, selectedAgent)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "گزارش و پرامپت",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "بازگشت"
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            viewModel.deleteReport(report.id)
                            onShowMessage("گزارش حذف شد")
                            onBack()
                        },
                        modifier = Modifier.testTag("detail_delete_report_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "حذف گزارش"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 2.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                ReportExporter.copyPromptToClipboard(
                                    context = context,
                                    label = previewData.report.title,
                                    promptText = formattedPrompt
                                )
                                onShowMessage("پرامپت ${selectedAgent.displayName} کپی شد")
                            },
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(48.dp)
                                .testTag("detail_copy_prompt_btn")
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.copy_prompt), maxLines = 1)
                        }

                        FilledTonalButton(
                            onClick = {
                                ReportExporter.sharePromptAndPhotos(context, previewData, selectedAgent)
                                    .onFailure { onShowMessage("خطا در اشتراک‌گذاری") }
                            },
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("detail_share_bundle_btn")
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("اشتراک", maxLines = 1)
                        }

                        FilledTonalIconButton(
                            onClick = {
                                if (isExportingZip) return@FilledTonalIconButton
                                isExportingZip = true
                                scope.launch {
                                    ReportExporter.exportAndShareZipBundle(
                                        context = context,
                                        data = previewData,
                                        agent = selectedAgent,
                                        includeAudio = prefs.includeAudioInZip
                                    ).onFailure {
                                        onShowMessage("خطا در ساخت ZIP")
                                    }
                                    isExportingZip = false
                                }
                            },
                            enabled = !isExportingZip,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("detail_export_zip_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FolderZip,
                                contentDescription = stringResource(R.string.export_zip),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Target Agent Format Selector
                item(key = "agent_switcher") {
                    ExpressiveSegmentedPill(
                        items = TargetAgent.entries,
                        selectedItem = selectedAgent,
                        labelProvider = { it.displayName },
                        onSelect = { agent ->
                            selectedAgent = agent
                            viewModel.updateReport(report.copy(targetAgent = agent.name))
                        },
                        testTagPrefix = "agent_format"
                    )
                }

                // 2. Clean Grouped Metadata Surface
                item(key = "metadata") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = titleText,
                                onValueChange = {
                                    titleText = it
                                    viewModel.updateReport(report.copy(title = it))
                                },
                                label = { Text("عنوان") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("detail_title_input")
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ReportType.entries.forEach { t ->
                                    val selected = report.type == t.name
                                    FilterChip(
                                        selected = selected,
                                        onClick = { viewModel.updateReport(report.copy(type = t.name)) },
                                        label = { Text(t.labelFa) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (t == ReportType.BUG) Icons.Outlined.BugReport else Icons.Outlined.Lightbulb,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        },
                                        border = null,
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            selectedContainerColor = if (t == ReportType.BUG) {
                                                MaterialTheme.colorScheme.secondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.primaryContainer
                                            }
                                        ),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ReportPriority.entries.forEach { p ->
                                    FilterChip(
                                        selected = report.priority == p.name,
                                        onClick = { viewModel.updateReport(report.copy(priority = p.name)) },
                                        label = { Text(p.labelFa) },
                                        border = null,
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                                        ),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = moduleTag,
                                    onValueChange = {
                                        moduleTag = it
                                        viewModel.updateReport(report.copy(moduleTag = it.trim()))
                                    },
                                    label = { Text("ماژول") },
                                    placeholder = { Text("Checkout") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = reporterName,
                                    onValueChange = {
                                        reporterName = it
                                        viewModel.updateReport(report.copy(reporterName = it.trim()))
                                    },
                                    label = { Text("گزارش‌دهنده") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // 3. Optional Audio Playback Bar
                val audioPath = report.audioFilePath
                if (!audioPath.isNullOrBlank() && File(audioPath).exists()) {
                    item(key = "audio_bar") {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = CircleShape,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        IconButton(
                                            onClick = {
                                                if (isPlayingAudio) {
                                                    runCatching { mediaPlayer?.pause() }
                                                    isPlayingAudio = false
                                                } else {
                                                    runCatching {
                                                        mediaPlayer?.release()
                                                        val mp = MediaPlayer().apply {
                                                            setDataSource(audioPath)
                                                            prepare()
                                                            setOnCompletionListener { isPlayingAudio = false }
                                                            start()
                                                        }
                                                        mediaPlayer = mp
                                                        isPlayingAudio = true
                                                    }.onFailure {
                                                        onShowMessage("خطا در پخش صدا")
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (isPlayingAudio) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                contentDescription = "پخش صدا",
                                                tint = MaterialTheme.colorScheme.onPrimary
                                            )
                                        }
                                    }
                                    Column {
                                        Text(
                                            text = "ضبط صوتی 16kHz WAV",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = AgentPromptFormatter.formatDuration(report.durationMs),
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Outlined.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }

                // 4. Inline Transcript with Smart Chips
                item(key = "transcript") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "متن گزارش",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                TextButton(
                                    onClick = {
                                        if (isEditingTranscript) {
                                            viewModel.updateReport(
                                                report.copy(transcriptWithTokens = transcriptDraft.trim())
                                            )
                                        }
                                        isEditingTranscript = !isEditingTranscript
                                    },
                                    modifier = Modifier.testTag("detail_toggle_edit_transcript_btn")
                                ) {
                                    Icon(
                                        imageVector = if (isEditingTranscript) Icons.Filled.Check else Icons.Outlined.Edit,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (isEditingTranscript) "ذخیره" else "ویرایش")
                                }
                            }

                            if (isEditingTranscript) {
                                OutlinedTextField(
                                    value = transcriptDraft,
                                    onValueChange = { transcriptDraft = it },
                                    minLines = 4,
                                    maxLines = 10,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("detail_transcript_editor")
                                )
                                if (photos.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(photos, key = { "ins_${it.id}" }) { photo ->
                                            Surface(
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.clickable {
                                                    transcriptDraft = "${transcriptDraft.trimEnd()} [Image #${photo.tokenIndex}] "
                                                }
                                            ) {
                                                Text(
                                                    text = "+ Image #${photo.tokenIndex}",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                if (transcriptDraft.isBlank()) {
                                    Text(
                                        text = "متنی ثبت نشده است.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    InlineTranscriptView(
                                        transcriptWithTokens = transcriptDraft,
                                        onTokenClick = { idx ->
                                            inspectedPhoto = photos.firstOrNull { it.tokenIndex == idx }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Minimalist Photo Gallery
                item(key = "photos_gallery") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "تصاویر (${photos.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            TextButton(
                                onClick = {
                                    addPhotoLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.testTag("detail_add_photo_btn")
                            ) {
                                Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("افزودن عکس")
                            }
                        }

                        if (photos.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(photos, key = { it.id }) { photo ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        shape = RoundedCornerShape(18.dp),
                                        modifier = Modifier
                                            .width(140.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .clickable { inspectedPhoto = photo }
                                    ) {
                                        Column {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(98.dp)
                                                    .background(TerminalSurface)
                                            ) {
                                                AsyncImage(
                                                    model = File(photo.filePath),
                                                    contentDescription = "تصویر ${photo.tokenIndex}",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                Surface(
                                                    color = StudioScrim,
                                                    shape = RoundedCornerShape(8.dp),
                                                    modifier = Modifier
                                                        .align(Alignment.TopStart)
                                                        .padding(6.dp)
                                                ) {
                                                    Text(
                                                        text = "#${photo.tokenIndex}",
                                                        fontFamily = JetBrainsMonoFamily,
                                                        fontSize = 10.sp,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = photo.caption.ifBlank {
                                                    photo.spokenContext.ifBlank { "افزودن توضیح…" }
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(10.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 6. Calm Warm-Charcoal Terminal Prompt Preview
                item(key = "prompt_preview") {
                    Surface(
                        color = TerminalSurface,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_prompt_preview_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Terminal,
                                        contentDescription = null,
                                        tint = SoftSageAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = selectedAgent.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color(0xFFE3E5DF)
                                    )
                                }
                                Text(
                                    text = "PROMPT.md",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = SoftSageAccent
                                )
                            }

                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(TerminalInnerSurface)
                                        .padding(14.dp)
                                ) {
                                    Text(
                                        text = formattedPrompt,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.5.sp,
                                        lineHeight = 18.sp,
                                        color = Color(0xFFDCE0D8)
                                    )
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }

    inspectedPhoto?.let { photo ->
        PhotoInspectorDialog(
            photo = photo,
            onDismiss = { inspectedPhoto = null },
            onSaveCaption = { newCaption ->
                viewModel.updatePhotoCaption(photo.id, newCaption)
                inspectedPhoto = photo.copy(caption = newCaption)
                onShowMessage("توضیح تصویر ذخیره شد")
            },
            onDelete = {
                viewModel.deletePhotoFromReport(report, photo)
                inspectedPhoto = null
                onShowMessage("تصویر حذف شد")
            }
        )
    }
}

@Composable
private fun PhotoInspectorDialog(
    photo: CapturedPhotoEntity,
    onDismiss: () -> Unit,
    onSaveCaption: (String) -> Unit,
    onDelete: () -> Unit
) {
    var captionDraft by remember(photo.id) { mutableStateOf(photo.caption) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 24.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "[Image #${photo.tokenIndex}]",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "بستن")
                    }
                }

                AsyncImage(
                    model = File(photo.filePath),
                    contentDescription = "نمای بزرگ تصویر ${photo.tokenIndex}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 340.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(TerminalInnerSurface)
                )

                if (photo.spokenContext.isNotBlank()) {
                    Text(
                        text = "جمله همزمان: ${photo.spokenContext}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = captionDraft,
                    onValueChange = { captionDraft = it },
                    label = { Text("توضیح تصویر (اختیاری)") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onDelete) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("حذف", color = MaterialTheme.colorScheme.secondary)
                    }
                    Button(
                        onClick = {
                            onSaveCaption(captionDraft)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text("ذخیره")
                    }
                }
            }
        }
    }
}
