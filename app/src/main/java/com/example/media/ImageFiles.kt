package com.example.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/** Turns any picked, shared or captured picture into the upright JPEG that reports and exports expect. */
object ImageFiles {
    const val MAX_EDGE = 2560
    private const val JPEG_QUALITY = 92

    /**
     * Re-encodes a picture as JPEG. Exports name every attachment `.jpg`, so a PNG or HEIC copied
     * byte for byte would be mislabeled. Re-encoding also drops EXIF data such as GPS coordinates.
     */
    fun importAsJpeg(outFile: File, openStream: () -> InputStream?) {
        val bitmap = decodeUpright(openStream) ?: error("Cannot read selected image")
        writeJpeg(bitmap, outFile)
        bitmap.recycle()
    }

    fun decodeUpright(file: File): Bitmap? = decodeUpright { file.inputStream() }

    private fun decodeUpright(openStream: () -> InputStream?): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
        }
        val decoded = openStream()?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null

        val matrix = Matrix()
        val scale = MAX_EDGE.toFloat() / maxOf(decoded.width, decoded.height)
        if (scale < 1f) matrix.postScale(scale, scale)
        val orientation = runCatching {
            openStream()?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        }
        if (matrix.isIdentity) return decoded
        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (upright !== decoded) decoded.recycle()
        return upright
    }

    /** The largest power of two that keeps the long edge at or above [MAX_EDGE]. */
    internal fun sampleSizeFor(width: Int, height: Int): Int {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= MAX_EDGE) sample *= 2
        return sample
    }

    /** Writes to a temporary file first, so a failed write never leaves half a picture behind. */
    fun writeJpeg(bitmap: Bitmap, outFile: File) {
        outFile.parentFile?.mkdirs()
        val opaque = if (bitmap.hasAlpha()) {
            // JPEG has no transparency and would turn transparent areas black.
            Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(bitmap, 0f, 0f, null)
                }
            }
        } else {
            bitmap
        }
        val temp = File(outFile.parentFile, "${outFile.name}.tmp")
        try {
            val encoded = FileOutputStream(temp).use {
                opaque.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)
            }
            check(encoded && temp.renameTo(outFile)) { "Cannot write image" }
        } finally {
            temp.delete()
            if (opaque !== bitmap) opaque.recycle()
        }
    }
}
