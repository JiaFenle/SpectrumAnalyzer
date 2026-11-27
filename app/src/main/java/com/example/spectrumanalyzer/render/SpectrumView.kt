package com.example.spectrumanalyzer.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import com.example.spectrumanalyzer.dsp.SpectrumFrame
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Real-time spectrum line view with:
 *  - live spectrum (filled + stroked)
 *  - decaying peak-hold trace
 *  - frozen snapshot overlay for comparison
 *  - dominant peak marker with frequency / dB readout
 *
 * `maxHz` limits the displayed band so the user can zoom into low frequencies
 * (e.g. 4 kHz) or show the full Nyquist range. Values <= 0 mean "full band".
 */
class SpectrumView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var db: FloatArray? = null
    private var peakHold: FloatArray? = null
    private var frozenDb: FloatArray? = null

    var showPeakHold = true
    var floorDb = -95f
    var rangeDb = 60f

    /** Frequency spacing between adjacent entries of the supplied arrays. */
    var binHz = 44100f / 4096f

    /** Number of entries of the supplied arrays (used for full-scale). */
    var binCount = 2048

    /** Upper display limit in Hz; <= 0 means full band. */
    var maxHz = 0f

    private var peakFreqHz = 0f
    private var peakDb = -120f

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1C2630.toInt(); strokeWidth = dp(1f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF7A8B99.toInt(); textSize = sp(9f)
        typeface = android.graphics.Typeface.MONOSPACE
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1.6f); color = 0xFF35D0BA.toInt()
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; color = 0x4D35D0BA
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1.2f); color = 0xFFFFD54F.toInt()
    }
    private val frozenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1.2f); color = 0x96C9D6DF.toInt()
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1f); color = 0xFF35D0BA.toInt()
        pathEffect = DashPathEffect(floatArrayOf(dp(4f), dp(3f)), 0f)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF35D0BA.toInt() }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xC0000000.toInt() }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF35D0BA.toInt(); textSize = sp(9f); typeface = android.graphics.Typeface.MONOSPACE
    }
    private val path = Path()

    fun update(frame: SpectrumFrame) {
        db = frame.dbSpectrum
        val ph = peakHold
        if (ph == null || ph.size != frame.dbSpectrum.size) {
            peakHold = frame.dbSpectrum.copyOf()
        } else {
            for (i in ph.indices) ph[i] = max(ph[i] - 0.6f, frame.dbSpectrum[i])
        }
        peakFreqHz = frame.peakFreqHz
        peakDb = frame.peakDb
        invalidate()
    }

    fun captureFreeze() {
        frozenDb = db?.copyOf()
        invalidate()
    }

    fun clearFreeze() {
        frozenDb = null
        invalidate()
    }

    private fun effMaxHz(): Float {
        val full = binHz * binCount
        return if (maxHz > 0f) min(maxHz, full) else full
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val padL = dp(34f); val padT = dp(6f); val padR = dp(4f); val padB = dp(16f)
        val plotL = padL; val plotT = padT
        val plotR = w - padR; val plotB = h - padB
        val plotW = plotR - plotL
        val plotH = plotB - plotT
        if (plotW <= 1 || plotH <= 1) return

        val ceil = floorDb + rangeDb
        val maxHzEff = effMaxHz()

        // Horizontal dB grid every 20 dB
        var v = 0f
        while (v > floorDb - 1f) {
            if (v <= ceil) {
                val y = plotT + (ceil - v) / rangeDb * plotH
                gridPaint.color = 0xFF1C2630.toInt()
                canvas.drawLine(plotL, y, plotR, y, gridPaint)
                textPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(String.format(Locale.US, "%.0f", v), padL - dp(3f), y - dp(2f), textPaint)
                textPaint.textAlign = Paint.Align.LEFT
            }
            v -= 20f
        }

        // Vertical frequency grid, adapts to the visible span
        val step = gridStep(maxHzEff)
        var f = step
        while (f <= maxHzEff + 1f) {
            val x = plotL + f / maxHzEff * plotW
            gridPaint.color = 0xFF141C24.toInt()
            canvas.drawLine(x, plotT, x, plotB, gridPaint)
            val label = fmtAxis(f)
            canvas.drawText(label, x - labelPaint.measureText(label) / 2f, h - dp(4f), textPaint)
            f += step
        }
        canvas.drawText("Hz", plotL + dp(2f), h - dp(4f), textPaint)

        // Plot border
        gridPaint.color = 0xFF1C2630.toInt()
        canvas.drawRect(plotL, plotT, plotR, plotB, gridPaint)

        // Frozen snapshot overlay (dashed light line)
        frozenDb?.let { fz ->
            if (fz.size > 1) {
                val lastX = buildTrace(fz, plotL, plotW, plotT, plotH, ceil, maxHzEff)
                if (lastX >= 0f) canvas.drawPath(path, frozenPaint)
            }
        }

        // Live spectrum: fill + line
        val d = db
        if (d != null && d.size > 1) {
            val lastX = buildTrace(d, plotL, plotW, plotT, plotH, ceil, maxHzEff)
            if (lastX >= 0f) {
                val fillPath = Path(path)
                fillPath.lineTo(lastX, plotB)
                fillPath.lineTo(plotL, plotB)
                fillPath.close()
                canvas.drawPath(fillPath, fillPaint)
                canvas.drawPath(path, linePaint)
            }
        }

        // Peak hold trace
        if (showPeakHold) {
            peakHold?.let { ph ->
                if (ph.size > 1) {
                    val lastX = buildTrace(ph, plotL, plotW, plotT, plotH, ceil, maxHzEff)
                    if (lastX >= 0f) canvas.drawPath(path, peakPaint)
                }
            }
        }

        // Peak marker
        if (d != null && peakFreqHz > 0f && peakFreqHz <= maxHzEff) {
            val x = plotL + peakFreqHz / maxHzEff * plotW
            val yPeak = plotT + (ceil - peakDb.coerceIn(floorDb, ceil)) / rangeDb * plotH
            canvas.drawLine(x, plotT, x, plotB, markerPaint)
            canvas.drawCircle(x, yPeak, dp(2.5f), dotPaint)
            val label = "${fmtHz(peakFreqHz)}  ${String.format(Locale.US, "%.1f", peakDb)} dB"
            val tw = labelPaint.measureText(label)
            var lx = x + dp(6f)
            if (lx + tw > plotR - dp(4f)) lx = x - tw - dp(6f)
            if (lx < plotL + dp(4f)) lx = plotL + dp(4f)
            val ly = plotT + dp(4f)
            canvas.drawRoundRect(lx - dp(4f), ly - sp(9f), lx + tw + dp(4f), ly + dp(4f), dp(4f), dp(4f), pillPaint)
            canvas.drawText(label, lx, ly, labelPaint)
        }
    }

    /** Builds a trace limited to the visible band. Returns the last x or -1. */
    private fun buildTrace(
        data: FloatArray,
        plotL: Float, plotW: Float, plotT: Float, plotH: Float,
        ceil: Float, maxHzEff: Float,
    ): Float {
        path.reset()
        var started = false
        var lastX = -1f
        for (i in data.indices) {
            val freq = i * binHz
            if (freq > maxHzEff + 1e-3f) break
            val x = plotL + freq / maxHzEff * plotW
            val y = plotT + (ceil - data[i].coerceIn(floorDb, ceil)) / rangeDb * plotH
            if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
            lastX = x
        }
        return if (started) lastX else -1f
    }

    private fun gridStep(maxHz: Float): Float = when {
        maxHz <= 1000f -> 100f
        maxHz <= 2500f -> 250f
        maxHz <= 5000f -> 500f
        maxHz <= 12000f -> 1000f
        maxHz <= 24000f -> 2000f
        else -> 5000f
    }

    private fun fmtAxis(hz: Float): String {
        if (hz < 1000f) return hz.toInt().toString()
        val k = hz / 1000f
        return if (k == k.toInt().toFloat()) "${k.toInt()}k"
        else String.format(Locale.US, "%.1fk", k)
    }

    private fun fmtHz(hz: Float): String =
        if (hz >= 1000f) String.format(Locale.US, "%.2f kHz", hz / 1000f)
        else String.format(Locale.US, "%.0f Hz", hz)

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun sp(v: Float): Float = v * resources.displayMetrics.scaledDensity
}
