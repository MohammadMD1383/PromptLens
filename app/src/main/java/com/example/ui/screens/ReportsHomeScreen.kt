package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.asr.InstalledModelStatus
import com.example.data.local.ReportPriority
import com.example.data.local.ReportType
import com.example.data.local.ReportWithPhotos
import com.example.data.local.TargetAgent
import com.example.export.AgentPromptFormatter
import com.example.export.ReportExporter
import com.example.ui.components.ExpressiveSegmentedPill
import com.example.ui.components.InlineTranscriptView
import com.example.ui.components.PhotoIndexTag
import com.example.ui.components.ReportTypeBadge
import com.example.ui.components.dayLabel
import com.example.ui.components.durationLabel
import com.example.ui.components.timeLabel
import com.example.ui.components.toPersianDigits
import java.io.File

private enum class HomeFilter(val label: Int, val type: ReportType?) {
    ALL(R.string.filter_all, null),
    BUG(R.string.filter_bug, ReportType.BUG),
    FEATURE(R.string.filter_feature, ReportType.FEATURE),
    DONE(R.string.filter_done, null)
}

@Composable
fun ReportsHomeScreen(
    reports: List<ReportWithPhotos>,
    installedModels: List<InstalledModelStatus>,
    selectedModelId: String,
    defaultAgent: TargetAgent,
    onStartCapture: () -> Unit,
    onOpenReport: (String) -> Unit,
    onOpenModelHub: () -> Unit,
    onDeleteReport: (String) -> Unit,
    onSetReportDone: (String, Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(HomeFilter.ALL) }
    val hasUsableModel = installedModels.any { it.isInstalled }

    val visibleReports = remember(reports, searchQuery, filter) {
        val query = searchQuery.trim()
        reports.filter { item ->
            (filter.type == null || item.report.type == filter.type?.name) &&
                (filter != HomeFilter.DONE || item.report.isDone) &&
                (
                    query.isEmpty() ||
                        item.report.title.contains(query, ignoreCase = true) ||
                        item.report.transcriptWithTokens.contains(query, ignoreCase = true) ||
                        item.report.moduleTag.contains(query, ignoreCase = true)
                    )
        }
    }
    val filterLabels = HomeFilter.entries.associateWith { stringResource(it.label) }
    val doneLabel = filterLabels.getValue(HomeFilter.DONE)
    val reportsByDay = remember(visibleReports, filter, doneLabel) {
        if (filter == HomeFilter.DONE) {
            visibleReports.groupBy { dayLabel(it.report.updatedAt) }
        } else {
            // Finished reports go into one group below everything that is still open.
            val (done, open) = visibleReports.partition { it.report.isDone }
            open.groupBy { dayLabel(it.report.updatedAt) } +
                if (done.isEmpty()) emptyMap() else mapOf(doneLabel to done)
        }
    }

    val listState = rememberLazyListState()
    val fabExpanded by remember {
        derivedStateOf { listState.firstVisibleItemIndex == 0 || listState.lastScrolledBackward }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            HomeTopBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                onOpenSettings = onOpenModelHub
            )
        },
        floatingActionButton = {
            MediumExtendedFloatingActionButton(
                text = { Text(stringResource(R.string.nav_capture)) },
                icon = { Icon(Icons.Filled.Mic, contentDescription = null) },
                onClick = onStartCapture,
                expanded = fabExpanded,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("nav_tab_capture_cta")
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                if (!hasUsableModel) {
                    item(key = "model_banner") {
                        ModelMissingBanner(
                            onOpenModelHub = onOpenModelHub,
                            modifier = Modifier.padding(bottom = 14.dp)
                        )
                    }
                }

                if (reports.isNotEmpty()) {
                    item(key = "filters") {
                        ExpressiveSegmentedPill(
                            items = HomeFilter.entries,
                            selectedItem = filter,
                            labelProvider = { filterLabels.getValue(it) },
                            onSelect = { filter = it },
                            testTagPrefix = "home_filter"
                        )
                    }
                }

                if (visibleReports.isEmpty()) {
                    item(key = "empty_state") {
                        if (reports.isEmpty()) {
                            HomeMessage(
                                icon = Icons.Filled.Mic,
                                title = stringResource(R.string.empty_reports_title),
                                body = stringResource(R.string.empty_reports_body)
                            )
                        } else {
                            HomeMessage(
                                icon = Icons.Outlined.SearchOff,
                                title = "گزارشی پیدا نشد",
                                body = "عبارت دیگری را جستجو کنید یا فیلتر را بردارید."
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        searchQuery = ""
                                        filter = HomeFilter.ALL
                                    }
                                ) { Text("نمایش همهٔ گزارش‌ها") }
                            }
                        }
                    }
                }

                reportsByDay.forEach { (day, dayReports) ->
                    item(key = "day_$day") {
                        Text(
                            text = day,
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(start = 16.dp, top = 18.dp, bottom = 6.dp)
                                .semantics { heading() }
                        )
                    }
                    itemsIndexed(dayReports, key = { _, item -> item.report.id }) { index, item ->
                        ReportRow(
                            item = item,
                            index = index,
                            count = dayReports.size,
                            onClick = { onOpenReport(item.report.id) },
                            onCopyPrompt = {
                                val agent = TargetAgent.fromRaw(item.report.targetAgent)
                                val prompt = AgentPromptFormatter.formatPrompt(item, agent)
                                ReportExporter.copyPromptToClipboard(context, item.report.title, prompt)
                                onShowMessage("پرامپت ${agent.displayName} کپی شد")
                            },
                            onShareBundle = {
                                val agent = TargetAgent.fromRaw(item.report.targetAgent)
                                ReportExporter.sharePromptAndPhotos(context, item, agent)
                                    .onFailure { onShowMessage("اشتراک‌گذاری باز نشد. دوباره تلاش کنید.") }
                            },
                            onToggleDone = { onSetReportDone(item.report.id, !item.report.isDone) },
                            onDelete = { onDeleteReport(item.report.id) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(SearchBarDefaults.windowInsets),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = ContentMaxWidth)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceBright,
                shape = SearchBarDefaults.inputFieldShape,
                modifier = Modifier.weight(1f)
            ) {
                SearchBarDefaults.InputField(
                    query = query,
                    onQueryChange = onQueryChange,
                    onSearch = { focusManager.clearFocus() },
                    expanded = false,
                    onExpandedChange = {},
                    placeholder = {
                        Text(
                            "جستجو در گزارش‌ها",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = if (query.isEmpty()) {
                        null
                    } else {
                        {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Outlined.Close, contentDescription = "پاک کردن جستجو")
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reports_search_input")
                )
            }
            FilledIconButton(
                onClick = onOpenSettings,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceBright,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier
                    .size(56.dp)
                    .testTag("nav_tab_models")
            ) {
                Icon(
                    Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.nav_models)
                )
            }
        }
    }
}

@Composable
private fun ModelMissingBanner(onOpenModelHub: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_model_status_pill")
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(Icons.Outlined.RecordVoiceOver, contentDescription = null, Modifier.size(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("تبدیل زندهٔ صدا به متن", style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    "یک بار مدل گفتار را دانلود کنید. بعد از آن، تبدیل صدا روی همین گوشی و بدون اینترنت انجام می‌شود.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(onClick = onOpenModelHub, modifier = Modifier.padding(top = 8.dp)) {
                    Text("انتخاب و دانلود مدل")
                }
            }
        }
    }
}

