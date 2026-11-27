package com.example.spectrumanalyzer.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.example.spectrumanalyzer.wav.WavWriter
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * Real-time microphone capture on a background thread.
 * Fixed-size frames (default 4096 samples @ 44.1kHz, ~93ms per frame).
 *
 * onFrame is invoked on the capture thread with:
 *  - floats: PCM in [-1, 1] (consumed synchronously, do not retain)
 *  - raw:    raw 16-bit samples for WAV recording (do not retain)
 *  - timestampMs: wall clock at read time
 */
class AudioCaptureEngine(
    val sampleRate: Int = 44100,
    val frameSize: Int = 4096,
    private val onFrame: (floats: FloatArray, raw: ShortArray, timestampMs: Long) -> Unit,
) {

    @Volatile
    var isRunning = false
        private set

    @Volatile
    var fps = 0f
        private set

    private var record: AudioRecord? = null
    private var captureThread: Thread? = null
    private var wav: WavWriter? = null

    @Volatile
    private var wavActive = false

    @SuppressLint("MissingPermission")
    @Throws(IllegalStateException::class)
    fun start() {
        if (isRunning) return
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = max(minBuf * 2, frameSize * 4)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC, sampleRate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("AudioRecord 初始化失败")
        }
        record = rec
        isRunning = true
        captureThread = thread(name = "audio-capture", isDaemon = true) { loop(rec) }
    }

    private fun loop(rec: AudioRecord) {
        val buf = ShortArray(frameSize)
        val floats = FloatArray(frameSize)
        try {
            rec.startRecording()
            var frames = 0
            var lastFpsTs = System.currentTimeMillis()
            while (isRunning) {
                val read = rec.read(buf, 0, frameSize)
                if (read <= 0) continue
                val ts = System.currentTimeMillis()
                for (i in 0 until read) floats[i] = buf[i] / 32768f
                val w = wav
                if (wavActive && w != null) w.write(buf, 0, read)
                onFrame(floats, buf, ts)
                frames++
                val now = System.currentTimeMillis()
                if (now - lastFpsTs >= 1000) {
                    fps = frames * 1000f / (now - lastFpsTs)
                    frames = 0
                    lastFpsTs = now
                }
            }
        } catch (_: Exception) {
        } finally {
            try { rec.stop() } catch (_: Exception) {}
            rec.release()
        }
    }

    fun stop() {
        isRunning = false
        stopWav()
        captureThread?.join(800)
        captureThread = null
        record = null
    }

    fun startWav(file: File) {
        synchronized(this) {
            if (wav == null) wav = WavWriter(file, sampleRate)
            wavActive = true
        }
    }

    fun stopWav(): File? {
        synchronized(this) {
            wavActive = false
            val w = wav
            wav = null
            w?.close()
            return w?.file
        }
    }
}
