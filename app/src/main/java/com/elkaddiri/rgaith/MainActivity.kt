package com.elkaddiri.rgaith

import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.elkaddiri.rgaith.audio.EngineAudio
import com.elkaddiri.rgaith.game.GameEngine
import com.elkaddiri.rgaith.gl.GameRenderer
import com.elkaddiri.rgaith.sensors.SensorController
import com.elkaddiri.rgaith.ui.HudOverlayView

/**
 * GHAITH (غيث) — 3D Desert Canyon Off-Road Racing Game
 * Package: com.elkaddiri.rgaith
 *
 * Player vehicle: Classic Land Rover Defender 110 (Plate: 2234-A-9)
 * Features full hardware sensor gameplay (Rotation Vector, Gyroscope, Accelerometer,
 * Linear Acceleration shake-to-nitro, Magnetometer compass, Proximity wave-to-boost,
 * Ambient Light dynamic sun mood, and Haptic vibration feedback).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var glView: GLSurfaceView
    private lateinit var hudView: HudOverlayView
    private lateinit var renderer: GameRenderer
    private lateinit var engine: GameEngine
    private lateinit var audio: EngineAudio
    private lateinit var sensors: SensorController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        engine = GameEngine()
        audio = EngineAudio()
        sensors = SensorController(this)

        // Hook tactile haptic events from physics to hardware vibrator
        engine.onImpact = { strength -> sensors.hapticImpact(strength) }
        engine.onWaterRumble = { sensors.hapticWaterRumble() }
        engine.onLapComplete = { sensors.hapticTap(75L) }

        hudView = HudOverlayView(this).apply {
            onStartRace = {
                if (sensors.enabled) sensors.calibrateZero()
                engine.startRace()
            }
            onTogglePause = { engine.togglePause() }
            onToggleMute = { audio.toggleMute() }
            onToggleSensors = { sensors.toggleEnabled() }
            onCalibrateSensors = { sensors.calibrateZero() }
            onCycleCamera = {
                sensors.hapticTap(20L)
                renderer.cycleCamera()
            }
            onPrevTrack = {
                sensors.hapticTap(20L)
                engine.setTrackType(engine.track.type.prev())
            }
            onNextTrack = {
                sensors.hapticTap(20L)
                engine.setTrackType(engine.track.type.next())
            }
            onSteerChanged = { engine.inputSteer = it }
            onBoostChanged = { engine.inputBoost = it }
            onBrakeChanged = { engine.inputBrake = it }
        }

        renderer = GameRenderer(engine, audio, sensors) { snap, sInfo ->
            hudView.updateSnapshot(snap, sInfo)
        }

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setEGLConfigChooser(8, 8, 8, 8, 24, 0)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }

        val root = FrameLayout(this).apply {
            addView(
                glView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                hudView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        sensors.start()
        glView.onResume()
        audio.start()
    }

    override fun onPause() {
        sensors.stop()
        audio.stop()
        glView.onPause()
        super.onPause()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
