package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ReportEntity::class, CapturedPhotoEntity::class],
    version = 1,
    exportSchema = false
)
abstract class PromptLensDatabase : RoomDatabase() {
    abstract fun reportDao(): ReportDao

    companion object {
        @Volatile
        private var instance: PromptLensDatabase? = null

        fun getInstance(context: Context): PromptLensDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PromptLensDatabase::class.java,
                    "promptlens_local.db"
                ).build().also { instance = it }
            }
        }
    }
}
