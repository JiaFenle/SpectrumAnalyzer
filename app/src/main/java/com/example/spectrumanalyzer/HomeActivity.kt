package com.example.spectrumanalyzer

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.spectrumanalyzer.export.ExportBuffer
import com.example.spectrumanalyzer.export.FileShare
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Today-style landing screen: hero feature card, horizontally scrolling tool
 * cards and the most recent WAV recordings.
 */
class HomeActivity : AppCompatActivity() {

    private lateinit var tvDate: TextView
    private lateinit var tvGreeting: TextView
    private lateinit var tvRecCount: TextView
    private lateinit var recordingList: LinearLayout
    private lateinit var homeScroll: ScrollView
    private lateinit var toolsHeader: View
    private lateinit var recordsHeader: View
    private lateinit var navToday: LinearLayout
    private lateinit var navTools: LinearLayout
    private lateinit var navSettings: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)

        tvDate = findViewById(R.id.tvDate)
        tvGreeting = findViewById(R.id.tvGreeting)
        tvRecCount = findViewById(R.id.tvRecCount)
        recordingList = findViewById(R.id.recordingList)
        homeScroll = findViewById(R.id.homeScroll)
        toolsHeader = findViewById(R.id.toolsHeader)
        recordsHeader = findViewById(R.id.recordsHeader)
        navToday = findViewById(R.id.navToday)
        navTools = findViewById(R.id.navTools)
        navSettings = findViewById(R.id.navSettings)

        bindHeader()
        bindActions()
        loadRecordings()
    }

    override fun onResume() {
        super.onResume()
        loadRecordings()
    }

    private fun bindHeader() {
        val now = Date()
        tvDate.text = SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(now)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when {
            hour < 6 -> "夜深了，声音依然清晰"
            hour < 12 -> "上午好，开始探索声音的世界"
            hour < 18 -> "下午好，听听身边的声音"
            else -> "晚上好，记录一段声场"
        }
        tvGreeting.text = greeting
    }

    private fun bindActions() {
        val openAnalyzer = View.OnClickListener { startActivity(Intent(this, MainActivity::class.java)) }
        findViewById<View>(R.id.heroCard).setOnClickListener(openAnalyzer)
        findViewById<View>(R.id.btnOpenAnalyzer).setOnClickListener(openAnalyzer)
        findViewById<View>(R.id.cardSpectrum).setOnClickListener(openAnalyzer)

        findViewById<View>(R.id.cardLan).setOnClickListener {
            startActivity(Intent(this, LanActivity::class.java))
        }

        findViewById<View>(R.id.cardExport).setOnClickListener { saveCsv() }

        val scrollToRecords = View.OnClickListener {
            homeScroll.post { homeScroll.smoothScrollTo(0, recordsHeader.top) }
        }
        findViewById<View>(R.id.cardRecords).setOnClickListener(scrollToRecords)

        navToday.setOnClickListener {
            setNavActive(0)
            homeScroll.smoothScrollTo(0, 0)
        }
        navTools.setOnClickListener {
            setNavActive(1)
            homeScroll.post { homeScroll.smoothScrollTo(0, toolsHeader.top) }
        }
        navSettings.setOnClickListener {
            setNavActive(2)
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        setNavActive(0)
    }

    private fun setNavActive(active: Int) {
        val items = arrayOf(navToday, navTools, navSettings)
        items.forEachIndexed { index, item ->
            val color = ContextCompat.getColor(
                this, if (index == active) R.color.accent else R.color.text_dim
            )
            for (i in 0 until item.childCount) {
                (item.getChildAt(i) as? TextView)?.setTextColor(color)
            }
        }
    }

    private fun saveCsv() {
        if (!ExportBuffer.hasData()) {
            Toast.makeText(this, "暂无数据，请先在分析页采集", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "正在保存 CSV…", Toast.LENGTH_SHORT).show()
        thread(name = "home-csv-save") {
            try {
                val location = ExportBuffer.saveCsv(this)
                runOnUiThread { Toast.makeText(this, "已保存: $location", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "保存失败: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun loadRecordings() {
        val dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        val files = dir?.listFiles { f -> f.isFile && f.name.endsWith(".wav", true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        tvRecCount.text = "${files.size} 个文件"
        recordingList.removeAllViews()
        if (files.isEmpty()) {
            val hint = TextView(this).apply {
                text = "暂无录音，进入分析页点击“录音”即可保存 WAV"
                setTextColor(ContextCompat.getColor(this@HomeActivity, R.color.text_dim))
                textSize = 12f
                setPadding(4, 14, 4, 14)
            }
            recordingList.addView(hint)
            return
        }
        files.take(6).forEach { addRecordingRow(it) }
    }

    private fun addRecordingRow(file: File) {
        val row = layoutInflater.inflate(R.layout.item_recording, recordingList, false)
        row.findViewById<TextView>(R.id.recName).text = file.name
        row.findViewById<TextView>(R.id.recMeta).text = String.format(
            Locale.US, "%s · %s",
            formatSize(file.length()),
            SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(file.lastModified()))
        )
        row.findViewById<View>(R.id.recShare).setOnClickListener {
            try {
                FileShare.share(this, file, "audio/wav")
            } catch (e: Exception) {
                Toast.makeText(this, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
        recordingList.addView(row)
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
