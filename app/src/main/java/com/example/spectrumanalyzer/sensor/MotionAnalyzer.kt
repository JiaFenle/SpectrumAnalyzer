package com.example.spectrumanalyzer.sensor

import kotlin.math.acos
import kotlin.math.sqrt

enum class MotionCategory { STABLE, HANDHELD, MOVING }
enum class VibSource { NONE, MECHANICAL, AIRBORNE, MIXED }

class MotionState(
    val motion: MotionCategory,
    val tiltDeg: Float,       // device tilt from horizontal (0 = lying flat)
    val accRms: Float,        // linear acceleration RMS, m/s^2
    val gyroRms: Float,       // angular rate RMS, rad/s
    val vibSource: VibSource,
)

/**
 * Fuses accelerometer + gyroscope into motion state used to annotate the
 * acoustic spectrum:
 *  - Gravity is separated with a low-pass filter; the residual (linear)
 *    acceleration measures handling / vibration energy.
 *  - STABLE  = device resting on a surface (spectrum readings trustworthy)
 *  - HANDHELD = held but relatively still
 *  - MOVING  = significant translational or rotational motion
 *  - Vibration-source discrimination compares mechanical vibration energy
 *    (accelerometer) against airborne acoustic energy (microphone RMS).
 */
class MotionAnalyzer {

    private var gx = 0f; private var gy = 0f; private var gz = 0f
    private var hasGravity = false
    private var accRmsEma = 0f
    private var gyroRmsEma = 0f
    private var tiltEma = 0f

    @Volatile
    private var audioDb = -100f

    var lastCategory: MotionCategory = MotionCategory.HANDHELD
        private set

    fun onAccel(x: Float, y: Float, z: Float) {
        if (!hasGravity) {
            gx = x; gy = y; gz = z
            hasGravity = true
        }
        val a = 0.06f
        gx += a * (x - gx)
        gy += a * (y - gy)
        gz += a * (z - gz)
        val lx = x - gx
        val ly = y - gy
        val lz = z - gz
        val linMag = sqrt(lx * lx + ly * ly + lz * lz)
        accRmsEma += 0.08f * (linMag - accRmsEma)

        val gm = sqrt(gx * gx + gy * gy + gz * gz)
        if (gm > 1e-3f) {
            val c = (z / gm).coerceIn(-1f, 1f)
            val tilt = Math.toDegrees(acos(c.toDouble())).toFloat()
            tiltEma += 0.1f * (tilt - tiltEma)
        }
    }

    fun onGyro(x: Float, y: Float, z: Float) {
        val m = sqrt(x * x + y * y + z * z)
        gyroRmsEma += 0.08f * (m - gyroRmsEma)
    }

    /** Feed microphone RMS dB (from main thread) for vibration-source discrimination. */
    fun setAudioRmsDb(db: Float) {
        audioDb = db
    }

    fun current(): MotionState {
        val cat = when {
            accRmsEma > 1.2f || gyroRmsEma > 0.6f -> MotionCategory.MOVING
            accRmsEma < 0.18f && gyroRmsEma < 0.06f -> MotionCategory.STABLE
            else -> MotionCategory.HANDHELD
        }
        lastCategory = cat
        val vib = when {
            accRmsEma > 0.35f && audioDb > 52f -> VibSource.MIXED
            accRmsEma > 0.35f -> VibSource.MECHANICAL
            audioDb > 55f -> VibSource.AIRBORNE
            else -> VibSource.NONE
        }
        return MotionState(cat, tiltEma, accRmsEma, gyroRmsEma, vib)
    }
}
