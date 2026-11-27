package com.example.spectrumanalyzer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.spectrumanalyzer.audio.AudioCaptureEngine
import com.example.spectrumanalyzer.dsp.SpectrumAnalyzer
import com.example.spectrumanalyzer.dsp.SpectrumFrame
import com.example.spectrumanalyzer.lan.FrameCodec
import com.example.spectrumanalyzer.lan.FrameLinkHost
import com.example.spectrumanalyzer.lan.FrameLinkSlave
import com.example.spectrumanalyzer.render.SpectrumView
import com.example.spectrumanalyzer.settings.AppSettings
import com.google.android.material.button.MaterialButton
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

/**
 * LAN screen. In host mode the device captures locally and shows a two-cell
 * grid (local + slave). In slave mode the device only captures and streams
 * compact frames to the host.
 */
class LanActivity : AppCompatActivity() {

    private enum class Mode { HOST, SLAVE }

    private var captureRate = 64000
    private val fftSize = 4096

    private lateinit var statusText: TextView
    private lateinit var btnHost: MaterialButton
    private lateinit var btnSlave: MaterialButton
    private lateinit var btnStart: MaterialButton
    private lateinit var ipRow: View
    private lateinit var etHostIp: EditText
    private lateinit var btnConnect: MaterialButton
    private lateinit var btnRescan: MaterialButton
    private lateinit var cell2: View
    private lateinit var cell1Name: TextView
    private lateinit var cell1Info: TextView
    private lateinit var cell1Peak: TextView
    private lateinit var cell1Spectrum: SpectrumView
    private lateinit var cell2Name: TextView
    private lateinit var cell2Info: TextView
    private lateinit var cell2Peak: TextView
    private lateinit var cell2Spectrum: SpectrumView

    private var mode = Mode.HOST
    private var started = false
    private var engine: AudioCaptureEngine? = null
    private var analyzer: SpectrumAnalyzer? = null
    private var host: FrameLinkHost? = null
    private var slave: FrameLinkSlave? = null

    private var deviceLabel = ""
    private var tcpPort = 8902
    private var discoveryPort = 8901

    private var remoteCount = 0
    private var remoteSampleRate = 64000
    private var remoteFrameCount = 0
    private var remoteFpsTs = 0L
    private var lastRemoteFrameAt = 0L

