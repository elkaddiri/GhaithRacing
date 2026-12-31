package com.elkaddiri.rgaith.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.elkaddiri.rgaith.math.MathUtil
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sign
import kotlin.math.sqrt

data class SensorHudInfo(
    val enabled: Boolean = true,
    val detectedCount: Int = 0,
    val hasGyro: Boolean = false,
    val hasAccel: Boolean = false,
    val hasRotation: Boolean = false,
    val hasMagnet: Boolean = false,
    val hasLight: Boolean = false,
    val hasProximity: Boolean = false,
    val steerValue: Float = 0f,       // -1..+1
    val pitchValue: Float = 0f,       // -1 (tilt forward/boost) .. +1 (tilt back/brake)
    val shakeBoostActive: Boolean = false,
    val proxBoostActive: Boolean = false,
    val compassDeg: Int = 0,
    val lux: Float = 300f,
    val daylightFactor: Float = 0.6f, // 0 = dusk/night, 1 = bright sunlit noon
    val invertSteer: Boolean = false,
    val brakeActive: Boolean = false,
    val tiltBoostActive: Boolean = false
)

/**
 * Full phone hardware sensor suite for GHAITH (com.elkaddiri.rgaith):
 *  - Rotation Vector / Game Rotation Vector + Gyroscope: gimbal-lock-free tilt steering & pitch brake/nitro
 *  - Accelerometer / Linear Acceleration: fallback steering + Shake-to-Nitro impulse
 *  - Magnetometer: real compass heading readout & fallback orientation fusion
 *  - Proximity Sensor: wave hand over top sensor for hands-free Nitro Boost
 *  - Ambient Light Sensor: adapts desert daylight / golden sunset atmosphere to your room lighting
 *  - Haptic Feedback (Vibrator / VibratorManager): collisions, water rumble, nitro kick & lap finish
 */
class SensorController(context: Context) : SensorEventListener {

    private val prefs = context.getSharedPreferences("ghaith_prefs", Context.MODE_PRIVATE)
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vm?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val gameRotSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val rotSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val linearAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val magSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val proxSensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    val hasGyro = gyroSensor != null
    val hasAccel = accelSensor != null || linearAccelSensor != null
    val hasRotation = gameRotSensor != null || rotSensor != null
    val hasMagnet = magSensor != null
    val hasLight = lightSensor != null
    val hasProximity = proxSensor != null

    val detectedCount: Int = listOf(hasGyro, hasAccel, hasRotation, hasMagnet, hasLight, hasProximity).count { it }

    @Volatile var enabled: Boolean = true
    @Volatile var invertSteer: Boolean = prefs.getBoolean("sensor_invert_steer", false)
        private set
    private var registered = false

    // Raw & smoothed sensor states
    private val rotMat = FloatArray(9)
    private val orientAngles = FloatArray(3)
    private val lastAccel = FloatArray(3)
    private val lastMag = FloatArray(3)
    private var hasAccelSample = false
    private var hasMagSample = false

    // Normalized World-Up components in device Y/Z plane for angle-independent gyroscope steering
    @Volatile private var lastGy = 0.71f
    @Volatile private var lastGz = 0.71f

    @Volatile private var rawRoll = 0f
    @Volatile private var rawPitch = 0f
    @Volatile private var zeroRoll = 0f
    @Volatile private var zeroPitch = 0.75f // Comfortable upright/angled portrait phone holding angle
    @Volatile private var calibratedOnce = false
    @Volatile private var hasOrientationSample = false
    @Volatile private var tiltBoostActive = false

    @Volatile private var gyroSteerKick = 0f
    @Volatile private var filteredSteer = 0f
    @Volatile private var filteredPitch = 0f
    private var prevAccelMag = 9.81f
    @Volatile private var shakeBoostUntilMs = 0L
    private var lastHapticMs = 0L

    @Volatile private var proxNear = false
    @Volatile private var luxValue = 280f
    @Volatile private var daylightFactor = 0.55f
    @Volatile private var compassDeg = 0

