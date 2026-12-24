package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.asr.AsrModelDescriptor
import com.example.asr.InstalledModelStatus
import com.example.asr.ModelDownloadState
import com.example.data.local.AppPreferences
import com.example.data.local.AsrLanguageMode
import com.example.data.local.TargetAgent
import com.example.ui.components.ExpressiveSegmentedPill
import com.example.ui.components.megabytesLabel
import com.example.ui.components.shortLabel
import com.example.ui.components.toPersianDigits

@Composable
fun ModelSettingsScreen(
    preferences: AppPreferences,
    installedModels: List<InstalledModelStatus>,
    downloadState: ModelDownloadState,
    onDownloadModel: (AsrModelDescriptor) -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onSetDefaultAgent: (TargetAgent) -> Unit,
    onSetDefaultLanguage: (AsrLanguageMode) -> Unit,
    onSetAutoStartRecording: (Boolean) -> Unit,
    onSetNormalizePersian: (Boolean) -> Unit,
    onSetIncludeAudioInZip: (Boolean) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetDefaultReporter: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {}
) {
    // Keyed on nothing: the stored value arrives trimmed, and would eat spaces while typing.
    var reporterDraft by remember { mutableStateOf<String?>(null) }
    var modelToDelete by remember { mutableStateOf<InstalledModelStatus?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("تنظیمات") },
                subtitle = { Text("گزارش‌ها و صداها روی همین گوشی می‌مانند") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "بازگشت")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                ),
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding() + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                item(key = "models_label") { SectionLabel("مدل تبدیل گفتار به متن") }

                val notice = when (downloadState) {
                    is ModelDownloadState.Completed -> downloadState.message to false
                    is ModelDownloadState.Error -> downloadState.message to true
                    else -> null
                }
                if (notice != null) {
                    item(key = "download_notice") {
                        DownloadNotice(notice.first, isError = notice.second)
                    }
                }

                itemsIndexed(installedModels, key = { _, it -> it.descriptor.id }) { index, status ->
                    ModelRow(
                        status = status,
                        isSelected = preferences.selectedModelId == status.descriptor.id,
                        download = (downloadState as? ModelDownloadState.Downloading)
                            ?.takeIf { it.modelId == status.descriptor.id },
                        canDownload = downloadState !is ModelDownloadState.Downloading,
                        index = index,
                        count = installedModels.size,
                        onDownload = { onDownloadModel(status.descriptor) },
                        onCancel = onCancelDownload,
                        onDelete = { modelToDelete = status },
                        onSelect = { onSelectModel(status.descriptor.id) }
                    )
                }

                item(key = "defaults_label") { SectionLabel("پیش‌فرض گزارش جدید") }
                item(key = "default_language") {
                    SettingsBlock(title = "زبان گفتار", index = 0, count = 3) {
                        ExpressiveSegmentedPill(
                            items = AsrLanguageMode.entries,
                            selectedItem = preferences.defaultLanguage,
                            labelProvider = { it.shortLabel },
                            onSelect = onSetDefaultLanguage,
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            testTagPrefix = "pref_lang"
                        )
                    }
                }
                item(key = "default_agent") {
                    SettingsBlock(title = "فرمت پرامپت", index = 1, count = 3) {
                        ExpressiveSegmentedPill(
                            items = TargetAgent.entries,
                            selectedItem = preferences.defaultAgent,
                            labelProvider = { it.badge },
                            onSelect = onSetDefaultAgent,
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            testTagPrefix = "pref_agent"
                        )
                    }
                }
                item(key = "default_reporter") {
                    SettingsBlock(title = "نام گزارش‌دهنده", index = 2, count = 3) {
                        OutlinedTextField(
                            value = reporterDraft ?: preferences.defaultReporterName,
                            onValueChange = {
                                reporterDraft = it
                                onSetDefaultReporter(it)
                            },
                            placeholder = { Text("اختیاری") },
                            supportingText = { Text("در پرامپت هر گزارش جدید نوشته می‌شود") },
                            singleLine = true,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pref_reporter_input")
                        )
                    }
                }

                item(key = "general_label") { SectionLabel("متن، خروجی و ظاهر") }
                item(key = "normalize") {
                    SwitchRow(
                        icon = Icons.Outlined.Spellcheck,
                        title = "اصلاح نیم‌فاصله",
                        subtitle = "فاصله‌گذاری فارسی را بعد از ضبط مرتب می‌کند",
                        checked = preferences.normalizePersianHalfSpace,
                        onCheckedChange = onSetNormalizePersian,
                        index = 0,
                        count = 3,
                        tag = "switch_normalize_fa"
                    )
                }
                item(key = "zip_audio") {
                    SwitchRow(
                        icon = Icons.Outlined.FolderZip,
                        title = "صدای اصلی در فایل ZIP",
                        subtitle = "صدای ضبط‌شده را کنار متن و عکس‌ها می‌گذارد",
                        checked = preferences.includeAudioInZip,
                        onCheckedChange = onSetIncludeAudioInZip,
                        index = 1,
                        count = 3,
                        tag = "switch_zip_audio"
                    )
                }
                item(key = "dynamic_color") {
                    SwitchRow(
                        icon = Icons.Outlined.Palette,
                        title = "رنگ‌های هماهنگ با تصویر زمینه",
                        subtitle = "در اندروید ۱۲ و بالاتر",
                        checked = preferences.useDynamicColor,
                        onCheckedChange = onSetDynamicColor,
                        index = 2,
                        count = 3,
                        tag = "switch_dynamic_color"
                    )
                }
            }
        }
    }

    modelToDelete?.let { status ->
        AlertDialog(
            onDismissRequest = { modelToDelete = null },
            icon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
            title = { Text("این مدل حذف شود؟") },
            text = {
                Text(
                    "${megabytesLabel(status.totalSizeBytes)} آزاد می‌شود. برای استفادهٔ دوباره باید مدل را از نو دانلود کنید."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteModel(status.descriptor.id)
                        modelToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("حذف مدل") }
            },
            dismissButton = {
                TextButton(onClick = { modelToDelete = null }) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 16.dp, top = 20.dp, bottom = 6.dp)
            .semantics { heading() }
    )
}

