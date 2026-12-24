package com.example.asr

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/** A blocking source of 16-bit mono PCM. */
interface PcmSource {
    fun start()

    /** Blocks until samples are available. Returns the number read, or a negative error code. */
    fun read(buffer: ShortArray): Int

    fun close()
}

class MicrophoneSource private constructor(private val recorder: AudioRecord) : PcmSource {

    override fun start() = recorder.startRecording()

    override fun read(buffer: ShortArray): Int = recorder.read(buffer, 0, buffer.size)

    override fun close() {
        runCatching { recorder.stop() }
        runCatching { recorder.release() }
    }

    companion object {
        @SuppressLint("MissingPermission")
        fun open(sampleRate: Int, chunkSamples: Int): PcmSource? {
            val minBuffer = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(chunkSamples * 4)

            val sources = intArrayOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC
            )
            for (source in sources) {
                val candidate = runCatching {
                    AudioRecord(
                        source,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuffer * 2
                    )
                }.getOrNull()
                if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return MicrophoneSource(candidate)
                }
                candidate?.release()
            }
            return null
        }
    }
}
