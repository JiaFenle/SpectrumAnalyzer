package com.example.spectrumanalyzer.util

/** Spectroid-like rainbow colormap: black -> blue -> cyan-green -> yellow -> red -> white. */
object ColorMap {

    private const val SIZE = 256
    private val lut = IntArray(SIZE)

    init {
        val pts = arrayOf(
            floatArrayOf(0.00f, 0f, 0f, 0f),
            floatArrayOf(0.15f, 0f, 8f, 60f),
            floatArrayOf(0.35f, 0f, 90f, 200f),
            floatArrayOf(0.55f, 20f, 200f, 120f),
            floatArrayOf(0.72f, 230f, 220f, 40f),
            floatArrayOf(0.88f, 240f, 80f, 30f),
            floatArrayOf(1.00f, 255f, 240f, 220f),
        )
        for (i in 0 until SIZE) {
            val t = i.toFloat() / (SIZE - 1)
            var k = 0
            while (k < pts.size - 2 && t > pts[k + 1][0]) k++
            val a = pts[k]
            val b = pts[k + 1]
            val f = ((t - a[0]) / (b[0] - a[0])).coerceIn(0f, 1f)
            val r = (a[1] + (b[1] - a[1]) * f).toInt().coerceIn(0, 255)
            val g = (a[2] + (b[2] - a[2]) * f).toInt().coerceIn(0, 255)
            val bl = (a[3] + (b[3] - a[3]) * f).toInt().coerceIn(0, 255)
            lut[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }
    }

    /** norm in [0,1] -> ARGB color. */
    fun color(norm: Float): Int = lut[((norm.coerceIn(0f, 1f)) * (SIZE - 1)).toInt()]

    /** Colors sampled evenly across the map, for gradient shaders. */
    fun gradientColors(samples: Int = 16): IntArray {
        val c = IntArray(samples)
        for (i in 0 until samples) c[i] = color(i.toFloat() / (samples - 1))
        return c
    }
}
