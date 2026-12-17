package com.derbal.magicremote.motion

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** Tunable parameters, all safe to change while running. */
data class AirMouseParams(
    /** Overall gain (0.2 … 3). */
    val sensitivity: Float = 1.0f,
    /** Extra gain for fast hand movements (0 … 2). 0 = linear. */
    val acceleration: Float = 0.6f,
    /** Angular-speed dead zone in deg/s; below this the pointer does not move. */
    val deadZoneDegPerSec: Float = 1.2f,
    /** 0 = raw, 1 = very smooth. Mapped to the 1€ filter min-cutoff. */
    val smoothing: Float = 0.5f,
    val invertX: Boolean = false,
    val invertY: Boolean = false
)

data class GyroSample(
    val wx: Float, val wy: Float, val wz: Float,       // rad/s, bias-corrected
    val yawDps: Float, val pitchDps: Float,            // after gravity projection, deg/s
    val rateHz: Int
)

enum class CalibrationResult { OK, MOVED, NO_SENSOR }

/**
 * Turns phone rotation into relative pointer deltas.
 *
 * Gyro rates are projected on the gravity vector so that "turn left/right" always means
 * yaw around the vertical axis, whatever the phone's roll — the user holds the phone
 * naturally (like a TV remote, screen up) and the pointer follows where it points.
 *
 * Runs on its own high-priority thread; the UI never touches the sensor path.
 */
class AirMouseEngine(context: Context) {

    private val sm = context.getSystemService(SensorManager::class.java)
    private val gyro: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gravitySensor: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val accel: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    val hasGyroscope: Boolean get() = gyro != null

    @Volatile var params = AirMouseParams()
    /** When true, motion is computed but not emitted (pointer "pinned"). */
    @Volatile var frozen = false

    /** Called on the sensor thread with pixel deltas. */
    @Volatile var onMotion: ((dx: Float, dy: Float) -> Unit)? = null

    private val _sample = MutableStateFlow<GyroSample?>(null)
    /** Throttled (~15 Hz) live values for the gyro test screen. */
    val sample: StateFlow<GyroSample?> = _sample.asStateFlow()

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var running = false

    // sensor-thread state
    private val g = floatArrayOf(0f, 0f, 1f)
    private var hasGravity = false
    private var bx = 0f; private var by = 0f; private var bz = 0f   // gyro bias
    private var lastTs = 0L
    private val fYaw = OneEuroFilter()
    private val fPitch = OneEuroFilter()
    private var lastPublishNs = 0L
    private var countWindowStart = 0L
    private var countInWindow = 0
    private var rateHz = 0

    // calibration
    private var calibrating = false
    private var calN = 0
    private var calSx = 0.0; private var calSy = 0.0; private var calSz = 0.0
    private var calMaxDev = 0f
    private var calEndNs = 0L
    private var calCallback: ((CalibrationResult) -> Unit)? = null

    fun start() {
        if (running || gyro == null) return
        val t = HandlerThread("smr-sensors", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        running = true
        lastTs = 0L; fYaw.reset(); fPitch.reset()
        // 200 Hz gyro, no batching (maxReportLatency = 0) for minimum latency.
        sm!!.registerListener(listener, gyro, 5_000, 0, h)
        val gs = gravitySensor ?: accel
        if (gs != null) sm.registerListener(listener, gs, 10_000, 0, h)
    }

    fun stop() {
        if (!running) return
        running = false
        sm?.unregisterListener(listener)
        thread?.quitSafely()
        thread = null; handler = null
        _sample.value = null
    }

    /** Estimate gyro bias. The phone must lie still for [durationMs]. */
    fun calibrate(durationMs: Long = 1500, onDone: (CalibrationResult) -> Unit) {
        val h = handler
        if (gyro == null) { onDone(CalibrationResult.NO_SENSOR); return }
        if (h == null) { onDone(CalibrationResult.NO_SENSOR); return }
        h.post {
            calibrating = true
            calN = 0; calSx = 0.0; calSy = 0.0; calSz = 0.0; calMaxDev = 0f
            calEndNs = System.nanoTime() + durationMs * 1_000_000
            calCallback = onDone
        }
    }

    fun setBias(x: Float, y: Float, z: Float) { handler?.post { bx = x; by = y; bz = z } ?: run { bx = x; by = y; bz = z } }
    fun bias(): FloatArray = floatArrayOf(bx, by, bz)

    private val listener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

        override fun onSensorChanged(e: SensorEvent) {
            when (e.sensor.type) {
                Sensor.TYPE_GRAVITY -> setGravity(e.values[0], e.values[1], e.values[2], 1f)
                Sensor.TYPE_ACCELEROMETER -> setGravity(e.values[0], e.values[1], e.values[2], 0.1f)
                Sensor.TYPE_GYROSCOPE -> onGyro(e)
            }
        }
    }

