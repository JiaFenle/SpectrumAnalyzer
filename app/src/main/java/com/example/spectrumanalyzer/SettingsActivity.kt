package com.example.spectrumanalyzer

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.spectrumanalyzer.settings.AppSettings
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val etName = findViewById<EditText>(R.id.etDeviceName)
        val etTcp = findViewById<EditText>(R.id.etTcpPort)
        val etDiscovery = findViewById<EditText>(R.id.etDiscoveryPort)
        val spRange = findViewById<Spinner>(R.id.spRange)
        val swPeak = findViewById<SwitchMaterial>(R.id.swPeakHold)
        val btnSave = findViewById<MaterialButton>(R.id.btnSave)

        etName.setText(AppSettings.deviceName(this))
        etTcp.setText(AppSettings.tcpPort(this).toString())
        etDiscovery.setText(AppSettings.discoveryPort(this).toString())

        val adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, AppSettings.RANGE_LABELS
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spRange.adapter = adapter
        spRange.setSelection(AppSettings.rangeIndexFor(AppSettings.defaultMaxHz(this)))
        swPeak.isChecked = AppSettings.peakHoldDefault(this)

        findViewById<TextView>(R.id.tvVersion).text =
            "版本 1.3\n64 kHz 采样 · 0–32 kHz 频谱 · 局域网双机 · 数据保存"

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        btnSave.setOnClickListener {
            val name = etName.text.toString().trim()
                .ifEmpty { AppSettings.defaultDeviceName(this) }
            val tcp = etTcp.text.toString().toIntOrNull() ?: 0
            val discovery = etDiscovery.text.toString().toIntOrNull() ?: 0
            if (tcp !in 1024..65535 || discovery !in 1024..65535) {
                Toast.makeText(this, "端口需在 1024–65535 之间", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (tcp == discovery) {
                Toast.makeText(this, "两个端口不能相同", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val maxHz = AppSettings.RANGE_VALUES[spRange.selectedItemPosition]
            AppSettings.save(this, name, tcp, discovery, maxHz, swPeak.isChecked)
            Toast.makeText(this, "设置已保存", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
