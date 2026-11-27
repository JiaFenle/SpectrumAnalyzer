package com.example.spectrumanalyzer.settings

import android.content.Context
import android.os.Build
import android.provider.Settings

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

    /** Human-readable device name: user setting, then system name, then model. */
    fun defaultDeviceName(ctx: Context): String {
        val systemName = try {
            Settings.Global.getString(ctx.contentResolver, Settings.Global.DEVICE_NAME)
        } catch (_: Exception) {
            null
        }
        return systemName?.takeIf { it.isNotBlank() } ?: Build.MODEL
    }

    fun deviceName(ctx: Context): String {
        val stored = prefs(ctx).getString("device_name", null)
        val legacyDefault = "设备 ${Build.MODEL}"
        return if (!stored.isNullOrBlank() && stored != legacyDefault) {
            stored
        } else {
            defaultDeviceName(ctx)
        }
    }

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
