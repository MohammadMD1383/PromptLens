package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Badge
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ReportType
import com.example.export.AgentPromptFormatter
import com.example.export.TranscriptSegment
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PhotoScrim
import com.example.ui.theme.RecordingRed
import kotlin.math.PI
import kotlin.math.sin

val ReportType.icon: ImageVector
    get() = if (this == ReportType.BUG) Icons.Filled.BugReport else Icons.Filled.Lightbulb

/** The same shape and color marks a report's type on every page. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReportTypeBadge(type: ReportType, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val isBug = type == ReportType.BUG
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(size)
            .clip((if (isBug) MaterialShapes.Cookie9Sided else MaterialShapes.Sunny).toShape())
            .background(if (isBug) colors.tertiaryContainer else colors.primaryContainer)
            .semantics { contentDescription = type.labelFa },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = type.icon,
            contentDescription = null,
            tint = if (isBug) colors.onTertiaryContainer else colors.onPrimaryContainer,
            modifier = Modifier.size(size * 0.5f)
        )
    }
}

/** Live level meter. The bars stand still when nothing is being recorded. */
@Composable
fun ExpressiveWaveformCanvas(
    amplitude: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.outlineVariant
) {
    val level by animateFloatAsState(
        targetValue = if (isActive) amplitude.coerceIn(0.12f, 1f) else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "wave_level"
    )
    val phase = if (isActive) {
        val transition = rememberInfiniteTransition(label = "wave")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (PI * 2).toFloat(),
            animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
            label = "wave_phase"
        )
    } else {
        null
    }

    Canvas(modifier = modifier) {
        val barWidth = 4.dp.toPx()
        val step = 8.dp.toPx()
        val count = (size.width / step).toInt().coerceAtLeast(1)
        val inset = (size.width - (count * step - (step - barWidth))) / 2f
        for (i in 0 until count) {
            val envelope = sin((i + 0.5f) / count * PI).toFloat()
            val wave = phase?.let { 0.6f + 0.4f * sin(it.value + i * 0.7f) } ?: 0f
            val height = (size.height * level * envelope * wave).coerceIn(barWidth, size.height)
            drawRoundRect(
                color = if (isActive) activeColor else inactiveColor,
                topLeft = Offset(inset + i * step, (size.height - height) / 2f),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f)
            )
        }
    }
}

/**
 * The recorder's two main actions in one pill: photo on the left, microphone on the right.
 * Both buttons change shape as well as color, so their state doesn't depend on color alone.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CaptureShutterMicDock(
    isRecording: Boolean,
    isCapturing: Boolean,
    photoCount: Int,
    audioAmplitude: Float,
    onCaptureClick: () -> Unit,
    onMicToggleClick: () -> Unit,
    captureContentDesc: String,
    micContentDesc: String,
    modifier: Modifier = Modifier,
    isMicLoading: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val shutterSource = remember { MutableInteractionSource() }
    val shutterPressed by shutterSource.collectIsPressedAsState()
    val shutterCorner by animateDpAsState(
        targetValue = if (shutterPressed || isCapturing) 20.dp else 36.dp,
        animationSpec = motion.fastSpatialSpec(),
        label = "shutter_corner"
    )
    val micSource = remember { MutableInteractionSource() }
    val micPressed by micSource.collectIsPressedAsState()
    val micCorner by animateDpAsState(
        targetValue = if (micPressed || isRecording) 22.dp else 36.dp,
        animationSpec = motion.fastSpatialSpec(),
        label = "mic_corner"
    )
    val micContainer by animateColorAsState(
        targetValue = if (isRecording) RecordingRed else colors.primaryContainer,
        animationSpec = motion.defaultEffectsSpec(),
        label = "mic_container"
    )
    val halo by animateFloatAsState(
        targetValue = if (isRecording) 1f + audioAmplitude.coerceIn(0f, 1f) * 0.16f else 1f,
        animationSpec = motion.fastSpatialSpec(),
        label = "mic_halo"
    )

    // The shutter stays on the left in right-to-left layouts too, as on a physical camera.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Surface(
            color = colors.surfaceContainerHighest,
            shape = CircleShape,
            modifier = modifier
        ) {
            Row(
                modifier = Modifier.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box {
                    Surface(
                        onClick = onCaptureClick,
                        color = Color.White,
                        contentColor = Color(0xFF1B1C18),
                        shape = RoundedCornerShape(shutterCorner),
                        interactionSource = shutterSource,
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("capture_shutter_button")
                            .semantics {
                                role = Role.Button
                                contentDescription = captureContentDesc
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PhotoCamera, null, Modifier.size(30.dp))
                        }
                    }
                    if (photoCount > 0) {
                        Badge(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary,
                            modifier = Modifier.align(Alignment.TopEnd)
                        ) {
                            Text(photoCount.toPersianDigits(), Modifier.padding(horizontal = 2.dp))
                        }
                    }
                }

                Box(contentAlignment = Alignment.Center) {
                    if (isRecording) {
                        Box(
                            Modifier
                                .size(72.dp)
                                .scale(halo)
                                .background(
                                    RecordingRed.copy(alpha = 0.32f),
                                    RoundedCornerShape(micCorner)
                                )
                        )
                    }
                    Surface(
                        onClick = onMicToggleClick,
                        color = micContainer,
                        contentColor = if (isRecording) Color.White else colors.onPrimaryContainer,
                        shape = RoundedCornerShape(micCorner),
                        interactionSource = micSource,
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("studio_mic_toggle_btn")
                            .semantics {
                                role = Role.Button
                                contentDescription = micContentDesc
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isMicLoading) {
                                LoadingIndicator(
                                    color = if (isRecording) Color.White else colors.onPrimaryContainer,
                                    modifier = Modifier.size(44.dp)
                                )
                            } else {
                                Icon(
                                    if (isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                                    null,
                                    Modifier.size(30.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Transcript with each `[Image #N]` shown as a chip inside the running text, so a photo stays
 * next to the words it belongs to when lines wrap.
 */
