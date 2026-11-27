package com.example.spectrumanalyzer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.spectrumanalyzer.audio.AudioCaptureEngine
import com.example.spectrumanalyzer.dsp.SpectrumAnalyzer
import com.example.spectrumanalyzer.export.ExportBuffer
import com.example.spectrumanalyzer.export.ImageExporter
import com.example.spectrumanalyzer.render.SensorWaveView
import com.example.spectrumanalyzer.render.SpectrogramView
import com.example.spectrumanalyzer.render.SpectrumView
import com.example.spectrumanalyzer.sensor.MotionAnalyzer
import com.example.spectrumanalyzer.sensor.MotionCategory
import com.example.spectrumanalyzer.sensor.VibSource
import com.example.spectrumanalyzer.settings.AppSettings
import com.google.android.material.button.MaterialButton
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private var captureRate = 64000
    private val fftSize = 4096

    private val rangeValues = AppSettings.RANGE_VALUES.map { it.toFloat() }.toFloatArray()
    private var rangeIndex = AppSettings.RANGE_VALUES.size - 1

    private lateinit var statusText: TextView
    private lateinit var badgeMotion: TextView
    private lateinit var badgeVib: TextView
    private lateinit var spectrogram: SpectrogramView
    private lateinit var spectrum: SpectrumView
    private lateinit var sensorWave: SensorWaveView
    private lateinit var btnStart: MaterialButton
    private lateinit var btnFreeze: MaterialButton
    private lateinit var btnPeakHold: MaterialButton
    private lateinit var btnWav: MaterialButton
    private lateinit var btnRange: MaterialButton
    private lateinit var btnExport: MaterialButton
    private lateinit var btnExportImage: MaterialButton
    private lateinit var tvFloor: TextView
    private lateinit var tvRange: TextView
    private lateinit var seekFloor: SeekBar
    private lateinit var seekRange: SeekBar

    private val motion = MotionAnalyzer()
    private var analyzer: SpectrumAnalyzer? = null
    private var engine: AudioCaptureEngine? = null
    private var started = false
    private var frozen = false
    private var peakHoldOn = true
    private var wavRecording = false
    private var floorProgress = 21
    private var rangeProgress = 40
    private var missingSensorToastShown = false

    private val mainHandler = Handler(Looper.getMainLooper())

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startAll()
        else Toast.makeText(this, "需要麦克风权限才能采集音频", Toast.LENGTH_LONG).show()
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    val v = event.values
                    motion.onAccel(v[0], v[1], v[2])
                    sensorWave.pushAccel(v[0], v[1], v[2])
                }
                Sensor.TYPE_GYROSCOPE -> {
                    val v = event.values
                    motion.onGyro(v[0], v[1], v[2])
                    sensorWave.pushGyro(v[0], v[1], v[2])
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val statusRunnable = object : Runnable {
        override fun run() {
            if (!started) return
            updateStatus()
            mainHandler.postDelayed(this, 250)
        }
    }

    private val sliderListener = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
            if (sb === seekFloor) floorProgress = progress
            if (sb === seekRange) rangeProgress = progress
            applySliders()
        }

        override fun onStartTrackingTouch(sb: SeekBar?) {}
        override fun onStopTrackingTouch(sb: SeekBar?) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        rangeIndex = AppSettings.rangeIndexFor(AppSettings.defaultMaxHz(this))
        peakHoldOn = AppSettings.peakHoldDefault(this)
        setupControls()
        ExportBuffer.sampleRate = captureRate
        ExportBuffer.fftSize = fftSize
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startAll()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Re-inflate layout for portrait/landscape while keeping capture running
        setContentView(R.layout.activity_main)
        bindViews()
        setupControls()
    }

    private fun bindViews() {
        statusText = findViewById(R.id.statusText)
        badgeMotion = findViewById(R.id.badgeMotion)
        badgeVib = findViewById(R.id.badgeVib)
        spectrogram = findViewById(R.id.spectrogram)
        spectrum = findViewById(R.id.spectrum)
        sensorWave = findViewById(R.id.sensorWave)
        btnStart = findViewById(R.id.btnStart)
        btnFreeze = findViewById(R.id.btnFreeze)
        btnPeakHold = findViewById(R.id.btnPeakHold)
        btnWav = findViewById(R.id.btnWav)
        btnRange = findViewById(R.id.btnRange)
        btnExport = findViewById(R.id.btnExport)
        btnExportImage = findViewById(R.id.btnExportImage)
        tvFloor = findViewById(R.id.tvFloor)
        tvRange = findViewById(R.id.tvRange)
        seekFloor = findViewById(R.id.seekFloor)
        seekRange = findViewById(R.id.seekRange)
    }

    private fun setupControls() {
        btnStart.setOnClickListener { if (started) stopAll() else startAll() }
        btnFreeze.setOnClickListener { setFrozen(!frozen) }
        btnPeakHold.setOnClickListener {
            peakHoldOn = !peakHoldOn
            spectrum.showPeakHold = peakHoldOn
            applyCurrentControlState()
        }
        btnWav.setOnClickListener {
            if (!started) {
                Toast.makeText(this, "请先开始采集", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!wavRecording) {
                val dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
                val name = "rec_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.wav"
                engine?.startWav(File(dir, name))
                wavRecording = true
                applyCurrentControlState()
                Toast.makeText(this, "录音中: $name", Toast.LENGTH_SHORT).show()
            } else {
                val f = engine?.stopWav()
                wavRecording = false
                applyCurrentControlState()
                Toast.makeText(this, "已保存: ${f?.absolutePath}", Toast.LENGTH_LONG).show()
            }
        }
        btnRange.setOnClickListener {
            rangeIndex = (rangeIndex + 1) % rangeValues.size
            applyRange()
        }
        btnExport.setOnClickListener { saveCsv() }
        btnExportImage.setOnClickListener { saveImage() }
        seekFloor.setOnSeekBarChangeListener(sliderListener)
        seekRange.setOnSeekBarChangeListener(sliderListener)
        applyCurrentControlState()
    }

    private fun applyCurrentControlState() {
        btnStart.text = getString(if (started) R.string.btn_pause else R.string.btn_start)
        btnFreeze.text = getString(if (frozen) R.string.btn_unfreeze else R.string.btn_freeze)
        btnPeakHold.text = getString(if (peakHoldOn) R.string.btn_peak else R.string.btn_peak_off)
        btnWav.text = getString(if (wavRecording) R.string.btn_wav_stop else R.string.btn_wav)
        spectrum.showPeakHold = peakHoldOn
        sensorWave.frozen = frozen
        spectrogram.frozen = frozen
        seekFloor.progress = floorProgress
        seekRange.progress = rangeProgress
        applySliders()
    }

    private fun applySliders() {
        val floor = -110f + floorProgress * 0.7f   // -110 .. -40 dB
        val range = 20f + rangeProgress            // 20 .. 100 dB
        spectrogram.floorDb = floor
        spectrogram.rangeDb = range
        spectrogram.binHz = binHz()
        spectrogram.binCount = fftSize / 2
        spectrum.floorDb = floor
        spectrum.rangeDb = range
        spectrum.binHz = binHz()
        spectrum.binCount = fftSize / 2
        tvFloor.text = String.format(Locale.US, "下限 %.0f dB", floor)
        tvRange.text = String.format(Locale.US, "动态范围 %.0f dB", range)
        applyRange()
    }

    private fun applyRange() {
        val maxHz = rangeValues[rangeIndex]
        spectrogram.maxHz = maxHz
        spectrum.maxHz = maxHz
        btnRange.text = "范围 ${AppSettings.RANGE_LABELS[rangeIndex]}"
    }

    private fun saveCsv() {
        if (!ExportBuffer.hasData()) {
            Toast.makeText(this, "暂无数据，请先开始采集", Toast.LENGTH_SHORT).show()
            return
        }
        btnExport.isEnabled = false
        thread(name = "csv-save") {
            try {
                val location = ExportBuffer.saveCsv(this)
                runOnUiThread {
                    btnExport.isEnabled = true
                    Toast.makeText(this, "已保存: $location", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    btnExport.isEnabled = true
                    Toast.makeText(this, "保存失败: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun saveImage() {
        val title = String.format(
            Locale.US, "频谱分析仪 · %.1fkHz · FFT %d", captureRate / 1000f, fftSize
        )
        val subtitle = String.format(
            Locale.US, "%s · 范围 %s",
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
            AppSettings.RANGE_LABELS[rangeIndex]
        )
        val bitmap = ImageExporter.capture(listOf(spectrogram, spectrum), title, subtitle)
        if (bitmap == null) {
            Toast.makeText(this, "暂无可导出的图像", Toast.LENGTH_SHORT).show()
            return
        }
        btnExportImage.isEnabled = false
        thread(name = "png-save") {
            try {
                val name = "spectrum_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.png"
                val location = ImageExporter.save(this, bitmap, name)
                bitmap.recycle()
                runOnUiThread {
                    btnExportImage.isEnabled = true
                    Toast.makeText(this, "已保存: $location", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                bitmap.recycle()
                runOnUiThread {
                    btnExportImage.isEnabled = true
                    Toast.makeText(this, "保存失败: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun binHz() = captureRate.toFloat() / fftSize
    private fun startAll() {
        if (started) return
        var lastError: Exception? = null
        for (rate in intArrayOf(64000, 48000)) {
            try {
                startWithRate(rate)
                if (rate != 64000) {
                    Toast.makeText(this, "设备不支持 64kHz 采集，已回退到 48kHz", Toast.LENGTH_LONG).show()
                }
                return
            } catch (ex: Exception) {
                lastError = ex
            }
        }
        Toast.makeText(this, "启动失败: ${lastError?.message}", Toast.LENGTH_LONG).show()
    }

    private fun startWithRate(rate: Int) {
        val a = SpectrumAnalyzer(rate, fftSize)
        var e: AudioCaptureEngine? = null
        try {
            e = AudioCaptureEngine(rate, fftSize) { samples, _, ts ->
                val frame = a.process(samples, ts)
                ExportBuffer.add(frame)
                mainHandler.post {
                    motion.setAudioRmsDb(frame.rmsDb)
                    if (!frozen) spectrogram.pushFrame(frame.dbSpectrum)
                    spectrum.update(frame)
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
        ExportBuffer.sampleRate = rate
        registerSensors()
        started = true
        applyCurrentControlState()
        mainHandler.post(statusRunnable)
        updateStatus()
    }

    private fun registerSensors() {
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gyr = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if ((acc == null || gyr == null) && !missingSensorToastShown) {
            missingSensorToastShown = true
            Toast.makeText(this, "设备缺少加速度计或陀螺仪，传感器增强功能受限", Toast.LENGTH_LONG).show()
        }
        acc?.let { sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_GAME) }
        gyr?.let { sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    private fun unregisterSensors() {
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sm.unregisterListener(sensorListener)
    }

    private fun stopAll() {
        if (!started) return
        started = false
        mainHandler.removeCallbacks(statusRunnable)
        unregisterSensors()
        if (wavRecording) {
            engine?.stopWav()
            wavRecording = false
        }
        engine?.stop()
        engine = null
        analyzer = null
        applyCurrentControlState()
        badgeMotion.text = getString(R.string.motion_init)
        badgeVib.text = getString(R.string.vib_init)
        badgeMotion.backgroundTintList = null
        badgeVib.backgroundTintList = null
        statusText.text = String.format(Locale.US, "%.1fkHz · FFT %d · 已暂停", captureRate / 1000f, fftSize)
    }

    private fun setFrozen(v: Boolean) {
        frozen = v
        spectrogram.frozen = v
        sensorWave.frozen = v
        if (v) spectrum.captureFreeze() else spectrum.clearFreeze()
        btnFreeze.text = getString(if (v) R.string.btn_unfreeze else R.string.btn_freeze)
    }

    private fun updateStatus() {
        val e = engine ?: return
        val ms = motion.current()
        statusText.text = String.format(
            Locale.US,
            "%.1fkHz · FFT %d · %.1f fps · 倾斜 %.0f° · |a| %.2f m/s² · ω %.2f rad/s",
            captureRate / 1000f, fftSize, e.fps, ms.tiltDeg, ms.accRms, ms.gyroRms
        )
        val (mText, mColor) = when (ms.motion) {
            MotionCategory.STABLE -> getString(R.string.motion_stable) to ContextCompat.getColor(this, R.color.ok)
            MotionCategory.HANDHELD -> getString(R.string.motion_handheld) to ContextCompat.getColor(this, R.color.info)
            MotionCategory.MOVING -> getString(R.string.motion_moving) to ContextCompat.getColor(this, R.color.warn)
        }
        badgeMotion.text = mText
        badgeMotion.backgroundTintList = ColorStateList.valueOf(0x33000000.toInt() or (mColor and 0x00FFFFFF))

        val (vText, vColor) = when (ms.vibSource) {
            VibSource.NONE -> getString(R.string.vib_none) to ContextCompat.getColor(this, R.color.text_dim)
            VibSource.MECHANICAL -> getString(R.string.vib_mech) to ContextCompat.getColor(this, R.color.warn)
            VibSource.AIRBORNE -> getString(R.string.vib_air) to ContextCompat.getColor(this, R.color.accent)
            VibSource.MIXED -> getString(R.string.vib_mixed) to ContextCompat.getColor(this, R.color.bad)
        }
        badgeVib.text = vText
        badgeVib.backgroundTintList = ColorStateList.valueOf(0x33000000.toInt() or (vColor and 0x00FFFFFF))
    }

    override fun onStop() {
        super.onStop()
        // Release the microphone so the LAN screen can capture exclusively.
        if (!isChangingConfigurations) stopAll()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        if (wavRecording) engine?.stopWav()
        engine?.stop()
        engine = null
    }
}
