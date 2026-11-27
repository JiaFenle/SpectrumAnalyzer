package com.example.spectrumanalyzer.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import java.util.Locale

/**
 * Six-channel strip-chart oscilloscope for accelerometer (AX/AY/AZ) and
 * gyroscope (GX/GY/GZ). Double-tap pauses/resumes; single tap clears.
 */
class SensorWaveView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private companion object {
        const val CAP = 240
        const val ACC_SCALE = 20f   // m/s^2 full scale
        const val GYR_SCALE = 5f    // rad/s full scale
        val CH_COLORS = intArrayOf(
            0xFFFF6B6B.toInt(), 0xFF6BCB77.toInt(), 0xFF4D96FF.toInt(),
            0xFFC77DFF.toInt(), 0xFFFFA94D.toInt(), 0xFF3DDC97.toInt()
        )
        val CH_NAMES = arrayOf("AX", "AY", "AZ", "GX", "GY", "GZ")
    }

    private val acc = Array(3) { FloatArray(CAP) }
    private val gyr = Array(3) { FloatArray(CAP) }
    private var headAcc = 0; private var cntAcc = 0
    private var headGyr = 0; private var cntGyr = 0

    var frozen = false

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1C2630.toInt(); strokeWidth = dp(1f) }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF28343F.toInt(); strokeWidth = dp(1f) }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.4f) }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(8f); typeface = android.graphics.Typeface.MONOSPACE
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF7A8B99.toInt(); textSize = sp(8f)
        typeface = android.graphics.Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }
    private val path = Path()

    private val tapDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                frozen = !frozen
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                cntAcc = 0; cntGyr = 0
                invalidate()
                return true
            }
        }
    )

    fun pushAccel(x: Float, y: Float, z: Float) {
        if (frozen) return
        headAcc = (headAcc + 1) % CAP
        acc[0][headAcc] = x; acc[1][headAcc] = y; acc[2][headAcc] = z
        cntAcc = minOf(cntAcc + 1, CAP)
        invalidate()
    }

    fun pushGyro(x: Float, y: Float, z: Float) {
        if (frozen) return
        headGyr = (headGyr + 1) % CAP
        gyr[0][headGyr] = x; gyr[1][headGyr] = y; gyr[2][headGyr] = z
        cntGyr = minOf(cntGyr + 1, CAP)
        invalidate()
    }

    fun clear() {
        cntAcc = 0; cntGyr = 0
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = tapDetector.onTouchEvent(event)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 10 || h < 10) return
        val rows = 6
        val rowH = h / rows
        val padL = dp(44f)
        val plotL = padL
        val plotR = w - dp(4f)
        val plotW = plotR - plotL

        for (ch in 0 until rows) {
            val isGyro = ch >= 3
            val buf = if (isGyro) gyr[ch - 3] else acc[ch]
            val head = if (isGyro) headGyr else headAcc
            val cnt = if (isGyro) cntGyr else cntAcc
            val scale = if (isGyro) GYR_SCALE else ACC_SCALE
            val top = ch * rowH
            val mid = top + rowH / 2f

            // Row separator + zero line
            gridPaint.color = 0xFF1C2630.toInt()
            canvas.drawLine(plotL, top, plotR, top, gridPaint)
            zeroPaint.color = 0xFF28343F.toInt()
            canvas.drawLine(plotL, mid, plotR, mid, zeroPaint)

            if (cnt > 1) {
                linePaint.color = CH_COLORS[ch]
                path.reset()
                val half = rowH * 0.42f
                val oldest = ((head - cnt + 1) % CAP + CAP) % CAP
                for (i in 0 until cnt) {
                    val idx = (oldest + i) % CAP
                    val vNorm = (buf[idx] / scale).coerceIn(-1f, 1f)
                    val x = plotL + i.toFloat() / (CAP - 1) * plotW
                    val y = mid - vNorm * half
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                canvas.drawPath(path, linePaint)
            }

            // Labels: channel name (colored) + current value below
            labelPaint.color = CH_COLORS[ch]
            canvas.drawText(CH_NAMES[ch], dp(6f), mid - dp(1f), labelPaint)
            val cur = if (cnt > 0) buf[head] else 0f
            labelPaint.color = 0xFF9FB1BF.toInt()
            canvas.drawText(fmtVal(cur, isGyro), dp(6f), mid + sp(9f), labelPaint)

            // Unit hint on the first row of each group
            if (ch == 0 || ch == 3) {
                unitPaint.color = 0xFF7A8B99.toInt()
                canvas.drawText(if (isGyro) "rad/s" else "m/s²", plotR - dp(2f), top + sp(9f), unitPaint)
            }
        }
    }

    private fun fmtVal(v: Float, gyro: Boolean): String =
        if (gyro) String.format(Locale.US, "%.2f", v)
        else String.format(Locale.US, "%.1f", v)

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun sp(v: Float): Float = v * resources.displayMetrics.scaledDensity
}