@Composable
private fun DownloadNotice(message: String, isError: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (isError) colors.errorContainer else colors.primaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ModelRow(
    status: InstalledModelStatus,
    isSelected: Boolean,
    download: ModelDownloadState.Downloading?,
    canDownload: Boolean,
    index: Int,
    count: Int,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit
) {
    val descriptor = status.descriptor
    val isActive = status.isInstalled && isSelected

    SegmentedListItem(
        selected = isActive,
        onClick = {
            when {
                status.isInstalled -> onSelect()
                download == null && canDownload -> onDownload()
            }
        },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright
        ),
        verticalAlignment = Alignment.CenterVertically,
        overlineContent = if (descriptor.isRecommended) {
            { Text("پیشنهادی") }
        } else {
            null
        },
        leadingContent = {
            RadioButton(selected = isActive, onClick = null, enabled = status.isInstalled)
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(descriptor.subtitleFa)
                when {
                    download != null -> DownloadProgress(download)
                    status.isInstalled -> Text(
                        "نصب‌شده · ${megabytesLabel(status.totalSizeBytes)}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    else -> Text(
                        "دانلود ${descriptor.approxSizeLabel.filter(Char::isDigit).toPersianDigits()} مگابایت",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        trailingContent = {
            when {
                download != null -> IconButton(onClick = onCancel) {
                    Icon(Icons.Outlined.Close, contentDescription = "لغو دانلود")
                }
                status.isInstalled -> IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "حذف مدل")
                }
                else -> FilledTonalIconButton(
                    onClick = onDownload,
                    enabled = canDownload,
                    modifier = Modifier.testTag("download_model_btn_${descriptor.id}")
                ) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = "دانلود مدل")
                }
            }
        },
        modifier = Modifier.testTag("model_card_${descriptor.id}")
    ) {
        Text(descriptor.name, style = MaterialTheme.typography.titleMediumEmphasized)
    }
}

@Composable
private fun DownloadProgress(download: ModelDownloadState.Downloading) {
    if (download.totalBytes > 0L) {
        LinearWavyProgressIndicator(
            progress = { download.progressFraction },
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    val file = "فایل ${download.fileIndex.toPersianDigits()} از ${download.totalFiles.toPersianDigits()}"
    val size = if (download.totalBytes > 0L) {
        " · ${megabytesLabel(download.downloadedBytes)} از ${megabytesLabel(download.totalBytes)}"
    } else {
        ""
    }
    Text(file + size, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun SettingsBlock(
    title: String,
    index: Int,
    count: Int,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceBright,
        shape = ListItemDefaults.segmentedShapes(index, count).shape,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** The whole row is the switch, not only its thumb. */
@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    count: Int,
    tag: String
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shapes = ListItemDefaults.segmentedShapes(index, count).let { it.copy(selectedShape = it.shape) },
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
            selectedContainerColor = MaterialTheme.colorScheme.surfaceBright,
            selectedContentColor = MaterialTheme.colorScheme.onSurface,
            selectedLeadingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Icon(icon, contentDescription = null) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.testTag(tag)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}
