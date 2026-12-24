package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.asr.WavHeaderRepair
import com.example.data.local.CaptureDraft
import com.example.data.local.CaptureDraftStore
import com.example.data.local.CapturedPhotoEntity
import com.example.data.local.PromptLensDatabase
import com.example.data.local.ReportEntity
import com.example.data.local.ReportWithPhotos
import com.example.data.local.TargetAgent
import com.example.export.AgentPromptFormatter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReportStorageTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `reports saved by version 1 survive the upgrade`() = runBlocking {
        val name = "upgrade-test.db"
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE `reports` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                    "`priority` TEXT NOT NULL, `targetAgent` TEXT NOT NULL, `languageMode` TEXT NOT NULL, " +
                    "`asrModelUsed` TEXT NOT NULL, `transcriptWithTokens` TEXT NOT NULL, `moduleTag` TEXT NOT NULL, " +
                    "`reporterName` TEXT NOT NULL, `audioFilePath` TEXT, `durationMs` INTEGER NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
            )
            db.execSQL(
                "CREATE TABLE `captured_photos` (`id` TEXT NOT NULL, `reportId` TEXT NOT NULL, " +
                    "`tokenIndex` INTEGER NOT NULL, `filePath` TEXT NOT NULL, `caption` TEXT NOT NULL, " +
                    "`spokenContext` TEXT NOT NULL, `capturedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`reportId`) REFERENCES `reports`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL("CREATE INDEX `index_captured_photos_reportId` ON `captured_photos` (`reportId`)")
            db.execSQL("INSERT INTO reports VALUES('r','Title','BUG','NORMAL','MARKDOWN','PERSIAN','m','text','','',NULL,5,1,2)")
            db.execSQL("INSERT INTO captured_photos VALUES('p','r',1,'/a.jpg','','',3)")
            db.version = 1
        }

        val room = Room.databaseBuilder(context, PromptLensDatabase::class.java, name)
            .addMigrations(PromptLensDatabase.MIGRATION_1_2).build()
        val saved = room.reportDao().getReportById("r")!!
        assertEquals("Title", saved.report.title)
        assertFalse(saved.report.isDone)
        assertNull(saved.photos.single().originalFilePath)

        // Two edits made from the same starting point must both stick.
        room.reportDao().editReport("r") { it.copy(title = "New") }
        room.reportDao().editReport("r") { it.copy(moduleTag = "Checkout") }
        val edited = room.reportDao().getReportById("r")!!
        assertEquals("New", edited.report.title)
        assertEquals("Checkout", edited.report.moduleTag)
        assertEquals(1, edited.photos.size)
        room.close()
    }

    @Test
    fun `an interrupted recording is found again without references to unsaved photos`() {
        val store = CaptureDraftStore(folder.root)
        assertNull(store.findLatest())
        val photo = File(folder.newFolder("r"), "img_01.jpg").apply { writeBytes(byteArrayOf(1)) }
        val draft = CaptureDraft(
            "r", "BUG", "NORMAL", "PERSIAN", "سلام [Image #1] و [Image #2]", 1500L, null,
            listOf(
                CaptureDraft.Photo("a", 1, photo.path, 700L, "سلام", ""),
                CaptureDraft.Photo("b", 2, "/missing.jpg", 900L, "", "")
            )
        )
        store.write(draft)
        val found = store.findLatest()!!
        assertEquals("سلام [Image #1] و", found.transcript)
        assertEquals(draft.photos.take(1), found.photos)

        store.delete("r")
        assertNull(store.findLatest())
        assertTrue(photo.exists())
    }

    @Test
    fun `a recording without a header becomes a valid wav`() {
        val file = folder.newFile("recording.wav").apply { writeBytes(ByteArray(44 + 3200)) }
        WavHeaderRepair.repair(file)
        val header = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(header.array(), 0, 4))
        assertEquals("WAVEfmt ", String(header.array(), 8, 8))
        assertEquals(16_000, header.getInt(24))
        assertEquals("data", String(header.array(), 36, 4))
        assertEquals(3200, header.getInt(40))
        assertEquals(44L + 3200L, file.length())
    }

    @Test
    fun `prompts give a time only for photos taken during the recording`() {
        val report = ReportEntity(id = "r", title = "T", transcriptWithTokens = "[Image #1] [Image #2] [Image #3]")
        val data = ReportWithPhotos(
            report,
            listOf(
                CapturedPhotoEntity("a", "r", 1, "/a.jpg", capturedAtMs = 12_000L),
                CapturedPhotoEntity("b", "r", 2, "/b.jpg", capturedAtMs = CapturedPhotoEntity.NOT_IN_RECORDING),
                // What earlier versions stored for a photo added later.
                CapturedPhotoEntity("c", "r", 3, "/c.jpg", capturedAtMs = 1_790_000_000_000L)
            )
        )
        val prompt = AgentPromptFormatter.formatPrompt(data, TargetAgent.CLAUDE_CODE)
        assertTrue(prompt.contains("./attachments/img_01.jpg (at 00:12) |"))
        assertTrue(prompt.contains("./attachments/img_02.jpg |"))
        assertTrue(prompt.contains("./attachments/img_03.jpg |"))
    }
}
