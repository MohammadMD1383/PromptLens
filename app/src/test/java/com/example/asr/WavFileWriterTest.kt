package com.example.asr

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WavFileWriterTest {
  @get:Rule val folder = TemporaryFolder()

  @Test
  fun reopeningKeepsEarlierAudio() {
    val file = folder.root.resolve("report/recording.wav")
    WavFileWriter(file, 16_000).use { it.write(shortArrayOf(1, -2, 99), 2) }
    WavFileWriter(file, 16_000).use { it.write(shortArrayOf(300), 1) }

    val wav = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    assertEquals(44 + 6, wav.capacity())
    assertEquals(36 + 6, wav.getInt(4))
    assertEquals(16_000, wav.getInt(24))
    assertEquals(6, wav.getInt(40))
    assertEquals(listOf<Short>(1, -2, 300), List(3) { wav.getShort(44 + it * 2) })
  }

  @Test
  fun leavesNoFileWithoutAudio() {
    val file = folder.root.resolve("recording.wav")
    WavFileWriter(file, 16_000).close()
    assertFalse(file.exists())
  }
}
