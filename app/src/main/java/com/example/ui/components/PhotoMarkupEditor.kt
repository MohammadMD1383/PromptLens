package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.media.ImageFiles
import com.example.media.MarkupStroke
import com.example.media.MarkupTool
import com.example.media.PhotoMarkup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Ink colors are part of the saved picture, so they don't follow the app theme. */
private enum class InkColor(val color: Color, val labelFa: String) {
    RED(Color(0xFFE53935), "قرمز"),
    YELLOW(Color(0xFFFFD600), "زرد"),
    BLUE(Color(0xFF2979FF), "آبی")
}

private val MarkupTool.labelFa: String
    get() = when (this) {
        MarkupTool.ARROW -> "فلش"
        MarkupTool.BOX -> "کادر"
        MarkupTool.PEN -> "قلم"
        MarkupTool.REDACT -> "پوشاندن"
    }

private val MarkupTool.icon: ImageVector
    get() = when (this) {
        MarkupTool.ARROW -> Icons.Outlined.NorthEast
        MarkupTool.BOX -> Icons.Outlined.CropSquare
        MarkupTool.PEN -> Icons.Outlined.Draw
        MarkupTool.REDACT -> Icons.Outlined.VisibilityOff
    }

private sealed interface LoadedPicture {
    data object Loading : LoadedPicture
    data object Failed : LoadedPicture
    data class Ready(val bitmap: Bitmap) : LoadedPicture
}

/** Full-screen editor for pointing at the problem in a photo and covering private details. */
@Composable
fun PhotoMarkupEditor(
    photoPath: String,
    onDismiss: () -> Unit,
    onSave: (List<MarkupStroke>) -> Unit
) {
    val strokes = remember(photoPath) { mutableStateListOf<MarkupStroke>() }
    var tool by remember { mutableStateOf(MarkupTool.ARROW) }
    var ink by remember { mutableStateOf(InkColor.RED) }
    var confirmClose by remember { mutableStateOf(false) }

    val picture by produceState<LoadedPicture>(LoadedPicture.Loading, photoPath) {
        value = withContext(Dispatchers.IO) {
            runCatching { ImageFiles.decodeUpright(File(photoPath)) }.getOrNull()
                ?.let { LoadedPicture.Ready(it) } ?: LoadedPicture.Failed
        }
    }

    fun close() {
        if (strokes.isEmpty()) onDismiss() else confirmClose = true
    }

    Dialog(
        onDismissRequest = ::close,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.safeDrawingPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = ::close) {
                        Icon(Icons.Filled.Close, contentDescription = "بستن")
                    }
                    Text(
                        text = "علامت‌گذاری تصویر",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { strokes.removeAt(strokes.lastIndex) },
                        enabled = strokes.isNotEmpty(),
                        modifier = Modifier.testTag("markup_undo_button")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "برگرداندن آخرین علامت")
                    }
                    Button(
                        onClick = { onSave(strokes.toList()) },
                        enabled = strokes.isNotEmpty(),
                        modifier = Modifier.testTag("markup_save_button")
                    ) {
                        Text("ذخیره")
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when (val state = picture) {
                        LoadedPicture.Loading -> CircularProgressIndicator()
                        LoadedPicture.Failed -> Text("تصویر باز نشد")
                        is LoadedPicture.Ready -> MarkupCanvas(
                            bitmap = state.bitmap,
                            strokes = strokes,
                            tool = tool,
                            inkArgb = ink.color.toArgb(),
                            onStroke = { strokes.add(it) }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MarkupTool.entries.forEach { option ->
                        FilterChip(
                            selected = tool == option,
                            onClick = { tool = option },
                            label = { Text(option.labelFa) },
                            leadingIcon = {
                                Icon(option.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            modifier = Modifier.testTag("markup_tool_${option.name.lowercase()}")
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (tool == MarkupTool.REDACT) {
                        Text(
                            text = "بخش پوشانده‌شده در خروجی کاملاً سیاه می‌شود.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    } else {
                        InkColor.entries.forEach { option ->
                            InkSwatch(option, selected = ink == option, onSelect = { ink = option })
                        }
                    }
                }
            }
        }

        if (confirmClose) {
            AlertDialog(
                onDismissRequest = { confirmClose = false },
                title = { Text("علامت‌ها ذخیره نشده‌اند") },
                text = { Text("اگر خارج شوید، علامت‌هایی که کشیده‌اید از بین می‌روند.") },
                confirmButton = {
                    TextButton(onClick = { confirmClose = false }) { Text("ادامه ویرایش") }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text("خروج", color = MaterialTheme.colorScheme.error)
                    }
                }
            )
        }
    }
}

@Composable
private fun InkSwatch(ink: InkColor, selected: Boolean, onSelect: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .semantics { contentDescription = ink.labelFa },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(if (selected) 34.dp else 26.dp)
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                    shape = CircleShape
                )
                .padding(if (selected) 5.dp else 0.dp)
                .background(ink.color, CircleShape)
        )
    }
}

@Composable
private fun MarkupCanvas(
    bitmap: Bitmap,
    strokes: List<MarkupStroke>,
    tool: MarkupTool,
    inkArgb: Int,
    onStroke: (MarkupStroke) -> Unit
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    var active by remember { mutableStateOf<MarkupStroke?>(null) }
    val currentTool by rememberUpdatedState(tool)
    val currentInk by rememberUpdatedState(inkArgb)
    val currentOnStroke by rememberUpdatedState(onStroke)

    Canvas(
        modifier = Modifier
            .aspectRatio(bitmap.width.toFloat() / bitmap.height)
            .testTag("markup_canvas")
            .pointerInput(bitmap) {
                fun fraction(offset: Offset) = PointF(
                    (offset.x / size.width).coerceIn(0f, 1f),
                    (offset.y / size.height).coerceIn(0f, 1f)
                )
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var stroke = MarkupStroke(currentTool, currentInk, listOf(fraction(down.position)))
                    active = stroke
                    val finished = drag(down.id) { change ->
                        val point = fraction(change.position)
                        stroke = stroke.copy(
                            points = if (stroke.tool == MarkupTool.PEN) {
                                stroke.points + point
                            } else {
                                listOf(stroke.start, point)
                            }
                        )
                        active = stroke
                        change.consume()
                    }
                    active = null
                    if (finished && stroke.isVisible) currentOnStroke(stroke)
                }
            }
    ) {
        drawImage(
            image = image,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(size.width.toInt(), size.height.toInt())
        )
        drawIntoCanvas { canvas ->
            PhotoMarkup.draw(canvas.nativeCanvas, size.width, size.height, strokes + listOfNotNull(active))
        }
    }
}
