package com.elkaddiri.rgaith.game

import com.elkaddiri.rgaith.math.MathUtil
import com.elkaddiri.rgaith.math.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class RaceState {
    TITLE, COUNTDOWN, RACING, PAUSED, FINISHED
}

class CarEntity(
    val id: Int,
    val isPlayer: Boolean,
    val archetype: Int, // -1 = player Land Rover Defender 110, 0..5 = rival desert archetypes
    val hasFlag: Boolean,
    val flagColor: FloatArray,
    var s: Float,
    var lateral: Float,
    var lap: Int = 1,
    var speed: Float = 0f,          // m/s
    var steerAngle: Float = 0f,     // radians
    var lateralVel: Float = 0f,
    var headingOffset: Float = 0f,  // visual yaw drift angle
    var wheelSpin: Float = 0f,
    var pitch: Float = 0f,
    var slopePitch: Float = 0f,
    var roll: Float = 0f,
    var wetness: Float = 0f,
    var pos: Vec3 = Vec3(),
    var yaw: Float = 0f,
    var inWater: Boolean = false,
    var finished: Boolean = false,
    var finishTime: Float = 0f,
    var aiTargetLat: Float = 0f,
    var aiBaseSpeed: Float = 45f,
    var aiLaneTimer: Float = 0f,
    var airY: Float = 0f,
    var airVelY: Float = 0f,
    var isAirborne: Boolean = false
) {
    fun progress(trackLen: Float): Float = (lap - 1) * trackLen + s
}

data class GhostSample(
    val t: Float,
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float,
    val slopePitch: Float,
    val roll: Float
)

data class HudSnapshot(
    val state: RaceState,
    val rank: Int,
    val totalCars: Int,
    val speedMph: Int,
    val lap: Int,
    val totalLaps: Int,
    val nitro: Float,
    val isBoosting: Boolean,
    val countdownValue: Int,
    val raceTimeSec: Float,
    val bestTimeSec: Float,
    val inWater: Boolean,
    val fogBoost: Float,
    val trackType: TrackType = TrackType.CANYON,
    val gemsCollected: Int = 0,
    val gemCoins: Int = 0,
    val isOpenWorld: Boolean = false,
    val isOffTrack: Boolean = false,
    val offTrackDistM: Int = 0,
    val returnArrowDeg: Float = 0f,
    val isBraking: Boolean = false,
    val speedKmh: Int = (speedMph * 1.60934f).toInt(),
    val rpmNorm: Float = 0.2f,
    val gear: Int = 1,
    val isDrifting: Boolean = false,
    val isAirborne: Boolean = false,
    val raceMode: RaceMode = RaceMode.RALLY,
    val huntRemainingSec: Float = 0f,
    val playerX: Float = 0f,
    val playerZ: Float = 0f,
    val playerYaw: Float = 0f,
    val rivalsXZ: FloatArray = FloatArray(0),
    val gemsRadar: FloatArray = FloatArray(0),
    val trackOutlineXZ: FloatArray = FloatArray(0)
)

/**
 * Core racing simulation: player handling (with full 360° free-roam in open desert/wilderness biomes),
 * 3D airborne dune jumps, tail-out rally drifting, 11 AI desert racers, Time Trial Ghost,
 * Free-Roam Treasure Hunt, laps, ranking, collisions, nitro boost, 3D diamonds & live selectable biomes.
 */
class GameEngine(@Volatile var track: DesertTrack = DesertTrack(TrackType.CANYON)) {
    @Volatile var totalLaps = 3
    val cars = ArrayList<CarEntity>(12)
    @Volatile var gems: List<GemPickup> = emptyList()
        private set
    val player: CarEntity

    // Garage & Race mode configuration (updated safely before/during gameplay)
    @Volatile var upgradeMods: UpgradeModifiers = UpgradeModifiers()
    @Volatile var raceMode: RaceMode = RaceMode.RALLY
    @Volatile var difficulty: DifficultyLevel = DifficultyLevel.MEDIUM
    @Volatile var weatherMode: WeatherMode = WeatherMode.CLEAR

    // True 360° world-space free-roam state (active in open biomes: SAVANNA, OPEN_ERG, DESERT, OASIS_VALLEY)
    private var freeRoamX = 0f
    private var freeRoamZ = 0f
    private var freeVelX = 0f
    private var freeVelZ = 0f
    private var freeRoamActive = false
    private var passedMidLoop = false
    private var isOffTrack = false
    private var offTrackDistM = 0
    private var returnArrowDeg = 0f

    // Airborne jump & rally drift physics telemetry
    private var lastGroundY = 0f
    private var currentAirSec = 0f
    private var isDriftingNow = false
    private var driftAccumSec = 0f
    private var raceJumpsCount = 0
    private var raceMaxAirSec = 0f
    private var raceDriftSec = 0f
    private var raceSkillBonusCoins = 0
    private var currentGear = 1
    private var currentRpmNorm = 0.2f
    private var huntRemainingSec = 90f

    // Ghost replay system for Time Trial mode (per track)
    private val bestGhostByTrack = HashMap<TrackType, List<GhostSample>>()
    private val recordingGhost = ArrayList<GhostSample>(600)
    private var ghostRecordAccum = 0f
    @Volatile var activeGhostPose: GhostSample? = null
        private set

    @Volatile private var pendingTrackType: TrackType? = null

    fun getSelectedTrackType(): TrackType = pendingTrackType ?: track.type

    fun isPlayerDrifting(): Boolean = isDriftingNow && state == RaceState.RACING

    fun getPlayerRpmNorm(): Float = currentRpmNorm

    /**
     * Thread-safe track switch request (callable from Android UI thread without blocking or racing GL thread).
     * Applied atomically at the start of the next frame on the GL thread inside step().
     */
    fun requestTrackType(newType: TrackType) {
        pendingTrackType = newType
    }

    @Volatile var state: RaceState = RaceState.TITLE
        private set

    var time: Float = 0f
        private set
    var raceTime: Float = 0f
        private set
    @Volatile var bestTime: Float = 0f
    var countdownTimer: Float = 0f
        private set
    private var lastCountdownBeep = 4

    // Input state (updated from UI touch controls — takes priority when active)
    @Volatile var inputSteer: Float = 0f   // -1 left, +1 right
    @Volatile var inputBrake: Boolean = false
    @Volatile var inputBoost: Boolean = false
    @Volatile var inputDrift: Boolean = false

    // Combined sensor inputs (from SensorController)
    @Volatile var sensorSteer: Float = 0f
    @Volatile var sensorBrake: Boolean = false
    @Volatile var sensorBoost: Boolean = false
    @Volatile var ambientDaylight: Float = 0.55f

    // Optional haptic, audio & reward event hooks (wired by MainActivity)
    var onImpact: ((Float) -> Unit)? = null
    var onWaterRumble: (() -> Unit)? = null
    var onLapComplete: (() -> Unit)? = null
    var onRaceFinished: ((rank: Int, raceTimeSec: Float, stats: RaceStats) -> Unit)? = null
    var onPeakSpeed: ((Int) -> Unit)? = null
    var onGemCollected: ((GemPickup) -> Unit)? = null
    var onJumpLanded: ((airSec: Float, coins: Int) -> Unit)? = null
    var onDriftComplete: ((driftSec: Float, coins: Int) -> Unit)? = null
    var onCountdownTick: ((Int) -> Unit)? = null
    var onGearShift: ((Int) -> Unit)? = null

