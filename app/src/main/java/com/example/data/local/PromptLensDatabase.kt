package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ReportEntity::class, CapturedPhotoEntity::class],
    version = 2,
    exportSchema = false
)
abstract class PromptLensDatabase : RoomDatabase() {
    abstract fun reportDao(): ReportDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reports ADD COLUMN isDone INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE captured_photos ADD COLUMN originalFilePath TEXT")
            }
        }

        @Volatile
        private var instance: PromptLensDatabase? = null

        fun getInstance(context: Context): PromptLensDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PromptLensDatabase::class.java,
                    "promptlens_local.db"
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
        }
    }
}
