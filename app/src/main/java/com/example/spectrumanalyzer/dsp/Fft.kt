package com.example.spectrumanalyzer.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Iterative radix-2 Cooley–Tukey FFT, in-place on float arrays.
 * Zero external dependencies.
 */
class Fft(val n: Int) {

    private val cosTable = FloatArray(n / 2)
    private val sinTable = FloatArray(n / 2)

    init {
        require(n > 0 && n and (n - 1) == 0) { "FFT size must be a power of 2, got $n" }
        for (i in 0 until n / 2) {
            cosTable[i] = cos(2.0 * PI * i / n).toFloat()
            sinTable[i] = sin(2.0 * PI * i / n).toFloat()
        }
    }

    fun transform(re: FloatArray, im: FloatArray) {
        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        // Butterflies
        var size = 2
        while (size <= n) {
            val half = size shr 1
            val step = n / size
            var i = 0
            while (i < n) {
                var k = 0
                for (jj in i until i + half) {
                    val l = jj + half
                    val tre = re[l] * cosTable[k] + im[l] * sinTable[k]
                    val tim = -re[l] * sinTable[k] + im[l] * cosTable[k]
                    re[l] = re[jj] - tre
                    im[l] = im[jj] - tim
                    re[jj] += tre
                    im[jj] += tim
                    k += step
                }
                i += size
            }
            size = size shl 1
        }
    }
}