    // Lightweight burst queue consumed by GameRenderer on the GL thread
    data class GemBurstEvent(val x: Float, val y: Float, val z: Float, val r: Float, val g: Float, val b: Float, val count: Int)
    private val pendingGemBursts = ArrayList<GemBurstEvent>(8)

    fun drainGemBursts(out: MutableList<GemBurstEvent>) {
        if (pendingGemBursts.isEmpty()) return
        synchronized(pendingGemBursts) {
            out.addAll(pendingGemBursts)
            pendingGemBursts.clear()
        }
    }

    // Per-race telemetry for rewards & achievements
    private var raceOvertakes = 0
    private var lastTrackedRank = 7
    private var raceWaterCrossings = 0
    private var wasInWater = false
    private var raceBoostSec = 0f
    private var raceMaxMph = 0
    private var peakSpeedReported = 0
    private var raceGemsCollected = 0
    private var raceGemCoins = 0

    var nitro: Float = 1.0f
        private set
    var currentFogBoost: Float = 0.25f
        private set

    private val rng = Random(2026)

    init {
        // Player starts 7th on the 12-car grid right in the heart of the desert rally pack!
        player = CarEntity(
            id = 0,
            isPlayer = true,
            archetype = -1,
            hasFlag = false,
            flagColor = floatArrayOf(0.86f, 0.14f, 0.11f),
            s = 16f,
            lateral = 0f
        )
        cars.add(player)

        // 11 diverse AI opponents across 6 sculpted desert rally archetypes
        // Triple(archetype, startS, lateral)
        val rivalSpecs = listOf(
            Triple(3, 56f, -3.6f),  // 1st: Dakar Heavy Raid Truck (orange/tan, yellow-orange flag)
            Triple(4, 48f,  3.4f),  // 2nd: Baja Trophy Pickup (crimson widebody)
            Triple(5, 42f, -0.4f),  // 3rd: Cobalt Dune Rail Buggy
            Triple(1, 36f,  5.2f),  // 4th: Dark Muscle Coupe
            Triple(0, 30f, -4.4f),  // 5th: Armored Desert SUV (red flag)
            Triple(2, 24f,  2.8f),  // 6th: Rusty Hot-Rod Buggy
            // Player Defender 110 starts 7th at s = 16f, lat = 0f
            Triple(4, 14f, -5.0f),  // 8th: Baja Trophy Pickup nearby left
            Triple(5, 11f,  4.8f),  // 9th: Cobalt Dune Rail Buggy nearby right
            Triple(3,  4f, -3.0f),  // 10th: Second Dakar Raid Truck chasing behind left
            Triple(1,  2f,  3.2f),  // 11th: Dark Muscle Coupe behind right
            Triple(0, -4f, -0.6f)   // 12th: Armored Desert SUV sweeping the pack
        )
        rivalSpecs.forEachIndexed { idx, (arch, startS, lat) ->
            val wrappedS = if (startS < 0f) startS + track.totalLength else startS
            val carFlagColor = when {
                arch == 3 -> floatArrayOf(0.95f, 0.56f, 0.08f)
                idx == 4 -> floatArrayOf(0.82f, 0.12f, 0.10f)
                else -> floatArrayOf(0.75f, 0.22f, 0.12f)
            }
            val car = CarEntity(
                id = idx + 1,
                isPlayer = false,
                archetype = arch,
                hasFlag = (arch == 0 || arch == 3),
                flagColor = carFlagColor,
                s = wrappedS,
                lateral = lat,
                lap = if (startS < 0f) 0 else 1,
                aiTargetLat = lat,
                aiBaseSpeed = 51.5f + (idx % 4) * 2.5f + (if (arch == 5 || arch == 1) 2.0f else 0f)
            )
            cars.add(car)
        }
        syncAllCarTransforms()
        spawnGems()
    }

    fun startRace() {
        raceTime = 0f
        nitro = 1.0f
        countdownTimer = 2.6f
        lastCountdownBeep = 4
        state = RaceState.COUNTDOWN
        raceOvertakes = 0
        lastTrackedRank = if (raceMode == RaceMode.RALLY) 7 else 1
        raceWaterCrossings = 0
        wasInWater = false
        raceBoostSec = 0f
        raceMaxMph = 0
        peakSpeedReported = 0
        raceGemsCollected = 0
        raceGemCoins = 0
        raceJumpsCount = 0
        raceMaxAirSec = 0f
        raceDriftSec = 0f
        raceSkillBonusCoins = 0
        currentAirSec = 0f
        isDriftingNow = false
        driftAccumSec = 0f
        currentGear = 1
        currentRpmNorm = 0.2f
        huntRemainingSec = 90f
        recordingGhost.clear()
        ghostRecordAccum = 0f
        activeGhostPose = null

        player.s = 16f
        player.lateral = 0f
        player.lap = 1
        player.speed = 0f
        player.steerAngle = 0f
        player.headingOffset = 0f
        player.finished = false
        player.finishTime = 0f
        player.isAirborne = false
        player.airVelY = 0f

        val startS = floatArrayOf(56f, 48f, 42f, 36f, 30f, 24f, 14f, 11f, 4f, 2f, -4f)
        val startL = floatArrayOf(-3.6f, 3.4f, -0.4f, 5.2f, -4.4f, 2.8f, -5.0f, 4.8f, -3.0f, 3.2f, -0.6f)
        for (i in 1 until cars.size) {
            val c = cars[i]
            val ws = if (startS[i - 1] < 0f) startS[i - 1] + track.totalLength else startS[i - 1]
            c.s = ws
            c.lateral = startL[i - 1]
            c.aiTargetLat = startL[i - 1]
            c.lap = if (startS[i - 1] < 0f) 0 else 1
            c.speed = 0f
            c.steerAngle = 0f
            c.headingOffset = 0f
            c.finished = false
            c.finishTime = 0f
        }
        syncAllCarTransforms()
        player.airY = player.pos.y
        lastGroundY = player.pos.y
        freeRoamX = player.pos.x
        freeRoamZ = player.pos.z
        freeVelX = 0f
        freeVelZ = 0f
        freeRoamActive = false
        passedMidLoop = false
        isOffTrack = false
        offTrackDistM = 0
        returnArrowDeg = 0f
        spawnGems()
    }

