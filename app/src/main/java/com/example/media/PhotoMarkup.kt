package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class MarkupTool { ARROW, BOX, PEN, REDACT }

/** One drawn mark. Points are fractions of the picture (0..1), so they fit any display size. */
data class MarkupStroke(
    val tool: MarkupTool,
    val color: Int,
    val points: List<PointF>
) {
    val start: PointF get() = points.first()
    val end: PointF get() = points.last()

    /** False for an accidental tap, which would leave an invisible or stray mark. */
    val isVisible: Boolean
        get() = points.size >= 2 && points.any { hypot(it.x - start.x, it.y - start.y) > 0.012f }
}

object PhotoMarkup {

    /** Used for both the on-screen preview and the saved picture, so the two always match. */
    fun draw(canvas: Canvas, width: Float, height: Float, strokes: List<MarkupStroke>) {
        // Redactions go on last: nothing drawn later may uncover what was hidden.
        strokes.filter { it.tool != MarkupTool.REDACT }.forEach { drawStroke(canvas, width, height, it) }
        strokes.filter { it.tool == MarkupTool.REDACT }.forEach { drawStroke(canvas, width, height, it) }
    }

    fun flatten(source: Bitmap, strokes: List<MarkupStroke>): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawBitmap(source, 0f, 0f, null)
        draw(canvas, source.width.toFloat(), source.height.toFloat(), strokes)
        return result
    }

    private fun drawStroke(canvas: Canvas, width: Float, height: Float, stroke: MarkupStroke) {
        if (stroke.points.size < 2) return
        val lineWidth = maxOf(width, height) * 0.006f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke.color
            style = Paint.Style.STROKE
            strokeWidth = lineWidth
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val startX = stroke.start.x * width
        val startY = stroke.start.y * height
        val endX = stroke.end.x * width
        val endY = stroke.end.y * height

        when (stroke.tool) {
            MarkupTool.PEN -> canvas.drawPath(
                Path().apply {
                    moveTo(startX, startY)
                    stroke.points.drop(1).forEach { lineTo(it.x * width, it.y * height) }
                },
                paint
            )

            MarkupTool.BOX -> canvas.drawRect(
                minOf(startX, endX), minOf(startY, endY), maxOf(startX, endX), maxOf(startY, endY), paint
            )

            MarkupTool.ARROW -> {
                canvas.drawLine(startX, startY, endX, endY, paint)
                val angle = atan2(endY - startY, endX - startX)
                val head = minOf(lineWidth * 6f, hypot(endX - startX, endY - startY) * 0.5f)
                for (side in listOf(-HEAD_ANGLE, HEAD_ANGLE)) {
                    canvas.drawLine(
                        endX,
                        endY,
                        endX - head * cos(angle + side),
                        endY - head * sin(angle + side),
                        paint
                    )
                }
            }

            // Solid black, because blurred or pixelated text can sometimes be recovered.
            MarkupTool.REDACT -> canvas.drawRect(
                minOf(startX, endX), minOf(startY, endY), maxOf(startX, endX), maxOf(startY, endY),
                Paint().apply {
                    color = Color.BLACK
                    style = Paint.Style.FILL
                }
            )
        }
    }

    private const val HEAD_ANGLE = 0.5f
}
