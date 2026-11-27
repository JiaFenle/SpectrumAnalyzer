package com.example.spectrumanalyzer.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import java.io.File

/** Captures chart views into a PNG with a metadata header and saves it. */
object ImageExporter {

    private const val BG = 0xFF0B0F14.toInt()

    /** Must be called on the UI thread. */
    fun capture(views: List<View>, title: String, subtitle: String): Bitmap? {
        val valid = views.filter { it.width > 0 && it.height > 0 }
        if (valid.isEmpty()) return null
        val density = valid[0].resources.displayMetrics.density
        val width = valid.maxOf { it.width }
        val headerH = (58 * density).toInt()
        val totalH = headerH + valid.sumOf { it.height }
        val bmp = Bitmap.createBitmap(width, totalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(BG)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF35D0BA.toInt()
            textSize = 15f * density
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF7A8B99.toInt()
            textSize = 10f * density
        }
        canvas.drawText(title, 16f * density, 24f * density, titlePaint)
        canvas.drawText(subtitle, 16f * density, 42f * density, subPaint)

        var y = headerH
        for (view in valid) {
            canvas.save()
            canvas.translate(0f, y.toFloat())
            view.draw(canvas)
            canvas.restore()
            y += view.height
        }
        return bmp
    }

    /** Saves the bitmap and returns a human-readable location. */
    fun save(context: Context, bitmap: Bitmap, fileName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/SpectrumAnalyzer"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    return "下载/SpectrumAnalyzer/$fileName"
                }
            } catch (_: Exception) {
                // fall through to the app-private copy
            }
        }
        val dir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir,
            "SpectrumAnalyzer"
        )
        dir.mkdirs()
        val file = File(dir, fileName)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.absolutePath
    }
}