    // Outputs read directly by GameEngine / GameRenderer
    @Volatile var sensorSteer: Float = 0f
        private set
    @Volatile var sensorBrake: Boolean = false
        private set
    @Volatile var sensorBoost: Boolean = false
        private set
    @Volatile var ambientDaylight: Float = 0.55f
        private set

    fun start() {
        if (registered) return
        registered = true
        val rate = SensorManager.SENSOR_DELAY_GAME
        gameRotSensor?.let { sensorManager.registerListener(this, it, rate) }
            ?: rotSensor?.let { sensorManager.registerListener(this, it, rate) }
        gyroSensor?.let { sensorManager.registerListener(this, it, rate) }
        accelSensor?.let { sensorManager.registerListener(this, it, rate) }
        linearAccelSensor?.let { sensorManager.registerListener(this, it, rate) }
        magSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        lightSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        proxSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stop() {
        if (!registered) return
        registered = false
        sensorManager.unregisterListener(this)
        // Clear transient states so proximity/shake/tilt never stick across pause/resume
        proxNear = false
        gyroSteerKick = 0f
        filteredSteer = 0f
        filteredPitch = 0f
        shakeBoostUntilMs = 0L
        sensorSteer = 0f
        sensorBrake = false
        sensorBoost = false
    }

    fun toggleEnabled(): Boolean {
        enabled = !enabled
        filteredSteer = 0f
        filteredPitch = 0f
        gyroSteerKick = 0f
        proxNear = false
        if (enabled) {
            calibrateZero()
            hapticTap(30)
        } else {
            sensorSteer = 0f
            sensorBrake = false
            sensorBoost = false
        }
        return enabled
    }

    fun toggleInvertSteer(): Boolean {
        invertSteer = !invertSteer
        prefs.edit().putBoolean("sensor_invert_steer", invertSteer).apply()
        hapticTap(24)
        return invertSteer
    }

    fun calibrateZero() {
        if (hasOrientationSample) {
            zeroRoll = rawRoll
            zeroPitch = rawPitch
            calibratedOnce = true
        } else {
            calibratedOnce = false
        }
        filteredSteer = 0f
        filteredPitch = 0f
        gyroSteerKick = 0f
        tiltBoostActive = false
        sensorBrake = false
        hapticTap(28)
    }

    fun updateFrame(dt: Float) {
        if (!enabled) {
            sensorSteer = 0f
            sensorBrake = false
            sensorBoost = false
            tiltBoostActive = false
            ambientDaylight = MathUtil.lerp(ambientDaylight, 0.55f, dt * 1.5f)
            return
        }

        // Compute calibrated gimbal-lock-free gravity steering (-1 left, +1 right)
        val deltaRoll = MathUtil.wrapAngle(rawRoll - zeroRoll)
        val deadzone = 0.045f // ~2.6 deg
        val maxRoll = 0.40f   // ~23 deg full lock
        val steerNorm = if (abs(deltaRoll) < deadzone) {
            0f
        } else {
            val s = (abs(deltaRoll) - deadzone) / (maxRoll - deadzone)
            sign(deltaRoll) * MathUtil.clamp(s, 0f, 1f)
        }
        // Slight precision curve + quick angle-independent gyro micro-kick
        val curved = sign(steerNorm) * (steerNorm * steerNorm * 0.45f + abs(steerNorm) * 0.55f)
        val combined = MathUtil.clamp(curved + gyroSteerKick * 0.14f, -1f, 1f)
        gyroSteerKick *= (1f - 9f * dt).coerceAtLeast(0f)

        val target = if (invertSteer) -combined else combined
        filteredSteer = MathUtil.lerp(filteredSteer, target, (dt * 12f).coerceIn(0f, 1f))
        sensorSteer = filteredSteer

        // Compute calibrated forward/backward pitch tilt only after a valid sensor orientation arrives
        if (!hasOrientationSample) {
            filteredPitch = 0f
            sensorBrake = false
            tiltBoostActive = false
        } else {
            val deltaPitch = MathUtil.wrapAngle(rawPitch - zeroPitch)
            val pitchNorm = MathUtil.clamp(deltaPitch / 0.50f, -1f, 1f)
            filteredPitch = MathUtil.lerp(filteredPitch, pitchNorm, (dt * 8f).coerceIn(0f, 1f))

            // Require deliberate pull-back (> 0.78 ~22°) to brake so natural wrist tilt never slows the car!
            sensorBrake = filteredPitch > 0.78f
            tiltBoostActive = filteredPitch < -0.72f
        }

        val nowMs = System.currentTimeMillis()
        val shakeActive = nowMs < shakeBoostUntilMs
        sensorBoost = shakeActive || proxNear || tiltBoostActive

        // Smooth ambient light factor (0 = dusk/night, 1 = bright sunlit noon)
        ambientDaylight = MathUtil.lerp(ambientDaylight, daylightFactor, (dt * 1.4f).coerceIn(0f, 1f))
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                try {
                    val vec = if (event.values.size > 4) event.values.copyOf(4) else event.values
                    SensorManager.getRotationMatrixFromVector(rotMat, vec)
                    SensorManager.getOrientation(rotMat, orientAngles)
                    compassDeg = (((orientAngles[0] * 180.0 / PI) + 360.0) % 360.0).toInt()

                    // Gimbal-lock-free World-Up vector in device coordinates: (gx, gy, gz) = (rotMat[6], rotMat[7], rotMat[8])
                    // Works cleanly at EVERY portrait holding angle (flat, 45°, vertical 90°, or leaning past vertical!)
                    val gx = rotMat[6]
                    val gy = rotMat[7]
                    val gz = rotMat[8]
                    val yzLen = sqrt(gy * gy + gz * gz).coerceAtLeast(0.01f)
                    lastGy = gy / yzLen
                    lastGz = gz / yzLen

                    // Right-edge down / clockwise steering-wheel turn => gx < 0 => -gx > 0 => +RIGHT
                    rawRoll = kotlin.math.asin((-gx).coerceIn(-1f, 1f))
                    // Smooth monotonic 360° pitch angle (pulling phone flatter toward you increases rawPitch)
                    rawPitch = atan2(gz, gy)
                    hasOrientationSample = true

                    if (!calibratedOnce) {
                        zeroRoll = 0f
                        zeroPitch = rawPitch
                        calibratedOnce = true
                    }
                } catch (_: IllegalArgumentException) {
                    // Guard against rare vendor HAL rotation-vector length/norm bugs
                }
            }

            Sensor.TYPE_GYROSCOPE -> {
                if (event.values.size >= 3) {
                    // Angle-independent steering axis: +gyro.y when flat, -gyro.z when held upright like a wheel!
                    val steerRate = event.values[1] * lastGz - event.values[2] * lastGy
                    gyroSteerKick = MathUtil.clamp(steerRate * 0.42f, -1f, 1f)
                }
            }

            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, lastAccel, 0, 3)
                hasAccelSample = true

