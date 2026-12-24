package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CapturedPhotoEntity
import com.example.media.MarkupStroke
import com.example.media.MarkupTool
import com.example.ui.PromptLensViewModel
import com.example.ui.UiEvent
import com.example.ui.components.PhotoMarkupEditor
import com.example.ui.components.ReportAudioPlayer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportFlowTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun screenshotFile(): File = folder.newFile("shared.png").also { file ->
        val bitmap = Bitmap.createBitmap(300, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.LTGRAY) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Runs main-thread work while waiting, since the ViewModel launches there. */
    private fun <T> await(block: suspend () -> T): T {
        var result: Result<T>? = null
        val worker = Thread { result = runCatching { runBlocking { withTimeout(15_000L) { block() } } } }
        worker.start()
        while (worker.isAlive) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(5L)
        }
        return result!!.getOrThrow()
    }

    @Test
    fun `a shared screenshot becomes a report that can be marked, restored, deleted and brought back`() {
        val file = screenshotFile()
        val uri = Uri.parse("content://other.app/shot")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { file.inputStream() }
        val viewModel = PromptLensViewModel(app)
        viewModel.importShared(listOf(uri), "دکمه کار نمی‌کند")

        val opened = await { viewModel.events.first() } as UiEvent.OpenReport
        val repository = viewModel.reportRepository
        val saved = await { repository.getReport(opened.reportId) }!!
        assertEquals("دکمه کار نمی‌کند [Image #1]", saved.report.transcriptWithTokens)
        val photo = saved.photos.single()

        val stroke = MarkupStroke(
            MarkupTool.BOX, Color.RED, listOf(PointF(0.1f, 0.1f), PointF(0.9f, 0.9f))
        )
        await { repository.saveMarkup(photo, listOf(stroke)) }.getOrThrow()
        val marked = await { repository.getReport(opened.reportId) }!!.photos.single()
        assertEquals(photo.filePath, marked.originalFilePath)
        assertTrue(File(marked.filePath).exists())

        await { repository.removeMarkup(marked) }
        val restored = await { repository.getReport(opened.reportId) }!!.photos.single()
        assertEquals(photo.filePath, restored.filePath)
        assertNull(restored.originalFilePath)
        assertTrue(!File(marked.filePath).exists())

        viewModel.deleteReport(opened.reportId)
        await { viewModel.reports.first { it.isEmpty() } }
        viewModel.undoDelete(opened.reportId)
        await { viewModel.reports.first { it.size == 1 } }
        // Too late to confirm a delete that was undone.
        viewModel.confirmDelete(opened.reportId)
        assertNotNull(await { repository.getReport(opened.reportId) })
    }

    @Test
    fun `an arrow drawn in the editor is saved, and undo clears it`() {
        var saved: List<MarkupStroke>? = null
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme {
                    PhotoMarkupEditor(screenshotFileOnce.path, onDismiss = {}, onSave = { saved = it })
                }
            }
        }
        compose.waitUntil(10_000L) {
            compose.onAllNodes(hasTestTag("markup_canvas")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("markup_save_button").assertIsNotEnabled()
        fun drawArrow() = compose.onNodeWithTag("markup_canvas").performTouchInput {
            swipe(Offset(width * 0.25f, height * 0.25f), Offset(width * 0.75f, height * 0.5f))
        }
        drawArrow()
        compose.onNodeWithTag("markup_undo_button").performClick()
        compose.onNodeWithTag("markup_save_button").assertIsNotEnabled()
        drawArrow()
        compose.onNodeWithTag("markup_tool_redact").performClick()
        compose.onNodeWithTag("markup_canvas").performTouchInput {
            swipe(Offset(width * 0.1f, height * 0.7f), Offset(width * 0.9f, height * 0.8f))
        }
        compose.onNodeWithTag("markup_save_button").assertIsEnabled().performClick()

        val strokes = saved!!
        assertEquals(listOf(MarkupTool.ARROW, MarkupTool.REDACT), strokes.map { it.tool })
        assertEquals(0.25f, strokes[0].start.x, 0.02f)
        assertEquals(0.75f, strokes[0].end.x, 0.02f)
        assertEquals(0.5f, strokes[0].end.y, 0.02f)
    }

    private val screenshotFileOnce by lazy { screenshotFile() }

    @Test
    fun `the player lists only photos taken during the recording`() {
        val photos = listOf(
            CapturedPhotoEntity("a", "r", 1, "/a.jpg", capturedAtMs = 12_000L),
            CapturedPhotoEntity("b", "r", 2, "/b.jpg", capturedAtMs = CapturedPhotoEntity.NOT_IN_RECORDING)
        )
        compose.setContent {
            MaterialTheme { ReportAudioPlayer("/missing.wav", photos, onError = {}) }
        }
        compose.onNodeWithTag("audio_photo_mark_1").assertExists()
        compose.onNodeWithTag("audio_photo_mark_2").assertDoesNotExist()
    }
}
