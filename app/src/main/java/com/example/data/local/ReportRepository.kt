package com.example.data.local

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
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
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: error("Cannot read selected image")
            outFile
        }
    }

    suspend fun saveReportWithPhotos(
        report: ReportEntity,
        photos: List<CapturedPhotoEntity>
    ) {
        dao.saveReportWithPhotos(report, photos)
    }

    suspend fun updateReport(report: ReportEntity) {
        dao.updateReport(report.copy(updatedAt = System.currentTimeMillis()))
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
            capturedAtMs = System.currentTimeMillis()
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
        }
    }

    suspend fun deleteReport(reportId: String) {
        dao.deleteReportById(reportId)
        withContext(Dispatchers.IO) {
            val dir = File(File(context.filesDir, "reports"), reportId)
            runCatching { dir.deleteRecursively() }
        }
    }
}
