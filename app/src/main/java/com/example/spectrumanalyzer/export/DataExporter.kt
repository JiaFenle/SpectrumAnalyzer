package com.example.spectrumanalyzer.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.spectrumanalyzer.dsp.SpectrumFrame
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Rolling capture buffer (300 frames x 128 bands) shared by the analyzer and
 * the home screen so the last session can be exported as CSV at any time.
 */
object ExportBuffer {

    private const val MAX_FRAMES = 300
    private const val BANDS = 128

    @Volatile
    var sampleRate: Int = 48000
    @Volatile
    var fftSize: Int = 4096

    private val timestamps = LongArray(MAX_FRAMES)
    private val peakFreq = FloatArray(MAX_FRAMES)
    private val peakDbArr = FloatArray(MAX_FRAMES)
    private val rmsDbArr = FloatArray(MAX_FRAMES)
    private val bands = Array(MAX_FRAMES) { FloatArray(BANDS) }
    private var head = 0
    private var size = 0

    @Synchronized
    fun add(frame: SpectrumFrame) {
        val src = frame.dbSpectrum
        if (src.isEmpty()) return
        val dst = bands[head]
        val step = src.size.toFloat() / BANDS
        for (b in 0 until BANDS) {
            val from = (b * step).toInt().coerceIn(0, src.size - 1)
            val to = (((b + 1) * step).toInt()).coerceIn(from + 1, src.size)
            var m = Float.NEGATIVE_INFINITY
            for (i in from until to) if (src[i] > m) m = src[i]
            dst[b] = m
        }
        timestamps[head] = frame.timestampMs
        peakFreq[head] = frame.peakFreqHz
        peakDbArr[head] = frame.peakDb
        rmsDbArr[head] = frame.rmsDb
        head = (head + 1) % MAX_FRAMES
        if (size < MAX_FRAMES) size++
    }

    @Synchronized
    fun hasData(): Boolean = size > 0

    @Synchronized
    fun frameCount(): Int = size

    /** Writes the buffered frames in chronological order and returns the file. */
    @Synchronized
    fun exportCsv(context: Context): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
        val now = Date()
        val name = "spectrum_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now)}.csv"
        val file = File(dir, name)
        val fullBand = sampleRate / 2.0
        val start = if (size == MAX_FRAMES) head else 0
        val t0 = if (size > 0) timestamps[start] else 0L
        val frameMs = fftSize.toDouble() / sampleRate * 1000.0

        file.bufferedWriter().use { w ->
            w.write("\uFEFF") // UTF-8 BOM so Excel opens Chinese headers correctly
            w.write("# 频谱数据导出\n")
            w.write("# 生成时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now)}\n")
            w.write("# 采样率: $sampleRate Hz, 分析带宽: 0 - ${fullBand.toInt()} Hz, 频带数: $BANDS\n")
            w.write("# 帧数: $size, 每帧约 ${String.format(Locale.US, "%.1f", frameMs)} ms\n")
            w.write("timestamp_ms,time_s,peak_hz,peak_db,rms_db")
            for (b in 0 until BANDS) {
                val f = (b + 0.5) * fullBand / BANDS
                w.write(String.format(Locale.US, ",%.0fHz", f))
            }
            w.write("\n")
            for (k in 0 until size) {
                val idx = (start + k) % MAX_FRAMES
                w.write(timestamps[idx].toString())
                w.write(
                    String.format(
                        Locale.US, ",%.3f,%.1f,%.1f,%.1f",
                        (timestamps[idx] - t0) / 1000.0, peakFreq[idx], peakDbArr[idx], rmsDbArr[idx]
                    )
                )
                val row = bands[idx]
                for (b in 0 until BANDS) {
                    w.write(String.format(Locale.US, ",%.1f", row[b]))
                }
                w.write("\n")
            }
        }
        return file
    }

    /**
     * Saves the CSV so the user can find it: on Android 10+ it is also copied to
     * Downloads/SpectrumAnalyzer, otherwise it stays in the app's Music folder.
     * Returns a human-readable location.
     */
    fun saveCsv(context: Context): String {
        val file = exportCsv(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/SpectrumAnalyzer"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    return "下载/SpectrumAnalyzer/${file.name}"
                }
            } catch (_: Exception) {
                // fall through to the app-private copy
            }
        }
        return file.absolutePath
    }
}

/** Shares a generated file through the system chooser. */
object FileShare {
    fun share(context: Context, file: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享 ${file.name}"))
    }
}
