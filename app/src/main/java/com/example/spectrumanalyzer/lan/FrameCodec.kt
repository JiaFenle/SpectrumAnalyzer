package com.example.spectrumanalyzer.lan

import com.example.spectrumanalyzer.dsp.SpectrumFrame
import java.nio.ByteBuffer

/**
 * Compact over-the-wire representation of a spectrum frame:
 *
 *   magic(4) | 256 quantized dB bytes | peakFreq(4) | peakDb(4) | rmsDb(4)
 *
 * 272 bytes per frame keeps ~15 fps well under 5 KB/s.
 */
object FrameCodec {

    const val MAGIC = 0x53504B31
    const val BAND_BINS = 256
    const val PACKET_SIZE = 4 + BAND_BINS + 12

    private const val DB_MIN = -120f
    private const val DB_MAX = 0f

    fun pack(frame: SpectrumFrame): ByteArray {
        val buf = ByteBuffer.allocate(PACKET_SIZE)
        buf.putInt(MAGIC)
        val src = frame.dbSpectrum
        val step = src.size.toFloat() / BAND_BINS
        for (b in 0 until BAND_BINS) {
            val from = (b * step).toInt().coerceIn(0, src.size - 1)
            val to = (((b + 1) * step).toInt()).coerceIn(from + 1, src.size)
            var m = Float.NEGATIVE_INFINITY
            for (i in from until to) if (src[i] > m) m = src[i]
            val q = ((m - DB_MIN) / (DB_MAX - DB_MIN) * 255f).toInt().coerceIn(0, 255)
            buf.put(q.toByte())
        }
        buf.putFloat(frame.peakFreqHz)
        buf.putFloat(frame.peakDb)
        buf.putFloat(frame.rmsDb)
        return buf.array()
    }

    fun unpack(packet: ByteArray, timestampMs: Long): SpectrumFrame? {
        if (packet.size < PACKET_SIZE) return null
        val buf = ByteBuffer.wrap(packet)
        if (buf.getInt() != MAGIC) return null
        val db = FloatArray(BAND_BINS)
        for (i in 0 until BAND_BINS) {
            val q = buf.get().toInt() and 0xFF
            db[i] = DB_MIN + q / 255f * (DB_MAX - DB_MIN)
        }
        val peakFreq = buf.getFloat()
        val peakDb = buf.getFloat()
        val rmsDb = buf.getFloat()
        return SpectrumFrame(timestampMs, db, peakFreq, peakDb, rmsDb)
    }
}
