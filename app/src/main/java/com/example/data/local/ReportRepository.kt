package com.example.data.local

import android.content.Context
import android.net.Uri
import com.example.media.ImageFiles
import com.example.media.MarkupStroke
import com.example.media.PhotoMarkup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ReportRepository(
    private val context: Context,
    private val dao: ReportDao
) {
    val allReports: Flow<List<ReportWithPhotos>> = dao.observeAllReports()

    fun observeReport(reportId: String): Flow<ReportWithPhotos?> =
        dao.observeReportById(reportId)

    suspend fun getReport(reportId: String): ReportWithPhotos? =
        dao.getReportById(reportId)

    fun createReportDir(reportId: String): File {
        val dir = File(File(context.filesDir, "reports"), reportId)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun createPhotoFile(reportId: String, tokenIndex: Int): File {
        val dir = createReportDir(reportId)
        val suffix = System.currentTimeMillis() % 10000
        return File(dir, "img_%02d_%04d.jpg".format(tokenIndex, suffix))
    }

    fun createAudioFile(reportId: String): File {
        val dir = createReportDir(reportId)
        return File(dir, "recording.wav")
    }

    suspend fun copyUriToReportPhoto(
        reportId: String,
        tokenIndex: Int,
        sourceUri: Uri
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val outFile = createPhotoFile(reportId, tokenIndex)
            ImageFiles.importAsJpeg(outFile) { context.contentResolver.openInputStream(sourceUri) }
            outFile
        }
    }

    suspend fun saveReportWithPhotos(
        report: ReportEntity,
        photos: List<CapturedPhotoEntity>
    ) {
        dao.saveReportWithPhotos(report, photos)
    }

    suspend fun editReport(reportId: String, transform: (ReportEntity) -> ReportEntity) {
        dao.editReport(reportId) { transform(it).copy(updatedAt = System.currentTimeMillis()) }
    }

    /** Leaves updatedAt alone, so finishing a report doesn't move it to the top of the list. */
    suspend fun setReportDone(reportId: String, isDone: Boolean) {
        dao.setReportDone(reportId, isDone)
    }

    suspend fun addPhotoToExistingReport(
        reportId: String,
        tokenIndex: Int,
        file: File,
        caption: String = "",
        spokenContext: String = ""
    ): CapturedPhotoEntity {
        val photo = CapturedPhotoEntity(
            id = UUID.randomUUID().toString(),
            reportId = reportId,
            tokenIndex = tokenIndex,
            filePath = file.absolutePath,
            caption = caption,
            spokenContext = spokenContext,
            capturedAtMs = CapturedPhotoEntity.NOT_IN_RECORDING
        )
        dao.upsertPhoto(photo)
        return photo
    }

    suspend fun updatePhotoCaption(photoId: String, caption: String) {
        dao.updatePhotoCaption(photoId, caption)
    }

    suspend fun deletePhoto(photo: CapturedPhotoEntity) {
        dao.deletePhotoById(photo.id)
        withContext(Dispatchers.IO) {
            runCatching { File(photo.filePath).delete() }
            photo.originalFilePath?.let { runCatching { File(it).delete() } }
        }
    }

    /** Saves the marks into a new picture and keeps the original, so they can be taken off again. */
    suspend fun saveMarkup(
        photo: CapturedPhotoEntity,
        strokes: List<MarkupStroke>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val source = ImageFiles.decodeUpright(File(photo.filePath)) ?: error("Cannot read image")
            val marked = PhotoMarkup.flatten(source, strokes)
            source.recycle()
            // A new name, because image caches key on the path.
            val outFile = File(createReportDir(photo.reportId), "img_${UUID.randomUUID()}.jpg")
            ImageFiles.writeJpeg(marked, outFile)
            marked.recycle()
            dao.updatePhotoFile(photo.id, outFile.absolutePath, photo.originalFilePath ?: photo.filePath)
            if (photo.originalFilePath != null) File(photo.filePath).delete()
        }
    }

    suspend fun removeMarkup(photo: CapturedPhotoEntity) {
        val original = photo.originalFilePath ?: return
        dao.updatePhotoFile(photo.id, original, null)
        withContext(Dispatchers.IO) { File(photo.filePath).delete() }
    }

    suspend fun deleteReport(reportId: String) {
        dao.deleteReportById(reportId)
        withContext(Dispatchers.IO) {
            val dir = File(File(context.filesDir, "reports"), reportId)
            runCatching { dir.deleteRecursively() }
        }
    }
}
