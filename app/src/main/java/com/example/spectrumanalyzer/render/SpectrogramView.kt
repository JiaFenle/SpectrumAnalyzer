package com.example.spectrumanalyzer.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.example.spectrumanalyzer.util.ColorMap
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Scrolling waterfall spectrogram. New rows enter at the top, history scrolls
 * down. Double-buffered bitmaps avoid aliasing when self-copying.
 *
 * `maxHz` limits the visible band; <= 0 means full band.
 */
class SpectrogramView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var bmpFront: Bitmap? = null
    private var bmpBack: Bitmap? = null
    private var backCanvas: Canvas? = null
    private var rowBmp: Bitmap? = null

    var frozen = false
    var floorDb = -95f
    var rangeDb = 60f
    var binHz = 44100f / 4096f
    var binCount = 2048

    /** Upper display limit in Hz; <= 0 means full band. */
    var maxHz = 0f

    private val shiftPaint = Paint()
    private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF7A8B99.toInt()
        textSize = sp(9f)
        typeface = android.graphics.Typeface.MONOSPACE
    }
    private val barPaint = Paint()
    private val bg = 0xFF0B0F14.toInt()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w <= 0 || h <= 0) return
        bmpFront?.recycle()
        bmpBack?.recycle()
        bmpFront = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(bg) }
        bmpBack = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(bg) }
        backCanvas = Canvas(bmpBack!!)
        rowBmp?.recycle()
        rowBmp = Bitmap.createBitmap(w, 1, Bitmap.Config.ARGB_8888)
    }

    /** Push one spectrum frame (one pixel row). Called on the UI thread. */
    fun pushFrame(db: FloatArray) {
        if (frozen) return
        val front = bmpFront ?: return
        val back = bmpBack ?: return
        val c = backCanvas ?: return
        val row = rowBmp ?: return
        val w = row.width
        if (db.isEmpty()) return

        c.drawBitmap(front, 0f, 1f, shiftPaint)

        val maxHzEff = effMaxHz()
        val denom = (w - 1).coerceAtLeast(1)
        val maxBin = db.size - 1
        val colors = IntArray(w)
        for (x in 0 until w) {
            val freq = x.toFloat() / denom * maxHzEff
            val bin = (freq / binHz).roundToInt().coerceIn(0, maxBin)
            val norm = ((db[bin] - floorDb) / rangeDb).coerceIn(0f, 1f)
            colors[x] = ColorMap.color(norm)
        }
        row.setPixels(colors, 0, w, 0, 0, w, 1)
        c.drawBitmap(row, 0f, 0f, shiftPaint)

        bmpFront = back
        bmpBack = front
        backCanvas = Canvas(bmpBack!!)
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val front = bmpFront ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val padL = dp(34f)
        val padT = dp(14f)
        val padR = dp(2f)
        val padB = dp(2f)
        val dstL = padL; val dstT = padT
        val dstR = w - padR; val dstB = h - padB

        // Plot area border
        barPaint.color = 0xFF1C2630.toInt()
        barPaint.style = Paint.Style.STROKE
        barPaint.strokeWidth = dp(1f)
        canvas.drawRect(dstL, dstT, dstR, dstB, barPaint)

        if (dstR - dstL > 1 && dstB - dstT > 1) {
            canvas.drawBitmap(front, null, android.graphics.RectF(dstL, dstT, dstR, dstB), drawPaint)
        }

        // Top frequency axis (linear, adaptive)
        val maxHzEff = effMaxHz()
        val step = gridStep(maxHzEff)
        var f = step
        while (f <= maxHzEff + 1f) {
            val x = dstL + f / maxHzEff * (dstR - dstL)
            val label = fmtAxis(f)
            canvas.drawText(label, x - textPaint.measureText(label) / 2f, dstT - dp(4f), textPaint)
            canvas.drawLine(x, dstT, x, dstT + dp(3f), barPaint)
            f += step
        }
        canvas.drawText("Hz", dstL + dp(2f), dstT - dp(4f), textPaint)

        // Left colorbar with dB labels
        val barL = dp(10f); val barR = dp(16f)
        val colors = ColorMap.gradientColors(16)
        val pos = FloatArray(16) { it / 15f }
        barPaint.shader = LinearGradient(barL, dstB, barL, dstT, colors, pos, Shader.TileMode.CLAMP)
        barPaint.style = Paint.Style.FILL
        canvas.drawRect(barL, dstT, barR, dstB, barPaint)
        barPaint.shader = null
        val ceil = floorDb + rangeDb
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(fmtDb(ceil), barL - dp(2f), dstT + sp(9f), textPaint)
        canvas.drawText(fmtDb((ceil + floorDb) / 2f), barL - dp(2f), (dstT + dstB) / 2f + sp(3f), textPaint)
        canvas.drawText(fmtDb(floorDb), barL - dp(2f), dstB - dp(2f), textPaint)
        textPaint.textAlign = Paint.Align.LEFT

        if (frozen) {
            textPaint.color = 0xFFFFD54F.toInt()
            canvas.drawText("已冻结", w - dp(50f), dstT + sp(11f), textPaint)
            textPaint.color = 0xFF7A8B99.toInt()
        }
    }

    private fun effMaxHz(): Float {
        val full = binHz * binCount
        return if (maxHz > 0f) min(maxHz, full) else full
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

    private fun fmtDb(v: Float): String = String.format(Locale.US, "%.0f", v)

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun sp(v: Float): Float = v * resources.displayMetrics.scaledDensity
}
