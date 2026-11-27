package com.example.spectrumanalyzer.settings

import android.content.Context
import android.os.Build

/** Persisted user preferences shared by the analyzer, LAN and settings screens. */
object AppSettings {

    private const val PREFS = "spectrum_settings"

    /** 0 means "full band" (Nyquist). */
    const val RANGE_FULL = 0

    val RANGE_VALUES = intArrayOf(4000, 8000, 12000, 16000, 24000, 32000)
    val RANGE_LABELS = arrayOf("4 kHz", "8 kHz", "12 kHz", "16 kHz", "24 kHz", "全频段")

    fun rangeIndexFor(maxHz: Int): Int {
        if (maxHz == RANGE_FULL) return RANGE_VALUES.size - 1
        val idx = RANGE_VALUES.indexOf(maxHz)
        return if (idx >= 0) idx else RANGE_VALUES.size - 1
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun defaultDeviceName(): String = "设备 ${Build.MODEL}"

    fun deviceName(ctx: Context): String =
        prefs(ctx).getString("device_name", defaultDeviceName()) ?: defaultDeviceName()

    fun tcpPort(ctx: Context): Int = prefs(ctx).getInt("tcp_port", 8902)

    fun discoveryPort(ctx: Context): Int = prefs(ctx).getInt("discovery_port", 8901)

    fun defaultMaxHz(ctx: Context): Int = prefs(ctx).getInt("default_max_hz", RANGE_FULL)

    fun peakHoldDefault(ctx: Context): Boolean = prefs(ctx).getBoolean("peak_hold", true)

    fun save(
        ctx: Context,
        deviceName: String,
        tcpPort: Int,
        discoveryPort: Int,
        defaultMaxHz: Int,
        peakHold: Boolean,
    ) {
        prefs(ctx).edit()
            .putString("device_name", deviceName.trim())
            .putInt("tcp_port", tcpPort)
            .putInt("discovery_port", discoveryPort)
            .putInt("default_max_hz", defaultMaxHz)
            .putBoolean("peak_hold", peakHold)
            .apply()
    }
}