    private val mainHandler = Handler(Looper.getMainLooper())

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startAll()
        else Toast.makeText(this, "需要麦克风权限才能采集音频", Toast.LENGTH_LONG).show()
    }

    private val infoRunnable = object : Runnable {
        override fun run() {
            if (!started) return
            if (mode == Mode.HOST) {
                cell1Info.text = String.format(
                    Locale.US, "本地 · %.1fkHz · %.1f fps", captureRate / 1000f, engine?.fps ?: 0f
                )
                if (remoteCount > 0 && lastRemoteFrameAt > 0L &&
                    System.currentTimeMillis() - lastRemoteFrameAt > 2500
                ) {
                    cell2Info.text = "信号中断，等待数据…"
                    cell2Info.setTextColor(ContextCompat.getColor(this@LanActivity, R.color.warn))
                }
            }
            mainHandler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lan)
        bindViews()
        setupControls()
        refreshSettings()
        configureSpectrum(cell1Spectrum, captureRate.toFloat() / fftSize, fftSize / 2)
        updateUi()
    }

    override fun onResume() {
        super.onResume()
        refreshSettings()
        if (!started) updateUi()
    }

    private fun refreshSettings() {
        deviceLabel = AppSettings.deviceName(this)
        tcpPort = AppSettings.tcpPort(this)
        discoveryPort = AppSettings.discoveryPort(this)
    }

    private fun bindViews() {
        statusText = findViewById(R.id.lanStatus)
        btnHost = findViewById(R.id.btnModeHost)
        btnSlave = findViewById(R.id.btnModeSlave)
        btnStart = findViewById(R.id.btnLanStart)
        ipRow = findViewById(R.id.ipRow)
        etHostIp = findViewById(R.id.etHostIp)
        btnConnect = findViewById(R.id.btnConnect)
        btnRescan = findViewById(R.id.btnRescan)
        cell2 = findViewById(R.id.cell2)
        cell1Name = findViewById(R.id.cell1Name)
        cell1Info = findViewById(R.id.cell1Info)
        cell1Peak = findViewById(R.id.cell1Peak)
        cell1Spectrum = findViewById(R.id.cell1Spectrum)
        cell2Name = findViewById(R.id.cell2Name)
        cell2Info = findViewById(R.id.cell2Info)
        cell2Peak = findViewById(R.id.cell2Peak)
        cell2Spectrum = findViewById(R.id.cell2Spectrum)
    }

    private fun setupControls() {
        btnHost.setOnClickListener { setMode(Mode.HOST) }
        btnSlave.setOnClickListener { setMode(Mode.SLAVE) }
        btnStart.setOnClickListener {
            if (started) stopAll() else requestStart()
        }
        btnConnect.setOnClickListener {
            val ip = etHostIp.text.toString().trim()
            if (ip.isEmpty()) {
                Toast.makeText(this, "请输入主机 IP", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!started || mode != Mode.SLAVE) {
                Toast.makeText(this, "请从机模式并点击开始", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            slave?.connectTo(ip)
            Toast.makeText(this, "正在连接 $ip", Toast.LENGTH_SHORT).show()
        }
        btnRescan.setOnClickListener {
            if (!started || mode != Mode.SLAVE) {
                Toast.makeText(this, "请从机模式并点击开始", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            slave?.rediscover()
            Toast.makeText(this, "正在自动发现主机…", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startAll()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun setMode(newMode: Mode) {
        if (mode == newMode) return
        val wasStarted = started
        if (wasStarted) stopAll()
        mode = newMode
        updateUi()
        if (wasStarted) startAll()
    }

    private fun startAll() {
        if (started) return
        if (!startCapture()) return
        started = true
        if (mode == Mode.HOST) startHost() else startSlave()
        updateUi()
        mainHandler.removeCallbacks(infoRunnable)
        mainHandler.post(infoRunnable)
    }

    private fun startHost() {
        remoteCount = 0
        remoteFrameCount = 0
        lastRemoteFrameAt = 0L
        cell2Name.text = "从设备"
        cell2Info.text = "等待连接…"
        cell2Info.setTextColor(ContextCompat.getColor(this, R.color.text_dim))
        host = FrameLinkHost(
            deviceName = "主机 $deviceLabel",
            tcpPort = tcpPort,
            discoveryPort = discoveryPort,
            onConnected = { _, name, sr, fft ->
                mainHandler.post {
                    remoteCount++
                    remoteSampleRate = sr
                    remoteFrameCount = 0
                    remoteFpsTs = System.currentTimeMillis()
                    lastRemoteFrameAt = 0L
                    cell2Name.text = "从设备 · $name"
                    cell2Info.text = String.format(
                        Locale.US, "已连接 · %.1fkHz · FFT %d", sr / 1000f, fft
                    )
                    cell2Info.setTextColor(ContextCompat.getColor(this, R.color.ok))
                    val bins = FrameCodec.BAND_BINS
                    configureSpectrum(cell2Spectrum, (sr / 2f) / bins, bins)
                    updateUi()
                }
            },
            onDisconnected = {
                mainHandler.post {
                    remoteCount = (remoteCount - 1).coerceAtLeast(0)
                    if (remoteCount == 0) {
                        cell2Name.text = "从设备"
                        cell2Info.text = "等待连接…"
                        cell2Info.setTextColor(ContextCompat.getColor(this, R.color.text_dim))
                        cell2Peak.text = "峰值 —"
                        lastRemoteFrameAt = 0L
                    }
                    updateUi()
                }
            },
            onFrame = { _, frame ->
                mainHandler.post { onRemoteFrame(frame) }
            },
            onLog = { msg ->
                mainHandler.post {
                    if (msg.contains("失败") || msg.contains("异常")) {
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        ).also { it.start() }
    }

    private fun onRemoteFrame(frame: SpectrumFrame) {
        lastRemoteFrameAt = System.currentTimeMillis()
        cell2Spectrum.update(frame)
        cell2Peak.text = peakText(frame)
        remoteFrameCount++
        val elapsed = lastRemoteFrameAt - remoteFpsTs
        if (elapsed >= 1000) {
            val fps = remoteFrameCount * 1000f / elapsed
            cell2Info.text = String.format(
                Locale.US, "已连接 · %.1fkHz · %.0f fps", remoteSampleRate / 1000f, fps
            )
            cell2Info.setTextColor(ContextCompat.getColor(this, R.color.ok))
            remoteFrameCount = 0
            remoteFpsTs = lastRemoteFrameAt
        }
    }

    private fun startSlave() {
        cell1Info.text = "正在寻找主机…"
        slave = FrameLinkSlave(
            deviceName = "从设备 $deviceLabel",
            localIpProvider = { localIp() },
            onStatus = { msg -> mainHandler.post { if (started) cell1Info.text = msg } },
            tcpPort = tcpPort,
            discoveryPort = discoveryPort,
        ).also { it.start(captureRate, fftSize) }
    }

    private fun startCapture(): Boolean {
        var lastError: Exception? = null
        for (rate in intArrayOf(64000, 48000)) {
            try {
                val a = SpectrumAnalyzer(rate, fftSize)
                var e: AudioCaptureEngine? = null
                try {
                    e = AudioCaptureEngine(rate, fftSize) { samples, _, ts ->
                        val frame = a.process(samples, ts)
                        if (mode == Mode.SLAVE) slave?.send(frame)
                        mainHandler.post {
                            cell1Spectrum.update(frame)
                            cell1Peak.text = peakText(frame)
                        }
                    }
                    e.start()
                } catch (ex: Exception) {
                    e?.stop()
                    throw ex
                }
                captureRate = rate
                analyzer = a
                engine = e
                configureSpectrum(cell1Spectrum, rate.toFloat() / fftSize, fftSize / 2)
                if (rate != 64000) {
                    Toast.makeText(this, "设备不支持 64kHz 采集，已回退到 48kHz", Toast.LENGTH_LONG).show()
                }
                return true
            } catch (ex: Exception) {
                lastError = ex
            }
        }
        Toast.makeText(this, "启动失败: ${lastError?.message}", Toast.LENGTH_LONG).show()
        return false
    }

    private fun configureSpectrum(view: SpectrumView, binHz: Float, bins: Int) {
        view.binHz = binHz
        view.binCount = bins
        view.maxHz = binHz * bins
        view.floorDb = -95f
        view.rangeDb = 60f
    }

    private fun stopAll() {
        started = false
        mainHandler.removeCallbacks(infoRunnable)
        engine?.stop()
        engine = null
        analyzer = null
        host?.stop()
        host = null
        slave?.stop()
        slave = null
        remoteCount = 0
        remoteFrameCount = 0
        lastRemoteFrameAt = 0L
        cell1Info.text = "—"
        cell1Peak.text = "峰值 —"
        cell2Name.text = "从设备"
        cell2Info.text = "等待连接…"
        cell2Info.setTextColor(ContextCompat.getColor(this, R.color.text_dim))
        cell2Peak.text = "峰值 —"
        updateUi()
    }

    private fun updateUi() {
        btnStart.text = if (started) "停止" else "开始"
        btnHost.alpha = if (mode == Mode.HOST) 1f else 0.45f
        btnSlave.alpha = if (mode == Mode.SLAVE) 1f else 0.45f
        cell2.visibility = if (mode == Mode.HOST) View.VISIBLE else View.GONE
        ipRow.visibility = if (mode == Mode.SLAVE) View.VISIBLE else View.GONE
        cell1Name.text = if (mode == Mode.HOST) "本机" else "本机预览"
        statusText.text = if (mode == Mode.HOST) {
            "本机 ${deviceLabel} · ${localIp()} · 监听 :$tcpPort · 已连 ${if (started) remoteCount else 0} 台"
        } else {
            "本机 ${deviceLabel} · ${localIp()} · 从机 · 发现端口 $discoveryPort"
        }
    }

    private fun peakText(frame: SpectrumFrame): String {
        val f = if (frame.peakFreqHz >= 1000f) {
            String.format(Locale.US, "%.2fkHz", frame.peakFreqHz / 1000f)
        } else {
            String.format(Locale.US, "%.0fHz", frame.peakFreqHz)
        }
        return String.format(Locale.US, "峰值 %s · %.1f dB", f, frame.peakDb)
    }

    private fun localIp(): String {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress ?: continue
                    }
                }
            }
        } catch (_: Exception) {
        }
        return "未知"
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) stopAll()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        stopAll()
    }
}