    @Synchronized
    fun setTrackType(newType: TrackType) {
        if (track.type == newType) return
        track = DesertTrack(newType)
        currentFogBoost = newType.baseFogBoost
        raceOvertakes = 0
        lastTrackedRank = 7
        raceWaterCrossings = 0
        wasInWater = false
        raceBoostSec = 0f
        raceMaxMph = 0
        peakSpeedReported = 0
        raceGemsCollected = 0
        raceGemCoins = 0
        raceJumpsCount = 0
        raceMaxAirSec = 0f
        raceDriftSec = 0f
        raceSkillBonusCoins = 0
        currentAirSec = 0f
        isDriftingNow = false
        driftAccumSec = 0f
        recordingGhost.clear()
        activeGhostPose = null
        player.s = 16f
        player.lateral = 0f
        player.lap = 1
        player.speed = 38f
        player.steerAngle = 0f
        player.lateralVel = 0f
        player.headingOffset = 0f
        player.roll = 0f
        player.pitch = 0f
        player.wetness = 0f
        player.inWater = false
        player.finished = false
        player.finishTime = 0f
        player.isAirborne = false
        player.airVelY = 0f
        val startS = floatArrayOf(56f, 48f, 42f, 36f, 30f, 24f, 14f, 11f, 4f, 2f, -4f)
        val startL = floatArrayOf(-3.6f, 3.4f, -0.4f, 5.2f, -4.4f, 2.8f, -5.0f, 4.8f, -3.0f, 3.2f, -0.6f)
        for (i in 1 until cars.size) {
            val c = cars[i]
            val ws = if (startS[i - 1] < 0f) startS[i - 1] + track.totalLength else startS[i - 1]
            c.s = ws
            c.lateral = startL[i - 1]
            c.aiTargetLat = startL[i - 1]
            c.lap = if (startS[i - 1] < 0f) 0 else 1
            c.speed = 38f
            c.steerAngle = 0f
            c.headingOffset = 0f
            c.roll = 0f
            c.pitch = 0f
            c.wetness = 0f
            c.inWater = false
            c.finished = false
            c.finishTime = 0f
        }
        syncAllCarTransforms()
        player.airY = player.pos.y
        lastGroundY = player.pos.y
        freeRoamX = player.pos.x
        freeRoamZ = player.pos.z
        freeVelX = 0f
        freeVelZ = 0f
        freeRoamActive = false
        passedMidLoop = false
        isOffTrack = false
        offTrackDistM = 0
        returnArrowDeg = 0f
        spawnGems()
    }

    fun togglePause() {
        state = when (state) {
            RaceState.RACING -> RaceState.PAUSED
            RaceState.PAUSED -> RaceState.RACING
            else -> state
        }
    }

    fun returnToTitle() {
        activeGhostPose = null
        state = RaceState.TITLE
    }

    fun step(rawDt: Float) {
        val queuedTrack = pendingTrackType
        if (queuedTrack != null) {
            pendingTrackType = null
            if (queuedTrack != track.type) {
                setTrackType(queuedTrack)
            }
        }
        val dt = rawDt.coerceIn(0.001f, 0.10f)
        time += dt

        when (state) {
            RaceState.TITLE -> {
                // Smooth cinematic demo cruise in title screen
                for (c in cars) {
                    c.speed = 40f
                    advanceCarAlongTrack(c, c.speed * dt)
                    c.wheelSpin += c.speed * dt * 2.1f
                }
                syncAllCarTransforms()
                return
            }
            RaceState.PAUSED -> return
            RaceState.COUNTDOWN -> {
                countdownTimer -= dt
                val cd = kotlin.math.ceil(countdownTimer).toInt().coerceIn(0, 3)
                if (cd in 1..3 && cd < lastCountdownBeep) {
                    lastCountdownBeep = cd
                    onCountdownTick?.invoke(cd)
                }
                if (countdownTimer <= 0f) {
                    lastCountdownBeep = 0
                    onCountdownTick?.invoke(0)
                    state = RaceState.RACING
                }
                syncAllCarTransforms()
                return
            }
            RaceState.FINISHED -> {
                // Gently coast to a stop
                for (c in cars) {
                    c.speed *= (1f - 1.5f * dt)
                    if (c.isPlayer && freeRoamActive) {
                        val fx = sin(c.yaw)
                        val fz = cos(c.yaw)
                        freeRoamX += fx * c.speed * dt
                        freeRoamZ += fz * c.speed * dt
                        val ns = track.findNearestSample(freeRoamX, freeRoamZ)
                        c.pos.set(freeRoamX, track.getWorldGroundHeight(freeRoamX, freeRoamZ, ns), freeRoamZ)
                    } else {
                        advanceCarAlongTrack(c, c.speed * dt)
                    }
                    c.wheelSpin += c.speed * dt * 2.1f
                }
                syncAllCarTransforms()
                return
            }
            RaceState.RACING -> {
                raceTime += dt
                if (raceMode == RaceMode.FREE_HUNT) {
                    huntRemainingSec = (huntRemainingSec - dt).coerceAtLeast(0f)
                    if (huntRemainingSec <= 0f && !player.finished) {
                        finishPlayerRace(forcedRank = 1)
                        return
                    }
                }
            }
        }

        // Player physics
        updatePlayer(dt)

        // AI opponents (active in Rally & roaming Free Hunt; Time Trial runs solo against Ghost!)
        if (raceMode != RaceMode.TIME_TRIAL) {
            for (i in 1 until cars.size) {
                updateAI(cars[i], dt)
            }
            resolveCollisions()
        }

        syncAllCarTransforms(dt)

        // Time Trial Ghost record & playback
        if (raceMode == RaceMode.TIME_TRIAL && state == RaceState.RACING) {
            ghostRecordAccum += dt
            if (ghostRecordAccum >= 0.10f) {
                ghostRecordAccum = 0f
                recordingGhost.add(
                    GhostSample(
                        t = raceTime,
                        x = player.pos.x,
                        y = player.pos.y,
                        z = player.pos.z,
                        yaw = player.yaw,
                        slopePitch = player.slopePitch,
                        roll = player.roll
                    )
                )
            }
            activeGhostPose = sampleGhostAt(raceTime)
        } else {
            activeGhostPose = null
        }

        if (state == RaceState.RACING) {
            if (raceMode == RaceMode.RALLY) {
                val curRank = getPlayerRank()
                if (curRank < lastTrackedRank) {
                    raceOvertakes += (lastTrackedRank - curRank)
                }
                lastTrackedRank = curRank
            }
            updateGems(dt)
        }

        // Smooth volumetric fog boost factor based on track zone
        val targetFog = track.sampleAtS(player.s).fogFactor
        currentFogBoost = MathUtil.lerp(currentFogBoost, targetFog, dt * 1.4f)
    }

    private fun updateTransmission(speed: Float) {
        val gearBounds = floatArrayOf(0f, 15f, 27f, 40f, 54f, 69f, 98f)
        var g = 1
        while (g < 6 && speed >= gearBounds[g]) {
            g++
        }
        if (g > currentGear && state == RaceState.RACING) {
            onGearShift?.invoke(g)
        }
        currentGear = g
        val low = gearBounds[g - 1]
        val high = gearBounds[g]
        val frac = ((speed - low) / (high - low).coerceAtLeast(1f)).coerceIn(0f, 1f)
        currentRpmNorm = (0.28f + frac * 0.72f).coerceIn(0.22f, 1.0f)
    }

