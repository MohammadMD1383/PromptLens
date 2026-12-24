package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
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
import com.example.data.local.ReportEntity
import com.example.data.local.ReportPriority
import com.example.data.local.ReportType
import com.example.data.local.TargetAgent
import com.example.export.AgentPromptFormatter
import com.example.export.ReportExporter
import com.example.ui.PromptLensViewModel
import com.example.ui.components.ExpressiveSegmentedPill
import com.example.ui.components.InlineTranscriptView
import com.example.ui.components.PhotoIndexTag
import com.example.ui.components.PhotoMarkupEditor
import com.example.ui.components.ReportAudioPlayer
import com.example.ui.components.icon
import com.example.ui.components.toPersianDigits
import com.example.ui.theme.JetBrainsMonoFamily
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The fields a person types in. Kept apart from the stored report until typing pauses. */
private data class DetailDraft(val title: String, val module: String, val reporter: String) {
    fun applyTo(report: ReportEntity) = report.copy(
        title = title.ifBlank { report.title },
        moduleTag = module.trim(),
        reporterName = reporter.trim()
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center
        ) { LoadingIndicator() }
        return
    }

    val report = data.report
    val photos = data.sortedPhotos
    val selectedAgent = TargetAgent.fromRaw(report.targetAgent)

    // Keyed on the id only. Resetting the fields on every database write drops letters
    // when someone types quickly.
    var draft by remember(report.id) {
        mutableStateOf(DetailDraft(report.title, report.moduleTag, report.reporterName))
    }
    var transcriptDraft by remember(report.id) { mutableStateOf<String?>(null) }
    var inspectedPhoto by remember { mutableStateOf<CapturedPhotoEntity?>(null) }
    var markupPhoto by remember { mutableStateOf<CapturedPhotoEntity?>(null) }
    var isExportingZip by remember { mutableStateOf(false) }

    val latestReport by rememberUpdatedState(report)
    val latestDraft by rememberUpdatedState(draft)
    fun saveDraft() {
        val typed = latestDraft
        if (typed.applyTo(latestReport) != latestReport) viewModel.editReport(report.id, typed::applyTo)
    }

    /** Applies a change on top of what is stored, together with any text not saved yet. */
    fun editReport(change: (ReportEntity) -> ReportEntity) {
        val typed = latestDraft
        viewModel.editReport(report.id) { change(typed.applyTo(it)) }
    }
    LaunchedEffect(draft) {
        delay(400L)
        saveDraft()
    }
    DisposableEffect(report.id) { onDispose { saveDraft() } }

    val currentReport = draft.applyTo(report)
    val previewData = remember(data, currentReport, transcriptDraft) {
        data.copy(
            report = currentReport.copy(
                transcriptWithTokens = transcriptDraft ?: report.transcriptWithTokens
            )
        )
    }
    val formattedPrompt = remember(previewData, selectedAgent) {
        AgentPromptFormatter.formatPrompt(previewData, selectedAgent)
    }

    val addPhotoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachGalleryPhotoToReport(data, uri)
            onShowMessage("عکس اضافه شد و در پایان متن قرار گرفت")
        }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TopAppBar(
                title = { Text("گزارش") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "بازگشت")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.setReportDone(report.id, !report.isDone) },
                        modifier = Modifier.testTag("detail_toggle_done_btn")
                    ) {
                        Icon(
                            if (report.isDone) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                            contentDescription = if (report.isDone) "باز کردن دوبارهٔ گزارش" else "انجام شد",
                            tint = if (report.isDone) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    IconButton(
                        onClick = {
                            viewModel.deleteReport(report.id)
                            onBack()
                        },
                        modifier = Modifier.testTag("detail_delete_report_btn")
                    ) { Icon(Icons.Outlined.DeleteOutline, contentDescription = "حذف گزارش") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                ),
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 4.dp,
                    bottom = innerPadding.calculateBottomPadding() + 112.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "summary") {
                    SectionCard {
                        TitleField(draft.title) { draft = draft.copy(title = it) }
                        ExpressiveSegmentedPill(
                            items = ReportType.entries,
                            selectedItem = ReportType.fromRaw(report.type),
                            labelProvider = { it.labelFa },
                            onSelect = { editReport { stored -> stored.copy(type = it.name) } },
                            iconProvider = { it.icon },
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            testTagPrefix = "detail_type"
                        )
                        FieldLabel("اولویت")
                        ExpressiveSegmentedPill(
                            items = ReportPriority.entries.reversed(),
                            selectedItem = ReportPriority.fromRaw(report.priority),
                            labelProvider = { it.labelFa },
                            onSelect = { editReport { stored -> stored.copy(priority = it.name) } },
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            testTagPrefix = "detail_priority"
                        )
                    }
                }

                val audioPath = report.audioFilePath
                if (!audioPath.isNullOrBlank() && File(audioPath).exists()) {
                    item(key = "audio_bar") {
                        ReportAudioPlayer(
                            audioPath = audioPath,
                            photos = photos,
                            onError = { onShowMessage("صدا پخش نشد") }
                        )
                    }
                }

                item(key = "transcript") {
                    TranscriptCard(
                        transcript = report.transcriptWithTokens,
                        draft = transcriptDraft,
                        photos = photos,
                        onEdit = { transcriptDraft = report.transcriptWithTokens },
                        onDraftChange = { transcriptDraft = it },
                        onCancel = { transcriptDraft = null },
                        onSave = {
                            transcriptDraft?.let { text ->
                                editReport { stored -> stored.copy(transcriptWithTokens = text.trim()) }
                            }
                            transcriptDraft = null
                        },
                        onOpenPhoto = { index ->
                            inspectedPhoto = photos.firstOrNull { it.tokenIndex == index }
                        }
                    )
                }

                item(key = "photos_gallery") {
                    PhotosCard(
                        photos = photos,
                        // Adding a photo writes to the text, which would clash with an open edit.
                        canAdd = transcriptDraft == null,
                        onAdd = {
                            addPhotoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onOpen = { inspectedPhoto = it }
                    )
                }

                item(key = "metadata") {
                    SectionCard {
                        SectionTitle("جزئیات")
                        OutlinedTextField(
                            value = draft.module,
                            onValueChange = { draft = draft.copy(module = it) },
                            label = { Text("بخش برنامه") },
                            placeholder = { Text("مثلاً صفحهٔ پرداخت") },
                            singleLine = true,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = draft.reporter,
                            onValueChange = { draft = draft.copy(reporter = it) },
                            label = { Text("گزارش‌دهنده") },
                            singleLine = true,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                item(key = "prompt_preview") {
                    PromptCard(
                        prompt = formattedPrompt,
                        selectedAgent = selectedAgent,
                        onSelectAgent = {
                            editReport { stored -> stored.copy(targetAgent = it.name) }
                        }
                    )
                }
            }

            HorizontalFloatingToolbar(
                expanded = true,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                expandedShadowElevation = 6.dp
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
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("detail_copy_prompt_btn")
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, Modifier.size(20.dp))
                    Text(stringResource(R.string.copy_prompt), Modifier.padding(start = 8.dp))
                }
                TextButton(
                    onClick = {
                        ReportExporter.sharePromptAndPhotos(context, previewData, selectedAgent)
                            .onFailure { onShowMessage("اشتراک‌گذاری باز نشد. دوباره تلاش کنید.") }
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("detail_share_bundle_btn")
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, Modifier.size(20.dp))
                    Text("ارسال", Modifier.padding(start = 6.dp))
                }
                TextButton(
                    onClick = {
                        isExportingZip = true
                        scope.launch {
                            ReportExporter.exportAndShareZipBundle(
                                context = context,
                                data = previewData,
                                agent = selectedAgent,
                                includeAudio = prefs.includeAudioInZip
                            ).onFailure { onShowMessage("فایل ZIP ساخته نشد. دوباره تلاش کنید.") }
                            isExportingZip = false
                        }
                    },
                    enabled = !isExportingZip,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("detail_export_zip_btn")
                ) {
                    if (isExportingZip) {
                        LoadingIndicator(Modifier.size(24.dp))
                    } else {
                        Icon(Icons.Outlined.FolderZip, contentDescription = null, Modifier.size(20.dp))
                    }
                    Text("ZIP", Modifier.padding(start = 6.dp))
                }
            }
        }
    }

    inspectedPhoto?.let { photo ->
        PhotoInspectorDialog(
            photo = photo,
            onDismiss = { inspectedPhoto = null },
            onMarkup = {
                inspectedPhoto = null
                markupPhoto = photo
            },
            onRemoveMarkup = {
                inspectedPhoto = null
                viewModel.removePhotoMarkup(photo)
            },
            onSaveCaption = { newCaption ->
                viewModel.updatePhotoCaption(photo.id, newCaption)
                onShowMessage("توضیح عکس ذخیره شد")
            },
            onDelete = {
                viewModel.deletePhotoFromReport(currentReport, photo)
                inspectedPhoto = null
                onShowMessage("عکس حذف شد")
            }
        )
    }

    markupPhoto?.let { photo ->
        PhotoMarkupEditor(
            photoPath = photo.filePath,
            onDismiss = { markupPhoto = null },
            onSave = { strokes ->
                viewModel.savePhotoMarkup(photo, strokes)
                markupPhoto = null
            }
        )
    }
}

