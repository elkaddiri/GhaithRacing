package com.elkaddiri.rgaith

import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.elkaddiri.rgaith.audio.EngineAudio
import com.elkaddiri.rgaith.game.DefenderLivery
import com.elkaddiri.rgaith.game.GameEngine
import com.elkaddiri.rgaith.game.GarageManager
import com.elkaddiri.rgaith.game.RewardsManager
import com.elkaddiri.rgaith.game.UpgradeType
import com.elkaddiri.rgaith.gl.GameRenderer
import com.elkaddiri.rgaith.sensors.SensorController
import com.elkaddiri.rgaith.ui.HudOverlayView
import java.util.Locale

/**
 * GHAITH (غيث) — 3D Desert Canyon Off-Road Racing Game
 * Package: com.elkaddiri.rgaith
 *
 * Player vehicle: Classic Land Rover Defender 110 (Plate: 2234-A-9)
 * Features full hardware sensor gameplay, circular steering wheel, handbrake DRIFT,
 * true 3D dune jump physics, persistent Garage (4 5-level upgrades & 6 paint liveries),
 * 3 Race Modes (Rally, Time Trial + Ghost, Free Hunt), Weather & Time-of-Day lighting,
 * Live Mini-Map radar, 6 camera modes, 10 biomes, 12 racers & 18 achievements.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var glView: GLSurfaceView
    private lateinit var hudView: HudOverlayView
    private lateinit var renderer: GameRenderer
    private lateinit var engine: GameEngine
    private lateinit var audio: EngineAudio
    private lateinit var sensors: SensorController
    private lateinit var rewards: RewardsManager
    private lateinit var garage: GarageManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        engine = GameEngine()
        audio = EngineAudio()
        sensors = SensorController(this)
        rewards = RewardsManager(this)
        garage = GarageManager(this, rewards)

        fun syncGarageToEngineAndHud() {
            val gs = garage.getSnapshot()
            engine.upgradeMods = garage.getModifiers()
            engine.raceMode = gs.raceMode
            engine.difficulty = gs.difficulty
            engine.weatherMode = gs.weatherMode
            engine.totalLaps = gs.raceLaps
            if (::renderer.isInitialized) {
                renderer.timeOfDay = gs.timeOfDay
                renderer.liveryRgb = floatArrayOf(gs.activeLivery.r, gs.activeLivery.g, gs.activeLivery.b)
            }
            hudView.updateGarage(gs)
            hudView.updateRewards(rewards.getSnapshot())
        }

        // Hook tactile haptic & synthesized audio events from physics
        engine.onImpact = { strength ->
            sensors.hapticImpact(strength)
            audio.playThud(strength)
        }
        engine.onWaterRumble = { sensors.hapticWaterRumble() }
        engine.onLapComplete = { sensors.hapticTap(75L) }
        engine.onCountdownTick = { sec ->
            audio.playCountdownTone(isGo = (sec == 0))
            sensors.hapticTap(if (sec == 0) 85L else 35L)
        }
        engine.onGearShift = { audio.playGearShift() }
        engine.onJumpLanded = { airSec, coins ->
            audio.playThud((airSec * 0.9f).coerceIn(0.35f, 1.0f))
            sensors.hapticImpact((airSec * 0.8f).coerceIn(0.3f, 0.95f))
            if (::renderer.isInitialized) renderer.triggerJumpLandingBurst()
            val msg = String.format(Locale.US, "🦅 قفزة جوية %.1fث", airSec)
            hudView.showSkillPopup(msg, coins, android.graphics.Color.rgb(122, 224, 255))
        }
        engine.onDriftComplete = { driftSec, coins ->
            sensors.hapticTap(45L)
            val msg = String.format(Locale.US, "💨 انجراف %.1fث", driftSec)
            hudView.showSkillPopup(msg, coins, android.graphics.Color.rgb(255, 198, 72))
        }

        rewards.onAchievementUnlocked = { def ->
            sensors.hapticTap(90L)
            hudView.showAchievementToast(def)
            hudView.updateRewards(rewards.getSnapshot())
        }

        engine.onPeakSpeed = { mph ->
            rewards.recordLiveSpeed(mph)
        }

        engine.onGemCollected = { gem ->
            audio.playGemChime(gem.tier.ordinal)
            sensors.hapticTap((24L + gem.tier.ordinal * 12L).coerceAtMost(95L))
            rewards.recordGemCollected(gem.tier)
            hudView.showGemPopup(gem.tier)
            hudView.updateRewards(rewards.getSnapshot())
        }

        engine.onRaceFinished = { rank, raceTimeSec, stats ->
            val summary = rewards.recordRaceFinished(
                rank = rank,
                raceTimeSec = raceTimeSec,
                stats = stats.copy(
                    usedSensors = sensors.enabled,
                    usedWheel = hudView.isUsingSteeringWheel()
                )
            )
            sensors.hapticTap(120L)
            hudView.updateRewards(rewards.getSnapshot(), summary)
        }

        hudView = HudOverlayView(this).apply {
            onStartRace = {
                if (sensors.enabled) sensors.calibrateZero()
                val chosenTrack = engine.getSelectedTrackType()
                rewards.recordTrackSelected(chosenTrack)
                val best = rewards.getBestTimeForTrack(chosenTrack)
                syncGarageToEngineAndHud()
                glView.queueEvent {
                    engine.bestTime = best
                    engine.startRace()
                }
            }
            onReturnToTitle = {
                glView.queueEvent {
                    engine.returnToTitle()
                }
                syncGarageToEngineAndHud()
            }
            onTogglePause = {
                glView.queueEvent {
                    engine.togglePause()
                }
            }
            onToggleMute = { audio.toggleMute() }
            onToggleSensors = { sensors.toggleEnabled() }
            onCalibrateSensors = { sensors.calibrateZero() }
            onInvertSensorSteer = { sensors.toggleInvertSteer() }
            onCycleCamera = {
                sensors.hapticTap(20L)
                val nextMode = renderer.cycleCamera()
                rewards.recordCameraUsed(nextMode)
                nextMode
            }
            onPrevTrack = {
                sensors.hapticTap(20L)
                val prev = engine.getSelectedTrackType().prev()
                engine.requestTrackType(prev)
                engine.bestTime = rewards.getBestTimeForTrack(prev)
                setTrackTypeImmediate(prev)
            }
            onNextTrack = {
                sensors.hapticTap(20L)
                val next = engine.getSelectedTrackType().next()
                engine.requestTrackType(next)
                engine.bestTime = rewards.getBestTimeForTrack(next)
                setTrackTypeImmediate(next)
            }
            onSteerChanged = { engine.inputSteer = it }
            onBoostChanged = { engine.inputBoost = it }
            onBrakeChanged = { engine.inputBrake = it }
            onDriftChanged = { engine.inputDrift = it }
            onToggleSpeedUnit = {
                sensors.hapticTap(15L)
                val useKmh = garage.toggleSpeedUnit()
                syncGarageToEngineAndHud()
                useKmh
            }
            onCycleRaceMode = {
                sensors.hapticTap(18L)
                garage.cycleRaceMode()
                syncGarageToEngineAndHud()
            }
            onCycleDifficulty = {
                sensors.hapticTap(18L)
                garage.cycleDifficulty()
                syncGarageToEngineAndHud()
            }
            onCycleTimeOfDay = {
                sensors.hapticTap(18L)
                garage.cycleTimeOfDay()
                syncGarageToEngineAndHud()
            }
            onCycleWeather = {
                sensors.hapticTap(18L)
                garage.cycleWeather()
                syncGarageToEngineAndHud()
            }
            onCycleLaps = {
                sensors.hapticTap(18L)
                garage.cycleLaps()
                syncGarageToEngineAndHud()
            }
            onUpgrade = { type: UpgradeType ->
                val ok = garage.buyOrNextUpgrade(type)
                if (ok) {
                    audio.playGemChime(3)
                    sensors.hapticTap(65L)
                } else {
                    sensors.hapticTap(20L)
                }
                syncGarageToEngineAndHud()
                ok
            }
            onSelectLivery = { livery: DefenderLivery ->
                val ok = garage.selectOrBuyLivery(livery)
                if (ok) {
                    audio.playGemChime(4)
                    sensors.hapticTap(55L)
                } else {
                    sensors.hapticTap(20L)
                }
                syncGarageToEngineAndHud()
                ok
            }
        }

        // Load saved trophies & claim daily login bonus on app launch
        val dailyBonus = rewards.claimDailyBonusIfEligible()
        engine.bestTime = rewards.getBestTimeForTrack(engine.track.type)

        renderer = GameRenderer(engine, audio, sensors) { snap, sInfo ->
            hudView.updateSnapshot(snap, sInfo)
        }
        syncGarageToEngineAndHud()

        if (dailyBonus > 0) {
            hudView.showDailyBonusToast(dailyBonus)
            rewards.consumeDailyBonusFlag()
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

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (hudView.handleBackPressed()) return
                when (hudView.getCurrentState()) {
                    com.elkaddiri.rgaith.game.RaceState.RACING,
                    com.elkaddiri.rgaith.game.RaceState.COUNTDOWN -> {
                        glView.queueEvent { engine.togglePause() }
                    }
                    com.elkaddiri.rgaith.game.RaceState.PAUSED,
                    com.elkaddiri.rgaith.game.RaceState.FINISHED -> {
                        glView.queueEvent { engine.returnToTitle() }
                        syncGarageToEngineAndHud()
                    }
                    com.elkaddiri.rgaith.game.RaceState.TITLE -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        sensors.start()
        glView.onResume()
        audio.start()
    }

    override fun onPause() {
        engine.inputSteer = 0f
        engine.inputBoost = false
        engine.inputBrake = false
        engine.inputDrift = false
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
