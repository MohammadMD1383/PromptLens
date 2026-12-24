package com.example.ui

import com.example.ui.PromptLensViewModel.Companion.insertSpokenText
import org.junit.Assert.assertEquals
import org.junit.Test

class InsertSpokenTextTest {

  @Test
  fun appendsWithoutToken() {
    assertEquals("a b", insertSpokenText("a ", "b", null))
    assertEquals("b", insertSpokenText("", "b", null))
  }

  @Test
  fun insertsBeforeToken() {
    assertEquals("see this [Image #1] ", insertSpokenText("[Image #1] ", "see this", 1))
    assertEquals("a [Image #1] b [Image #2] ", insertSpokenText("a [Image #1] [Image #2] ", "b", 2))
  }

  @Test
  fun usesNextPhotoWhenTokenWasRemoved() {
    assertEquals("a b [Image #3]", insertSpokenText("a [Image #3]", "b", 2))
    assertEquals("a b", insertSpokenText("a", "b", 2))
  }
}
