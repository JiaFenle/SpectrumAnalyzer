package com.example.spectrumanalyzer.wav

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * Minimal 16-bit PCM WAV writer. Header sizes are patched on close().
 * Call write() from a single thread (the audio capture thread).
 */
class WavWriter(val file: File, private val sampleRate: Int, private val channels: Int = 1) {

    private val out = BufferedOutputStream(FileOutputStream(file), 1 shl 16)
    private var dataSize = 0L
    private var closed = false
    private var buf = ByteArray(8192)

    init {
        val bitsPerSample = 16
        val blockAlign = channels * bitsPerSample / 8
        val byteRate = sampleRate * blockAlign
        val h = java.io.ByteArrayOutputStream(44)
        fun le32(v: Int) {
            h.write(v and 0xff); h.write((v shr 8) and 0xff)
            h.write((v shr 16) and 0xff); h.write((v shr 24) and 0xff)
        }
        fun le16(v: Int) {
            h.write(v and 0xff); h.write((v shr 8) and 0xff)
        }
        h.write("RIFF".toByteArray()); le32(0)          // patched on close
        h.write("WAVE".toByteArray())
        h.write("fmt ".toByteArray()); le32(16)
        le16(1)                                         // PCM
        le16(channels)
        le32(sampleRate)
        le32(byteRate)
        le16(blockAlign)
        le16(bitsPerSample)
        h.write("data".toByteArray()); le32(0)          // patched on close
        out.write(h.toByteArray())
    }

    fun write(data: ShortArray, offset: Int, len: Int) {
        if (closed || len <= 0) return
        val need = len * 2
        if (buf.size < need) buf = ByteArray(need)
        for (i in 0 until len) {
            val v = data[offset + i].toInt()
            buf[2 * i] = (v and 0xff).toByte()
            buf[2 * i + 1] = ((v shr 8) and 0xff).toByte()
        }
        out.write(buf, 0, need)
        dataSize += need
    }

    fun close() {
        if (closed) return
        closed = true
        out.flush()
        out.close()
        RandomAccessFile(file, "rw").use { raf ->
            writeInt32(raf, 4, (36 + dataSize).toInt())
            writeInt32(raf, 40, dataSize.toInt())
        }
    }

    private fun writeInt32(raf: RandomAccessFile, pos: Long, v: Int) {
        raf.seek(pos)
        raf.write(
            byteArrayOf(
                (v and 0xff).toByte(),
                ((v shr 8) and 0xff).toByte(),
                ((v shr 16) and 0xff).toByte(),
                ((v shr 24) and 0xff).toByte(),
            )
        )
    }
}
