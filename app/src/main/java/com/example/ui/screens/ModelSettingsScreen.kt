package com.example.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.asr.AsrModelDescriptor
import com.example.asr.InstalledModelStatus
import com.example.asr.ModelDownloadState
import com.example.data.local.AppPreferences
import com.example.data.local.AsrLanguageMode
import com.example.data.local.TargetAgent
import com.example.ui.components.ExpressiveSegmentedPill
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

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
    modifier: Modifier = Modifier
) {
    var reporterDraft by remember(preferences.defaultReporterName) {
        mutableStateOf(preferences.defaultReporterName)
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
                top = 18.dp,
                bottom = 112.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Android Pixel Settings-style Large Header
            item(key = "title") {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "مدل و تنظیمات",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "ذخیره‌سازی کاملاً محلی روی گوشی · مدل‌های Shenava Rizeh از HuggingFace",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (downloadState is ModelDownloadState.Completed || downloadState is ModelDownloadState.Error) {
                item(key = "dl_banner") {
                    val isErr = downloadState is ModelDownloadState.Error
                    val msg = when (downloadState) {
                        is ModelDownloadState.Completed -> downloadState.message
                        is ModelDownloadState.Error -> downloadState.message
                        else -> ""
                    }
                    Surface(
                        color = if (isErr) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isErr) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // Section label
            item(key = "models_label") {
                Text(
                    text = "مدل‌های گفتار به متن (Shenava Rizeh / TinyASR)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 6.dp, top = 6.dp)
                )
            }

            items(installedModels, key = { it.descriptor.id }) { status ->
                val isSelected = preferences.selectedModelId == status.descriptor.id
                val activeDownload = (downloadState as? ModelDownloadState.Downloading)
                    ?.takeIf { it.modelId == status.descriptor.id }

                GoogleStyleModelCard(
                    status = status,
                    isSelected = isSelected,
                    activeDownload = activeDownload,
                    anyDownloadInProgress = downloadState is ModelDownloadState.Downloading,
                    onDownload = { onDownloadModel(status.descriptor) },
                    onCancel = onCancelDownload,
                    onDelete = { onDeleteModel(status.descriptor.id) },
                    onSelect = { onSelectModel(status.descriptor.id) }
                )
            }

            // Section 2: Agent & Language Defaults
            item(key = "agent_label") {
                Text(
                    text = "فرمت خروجی و زبان",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 6.dp, top = 8.dp)
                )
            }

            item(key = "agent_prefs") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "فرمت پیش‌فرض ایجنت",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            ExpressiveSegmentedPill(
                                items = TargetAgent.entries,
                                selectedItem = preferences.defaultAgent,
                                labelProvider = { it.displayName },
                                onSelect = onSetDefaultAgent,
                                testTagPrefix = "pref_agent"
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "زبان تشخیص گفتار",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            ExpressiveSegmentedPill(
                                items = AsrLanguageMode.entries,
                                selectedItem = preferences.defaultLanguage,
                                labelProvider = { it.shortCode },
                                onSelect = onSetDefaultLanguage,
                                testTagPrefix = "pref_lang"
                            )
                        }

                        OutlinedTextField(
                            value = reporterDraft,
                            onValueChange = {
                                reporterDraft = it
                                onSetDefaultReporter(it)
                            },
                            label = { Text("نام پیش‌فرض گزارش‌دهنده (اختیاری)") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pref_reporter_input")
                        )
                    }
                }
            }

            // Section 3: Pixel Settings Grouped Switch List
            item(key = "general_label") {
                Text(
                    text = "تنظیمات ضبط و ظاهر",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 6.dp, top = 8.dp)
                )
            }

            item(key = "toggles") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                        SettingSwitchRow(
                            title = "ضبط خودکار صدا هنگام باز شدن دوربین",
                            subtitle = "به‌محض ورود به دوربین، میکروفون فعال می‌شود",
                            checked = preferences.autoStartRecording,
                            onCheckedChange = onSetAutoStartRecording,
                            tag = "switch_auto_record"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingSwitchRow(
                            title = "اصلاح نیم‌فاصله فارسی",
                            subtitle = "تنظیم خودکار نیم‌فاصله و فاصله اطراف [Image #N]",
                            checked = preferences.normalizePersianHalfSpace,
                            onCheckedChange = onSetNormalizePersian,
                            tag = "switch_normalize_fa"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingSwitchRow(
                            title = "ضمیمه فایل WAV در خروجی ZIP",
                            subtitle = "ذخیره فایل صوتی کنار PROMPT.md و تصاویر",
                            checked = preferences.includeAudioInZip,
                            onCheckedChange = onSetIncludeAudioInZip,
                            tag = "switch_zip_audio"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingSwitchRow(
                            title = "رنگ پویا (Material You)",
                            subtitle = "هماهنگ‌سازی رنگ با تصویر زمینه اندروید ۱۲ به بالا",
                            checked = preferences.useDynamicColor,
                            onCheckedChange = onSetDynamicColor,
                            tag = "switch_dynamic_color"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GoogleStyleModelCard(
    status: InstalledModelStatus,
    isSelected: Boolean,
    activeDownload: ModelDownloadState.Downloading?,
    anyDownloadInProgress: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit
) {
    val descriptor = status.descriptor

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model_card_${descriptor.id}")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = descriptor.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = descriptor.architecture,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (status.isInstalled) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "نصب‌شده",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                } else if (descriptor.isRecommended) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "پیشنهادی",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Text(
                text = descriptor.subtitleFa,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = descriptor.huggingFaceRepo,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (status.isInstalled) formatMegabytes(status.totalSizeBytes) else descriptor.approxSizeLabel,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (status.isInstalled && status.vocabTokenCount > 0) {
                Text(
                    text = "${status.installedFilesCount} فایل ONNX · ${status.vocabTokenCount} توکن",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (activeDownload != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${activeDownload.currentFileName} (${activeDownload.fileIndex}/${activeDownload.totalFiles})",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "لغو دانلود", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (activeDownload.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { activeDownload.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                        Text(
                            text = "${formatMegabytes(activeDownload.downloadedBytes)} / ${formatMegabytes(activeDownload.totalBytes)}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (status.isInstalled) {
                        FilledTonalButton(
                            onClick = onSelect,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isSelected) "مدل فعال" else "انتخاب مدل")
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "حذف مدل",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    } else {
                        if (descriptor.isRecommended) {
                            Button(
                                onClick = onDownload,
                                enabled = !anyDownloadInProgress,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("download_model_btn_${descriptor.id}")
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("دانلود مدل (${descriptor.approxSizeLabel})")
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onDownload,
                                enabled = !anyDownloadInProgress,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("download_model_btn_${descriptor.id}")
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("دانلود مدل (${descriptor.approxSizeLabel})")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
