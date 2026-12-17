package com.eillance.kaigiscript.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Writes 16-bit mono PCM WAV audio and patches the RIFF/data sizes on close. */
class WavWriter(
    file: File,
    private val sampleRate: Int = 16000,
) : Closeable {

    private val raf = RandomAccessFile(file, "rw")
    private var dataBytes = 0L

    init {
        raf.setLength(0L)
        writeHeader(0L)
    }

    fun write(samples: FloatArray) {
        if (samples.isEmpty()) return
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            val clamped = s.coerceIn(-1f, 1f)
            buf.putShort((clamped * 32767f).toInt().toShort())
        }
        val bytes = buf.array()
        raf.write(bytes)
        dataBytes += bytes.size
    }

    override fun close() {
        try {
            raf.seek(0L)
            writeHeader(dataBytes)
        } finally {
            raf.close()
        }
    }

    private fun writeHeader(payloadBytes: Long) {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt((36L + payloadBytes).toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(1) // mono
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2) // byte rate
        header.putShort(2) // block align
        header.putShort(16) // bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(payloadBytes.toInt())
        raf.write(header.array())
    }
}