@Composable
fun InlineTranscriptView(
    transcriptWithTokens: String,
    modifier: Modifier = Modifier,
    partialText: String = "",
    onTokenClick: ((Int) -> Unit)? = null,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    tokenContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    tokenContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE
) {
    val segments = remember(transcriptWithTokens) {
        AgentPromptFormatter.parseSegments(transcriptWithTokens)
    }
    val text = remember(segments, partialText, textColor) {
        buildAnnotatedString {
            segments.forEach { segment ->
                when (segment) {
                    is TranscriptSegment.PlainText -> append(segment.text)
                    is TranscriptSegment.ImageToken ->
                        appendInlineContent("${segment.tokenIndex}", "[Image #${segment.tokenIndex}]")
                }
            }
            if (partialText.isNotBlank()) {
                if (length > 0) append(' ')
                withStyle(SpanStyle(color = textColor.copy(alpha = 0.64f))) { append(partialText) }
            }
        }
    }
    val density = LocalDensity.current
    val chips = segments.filterIsInstance<TranscriptSegment.ImageToken>()
        .map { it.tokenIndex }
        .distinct()
        .associate { index ->
            "$index" to InlineTextContent(
                // Sized from the label in dp. Android enlarges big sp values less than small ones,
                // so a width given directly in sp would cut the label at large text sizes.
                with(density) {
                    val letterWidth = ChipTextSize.toDp() * 0.62f
                    Placeholder(
                        width = (letterWidth * "Image #$index".length + 36.dp).toSp(),
                        height = (ChipTextSize.toDp() + 13.dp).toSp(),
                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                    )
                }
            ) {
                TokenChip(
                    index = index,
                    containerColor = tokenContainerColor,
                    contentColor = tokenContentColor,
                    onClick = onTokenClick?.let { click -> { click(index) } }
                )
            }
        }

    Text(
        text = text,
        inlineContent = chips,
        style = style.copy(textDirection = TextDirection.ContentOrRtl),
        color = textColor,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth()
    )
}

private val ChipTextSize = 11.sp

@Composable
private fun TokenChip(
    index: Int,
    containerColor: Color,
    contentColor: Color,
    onClick: (() -> Unit)?
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 2.dp)
                .clip(CircleShape)
                .background(containerColor)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            onClickLabel = "نمایش تصویر",
                            role = Role.Button,
                            onClick = onClick
                        )
                    } else {
                        Modifier
                    }
                ),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Image, null, Modifier.size(14.dp), tint = contentColor)
            Text(
                text = "Image #$index",
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium,
                fontSize = ChipTextSize,
                lineHeight = 14.sp,
                maxLines = 1,
                softWrap = false,
                color = contentColor
            )
        }
    }
}

/** Number shown on a photo, matching its `[Image #N]` reference. */
@Composable
fun PhotoIndexTag(index: Int, modifier: Modifier = Modifier) {
    Surface(
        color = PhotoScrim,
        contentColor = Color.White,
        shape = CircleShape,
        modifier = modifier.padding(4.dp)
    ) {
        Text(
            text = "#$index",
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/** Material 3 connected button group for picking one of a few options. */
@Composable
fun <T> ExpressiveSegmentedPill(
    items: List<T>,
    selectedItem: T,
    labelProvider: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    iconProvider: ((T) -> ImageVector)? = null,
    /** On a bright card pass `surfaceContainer`; the default would vanish there in dark mode. */
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    testTagPrefix: String = "segment"
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        items.forEachIndexed { index, item ->
            val label = labelProvider(item)
            ToggleButton(
                checked = item == selectedItem,
                onCheckedChange = { onSelect(item) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    items.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    containerColor = containerColor,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier
                    // Longer labels get more room, so none is cut on a narrow phone.
                    .weight(6f + label.length)
                    .semantics { role = Role.RadioButton }
                    .testTag("${testTagPrefix}_$index")
            ) {
                if (iconProvider != null) {
                    Icon(iconProvider(item), null, Modifier.size(18.dp))
                    Box(Modifier.size(6.dp))
                }
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
