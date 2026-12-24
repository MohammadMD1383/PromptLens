package com.example.asr

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * Writes 16-bit mono PCM to a WAV file. An existing recording is continued, not overwritten, so
 * turning the microphone off and on again within one report keeps the earlier audio.
 */
class WavFileWriter(private val file: File, private val sampleRate: Int) : Closeable {

    companion object {
        private const val HEADER_BYTES = 44L
        private const val BYTES_PER_SAMPLE = 2
    }

    private val output: RandomAccessFile
    private var pcmBytes: Long
    private var byteBuffer = ByteArray(0)

    init {
        file.parentFile?.mkdirs()
        output = RandomAccessFile(file, "rw")
        val existingPcm = (output.length() - HEADER_BYTES).coerceAtLeast(0L)
        pcmBytes = existingPcm - existingPcm % BYTES_PER_SAMPLE
        if (pcmBytes == 0L) {
            output.setLength(0L)
            output.write(ByteArray(HEADER_BYTES.toInt()))
        } else {
            output.seek(HEADER_BYTES + pcmBytes)
        }
    }

    fun write(samples: ShortArray, count: Int) {
        val size = count * BYTES_PER_SAMPLE
        if (byteBuffer.size < size) byteBuffer = ByteArray(size)
        for (i in 0 until count) {
            val sample = samples[i].toInt()
            byteBuffer[i * 2] = sample.toByte()
            byteBuffer[i * 2 + 1] = (sample shr 8).toByte()
        }
        output.write(byteBuffer, 0, size)
        pcmBytes += size
    }

    override fun close() {
        output.use {
            if (pcmBytes > 0L) writeHeader()
        }
        if (pcmBytes == 0L) file.delete()
    }

    private fun writeHeader() {
        output.seek(0)
        output.writeBytes("RIFF")
        writeIntLE((pcmBytes + 36).toInt())
        output.writeBytes("WAVE")
        output.writeBytes("fmt ")
        writeIntLE(16)
        writeShortLE(1) // PCM
        writeShortLE(1) // mono
        writeIntLE(sampleRate)
        writeIntLE(sampleRate * BYTES_PER_SAMPLE)
        writeShortLE(BYTES_PER_SAMPLE)
        writeShortLE(BYTES_PER_SAMPLE * 8)
        output.writeBytes("data")
        writeIntLE(pcmBytes.toInt())
    }

    private fun writeIntLE(value: Int) {
        for (shift in 0..24 step 8) output.write((value shr shift) and 0xFF)
    }

    private fun writeShortLE(value: Int) {
        output.write(value and 0xFF)
        output.write((value shr 8) and 0xFF)
    }
}