                // Fallback orientation if no rotation vector sensor is present
                if (!hasRotation) {
                    val ax = lastAccel[0]; val ay = lastAccel[1]; val az = lastAccel[2]
                    val mag = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(0.1f)
                    val yzLen = sqrt(ay * ay + az * az).coerceAtLeast(0.01f)
                    lastGy = ay / yzLen
                    lastGz = az / yzLen
                    if (hasMagSample && SensorManager.getRotationMatrix(rotMat, null, lastAccel, lastMag)) {
                        SensorManager.getOrientation(rotMat, orientAngles)
                        compassDeg = (((orientAngles[0] * 180.0 / PI) + 360.0) % 360.0).toInt()
                    }
                    // Identical gimbal-lock-free gravity projection as rotation vector
                    rawRoll = kotlin.math.asin((-ax / mag).coerceIn(-1f, 1f))
                    rawPitch = atan2(az, ay)
                    hasOrientationSample = true
                    if (!calibratedOnce) {
                        zeroRoll = 0f
                        zeroPitch = rawPitch
                        calibratedOnce = true
                    }
                }

                // Fallback shake detection if no dedicated linear acceleration sensor exists
                if (linearAccelSensor == null) {
                    val mag = sqrt(lastAccel[0] * lastAccel[0] + lastAccel[1] * lastAccel[1] + lastAccel[2] * lastAccel[2])
                    val jerk = abs(mag - prevAccelMag)
                    prevAccelMag = mag
                    if (jerk > 12.5f && enabled) {
                        triggerShakeBoost()
                    }
                }
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                val lx = event.values[0]; val ly = event.values[1]; val lz = event.values[2]
                val linMag = sqrt(lx * lx + ly * ly + lz * lz)
                if (linMag > 13.5f && enabled) {
                    triggerShakeBoost()
                }
            }

            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, lastMag, 0, 3)
                hasMagSample = true
                if (!hasRotation && hasAccelSample && SensorManager.getRotationMatrix(rotMat, null, lastAccel, lastMag)) {
                    SensorManager.getOrientation(rotMat, orientAngles)
                    compassDeg = (((orientAngles[0] * 180.0 / PI) + 360.0) % 360.0).toInt()
                }
            }

            Sensor.TYPE_LIGHT -> {
                luxValue = event.values[0].coerceAtLeast(0f)
                // Logarithmic mapping: 0..10 lux -> dusk (0.05), 250 lux -> golden sunset (0.52), 4000+ lux -> bright desert noon (1.0)
                val logLux = kotlin.math.ln(luxValue + 1f)
                daylightFactor = MathUtil.clamp((logLux - 1.2f) / 7.2f, 0.0f, 1.0f)
            }

            Sensor.TYPE_PROXIMITY -> {
                val maxR = proxSensor?.maximumRange ?: 5f
                val threshold = minOf(maxR * 0.6f, 3.5f)
                val near = event.values[0] < threshold
                if (near && !proxNear && enabled) {
                    hapticTap(24)
                }
                proxNear = near
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }

    private fun triggerShakeBoost() {
        val now = System.currentTimeMillis()
        if (now - shakeBoostUntilMs > -600L) {
            shakeBoostUntilMs = now + 1500L
            hapticImpact(0.55f)
        }
    }

    fun hapticImpact(strength: Float = 0.7f) {
        if (!enabled) return
        val now = System.currentTimeMillis()
        if (now - lastHapticMs < 110L) return
        lastHapticMs = now
        val ms = (28 + strength * 55).toLong().coerceIn(20L, 100L)
        val amp = (90 + strength * 165).toInt().coerceIn(40, 255)
        vibrateOneShot(ms, amp)
    }

    fun hapticWaterRumble() {
        if (!enabled) return
        val now = System.currentTimeMillis()
        if (now - lastHapticMs < 160L) return
        lastHapticMs = now
        vibrateOneShot(26L, 70)
    }

    fun hapticTap(ms: Long = 24L) {
        vibrateOneShot(ms, 120)
    }

    private fun vibrateOneShot(ms: Long, amplitude: Int) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(ms, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(ms)
            }
        } catch (_: Throwable) {
        }
    }

    fun getHudInfo(): SensorHudInfo {
        val now = System.currentTimeMillis()
        return SensorHudInfo(
            enabled = enabled,
            detectedCount = detectedCount,
            hasGyro = hasGyro,
            hasAccel = hasAccel,
            hasRotation = hasRotation,
            hasMagnet = hasMagnet,
            hasLight = hasLight,
            hasProximity = hasProximity,
            steerValue = filteredSteer,
            pitchValue = filteredPitch,
            shakeBoostActive = enabled && now < shakeBoostUntilMs,
            proxBoostActive = enabled && proxNear,
            compassDeg = compassDeg,
            lux = luxValue,
            daylightFactor = ambientDaylight,
            invertSteer = invertSteer,
            brakeActive = enabled && sensorBrake,
            tiltBoostActive = enabled && tiltBoostActive
        )
    }
}