@Composable
private fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceBright,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) { content() }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMediumEmphasized,
        modifier = modifier.semantics { heading() }
    )
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** Reads as the page heading. The pencil shows it can be edited in place. */
@Composable
private fun TitleField(title: String, onTitleChange: (String) -> Unit) {
    BasicTextField(
        value = title,
        onValueChange = onTitleChange,
        textStyle = MaterialTheme.typography.headlineSmallEmphasized.copy(
            color = MaterialTheme.colorScheme.onSurface,
            textDirection = TextDirection.ContentOrRtl
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        maxLines = 4,
        decorationBox = { field ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) { field() }
                Icon(
                    Icons.Outlined.Edit,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp).size(20.dp)
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "عنوان گزارش" }
            .testTag("detail_title_input")
    )
}

@Composable
private fun TranscriptCard(
    transcript: String,
    draft: String?,
    photos: List<CapturedPhotoEntity>,
    onEdit: () -> Unit,
    onDraftChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onOpenPhoto: (Int) -> Unit
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("متن گزارش", Modifier.weight(1f))
            if (draft == null) {
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("detail_toggle_edit_transcript_btn")
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, Modifier.size(18.dp))
                    Text("ویرایش", Modifier.padding(start = 6.dp))
                }
            }
        }
        if (draft == null) {
            if (transcript.isBlank()) {
                Text(
                    "هنوز متنی ندارد. با «ویرایش» می‌توانید بنویسید.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                InlineTranscriptView(transcriptWithTokens = transcript, onTokenClick = onOpenPhoto)
            }
        } else {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                minLines = 4,
                maxLines = 10,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("detail_transcript_editor")
            )
            if (photos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(photos, key = { "insert_${it.id}" }) { photo ->
                        AssistChip(
                            onClick = { onDraftChange("${draft.trimEnd()} [Image #${photo.tokenIndex}] ") },
                            label = { Text("عکس ${photo.tokenIndex.toPersianDigits()}") },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.AddPhotoAlternate,
                                    contentDescription = null,
                                    Modifier.size(18.dp)
                                )
                            }
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                TextButton(onClick = onCancel) { Text("انصراف") }
                Button(onClick = onSave) {
                    Icon(Icons.Outlined.Check, contentDescription = null, Modifier.size(18.dp))
                    Text("ذخیره", Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun PhotosCard(
    photos: List<CapturedPhotoEntity>,
    canAdd: Boolean,
    onAdd: () -> Unit,
    onOpen: (CapturedPhotoEntity) -> Unit
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(
                if (photos.isEmpty()) "عکس‌ها" else "عکس‌ها (${photos.size.toPersianDigits()})",
                Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = onAdd,
                enabled = canAdd,
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.testTag("detail_add_photo_btn")
            ) {
                Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, Modifier.size(18.dp))
                Text("افزودن", Modifier.padding(start = 6.dp))
            }
        }
        if (photos.isEmpty()) {
            Text(
                "این گزارش عکسی ندارد.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(photos, key = { it.id }) { photo ->
                    Surface(
                        onClick = { onOpen(photo) },
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.width(168.dp)
                    ) {
                        Column {
                            Box(Modifier.fillMaxWidth().height(124.dp)) {
                                AsyncImage(
                                    model = File(photo.filePath),
                                    contentDescription = "عکس ${photo.tokenIndex.toPersianDigits()}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                PhotoIndexTag(photo.tokenIndex, Modifier.align(Alignment.BottomStart))
                            }
                            Text(
                                text = photo.caption.ifBlank {
                                    photo.spokenContext.ifBlank { "افزودن توضیح…" }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                minLines = 2,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptCard(
    prompt: String,
    selectedAgent: TargetAgent,
    onSelectAgent: (TargetAgent) -> Unit
) {
    SectionCard(Modifier.testTag("detail_prompt_preview_card")) {
        SectionTitle("پرامپت آماده")
        ExpressiveSegmentedPill(
            items = TargetAgent.entries,
            selectedItem = selectedAgent,
            labelProvider = { it.badge },
            onSelect = onSelectAgent,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            testTagPrefix = "agent_format"
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                SelectionContainer {
                    Text(
                        text = prompt,
                        // Tags and paths stay left to right. Persian lines start from the right.
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMonoFamily,
                            textDirection = TextDirection.ContentOrLtr,
                            lineHeight = 20.sp
                        ),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoInspectorDialog(
    photo: CapturedPhotoEntity,
    onDismiss: () -> Unit,
    onMarkup: () -> Unit,
    onRemoveMarkup: () -> Unit,
    onSaveCaption: (String) -> Unit,
    onDelete: () -> Unit
) {
    var captionDraft by remember(photo.id) { mutableStateOf(photo.caption) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier
                .padding(16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("عکس ${photo.tokenIndex.toPersianDigits()}", Modifier.weight(1f))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "بستن")
                    }
                }
                AsyncImage(
                    model = File(photo.filePath),
                    contentDescription = "نمای بزرگ عکس ${photo.tokenIndex.toPersianDigits()}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 380.dp)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onMarkup, modifier = Modifier.testTag("photo_markup_btn")) {
                        Icon(Icons.Outlined.Draw, contentDescription = null, Modifier.size(18.dp))
                        Text("علامت‌گذاری", Modifier.padding(start = 6.dp))
                    }
                    if (photo.originalFilePath != null) {
                        TextButton(onClick = onRemoveMarkup, modifier = Modifier.testTag("photo_restore_btn")) {
                            Icon(Icons.Outlined.Restore, contentDescription = null, Modifier.size(18.dp))
                            Text("عکس اصلی", Modifier.padding(start = 6.dp))
                        }
                    }
                }
                if (photo.spokenContext.isNotBlank()) {
                    Text(
                        "هنگام عکس گفتید: «${photo.spokenContext}»",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = captionDraft,
                    onValueChange = { captionDraft = it },
                    label = { Text("توضیح عکس (اختیاری)") },
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, Modifier.size(18.dp))
                        Text("حذف عکس", Modifier.padding(start = 6.dp))
                    }
                    Button(
                        onClick = {
                            onSaveCaption(captionDraft)
                            onDismiss()
                        }
                    ) { Text("ذخیره") }
                }
            }
        }
    }
}
