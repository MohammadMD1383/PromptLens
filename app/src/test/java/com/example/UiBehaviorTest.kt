package com.example

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ReportEntity
import com.example.ui.PromptLensViewModel
import com.example.ui.components.dayLabel
import com.example.ui.components.toPersianDigits
import com.example.ui.screens.ReportDetailScreen
import com.example.ui.theme.PromptLensTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-xhdpi")
class UiNavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `back from settings returns home instead of closing the app`() {
        rule.onNodeWithTag("nav_tab_models").performClick()
        rule.onNodeWithTag("pref_lang_0").assertExists()

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

        rule.onNodeWithTag("nav_tab_capture_cta").assertIsDisplayed()
        assertFalse(rule.activity.isFinishing)
    }

    @Test
    fun `open page survives activity recreation`() {
        rule.onNodeWithTag("nav_tab_models").performClick()
        rule.activityRule.scenario.recreate()
        rule.onNodeWithTag("pref_lang_0").assertExists()
    }

    @Test
    fun `finish is only available once something was recorded`() {
        rule.onNodeWithTag("nav_tab_capture_cta").performClick()
        rule.onNodeWithTag("studio_finish_button").assertIsNotEnabled()

        rule.onNodeWithTag("studio_toggle_keyboard_btn").performClick()
        rule.onNodeWithTag("studio_manual_note_input").performTextInput("a note")
        rule.onNodeWithTag("studio_manual_note_send").performClick()

        rule.onNodeWithTag("studio_finish_button").assertIsEnabled()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w384dp-h832dp-xhdpi")
class ReportEditingTest {
    @get:Rule
    val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test
    fun `typing a title quickly keeps every letter and saves it`() {
        val viewModel = PromptLensViewModel(ApplicationProvider.getApplicationContext<Application>())
        runBlocking {
            viewModel.reportRepository.saveReportWithPhotos(ReportEntity(id = "r", title = "old"), emptyList())
        }
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                PromptLensTheme(dynamicColor = false) { ReportDetailScreen("r", viewModel, {}, {}) }
            }
        }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("detail_title_input").fetchSemanticsNodes().isNotEmpty()
        }

        val title = "Checkout freezes"
        val field = rule.onNodeWithTag("detail_title_input")
        field.performTextClearance()
        title.forEach { field.performTextInput(it.toString()) }

        field.assertTextEquals(title)
        rule.waitUntil(5_000) {
            runBlocking { viewModel.observeReport("r").first() }?.report?.title == title
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersianTextTest {
    @Test
    fun `digits change and other text stays`() {
        assertEquals("#۱۲ timeout", "#12 timeout".toPersianDigits())
    }

    @Test
    fun `day headings are relative, then Solar Hijri dates`() {
        val now = 1_798_110_000_000L // 24 December 2026, 11:00 UTC
        val day = 24 * 3_600_000L
        assertEquals("امروز", dayLabel(now - 1_000, now))
        assertEquals("دیروز", dayLabel(now - day, now))
        assertEquals("دوشنبه ۳۰ آذر", dayLabel(now - 3 * day, now))
    }
}