    private fun setGravity(x: Float, y: Float, z: Float, k: Float) {
        val n = sqrt(x * x + y * y + z * z)
        if (n < 1e-3f) return
        if (!hasGravity) { g[0] = x / n; g[1] = y / n; g[2] = z / n; hasGravity = true; return }
        g[0] += (x / n - g[0]) * k; g[1] += (y / n - g[1]) * k; g[2] += (z / n - g[2]) * k
        val m = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
        g[0] /= m; g[1] /= m; g[2] /= m
    }

    private fun onGyro(e: SensorEvent) {
        val rx = e.values[0]; val ry = e.values[1]; val rz = e.values[2]
        val ts = e.timestamp

        // sample-rate measurement
        if (countWindowStart == 0L) countWindowStart = ts
        countInWindow++
        if (ts - countWindowStart >= 1_000_000_000L) { rateHz = countInWindow; countInWindow = 0; countWindowStart = ts }

        if (calibrating) { calibrationStep(rx, ry, rz); lastTs = ts; return }

        val wx = rx - bx; val wy = ry - by; val wz = rz - bz
        val dt = if (lastTs == 0L) 0f else ((ts - lastTs) / 1e9f).coerceIn(0f, 0.05f)
        lastTs = ts
        if (dt == 0f) return

        // Yaw = rotation about the vertical axis (gravity); pitch = about the phone's
        // horizontal "right" axis (device X with its vertical component removed).
        val yaw = wx * g[0] + wy * g[1] + wz * g[2]
        var rX = 1f - g[0] * g[0]; var rY = -g[0] * g[1]; var rZ = -g[0] * g[2]
        val rn = sqrt(rX * rX + rY * rY + rZ * rZ)
        val pitch = if (rn > 0.2f) { rX /= rn; rY /= rn; rZ /= rn; wx * rX + wy * rY + wz * rZ } else wx

        val p = params
        // smoothing 0..1 → min cutoff 8 Hz .. 0.6 Hz
        val minCut = 8f - p.smoothing.coerceIn(0f, 1f) * 7.4f
        fYaw.minCutoffHz = minCut; fPitch.minCutoffHz = minCut
        var yawF = fYaw.filter(yaw, dt)
        var pitchF = fPitch.filter(pitch, dt)

        // soft dead zone on angular speed (rad/s)
        val dz = Math.toRadians(p.deadZoneDegPerSec.toDouble()).toFloat()
        val speed = sqrt(yawF * yawF + pitchF * pitchF)
        if (speed <= dz) { yawF = 0f; pitchF = 0f } else {
            val k = (speed - dz) / speed
            yawF *= k; pitchF *= k
        }

        publish(ts, wx, wy, wz, yawF, pitchF)
        if (frozen || (yawF == 0f && pitchF == 0f)) return

        // acceleration curve: faster hand → proportionally more distance
        val gain = BASE_PIXELS_PER_RAD * p.sensitivity * (1f + p.acceleration * min(speed, 4f) * 0.5f)
        var dx = -yawF * dt * gain
        var dy = -pitchF * dt * gain
        if (p.invertX) dx = -dx
        if (p.invertY) dy = -dy
        onMotion?.invoke(dx, dy)
    }

    private fun publish(ts: Long, wx: Float, wy: Float, wz: Float, yaw: Float, pitch: Float) {
        if (ts - lastPublishNs < 66_000_000L) return
        lastPublishNs = ts
        _sample.value = GyroSample(wx, wy, wz, Math.toDegrees(yaw.toDouble()).toFloat(),
            Math.toDegrees(pitch.toDouble()).toFloat(), rateHz)
    }

    private fun calibrationStep(x: Float, y: Float, z: Float) {
        calN++; calSx += x; calSy += y; calSz += z
        if (calN > 1) {
            val mx = (calSx / calN).toFloat(); val my = (calSy / calN).toFloat(); val mz = (calSz / calN).toFloat()
            calMaxDev = maxOf(calMaxDev, abs(x - mx), abs(y - my), abs(z - mz))
        }
        if (System.nanoTime() < calEndNs) return
        calibrating = false
        val cb = calCallback; calCallback = null
        // > ~3 deg/s deviation → the phone was moved; keep old bias.
        if (calN < 20 || calMaxDev > 0.05f) { cb?.invoke(CalibrationResult.MOVED); return }
        bx = (calSx / calN).toFloat(); by = (calSy / calN).toFloat(); bz = (calSz / calN).toFloat()
        fYaw.reset(); fPitch.reset()
        cb?.invoke(CalibrationResult.OK)
    }

    companion object {
        /** ~ pixels per radian at sensitivity 1: 25° of wrist turn ≈ 870 px. */
        const val BASE_PIXELS_PER_RAD = 2000f
    }
}
