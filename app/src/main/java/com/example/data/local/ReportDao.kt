package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ReportDao {
    @Transaction
    @Query("SELECT * FROM reports ORDER BY updatedAt DESC")
    fun observeAllReports(): Flow<List<ReportWithPhotos>>

    @Transaction
    @Query("SELECT * FROM reports WHERE id = :reportId LIMIT 1")
    fun observeReportById(reportId: String): Flow<ReportWithPhotos?>

    @Transaction
    @Query("SELECT * FROM reports WHERE id = :reportId LIMIT 1")
    suspend fun getReportById(reportId: String): ReportWithPhotos?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReport(report: ReportEntity)

    @Update
    suspend fun updateReport(report: ReportEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPhoto(photo: CapturedPhotoEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPhotos(photos: List<CapturedPhotoEntity>)

    @Query("UPDATE captured_photos SET caption = :caption WHERE id = :photoId")
    suspend fun updatePhotoCaption(photoId: String, caption: String)

    @Query("DELETE FROM captured_photos WHERE id = :photoId")
    suspend fun deletePhotoById(photoId: String)

    @Query("DELETE FROM reports WHERE id = :reportId")
    suspend fun deleteReportById(reportId: String)

    @Transaction
    suspend fun saveReportWithPhotos(report: ReportEntity, photos: List<CapturedPhotoEntity>) {
        upsertReport(report)
        if (photos.isNotEmpty()) {
            upsertPhotos(photos)
        }
    }
}