@Composable
private fun ReportRow(
    item: ReportWithPhotos,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    onCopyPrompt: () -> Unit,
    onShareBundle: () -> Unit,
    onToggleDone: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val report = item.report
    val photos = item.sortedPhotos
    val priority = ReportPriority.fromRaw(report.priority)
    var menuOpen by remember { mutableStateOf(false) }

    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright
        ),
        verticalAlignment = Alignment.Top,
        onLongClick = { menuOpen = true },
        onLongClickLabel = "گزینه‌های بیشتر",
        contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
        leadingContent = { ReportTypeBadge(ReportType.fromRaw(report.type)) },
        modifier = modifier.testTag("report_card_${report.id}"),
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The title is made from the first words, so a short transcript only repeats it.
                if (report.transcriptWithTokens.isNotBlank() &&
                    report.transcriptWithTokens.trim() != report.title.trim()
                ) {
                    InlineTranscriptView(
                        transcriptWithTokens = report.transcriptWithTokens,
                        textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        // English reports line up with the Persian ones in the list.
                        textAlign = TextAlign.Right,
                        maxLines = 2,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                if (photos.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(photos, key = { it.id }) { photo ->
                            Box(
                                modifier = Modifier
                                    .size(width = 84.dp, height = 64.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            ) {
                                AsyncImage(
                                    model = File(photo.filePath),
                                    contentDescription = "تصویر ${photo.tokenIndex.toPersianDigits()}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                PhotoIndexTag(photo.tokenIndex, Modifier.align(Alignment.BottomStart))
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val isUrgent = priority == ReportPriority.CRITICAL || priority == ReportPriority.HIGH
                    Text(
                        text = buildList {
                            if (isUrgent) add("اولویت ${priority.labelFa}")
                            add(timeLabel(report.updatedAt))
                            if (report.durationMs > 0) add("ضبط ${durationLabel(report.durationMs)}")
                        }.joinToString("  ·  "),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isUrgent) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onCopyPrompt) {
                        Icon(
                            Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.copy_prompt),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                Icons.Outlined.MoreVert,
                                contentDescription = "گزینه‌های بیشتر",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            shape = MaterialTheme.shapes.large
                        ) {
                            DropdownMenuItem(
                                text = { Text("اشتراک‌گذاری") },
                                leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onShareBundle()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (report.isDone) "باز کردن دوباره" else "انجام شد") },
                                leadingIcon = {
                                    Icon(
                                        if (report.isDone) Icons.Outlined.Replay else Icons.Outlined.CheckCircle,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onToggleDone()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("حذف", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                }
                            )
                        }
                    }
                }
            }
        }
    ) {
        Text(
            text = report.title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 8.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeMessage(
    icon: ImageVector,
    title: String,
    body: String,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(MaterialShapes.Cookie12Sided.toShape())
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(48.dp)
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineSmallEmphasized,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp)
        )
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp)
        )
        action?.invoke()
    }
}