    private fun resolvePlayerVerticalHeight(dt: Float, groundY: Float): Float {
        val slopeVy = ((groundY - lastGroundY) / dt.coerceAtLeast(0.005f)).coerceIn(-16f, 16f)
        lastGroundY = groundY
        if (!player.isAirborne) {
            val launchTarget = slopeVy * minOf(upgradeMods.suspensionMult, 1.32f)
            val smoothedVy = MathUtil.lerp(player.airVelY, launchTarget, (dt * 14f).coerceAtMost(1f))
            if (player.speed > 36f && smoothedVy > 2.3f && groundY < player.airY - 0.14f) {
                player.isAirborne = true
                player.airVelY = smoothedVy.coerceIn(2.6f, 12.8f)
                currentAirSec = 0f
            } else {
                player.airY = groundY
                player.airVelY = smoothedVy
                currentAirSec = 0f
            }
        }
        if (player.isAirborne) {
            currentAirSec += dt
            player.airVelY -= 20.5f * dt
            player.airY += player.airVelY * dt
            if (player.airY <= groundY) {
                val airDuration = currentAirSec
                player.airY = groundY
                player.airVelY = 0f
                player.isAirborne = false
                currentAirSec = 0f
                if (airDuration >= 0.30f && state == RaceState.RACING) {
                    val jumpCoins = (airDuration * 42f).toInt().coerceIn(12, 140)
                    raceJumpsCount++
                    if (airDuration > raceMaxAirSec) raceMaxAirSec = airDuration
                    raceSkillBonusCoins += jumpCoins
                    nitro = (nitro + (airDuration * 0.22f).coerceAtMost(0.40f)).coerceAtMost(1f)
                    val soften = (0.93f + upgradeMods.suspensionLevel * 0.012f).coerceAtMost(0.99f)
                    player.speed *= soften
                    onJumpLanded?.invoke(airDuration, jumpCoins)
                    onImpact?.invoke((airDuration * 0.7f).coerceIn(0.3f, 0.9f))
                }
            }
        }
        val bounce = if (player.isAirborne) 0f else sin(time * 12f + player.id * 1.7f) * 0.034f * (player.speed / 50f)
        return player.airY + bounce
    }

