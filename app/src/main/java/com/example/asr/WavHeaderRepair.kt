package com.example.asr

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Makes a 16 kHz mono recording playable when the app was closed before its header was written. */
object WavHeaderRepair {
    const val HEADER_BYTES = 44L
    private const val SAMPLE_RATE = 16_000
    private const val BYTES_PER_SAMPLE = 2

    fun repair(file: File) {
        if (file.length() <= HEADER_BYTES) return
        val pcmBytes = (file.length() - HEADER_BYTES).toInt()
        val header = ByteBuffer.allocate(HEADER_BYTES.toInt()).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray(Charsets.US_ASCII))
            .putInt(pcmBytes + 36)
            .put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            .putInt(16)
            .putShort(1)
            .putShort(1)
            .putInt(SAMPLE_RATE)
            .putInt(SAMPLE_RATE * BYTES_PER_SAMPLE)
            .putShort(BYTES_PER_SAMPLE.toShort())
            .putShort(16)
            .put("data".toByteArray(Charsets.US_ASCII))
            .putInt(pcmBytes)
        RandomAccessFile(file, "rw").use { it.write(header.array()) }
    }
}
