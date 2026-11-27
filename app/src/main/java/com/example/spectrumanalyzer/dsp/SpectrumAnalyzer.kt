package com.example.spectrumanalyzer.dsp

import kotlin.math.max
import kotlin.math.sqrt

/** One processed audio frame. Thread-safe by immutability of published arrays. */
class SpectrumFrame(
    val timestampMs: Long,
    val dbSpectrum: FloatArray,   // binCount entries, dB relative to full scale
    val peakFreqHz: Float,
    val peakDb: Float,
    val rmsDb: Float,
)

/**
 * Windowed FFT analyzer: converts PCM float samples into a dB spectrum,
 * detects the dominant peak (with parabolic sub-bin interpolation) and
 * overall RMS level.
 */
class SpectrumAnalyzer(val sampleRate: Int, val fftSize: Int) {

    private val fft = Fft(fftSize)
    private val window = FloatArray(fftSize)
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)
    private val windowGain: Float

    val binCount = fftSize / 2
    val binHz = sampleRate.toFloat() / fftSize

    init {
        var sum = 0.0
        for (i in 0 until fftSize) {
            val w = 0.5 - 0.5 * kotlin.math.cos(2.0 * Math.PI * i / (fftSize - 1))
            window[i] = w.toFloat()
            sum += w
        }
        windowGain = (2.0 * sum / fftSize).toFloat()
    }

    fun process(samples: FloatArray, timestampMs: Long): SpectrumFrame {
        val n = fftSize
        val len = minOf(samples.size, n)
        for (i in 0 until len) {
            re[i] = samples[i] * window[i]
            im[i] = 0f
        }
        for (i in len until n) {
            re[i] = 0f
            im[i] = 0f
        }
        fft.transform(re, im)

        val out = FloatArray(binCount)
        var peakBin = 1
        var peakVal = Float.NEGATIVE_INFINITY
        var energy = 0.0
        val norm = windowGain * 2f / n
        for (i in 0 until binCount) {
            val mag2 = re[i].toDouble() * re[i] + im[i].toDouble() * im[i]
            energy += mag2
            val mag = sqrt(mag2).toFloat() * norm
            val db = 20f * kotlin.math.log10(max(mag, 1e-7f))
            out[i] = db
            if (i >= 2 && db > peakVal) {
                peakVal = db
                peakBin = i
            }
        }

        // Parabolic interpolation for sub-bin peak frequency
        var freq = peakBin * binHz
        if (peakBin in 1 until binCount - 1) {
            val a = out[peakBin - 1]
            val b = out[peakBin]
            val c = out[peakBin + 1]
            val denom = a - 2f * b + c
            if (denom < -1e-6f) {
                val delta = 0.5f * (a - c) / denom
                if (delta in -0.5f..0.5f) freq = (peakBin + delta) * binHz
            }
        }

        val rms = sqrt(energy / binCount).toFloat() * norm
        val rmsDb = 20f * kotlin.math.log10(max(rms, 1e-7f))
        return SpectrumFrame(timestampMs, out, freq, peakVal, rmsDb)
    }
}
