package com.example.ui.screens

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.asr.InstalledModelStatus
import com.example.data.local.ReportPriority
import com.example.data.local.ReportType
import com.example.data.local.ReportWithPhotos
import com.example.data.local.TargetAgent
import com.example.export.AgentPromptFormatter
import com.example.export.ReportExporter
import com.example.ui.components.InlineTranscriptView
import com.example.ui.theme.JetBrainsMonoFamily
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HomeFilter { ALL, BUG, FEATURE, DONE }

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
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(HomeFilter.ALL) }

    val activeModel = remember(installedModels, selectedModelId) {
        installedModels.firstOrNull { it.descriptor.id == selectedModelId }
    }
    val modelReady = activeModel?.isInstalled == true

    val filteredReports = remember(reports, searchQuery, selectedFilter) {
        reports.filter { item ->
            val typeMatches = when (selectedFilter) {
                HomeFilter.ALL -> true
                HomeFilter.BUG -> item.report.type == ReportType.BUG.name
                HomeFilter.FEATURE -> item.report.type == ReportType.FEATURE.name
                HomeFilter.DONE -> item.report.isDone
            }
            val query = searchQuery.trim()
            val queryMatches = query.isEmpty() ||
                item.report.title.contains(query, ignoreCase = true) ||
                item.report.transcriptWithTokens.contains(query, ignoreCase = true) ||
                item.report.moduleTag.contains(query, ignoreCase = true)
            typeMatches && queryMatches
        }.sortedBy { it.report.isDone }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 10.dp,
                bottom = 112.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Official Google Keep / Recorder Style Pill Search Bar
            item(key = "google_search_bar") {
                GoogleStyleSearchPill(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    modelReady = modelReady,
                    onModelBadgeClick = onOpenModelHub
                )
            }

            // 2. Clean Minimalist Filter Row + Quiet Agent Context Label
            item(key = "filter_row") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedFilter == HomeFilter.ALL,
                            onClick = { selectedFilter = HomeFilter.ALL },
                            label = { Text(stringResource(R.string.filter_all)) },
                            shape = RoundedCornerShape(12.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("filter_all_chip")
                        )
                        FilterChip(
                            selected = selectedFilter == HomeFilter.BUG,
                            onClick = { selectedFilter = HomeFilter.BUG },
                            label = { Text(stringResource(R.string.filter_bug)) },
                            shape = RoundedCornerShape(12.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            modifier = Modifier.testTag("filter_bug_chip")
                        )
                        FilterChip(
                            selected = selectedFilter == HomeFilter.FEATURE,
                            onClick = { selectedFilter = HomeFilter.FEATURE },
                            label = { Text(stringResource(R.string.filter_feature)) },
                            shape = RoundedCornerShape(12.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer
                            ),
                            modifier = Modifier.testTag("filter_feature_chip")
                        )
                        FilterChip(
                            selected = selectedFilter == HomeFilter.DONE,
                            onClick = { selectedFilter = HomeFilter.DONE },
                            label = { Text(stringResource(R.string.filter_done)) },
                            shape = RoundedCornerShape(12.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("filter_done_chip")
                        )
                    }

                    Text(
                        text = defaultAgent.badge,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 3. Reports List or Calm Minimalist Empty State
            if (filteredReports.isEmpty()) {
                item(key = "empty_state") {
                    MinimalEmptyReportsView(
                        hasSearch = searchQuery.isNotBlank() || selectedFilter != HomeFilter.ALL
                    )
                }
            } else {
                items(filteredReports, key = { it.report.id }) { item ->
                    GoogleStyleReportCard(
                        item = item,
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
                                .onFailure { onShowMessage("خطا در باز کردن اشتراک‌گذاری") }
                        },
                        onDelete = { onDeleteReport(item.report.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GoogleStyleSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    modelReady: Boolean,
    onModelBadgeClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("reports_search_input")
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "جستجو در گزارش‌های PromptLens",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "پاک کردن جستجو",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                // Quiet Google-style trailing status chip for Shenava Rizeh model
                Surface(
                    color = if (modelReady) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onModelBadgeClick)
                        .testTag("home_model_status_pill")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Memory,
                            contentDescription = "مدل شنوا ریزه",
                            tint = if (modelReady) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GoogleStyleReportCard(
    item: ReportWithPhotos,
    onClick: () -> Unit,
    onCopyPrompt: () -> Unit,
    onShareBundle: () -> Unit,
    onDelete: () -> Unit
) {
    val report = item.report
    val photos = item.sortedPhotos
    val type = ReportType.fromRaw(report.type)
    val priority = ReportPriority.fromRaw(report.priority)
    val agent = TargetAgent.fromRaw(report.targetAgent)
    val dateLabel = remember(report.updatedAt) {
        SimpleDateFormat("MM/dd · HH:mm", Locale.US).format(Date(report.updatedAt))
    }

    // Pure M3 tonal card — no noisy borders or heavy shadows (like Google Recorder / Keep)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .testTag("report_card_${report.id}")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Subtle top metadata line
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (type == ReportType.BUG) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (type == ReportType.BUG) Icons.Outlined.BugReport else Icons.Outlined.Lightbulb,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = if (type == ReportType.BUG) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                }
                            )
                            Text(
                                text = type.labelFa,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (type == ReportType.BUG) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                }
                            )
                        }
                    }

                    Text(
                        text = agent.badge,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (priority == ReportPriority.CRITICAL || priority == ReportPriority.HIGH) {
                        Text(
                            text = "· ${priority.labelFa}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                Text(
                    text = if (report.isDone) "✓ $dateLabel" else dateLabel,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Crisp Title
            Text(
                text = report.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // Clean inline transcript snippet
            if (report.transcriptWithTokens.isNotBlank()) {
                val previewText = remember(report.transcriptWithTokens) {
                    if (report.transcriptWithTokens.length > 140) {
                        report.transcriptWithTokens.take(140) + "…"
                    } else {
                        report.transcriptWithTokens
                    }
                }
                InlineTranscriptView(
                    transcriptWithTokens = previewText,
                    textColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Minimal rounded photo strip
            if (photos.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(photos, key = { it.id }) { photo ->
                        Box(
                            modifier = Modifier
                                .size(width = 72.dp, height = 54.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        ) {
                            AsyncImage(
                                model = File(photo.filePath),
                                contentDescription = "تصویر ${photo.tokenIndex}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                color = Color(0xBF151714),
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
                        }
                    }
                }
            }

            // Whisper-quiet footer row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoCamera,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${photos.size}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = AgentPromptFormatter.formatDuration(report.durationMs),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onCopyPrompt,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("copy_prompt_card_${report.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.copy_prompt),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = onShareBundle,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("share_card_${report.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.share_bundle),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "حذف گزارش",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalEmptyReportsView(hasSearch: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = CircleShape,
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.PhotoCamera,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Text(
            text = if (hasSearch) "گزارشی پیدا نشد" else stringResource(R.string.empty_reports_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = if (hasSearch) {
                "فیلتر یا عبارت جستجو را تغییر دهید."
            } else {
                "با لمس دکمه «ضبط جدید» در پایین، دوربین و میکروفون همزمان آماده می‌شوند تا هر عکس دقیقاً داخل متن گزارش لینک شود."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
