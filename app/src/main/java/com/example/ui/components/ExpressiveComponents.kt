package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.export.AgentPromptFormatter
import com.example.export.TranscriptSegment
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RecorderCrimson
import com.example.ui.theme.SoftSageAccent
import kotlin.math.sin

/**
 * Minimalist Google Recorder-inspired live audio waveform.
 */
@Composable
fun ExpressiveWaveformCanvas(
    amplitude: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = SoftSageAccent,
    inactiveColor: Color = Color.White.copy(alpha = 0.25f),
    barCount: Int = 28
) {
    val smoothAmp by animateFloatAsState(
        targetValue = if (isActive) amplitude.coerceIn(0.12f, 1f) else 0.08f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "wave_amp"
    )
    val infinite = rememberInfiniteTransition(label = "wave_phase")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_shift"
    )

    Canvas(modifier = modifier) {
        val totalWidth = size.width
        val totalHeight = size.height
        val spacing = totalWidth / barCount
        val barWidth = (spacing * 0.42f).coerceIn(2.5f, 6f)
        val centerY = totalHeight / 2f
        val barColor = if (isActive) activeColor else inactiveColor

        for (i in 0 until barCount) {
            val normPos = i.toFloat() / (barCount - 1).coerceAtLeast(1)
            val envelope = sin(normPos * Math.PI).toFloat().coerceIn(0.2f, 1f)
            val wave = if (isActive) {
                (0.55f + 0.45f * sin(phase + i * 0.5f)).coerceIn(0.22f, 1f)
            } else {
                0.18f
            }
            val barHeight = (totalHeight * 0.84f * smoothAmp * envelope * wave)
                .coerceAtLeast(totalHeight * 0.14f)
            val x = i * spacing + (spacing - barWidth) / 2f
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, centerY - barHeight / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

/**
 * Pixel Camera-inspired minimalist shutter button with subtle M3 Expressive shape morph on press.
 */
@Composable
fun ExpressiveShutterButton(
    isRecording: Boolean,
    isCapturing: Boolean,
    photoCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDesc: String
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val innerCorner by animateDpAsState(
        targetValue = if (isPressed || isCapturing) 18.dp else 32.dp,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "shutter_morph"
    )
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "shutter_scale"
    )

    Box(
        modifier = modifier
            .size(78.dp)
            .testTag("capture_shutter_button")
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center
    ) {
        // Crisp Pixel Camera outer ring
        Box(
            modifier = Modifier
                .size(76.dp)
                .border(
                    width = 3.dp,
                    color = if (isRecording) Color.White else Color.White.copy(alpha = 0.65f),
                    shape = CircleShape
                )
        )

        // Clean inner tactile shutter disc
        Box(
            modifier = Modifier
                .size(62.dp)
                .scale(scale)
                .clip(RoundedCornerShape(innerCorner))
                .background(Color.White)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.PhotoCamera,
                contentDescription = null,
                tint = Color(0xFF1A1C19),
                modifier = Modifier.size(26.dp)
            )
        }

        // Subtle warm crimson recording indicator badge / count
        if (photoCount > 0) {
            Surface(
                color = RecorderCrimson,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(24.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "$photoCount",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

/**
 * Renders spoken transcript with Google Docs/Keep style inline smart chips for [Image #N].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InlineTranscriptView(
    transcriptWithTokens: String,
    partialText: String = "",
    onTokenClick: ((Int) -> Unit)? = null,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    tokenContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    tokenContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    modifier: Modifier = Modifier
) {
    val segments = remember(transcriptWithTokens) {
        AgentPromptFormatter.parseSegments(transcriptWithTokens)
    }

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        segments.forEach { segment ->
            when (segment) {
                is TranscriptSegment.PlainText -> {
                    val words = segment.text.trim()
                    if (words.isNotEmpty()) {
                        Text(
                            text = words,
                            style = MaterialTheme.typography.bodyMedium,
                            color = textColor
                        )
                    }
                }

                is TranscriptSegment.ImageToken -> {
                    Surface(
                        color = tokenContainerColor,
                        contentColor = tokenContentColor,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.then(
                            if (onTokenClick != null) {
                                Modifier.clickable { onTokenClick(segment.tokenIndex) }
                            } else {
                                Modifier
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhotoCamera,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Image #${segment.tokenIndex}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        if (partialText.isNotBlank()) {
            Text(
                text = partialText,
                style = MaterialTheme.typography.bodyMedium,
                color = textColor.copy(alpha = 0.58f)
            )
        }
    }
}

/**
 * Clean Material 3 tonal segmented pill selector (Google Settings / Calendar style).
 */
@Composable
fun <T> ExpressiveSegmentedPill(
    items: List<T>,
    selectedItem: T,
    labelProvider: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    activeContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    activeContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    inactiveContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    minHeight: Dp = 42.dp,
    testTagPrefix: String = "segment"
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { index, item ->
                val isSelected = item == selectedItem
                val bg by animateColorAsState(
                    targetValue = if (isSelected) activeContainerColor else Color.Transparent,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "seg_bg"
                )
                val fg by animateColorAsState(
                    targetValue = if (isSelected) activeContentColor else inactiveContentColor,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "seg_fg"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = minHeight)
                        .clip(RoundedCornerShape(18.dp))
                        .background(bg)
                        .clickable { onSelect(item) }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("${testTagPrefix}_$index"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labelProvider(item),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
