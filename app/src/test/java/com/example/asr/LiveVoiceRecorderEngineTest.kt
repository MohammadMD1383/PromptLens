package com.example.asr

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Each spoken "word" is one audio chunk whose samples all hold the word's number. */
class LiveVoiceRecorderEngineTest {
  @get:Rule val folder = TemporaryFolder()

  private val files = InstalledSherpaModelFiles("id", "Model", "e", "d", "j", "t", true)
  private val loadGate = CountDownLatch(1)
  private val loads = AtomicInteger()
  private val openMics = AtomicInteger()
  private val heard = AtomicInteger()
  private val words = LinkedBlockingQueue<Int>()
  private val delivered = CopyOnWriteArrayList<Pair<String, Int?>>()

  private val marker by lazy { folder.root.resolve("marker") }
  private val engine by lazy {
    LiveVoiceRecorderEngine(
      onFinalSegment = { text, token -> delivered.add(text to token) },
      preloadMarker = marker,
      loadModel = {
        loads.incrementAndGet()
        loadGate.await()
        FakeModel()
      },
      openMicrophone = { FakeMic() },
    )
  }

  private inner class FakeMic : PcmSource {
    override fun start() {
      check(openMics.incrementAndGet() == 1) { "two microphones open" }
    }

    override fun read(buffer: ShortArray): Int {
      val word = words.poll(5, TimeUnit.MILLISECONDS) ?: return 0
      buffer.fill(word.toShort())
      heard.incrementAndGet()
      return buffer.size
    }

    override fun close() {
      openMics.decrementAndGet()
    }
  }

  private class FakeModel : SpeechModel {
    override fun newDecoder() =
      object : SpeechDecoder {
        override var partialText = ""

        override fun accept(samples: FloatArray, rms: Float, catchingUp: Boolean): String? {
          partialText = "$partialText w${(samples[0] * 32768).toInt()}".trim()
          return null
        }

        override fun flush() = partialText.also { partialText = "" }

        override fun close() = Unit
      }

    override fun release() = Unit
  }

  @After
  fun tearDown() {
    loadGate.countDown()
    engine.release()
  }

  private fun waitUntil(condition: () -> Boolean) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
    while (!condition()) {
      check(System.nanoTime() < deadline) { "timed out; state=${engine.state.value} delivered=$delivered" }
      Thread.sleep(2)
    }
  }

  private fun say(vararg spoken: Int) {
    val target = heard.get() + spoken.size
    spoken.forEach(words::add)
    waitUntil { heard.get() == target }
    Thread.sleep(20) // The chunk is queued right after it is read.
  }

  /** A chunk that is being read when recording stops still belongs to the old session. */
  private fun waitForMicOff() = waitUntil { openMics.get() == 0 }

  private fun start() = engine.start(VoiceCaptureMode.SHENAVA_STREAMING, files, null)

  private fun finish() = runBlocking { withTimeout(5_000) { engine.stopAndAwaitFlush() } }

  @Test
  fun recordsWhileModelLoadsAndTranscribesItAfterwards() {
    start()
    say(1, 2)
    assertTrue(engine.state.value.isListening)
    assertTrue(engine.state.value.isLoadingModel)

    loadGate.countDown()
    waitUntil { engine.state.value.partialText == "w1 w2" }
    assertFalse(engine.state.value.isLoadingModel)
    say(3)
    finish()
    assertEquals(listOf("w1 w2 w3" to null), delivered)
  }

  @Test
  fun photosTakenDuringLoadKeepTheirPlace() {
    start()
    say(1)
    assertTrue(engine.markPhotoIfBehind(1))
    say(2)
    assertTrue(engine.markPhotoIfBehind(2))
    say(3)
    engine.stop()
    waitForMicOff()
    assertTrue(engine.markPhotoIfBehind(3)) // Microphone off, speech still queued.
    loadGate.countDown()
    finish()
    assertEquals(listOf("w1" to 1, "w2" to 2, "w3" to 3), delivered)
  }

  @Test
  fun photoIsLiveOnceTranscriptCaughtUp() {
    loadGate.countDown()
    start()
    say(1)
    waitUntil { engine.state.value.partialText == "w1" }
    assertFalse(engine.markPhotoIfBehind(1))
  }

  @Test
  fun restartingDuringLoadIsImmediateAndKeepsOrder() {
    start()
    say(1)
    engine.stop()
    waitForMicOff()
    start()
    say(2)
    assertTrue(engine.state.value.isListening)
    loadGate.countDown()
    finish()
    assertEquals(listOf("w1" to null, "w2" to null), delivered)
    assertEquals(1, loads.get())
  }

  @Test
  fun discardedSpeechNeverReachesTheNextReport() {
    start()
    say(1)
    engine.stop()
    waitForMicOff()
    start()
    say(2)
    engine.stopAndDiscard()
    waitForMicOff()
    start()
    say(3)
    loadGate.countDown()
    finish()
    assertEquals(listOf("w3" to null), delivered)
  }

  @Test
  fun rawRecordingDoesNotLeaveStalePhotoMarks() {
    start()
    say(1)
    engine.stop()
    waitForMicOff()
    engine.start(VoiceCaptureMode.RAW_WAV_16KHZ, files, null)
    assertTrue(engine.markPhotoIfBehind(1))
    loadGate.countDown()
    finish()
    start()
    say(2)
    finish()
    assertEquals(listOf("w1" to 1, "w2" to null), delivered)
  }

  @Test
  fun preloadedModelIsReusedAndReadyAtStart() {
    engine.preload(files)
    loadGate.countDown()
    waitUntil { loads.get() == 1 && !marker.exists() }
    waitUntil {
      start()
      !engine.state.value.isLoadingModel
    }
    finish()
    assertEquals(1, loads.get())
  }

  @Test
  fun preloadIsSkippedAfterACrashUntilARecordingSucceeds() {
    loadGate.countDown()
    marker.writeText("e|d|j|t|true")
    engine.preload(files)
    Thread.sleep(100)
    assertEquals(0, loads.get())
    start()
    finish()
    assertEquals(1, loads.get())
    assertFalse(marker.exists())
  }
}