    private fun updatePlayer(dt: Float) {
        val mods = upgradeMods
        // Seamless touch override over live phone sensors
        val effectiveSteer = if (abs(inputSteer) > 0.05f) inputSteer else sensorSteer
        val effectiveBrake = inputBrake || sensorBrake
        val effectiveBoost = inputBoost || sensorBoost

        // Handbrake rally drift state
        val wantDrift = inputDrift && !player.isAirborne && player.speed > 18f && !effectiveBrake
        if (wantDrift) {
            isDriftingNow = true
            driftAccumSec += dt
            raceDriftSec += dt
            if (abs(effectiveSteer) > 0.15f) {
                nitro = (nitro + 0.19f * mods.nitroRegenMult * dt).coerceAtMost(1f)
            }
        } else if (isDriftingNow) {
            isDriftingNow = false
            if (driftAccumSec >= 0.70f && state == RaceState.RACING) {
                val dCoins = (driftAccumSec * 24f).toInt().coerceIn(10, 110)
                raceSkillBonusCoins += dCoins
                onDriftComplete?.invoke(driftAccumSec, dCoins)
            }
            driftAccumSec = 0f
        }

        // Nitro boost management (scaled by Turbo upgrades)
        val isBoosting = effectiveBoost && nitro > 0.02f && !effectiveBrake
        if (isBoosting) {
            nitro = (nitro - 0.34f * mods.nitroDrainMult * dt).coerceAtLeast(0f)
            raceBoostSec += dt
        } else {
            nitro = (nitro + 0.11f * mods.nitroRegenMult * dt).coerceAtMost(1f)
        }

        val rainWetnessFloor = if (weatherMode == WeatherMode.RAIN) 0.72f else 0f
        val rainGripPenalty = if (weatherMode == WeatherMode.RAIN) 0.96f else 1.0f

        if (track.type.isOpenWorld) {
            // === TRUE 360° OPEN-WORLD FREE-ROAM DRIVING (Savanna, Open Erg, Desert, Oasis Valley) ===
            if (!freeRoamActive) {
                freeRoamActive = true
                freeRoamX = player.pos.x
                freeRoamZ = player.pos.z
                freeVelX = sin(player.yaw) * player.speed
                freeVelZ = cos(player.yaw) * player.speed
            }

            val nearest = track.findNearestSample(freeRoamX, freeRoamZ)
            val lat = track.signedLateral(nearest, freeRoamX, freeRoamZ)
            val absLat = abs(lat)
            val offRoad = absLat > nearest.halfWidth - 0.5f
            val isWater = nearest.waterDepth > 0.08f && absLat < nearest.halfWidth + 6.0f
            if (isWater && !wasInWater) {
                raceWaterCrossings++
            }
            wasInWater = isWater
            player.inWater = isWater
            val targetWet = if (isWater) 1f else rainWetnessFloor
            player.wetness = MathUtil.lerp(player.wetness, targetWet, dt * (if (isWater) 2.5f else 0.18f))
            if (isWater && player.speed > 18f) {
                onWaterRumble?.invoke()
            }

            val offFactor = (0.95f + mods.offRoadGripBonus * 0.4f).coerceAtMost(0.99f)
            val driftFactor = if (isDriftingNow) 0.94f else 1.0f
            val baseMax = 64f + mods.topSpeedBonusMs
            val boostMax = 82f + mods.topSpeedBonusMs + mods.nitroSpeedBonusMs
            val maxSpeed = (if (isBoosting) boostMax else baseMax) *
                (if (isWater) 0.93f else 1.0f) *
                (if (offRoad) offFactor else 1.0f) *
                rainGripPenalty * driftFactor

            val speedFrac = (player.speed / maxSpeed.coerceAtLeast(1f)).coerceIn(0f, 1f)
            val accel = (if (isBoosting) 58f else MathUtil.lerp(42f, 26f, speedFrac)) * mods.accelMult
            if (effectiveBrake) {
                player.speed = (player.speed - 42f * dt).coerceAtLeast(8f)
            } else if (!player.isAirborne) {
                if (player.speed < maxSpeed) {
                    player.speed = (player.speed + accel * dt).coerceAtMost(maxSpeed)
                } else {
                    player.speed = MathUtil.lerp(player.speed, maxSpeed, dt * 1.8f)
                }
            }

            updateTransmission(player.speed)
            val curMph = (player.speed * 2.23694f).toInt().coerceAtLeast(0)
            if (curMph > raceMaxMph) {
                raceMaxMph = curMph
                if (curMph >= 118 && peakSpeedReported < 118) {
                    peakSpeedReported = curMph
                    onPeakSpeed?.invoke(curMph)
                }
            }

            // Unconstrained 360° yaw steering (enhanced tail-out rotation during DRIFT)
            val driftSteerMult = if (isDriftingNow) 1.42f else 1.0f
            val targetSteer = MathUtil.clamp(effectiveSteer, -1f, 1f) * 0.44f
            player.steerAngle = MathUtil.lerp(player.steerAngle, targetSteer, dt * 9.0f)
            val speedRatio = (player.speed / 74f).coerceIn(0f, 1f)
            val maxYawRate = MathUtil.lerp(2.35f, 1.50f, speedRatio) * mods.steerGripMult * driftSteerMult
            player.yaw -= MathUtil.clamp(effectiveSteer, -1f, 1f) * maxYawRate * dt

            // Satisfying off-road sand drift momentum
            val fx = sin(player.yaw)
            val fz = cos(player.yaw)
            val baseGrip = (if (offRoad) 3.9f else 5.8f) * mods.steerGripMult * rainGripPenalty
            val grip = if (isDriftingNow) baseGrip * 0.52f else baseGrip
            val desiredVx = fx * player.speed
            val desiredVz = fz * player.speed
            freeVelX = MathUtil.lerp(freeVelX, desiredVx, (dt * grip).coerceAtMost(1f))
            freeVelZ = MathUtil.lerp(freeVelZ, desiredVz, (dt * grip).coerceAtMost(1f))

            freeRoamX += freeVelX * dt
            freeRoamZ += freeVelZ * dt

            // Soft outer horizon boundary at ~600m (1.2km+ open world!)
            val maxR = track.type.offTrackMargin
            val distFromOrigin = kotlin.math.sqrt(freeRoamX * freeRoamX + freeRoamZ * freeRoamZ)
            if (distFromOrigin > maxR) {
                val inv = maxR / distFromOrigin.coerceAtLeast(1e-4f)
                freeRoamX *= inv
                freeRoamZ *= inv
                val nx = -freeRoamX / maxR
                val nz = -freeRoamZ / maxR
                val dotOut = freeVelX * nx + freeVelZ * nz
                if (dotOut < 0f) {
                    freeVelX -= nx * dotOut * 1.35f
                    freeVelZ -= nz * dotOut * 1.35f
                }
            }

            // Re-sample closest track point for lap progress, water & return compass arrow
            val oldS = player.s
            val nsAfter = track.findNearestSample(freeRoamX, freeRoamZ)
            val latAfter = track.signedLateral(nsAfter, freeRoamX, freeRoamZ)
            player.s = nsAfter.s
            player.lateral = latAfter

            if (nsAfter.s > track.totalLength * 0.35f && nsAfter.s < track.totalLength * 0.65f) {
                passedMidLoop = true
            }
            if (state == RaceState.RACING && !player.finished &&
                raceMode != RaceMode.FREE_HUNT &&
                passedMidLoop &&
                oldS > track.totalLength * 0.75f &&
                nsAfter.s < track.totalLength * 0.25f &&
                abs(latAfter) < nsAfter.halfWidth * 2.8f
            ) {
                passedMidLoop = false
                player.lap++
                handlePlayerLapOrFinish()
            }

            // Compute exact 3D ground height + airborne gravity physics + slope pitch/roll!
            val gy = track.getWorldGroundHeight(freeRoamX, freeRoamZ, nsAfter)
            val finalY = resolvePlayerVerticalHeight(dt, gy)
            player.pos.set(freeRoamX, finalY, freeRoamZ)

            val rx = -fz; val rz = fx // Track.right convention (+ = screen-right)
            val hF = track.getWorldGroundHeight(freeRoamX + fx * 1.6f, freeRoamZ + fz * 1.6f)
            val hB = track.getWorldGroundHeight(freeRoamX - fx * 1.6f, freeRoamZ - fz * 1.6f)
            val hR = track.getWorldGroundHeight(freeRoamX + rx * 1.05f, freeRoamZ + rz * 1.05f)
            val hL = track.getWorldGroundHeight(freeRoamX - rx * 1.05f, freeRoamZ - rz * 1.05f)
            val targetSlopePitch = if (player.isAirborne) {
                -kotlin.math.atan2(player.airVelY, player.speed.coerceAtLeast(15f)) * 0.65f
            } else {
                -kotlin.math.atan2(hF - hB, 3.2f)
            }
            val slopeRoll = if (player.isAirborne) 0f else -kotlin.math.atan2(hR - hL, 2.1f) * 0.72f
            player.slopePitch = MathUtil.lerp(player.slopePitch, targetSlopePitch, (dt * 10f).coerceAtMost(1f))
            player.roll = MathUtil.lerp(player.roll, -effectiveSteer * 0.085f + slopeRoll, (dt * 8f).coerceAtMost(1f))
            player.pitch = MathUtil.lerp(player.pitch, if (isBoosting) -0.045f else if (effectiveBrake) 0.055f else 0f, dt * 7.0f)
            val driftVisual = if (isDriftingNow) effectiveSteer * 0.30f else 0f
            player.headingOffset = MathUtil.lerp(player.headingOffset, driftVisual, (dt * 8f).coerceAtMost(1f))
            player.wheelSpin += player.speed * dt * 2.15f

            // Return-to-track compass indicator when roaming outside the track corridor
            isOffTrack = abs(latAfter) > nsAfter.halfWidth + 0.5f
            offTrackDistM = (abs(latAfter) - nsAfter.halfWidth).coerceAtLeast(0f).toInt()
            if (isOffTrack) {
                val ahead = track.sampleAtS(nsAfter.s + 24f).center
                val dx = ahead.x - freeRoamX
                val dz = ahead.z - freeRoamZ
                val fwdDot = dx * fx + dz * fz
                val rightDot = dx * rx + dz * rz
                returnArrowDeg = kotlin.math.atan2(rightDot, fwdDot) * MathUtil.RAD_TO_DEG
            } else {
                returnArrowDeg = 0f
            }
            return
        }

        // === Track-aligned mode with generous off-track shoulders (Canyon, Mountains, Off-Road, Forest, Coastal, Volcanic) ===
        freeRoamActive = false
        val sample = track.sampleAtS(player.s)
        val absLat = abs(player.lateral)
        val offRoad = absLat > sample.halfWidth - 1.1f
        val isWater = sample.waterDepth > 0.08f
        if (isWater && !wasInWater) {
            raceWaterCrossings++
        }
        wasInWater = isWater
        player.inWater = isWater
        val targetWet = if (isWater) 1f else rainWetnessFloor
        player.wetness = MathUtil.lerp(player.wetness, targetWet, dt * (if (isWater) 2.5f else 0.18f))
        if (isWater && player.speed > 18f) {
            onWaterRumble?.invoke()
        }

        val offSpeedFactor = (when (track.type) {
            TrackType.OFFROAD, TrackType.FOREST, TrackType.COASTAL -> 0.92f
            else -> 0.86f
        } + mods.offRoadGripBonus).coerceAtMost(0.99f)
        val driftFactor = if (isDriftingNow) 0.94f else 1.0f
        val baseMax = 64f + mods.topSpeedBonusMs
        val boostMax = 82f + mods.topSpeedBonusMs + mods.nitroSpeedBonusMs
        val maxSpeed = (if (isBoosting) boostMax else baseMax) *
            (if (isWater) 0.93f else 1.0f) *
            (if (offRoad) offSpeedFactor else 1.0f) *
            rainGripPenalty * driftFactor

        val speedFrac = (player.speed / maxSpeed.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val accel = (if (isBoosting) 58f else MathUtil.lerp(42f, 26f, speedFrac)) * mods.accelMult
        if (effectiveBrake) {
            player.speed = (player.speed - 40f * dt).coerceAtLeast(10f)
        } else if (!player.isAirborne) {
            if (player.speed < maxSpeed) {
                player.speed = (player.speed + accel * dt).coerceAtMost(maxSpeed)
            } else {
                player.speed = MathUtil.lerp(player.speed, maxSpeed, dt * 1.8f)
            }
        }

        updateTransmission(player.speed)
        val curMph = (player.speed * 2.23694f).toInt().coerceAtLeast(0)
        if (curMph > raceMaxMph) {
            raceMaxMph = curMph
            if (curMph >= 118 && peakSpeedReported < 118) {
                peakSpeedReported = curMph
                onPeakSpeed?.invoke(curMph)
            }
        }

        val targetSteer = MathUtil.clamp(effectiveSteer, -1f, 1f) * 0.42f
        player.steerAngle = MathUtil.lerp(player.steerAngle, targetSteer, dt * 9.0f)

        val driftLatMult = if (isDriftingNow) 1.36f else 1.0f
        val latTargetVel = effectiveSteer * (16.0f + player.speed * 0.16f) * mods.steerGripMult * driftLatMult
        player.lateralVel = MathUtil.lerp(player.lateralVel, latTargetVel, dt * 7.2f)
        player.lateral += player.lateralVel * dt

        // Generous biome-dependent off-track boundary (wider on Off-Road, Forest & Coastal beach side!)
        val leftLimit = -(sample.halfWidth + if (track.type == TrackType.COASTAL) 4.0f else track.type.offTrackMargin)
        val rightLimit = sample.halfWidth + track.type.offTrackMargin
        if (player.lateral > rightLimit) {
            player.lateral = rightLimit
            player.lateralVel = -abs(player.lateralVel) * 0.35f
            player.speed *= 0.95f
            onImpact?.invoke(0.65f)
        } else if (player.lateral < leftLimit) {
            player.lateral = leftLimit
            player.lateralVel = abs(player.lateralVel) * 0.35f
            player.speed *= 0.95f
            onImpact?.invoke(0.65f)
        }

        isOffTrack = abs(player.lateral) > sample.halfWidth - 0.5f
        offTrackDistM = (abs(player.lateral) - sample.halfWidth).coerceAtLeast(0f).toInt()
        returnArrowDeg = if (isOffTrack) (if (player.lateral > 0f) -48f else 48f) else 0f

        val visualYawAngle = effectiveSteer * (if (isDriftingNow) 0.44f else 0.24f)
        player.headingOffset = MathUtil.lerp(player.headingOffset, visualYawAngle, dt * 8.0f)
        player.roll = MathUtil.lerp(player.roll, -effectiveSteer * 0.085f, dt * 8.0f)
        player.pitch = MathUtil.lerp(player.pitch, if (isBoosting) -0.045f else if (effectiveBrake) 0.055f else 0f, dt * 7.0f)

        advanceCarAlongTrack(player, player.speed * dt)
        player.wheelSpin += player.speed * dt * 2.15f
    }

    private fun sampleGhostAt(tSec: Float): GhostSample? {
        val list = bestGhostByTrack[track.type] ?: return null
        if (list.isEmpty()) return null
        if (tSec <= list.first().t) return list.first()
        if (tSec >= list.last().t) return list.last()
        var lo = 0
        var hi = list.size - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].t <= tSec) lo = mid else hi = mid
        }
        val a = list[lo]
        val b = list[hi]
        val span = (b.t - a.t).coerceAtLeast(1e-4f)
        val frac = ((tSec - a.t) / span).coerceIn(0f, 1f)
        val dyaw = MathUtil.wrapAngle(b.yaw - a.yaw)
        return GhostSample(
            t = tSec,
            x = MathUtil.lerp(a.x, b.x, frac),
            y = MathUtil.lerp(a.y, b.y, frac),
            z = MathUtil.lerp(a.z, b.z, frac),
            yaw = a.yaw + dyaw * frac,
            slopePitch = MathUtil.lerp(a.slopePitch, b.slopePitch, frac),
            roll = MathUtil.lerp(a.roll, b.roll, frac)
        )
    }

    private fun finishPlayerRace(forcedRank: Int? = null) {
        player.finished = true
        player.finishTime = raceTime
        onLapComplete?.invoke()
        val isNewOrFirstBest = (bestTime == 0f || raceTime < bestTime)
        if (raceMode != RaceMode.FREE_HUNT && isNewOrFirstBest) {
            bestTime = raceTime
            if (raceMode == RaceMode.TIME_TRIAL && recordingGhost.size >= 4) {
                bestGhostByTrack[track.type] = recordingGhost.toList()
            }
        }
        val finalRank = forcedRank ?: getPlayerRank()
        val finalStats = RaceStats(
            trackType = track.type,
            overtakes = raceOvertakes,
            waterCrossings = raceWaterCrossings,
            boostSec = raceBoostSec,
            maxSpeedMph = raceMaxMph,
            usedSensors = false,
            usedWheel = false,
            gemsCollected = raceGemsCollected,
            gemCoins = raceGemCoins,
            jumpsCount = raceJumpsCount,
            maxAirSec = raceMaxAirSec,
            driftSec = raceDriftSec,
            skillBonusCoins = raceSkillBonusCoins,
            difficultyMult = difficulty.rewardMult
        )
        state = RaceState.FINISHED
        onRaceFinished?.invoke(finalRank, raceTime, finalStats)
    }

    private fun handlePlayerLapOrFinish() {
        if (raceMode == RaceMode.FREE_HUNT) {
            onLapComplete?.invoke()
            return
        }
        if (player.lap > totalLaps) {
            finishPlayerRace()
        } else {
            onLapComplete?.invoke()
        }
    }

    private fun updateAI(car: CarEntity, dt: Float) {
        val sample = track.sampleAtS(car.s)
        car.inWater = sample.waterDepth > 0.08f
        val targetWet = if (car.inWater) 1f else if (weatherMode == WeatherMode.RAIN) 0.72f else 0f
        car.wetness = MathUtil.lerp(car.wetness, targetWet, dt * (if (car.inWater) 2.5f else 0.14f))

        car.aiLaneTimer -= dt
        if (car.aiLaneTimer <= 0f) {
            car.aiLaneTimer = 1.4f + rng.nextFloat() * 2.5f
            car.aiTargetLat = (rng.nextFloat() * 1.65f - 0.825f) * (sample.halfWidth - 2.0f)
        }

        // Gentle rubber-banding & difficulty speed scaling
        val playerProg = player.progress(track.totalLength)
        val aiProg = car.progress(track.totalLength)
        val gap = playerProg - aiProg // positive means player is ahead
        val rubberBand = if (raceMode == RaceMode.FREE_HUNT) 0f else MathUtil.clamp(gap * 0.085f, -7.5f, 12.5f)
        val targetSpeed = (car.aiBaseSpeed * difficulty.aiSpeedMult + rubberBand) * (if (car.inWater) 0.93f else 1f)
        val launchRate = if (car.speed < 36f) 3.1f else 2.2f
        car.speed = MathUtil.lerp(car.speed, targetSpeed, (dt * launchRate).coerceAtMost(1f))

        val latDiff = car.aiTargetLat - car.lateral
        val latStep = MathUtil.clamp(latDiff * 1.9f, -8.2f, 8.2f)
        car.lateral += latStep * dt
        car.lateral = MathUtil.clamp(car.lateral, -(sample.halfWidth - 1.8f), sample.halfWidth - 1.8f)

        car.steerAngle = MathUtil.clamp(latDiff * 0.08f, -0.3f, 0.3f)
        car.headingOffset = MathUtil.lerp(car.headingOffset, car.steerAngle * 0.5f, dt * 5f)
        car.roll = MathUtil.lerp(car.roll, -car.steerAngle * 0.14f, dt * 5f)

        advanceCarAlongTrack(car, car.speed * dt)
        car.wheelSpin += car.speed * dt * 2.1f
    }

    private fun advanceCarAlongTrack(car: CarEntity, ds: Float) {
        car.s += ds
        if (car.s >= track.totalLength) {
            car.s -= track.totalLength
            if (state == RaceState.RACING && !car.finished) {
                if (raceMode == RaceMode.FREE_HUNT) {
                    if (car.isPlayer) onLapComplete?.invoke()
                    return
                }
                car.lap++
                if (car.lap > totalLaps) {
                    if (car.isPlayer) {
                        finishPlayerRace()
                    } else {
                        car.finished = true
                        car.finishTime = raceTime
                    }
                } else if (car.isPlayer) {
                    onLapComplete?.invoke()
                }
            }
        }
    }

    private fun resolveCollisions() {
        for (i in 0 until cars.size) {
            for (j in i + 1 until cars.size) {
                val a = cars[i]; val b = cars[j]
                val dx = a.pos.x - b.pos.x
                val dz = a.pos.z - b.pos.z
                val minDist = if (a.archetype == 3 || b.archetype == 3) 3.4f else 2.85f
                val d2 = dx * dx + dz * dz
                if (d2 < minDist * minDist) {
                    val d = kotlin.math.sqrt(d2).coerceAtLeast(0.01f)
                    val overlap = (minDist - d) * 0.5f
                    val nx = dx / d
                    val nz = dz / d
                    if (a.isPlayer && freeRoamActive) {
                        freeRoamX += nx * overlap
                        freeRoamZ += nz * overlap
                        freeVelX += nx * overlap * 6f
                        freeVelZ += nz * overlap * 6f
                    } else {
                        val sA = track.sampleAtS(a.s)
                        var pushA = (nx * sA.right.x + nz * sA.right.z) * overlap
                        if (abs(pushA) < 0.08f) pushA = (if (a.lateral >= b.lateral) 0.14f else -0.14f)
                        val limA = sA.halfWidth + if (a.isPlayer) track.type.offTrackMargin else -1.4f
                        a.lateral = MathUtil.clamp(a.lateral + pushA, -limA, limA)
                    }
                    if (b.isPlayer && freeRoamActive) {
                        freeRoamX -= nx * overlap
                        freeRoamZ -= nz * overlap
                        freeVelX -= nx * overlap * 6f
                        freeVelZ -= nz * overlap * 6f
                    } else {
                        val sB = track.sampleAtS(b.s)
                        var pushB = -(nx * sB.right.x + nz * sB.right.z) * overlap
                        if (abs(pushB) < 0.08f) pushB = (if (b.lateral >= a.lateral) 0.14f else -0.14f)
                        val limB = sB.halfWidth + if (b.isPlayer) track.type.offTrackMargin else -1.4f
                        b.lateral = MathUtil.clamp(b.lateral + pushB, -limB, limB)
                    }
                    if (a.isPlayer) {
                        a.speed *= 0.992f
                        onImpact?.invoke(0.8f)
                    }
                    if (b.isPlayer) {
                        b.speed *= 0.992f
                        onImpact?.invoke(0.8f)
                    }
                }
            }
        }
    }

    private fun syncAllCarTransforms(dt: Float = 0.016f) {
        for (c in cars) {
            if (c.isPlayer && freeRoamActive && (state == RaceState.RACING || state == RaceState.FINISHED)) {
                continue
            }
            val sample = track.sampleAtS(c.s)
            val wx = sample.center.x + sample.right.x * c.lateral
            val wz = sample.center.z + sample.right.z * c.lateral
            val gy = if (track.type.isOpenWorld) track.getWorldGroundHeight(wx, wz, sample) else track.getGroundHeight(c.s, c.lateral)
            if (c.isPlayer && state == RaceState.RACING) {
                val fy = resolvePlayerVerticalHeight(dt, gy)
                c.pos.set(wx, fy, wz)
            } else {
                val bounce = sin(time * 12f + c.id * 1.7f) * 0.032f * (c.speed / 45f)
                c.pos.set(wx, gy + bounce, wz)
            }
            c.yaw = sample.yaw - c.headingOffset
            // Match real 3D track slope angle so climbing hills and dipping into the oasis river feels grounded
            val horiz = kotlin.math.sqrt(sample.forward.x * sample.forward.x + sample.forward.z * sample.forward.z).coerceAtLeast(1e-4f)
            val slopePitch = if (c.isPlayer && c.isAirborne) {
                -kotlin.math.atan2(c.airVelY, c.speed.coerceAtLeast(15f)) * 0.65f
            } else {
                -kotlin.math.atan2(sample.forward.y, horiz)
            }
            c.slopePitch = MathUtil.lerp(c.slopePitch, slopePitch, 0.28f)
        }
    }

    private fun spawnGems() {
        val len = track.totalLength
        val gemRng = Random(track.type.ordinal * 7919 + 42)
        // Varied, well-spaced loop of 42 pickups featuring all 7 colors from Copper to Royal Diamond!
        val count = 42
        val baseStep = len / count
        val tierBag = ArrayList<GemTier>(count)
        // Guarantee a thrilling mix on every single track & lap:
        repeat(12) { tierBag.add(GemTier.COPPER) }   // نحاسية (+10)
        repeat(9) { tierBag.add(GemTier.SILVER) }    // فضية (+25)
        repeat(8) { tierBag.add(GemTier.GOLD) }      // ذهبية (+50)
        repeat(5) { tierBag.add(GemTier.EMERALD) }   // زمردية (+80)
        repeat(4) { tierBag.add(GemTier.SAPPHIRE) }  // ياقوت أزرق (+120)
        repeat(2) { tierBag.add(GemTier.RUBY) }      // ياقوت أحمر (+200)
        repeat(2) { tierBag.add(GemTier.DIAMOND) }   // ألماسة ملكية (+350)
        tierBag.shuffle(gemRng)

        val newGems = ArrayList<GemPickup>(count + 16)
        val lanes = floatArrayOf(0f, -3.6f, 3.6f, -5.2f, 5.2f, -1.8f, 1.8f)
        for (i in 0 until count) {
            val s = (44f + i * baseStep) % len
            val sample = track.sampleAtS(s)
            val lane = lanes[(i + gemRng.nextInt(lanes.size)) % lanes.size]
            val clampedLat = MathUtil.clamp(lane, -(sample.halfWidth - 2.0f), sample.halfWidth - 2.0f)
            val gy = track.getGroundHeight(s, clampedLat)
            val tier = tierBag[i % tierBag.size]
            newGems.add(
                GemPickup(
                    id = i,
                    s = s,
                    lateral = clampedLat,
                    tier = tier,
                    phase = gemRng.nextFloat() * 6.283f,
                    pos = Vec3(
                        sample.center.x + sample.right.x * clampedLat,
                        gy + 1.45f,
                        sample.center.z + sample.right.z * clampedLat
                    )
                )
            )
        }
        // Make sure the very first gems right ahead of the starting grid invite the player immediately!
        if (newGems.size >= 3) {
            val firstS = floatArrayOf(68f, 96f, 128f)
            val firstLat = floatArrayOf(0f, -2.6f, 2.6f)
            val firstTier = arrayOf(GemTier.GOLD, GemTier.SILVER, GemTier.EMERALD)
            for (k in 0..2) {
                val sample = track.sampleAtS(firstS[k])
                val gy = track.getGroundHeight(firstS[k], firstLat[k])
                newGems[k].s = firstS[k]
                newGems[k].lateral = firstLat[k]
                newGems[k].tier = firstTier[k]
                newGems[k].pos.set(
                    sample.center.x + sample.right.x * firstLat[k],
                    gy + 1.45f,
                    sample.center.z + sample.right.z * firstLat[k]
                )
            }
        }
        // Bonus high-value treasure diamonds scattered off-track across open desert & wilderness plains!
        if (track.type.isOpenWorld) {
            val bonusTiers = arrayOf(GemTier.GOLD, GemTier.EMERALD, GemTier.SAPPHIRE, GemTier.RUBY, GemTier.DIAMOND)
            var bonusAdded = 0
            var tries = 0
            while (bonusAdded < 14 && tries < 80) {
                tries++
                val wx = (gemRng.nextFloat() - 0.5f) * 760f
                val wz = (gemRng.nextFloat() - 0.5f) * 760f
                val ns = track.findNearestSample(wx, wz)
                val lat = track.signedLateral(ns, wx, wz)
                if (abs(lat) < ns.halfWidth + 24f) continue
                val wy = track.getWorldGroundHeight(wx, wz, ns)
                newGems.add(
                    GemPickup(
                        id = count + bonusAdded,
                        s = ns.s,
                        lateral = lat,
                        tier = bonusTiers[bonusAdded % bonusTiers.size],
                        phase = gemRng.nextFloat() * 6.283f,
                        pos = Vec3(wx, wy + 1.45f, wz)
                    )
                )
                bonusAdded++
            }
        }
        gems = newGems
    }

    private fun updateGems(dt: Float) {
        val p = player
        val activeGems = gems
        val pickupDist2 = 4.6f * 4.6f
        for (gem in activeGems) {
            if (gem.collected) {
                gem.respawnTimer -= dt
                if (gem.respawnTimer <= 0f) {
                    gem.collected = false
                }
                continue
            }
            val dx = gem.pos.x - p.pos.x
            val dz = gem.pos.z - p.pos.z
            if (dx * dx + dz * dz < pickupDist2) {
                gem.collected = true
                gem.respawnTimer = if (raceMode == RaceMode.FREE_HUNT) 7.5f else 24f
                raceGemsCollected++
                raceGemCoins += gem.tier.coinValue
                nitro = (nitro + gem.tier.nitroBonus).coerceAtMost(1f)
                val burstCount = 18 + gem.tier.ordinal * 4
                synchronized(pendingGemBursts) {
                    pendingGemBursts.add(
                        GemBurstEvent(
                            gem.pos.x, gem.pos.y, gem.pos.z,
                            gem.tier.r, gem.tier.g, gem.tier.b, burstCount
                        )
                    )
                }
                onGemCollected?.invoke(gem)
            }
        }
    }

    fun getPlayerRank(): Int {
        if (raceMode != RaceMode.RALLY) return 1
        val pProg = player.progress(track.totalLength)
        var rank = 1
        for (i in 1 until cars.size) {
            if (cars[i].progress(track.totalLength) > pProg) rank++
        }
        return rank
    }

    private var cachedOutlineTrackType: TrackType? = null
    private var cachedOutlineXZ: FloatArray = FloatArray(0)

    private fun getCachedOutlineXZ(): FloatArray {
        val curTrack = track
        if (cachedOutlineTrackType == curTrack.type && cachedOutlineXZ.isNotEmpty()) {
            return cachedOutlineXZ
        }
        val pts = 55
        val arr = FloatArray(pts * 2)
        val step = (curTrack.segmentCount / pts).coerceAtLeast(1)
        for (i in 0 until pts) {
            val s = curTrack.sampleAtIndex((i * step) % curTrack.segmentCount)
            arr[i * 2] = s.center.x
            arr[i * 2 + 1] = s.center.z
        }
        cachedOutlineTrackType = curTrack.type
        cachedOutlineXZ = arr
        return arr
    }

    fun getSnapshot(): HudSnapshot {
        val mph = (player.speed * 2.23694f).toInt().coerceAtLeast(0)
        val kmh = (player.speed * 3.6f).toInt().coerceAtLeast(0)
        val cd = kotlin.math.ceil(countdownTimer).toInt().coerceIn(0, 3)

        val rivals = if (raceMode == RaceMode.TIME_TRIAL) {
            FloatArray(0)
        } else {
            val arr = FloatArray((cars.size - 1).coerceAtLeast(0) * 2)
            for (i in 1 until cars.size) {
                arr[(i - 1) * 2] = cars[i].pos.x
                arr[(i - 1) * 2 + 1] = cars[i].pos.z
            }
            arr
        }

        val activeGems = gems
        val rareList = ArrayList<Float>(activeGems.size * 3)
        for (g in activeGems) {
            if (!g.collected && g.tier.ordinal >= GemTier.GOLD.ordinal) {
                rareList.add(g.pos.x)
                rareList.add(g.pos.z)
                rareList.add(g.tier.ordinal.toFloat())
            }
        }
        val gemsRadar = rareList.toFloatArray()

        return HudSnapshot(
            state = state,
            rank = getPlayerRank(),
            totalCars = if (raceMode == RaceMode.TIME_TRIAL) 1 else cars.size,
            speedMph = mph,
            lap = player.lap.coerceAtMost(totalLaps),
            totalLaps = totalLaps,
            nitro = nitro,
            isBoosting = (inputBoost || sensorBoost) && nitro > 0.02f && state == RaceState.RACING,
            countdownValue = cd,
            raceTimeSec = raceTime,
            bestTimeSec = bestTime,
            inWater = player.inWater,
            fogBoost = currentFogBoost,
            trackType = getSelectedTrackType(),
            gemsCollected = raceGemsCollected,
            gemCoins = raceGemCoins,
            isOpenWorld = track.type.isOpenWorld,
            isOffTrack = isOffTrack,
            offTrackDistM = offTrackDistM,
            returnArrowDeg = returnArrowDeg,
            isBraking = (inputBrake || sensorBrake) && state == RaceState.RACING,
            speedKmh = kmh,
            rpmNorm = currentRpmNorm,
            gear = currentGear,
            isDrifting = isDriftingNow && state == RaceState.RACING,
            isAirborne = player.isAirborne && state == RaceState.RACING,
            raceMode = raceMode,
            huntRemainingSec = huntRemainingSec,
            playerX = player.pos.x,
            playerZ = player.pos.z,
            playerYaw = player.yaw,
            rivalsXZ = rivals,
            gemsRadar = gemsRadar,
            trackOutlineXZ = getCachedOutlineXZ()
        )
    }
}
