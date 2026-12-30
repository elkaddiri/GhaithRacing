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
    var aiLaneTimer: Float = 0f
) {
    fun progress(trackLen: Float): Float = (lap - 1) * trackLen + s
}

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
    val gemCoins: Int = 0
)

/**
 * Core racing simulation: player handling, 11 AI desert racers, laps,
 * ranking, collisions, nitro boost, collectible 3D diamonds & live selectable biomes.
 */
class GameEngine(@Volatile var track: DesertTrack = DesertTrack(TrackType.CANYON)) {
    val totalLaps = 3
    val cars = ArrayList<CarEntity>(12)
    @Volatile var gems: List<GemPickup> = emptyList()
        private set
    val player: CarEntity

    @Volatile private var pendingTrackType: TrackType? = null

    fun getSelectedTrackType(): TrackType = pendingTrackType ?: track.type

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

    // Input state (updated from UI touch controls — takes priority when active)
    @Volatile var inputSteer: Float = 0f   // -1 left, +1 right
    @Volatile var inputBrake: Boolean = false
    @Volatile var inputBoost: Boolean = false

    // Combined sensor inputs (from SensorController)
    @Volatile var sensorSteer: Float = 0f
    @Volatile var sensorBrake: Boolean = false
    @Volatile var sensorBoost: Boolean = false
    @Volatile var ambientDaylight: Float = 0.55f

    // Optional haptic & reward event hooks (wired by MainActivity)
    var onImpact: ((Float) -> Unit)? = null
    var onWaterRumble: (() -> Unit)? = null
    var onLapComplete: (() -> Unit)? = null
    var onRaceFinished: ((rank: Int, raceTimeSec: Float, stats: RaceStats) -> Unit)? = null
    var onPeakSpeed: ((Int) -> Unit)? = null
    var onGemCollected: ((GemPickup) -> Unit)? = null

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
            hasFlag = true,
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
                aiBaseSpeed = 40.5f + (idx % 4) * 2.2f + (if (arch == 5 || arch == 1) 1.5f else 0f)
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
        state = RaceState.COUNTDOWN
        raceOvertakes = 0
        lastTrackedRank = 7
        raceWaterCrossings = 0
        wasInWater = false
        raceBoostSec = 0f
        raceMaxMph = 0
        peakSpeedReported = 0
        raceGemsCollected = 0
        raceGemCoins = 0
        player.s = 16f
        player.lateral = 0f
        player.lap = 1
        player.speed = 0f
        player.steerAngle = 0f
        player.headingOffset = 0f
        player.finished = false
        player.finishTime = 0f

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
        player.s = 16f
        player.lateral = 0f
        player.lap = 1
        player.speed = 28f
        player.steerAngle = 0f
        player.lateralVel = 0f
        player.headingOffset = 0f
        player.roll = 0f
        player.pitch = 0f
        player.wetness = 0f
        player.inWater = false
        player.finished = false
        player.finishTime = 0f
        val startS = floatArrayOf(56f, 48f, 42f, 36f, 30f, 24f, 14f, 11f, 4f, 2f, -4f)
        val startL = floatArrayOf(-3.6f, 3.4f, -0.4f, 5.2f, -4.4f, 2.8f, -5.0f, 4.8f, -3.0f, 3.2f, -0.6f)
        for (i in 1 until cars.size) {
            val c = cars[i]
            val ws = if (startS[i - 1] < 0f) startS[i - 1] + track.totalLength else startS[i - 1]
            c.s = ws
            c.lateral = startL[i - 1]
            c.aiTargetLat = startL[i - 1]
            c.lap = if (startS[i - 1] < 0f) 0 else 1
            c.speed = 28f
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
        val dt = rawDt.coerceIn(0.001f, 0.05f)
        time += dt

        when (state) {
            RaceState.TITLE -> {
                // Slow cinematic demo cruise in title screen
                for (c in cars) {
                    c.speed = 32f
                    advanceCarAlongTrack(c, c.speed * dt)
                    c.wheelSpin += c.speed * dt * 2.1f
                }
                syncAllCarTransforms()
                return
            }
            RaceState.PAUSED -> return
            RaceState.COUNTDOWN -> {
                countdownTimer -= dt
                if (countdownTimer <= 0f) {
                    state = RaceState.RACING
                }
                syncAllCarTransforms()
                return
            }
            RaceState.FINISHED -> {
                // Gently coast to a stop
                for (c in cars) {
                    c.speed *= (1f - 1.5f * dt)
                    advanceCarAlongTrack(c, c.speed * dt)
                    c.wheelSpin += c.speed * dt * 2.1f
                }
                syncAllCarTransforms()
                return
            }
            RaceState.RACING -> {
                raceTime += dt
            }
        }

        // Player physics
        updatePlayer(dt)

        // AI opponents
        for (i in 1 until cars.size) {
            updateAI(cars[i], dt)
        }

        // Car-to-car soft bounce collisions
        resolveCollisions()

        syncAllCarTransforms()

        if (state == RaceState.RACING) {
            val curRank = getPlayerRank()
            if (curRank < lastTrackedRank) {
                raceOvertakes += (lastTrackedRank - curRank)
            }
            lastTrackedRank = curRank
            updateGems(dt)
        }

        // Smooth volumetric fog boost factor based on track zone
        val targetFog = track.sampleAtS(player.s).fogFactor
        currentFogBoost = MathUtil.lerp(currentFogBoost, targetFog, dt * 1.4f)
    }

    private fun updatePlayer(dt: Float) {
        val sample = track.sampleAtS(player.s)
        val absLat = abs(player.lateral)
        val offRoad = absLat > sample.halfWidth - 1.1f
        val isWater = sample.waterDepth > 0.08f
        if (isWater && !wasInWater) {
            raceWaterCrossings++
        }
        wasInWater = isWater
        player.inWater = isWater
        player.wetness = MathUtil.lerp(player.wetness, if (isWater) 1f else 0f, dt * (if (isWater) 2.5f else 0.14f))
        if (isWater && player.speed > 18f) {
            onWaterRumble?.invoke()
        }

        // Seamless touch override over live phone sensors
        val effectiveSteer = if (abs(inputSteer) > 0.05f) inputSteer else sensorSteer
        val effectiveBrake = inputBrake || sensorBrake
        val effectiveBoost = inputBoost || sensorBoost

        // Nitro boost management
        val isBoosting = effectiveBoost && nitro > 0.02f && !effectiveBrake
        if (isBoosting) {
            nitro = (nitro - 0.34f * dt).coerceAtLeast(0f)
            raceBoostSec += dt
        } else {
            nitro = (nitro + 0.11f * dt).coerceAtMost(1f)
        }

        val curMph = (player.speed * 2.23694f).toInt().coerceAtLeast(0)
        if (curMph > raceMaxMph) {
            raceMaxMph = curMph
            if (curMph >= 118 && peakSpeedReported < 118) {
                peakSpeedReported = curMph
                onPeakSpeed?.invoke(curMph)
            }
        }

        val maxSpeed = (if (isBoosting) 62f else 50.5f) *
            (if (isWater) 0.90f else 1.0f) *
            (if (offRoad) 0.78f else 1.0f)

        val accel = if (isBoosting) 36f else 22f
        if (effectiveBrake) {
            player.speed = (player.speed - 34f * dt).coerceAtLeast(10f)
        } else if (player.speed < maxSpeed) {
            player.speed = (player.speed + accel * dt).coerceAtMost(maxSpeed)
        } else {
            player.speed = MathUtil.lerp(player.speed, maxSpeed, dt * 3.0f)
        }

        // Steering responsiveness + slight drift feel
        val targetSteer = MathUtil.clamp(effectiveSteer, -1f, 1f) * 0.42f
        player.steerAngle = MathUtil.lerp(player.steerAngle, targetSteer, dt * 9.0f)

        val latTargetVel = effectiveSteer * (14.5f + player.speed * 0.16f)
        player.lateralVel = MathUtil.lerp(player.lateralVel, latTargetVel, dt * 7.2f)
        player.lateral += player.lateralVel * dt

        // Soft canyon rock wall bounce + haptic impact
        val wallLimit = sample.halfWidth - 1.15f
        if (player.lateral > wallLimit) {
            player.lateral = wallLimit
            player.lateralVel = -abs(player.lateralVel) * 0.35f
            player.speed *= 0.95f
            onImpact?.invoke(0.65f)
        } else if (player.lateral < -wallLimit) {
            player.lateral = -wallLimit
            player.lateralVel = abs(player.lateralVel) * 0.35f
            player.speed *= 0.95f
            onImpact?.invoke(0.65f)
        }

        player.headingOffset = MathUtil.lerp(player.headingOffset, effectiveSteer * 0.22f, dt * 8.0f)
        player.roll = MathUtil.lerp(player.roll, -effectiveSteer * 0.085f, dt * 8.0f)
        player.pitch = MathUtil.lerp(player.pitch, if (isBoosting) -0.045f else if (effectiveBrake) 0.055f else 0f, dt * 7.0f)

        advanceCarAlongTrack(player, player.speed * dt)
        player.wheelSpin += player.speed * dt * 2.15f
    }

    private fun updateAI(car: CarEntity, dt: Float) {
        val sample = track.sampleAtS(car.s)
        car.inWater = sample.waterDepth > 0.08f
        car.wetness = MathUtil.lerp(car.wetness, if (car.inWater) 1f else 0f, dt * (if (car.inWater) 2.5f else 0.14f))

        car.aiLaneTimer -= dt
        if (car.aiLaneTimer <= 0f) {
            car.aiLaneTimer = 1.4f + rng.nextFloat() * 2.5f
            car.aiTargetLat = (rng.nextFloat() * 1.65f - 0.825f) * (sample.halfWidth - 2.0f)
        }

        // Gentle rubber-banding so the 12-car desert pack stays exciting and cinematic!
        val playerProg = player.progress(track.totalLength)
        val aiProg = car.progress(track.totalLength)
        val gap = playerProg - aiProg // positive means player is ahead
        val rubberBand = MathUtil.clamp(gap * 0.068f, -6.5f, 9.0f)
        val targetSpeed = (car.aiBaseSpeed + rubberBand) * (if (car.inWater) 0.91f else 1f)
        car.speed = MathUtil.lerp(car.speed, targetSpeed, dt * 2.1f)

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
                car.lap++
                if (car.lap > totalLaps) {
                    car.finished = true
                    car.finishTime = raceTime
                    if (car.isPlayer) {
                        onLapComplete?.invoke()
                        if (bestTime == 0f || raceTime < bestTime) bestTime = raceTime
                        val finalRank = getPlayerRank()
                        val finalStats = RaceStats(
                            trackType = track.type,
                            overtakes = raceOvertakes,
                            waterCrossings = raceWaterCrossings,
                            boostSec = raceBoostSec,
                            maxSpeedMph = raceMaxMph,
                            usedSensors = false,
                            usedWheel = false,
                            gemsCollected = raceGemsCollected,
                            gemCoins = raceGemCoins
                        )
                        state = RaceState.FINISHED
                        onRaceFinished?.invoke(finalRank, raceTime, finalStats)
                    } else {
                        // Ignore AI finish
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
                var ds = a.s - b.s
                if (ds > track.totalLength * 0.5f) ds -= track.totalLength
                if (ds < -track.totalLength * 0.5f) ds += track.totalLength
                val dl = a.lateral - b.lateral
                val minLen = if (a.archetype == 3 || b.archetype == 3) 5.1f else 4.5f
                val minWid = if (a.archetype == 3 || b.archetype == 3) 2.55f else 2.25f
                if (abs(ds) < minLen && abs(dl) < minWid) {
                    val pushLat = (minWid - abs(dl)) * 0.45f * (if (dl >= 0f) 1f else -1f)
                    val limA = track.sampleAtS(a.s).halfWidth - 1.4f
                    val limB = track.sampleAtS(b.s).halfWidth - 1.4f
                    a.lateral = MathUtil.clamp(a.lateral + pushLat, -limA, limA)
                    b.lateral = MathUtil.clamp(b.lateral - pushLat, -limB, limB)
                    // Gentle longitudinal nudge if cars overlap straight nose-to-tail (clamped so s=0 never false-wraps a lap!)
                    if (abs(dl) < 1.2f) {
                        val pushS = (minLen - abs(ds)) * 0.14f * (if (ds >= 0f) 1f else -1f)
                        a.s = (a.s + pushS).coerceIn(0f, track.totalLength - 0.01f)
                        b.s = (b.s - pushS).coerceIn(0f, track.totalLength - 0.01f)
                    }
                    if (a.isPlayer) {
                        a.speed *= 0.97f
                        onImpact?.invoke(0.9f)
                    }
                    if (b.isPlayer) {
                        b.speed *= 0.97f
                        onImpact?.invoke(0.9f)
                    }
                }
            }
        }
    }

    private fun syncAllCarTransforms() {
        for (c in cars) {
            val sample = track.sampleAtS(c.s)
            val gy = track.getGroundHeight(c.s, c.lateral)
            val bounce = sin(time * 12f + c.id * 1.7f) * 0.032f * (c.speed / 45f)
            c.pos.set(
                sample.center.x + sample.right.x * c.lateral,
                gy + bounce,
                sample.center.z + sample.right.z * c.lateral
            )
            c.yaw = sample.yaw - c.headingOffset
            // Match real 3D track slope angle so climbing hills and dipping into the oasis river feels grounded
            val horiz = kotlin.math.sqrt(sample.forward.x * sample.forward.x + sample.forward.z * sample.forward.z).coerceAtLeast(1e-4f)
            val slopePitch = -kotlin.math.atan2(sample.forward.y, horiz)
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

        val newGems = ArrayList<GemPickup>(count)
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
        gems = newGems
    }

    private fun updateGems(dt: Float) {
        val len = track.totalLength
        val p = player
        val activeGems = gems
        for (gem in activeGems) {
            if (gem.collected) {
                gem.respawnTimer -= dt
                if (gem.respawnTimer <= 0f) {
                    gem.collected = false
                }
                continue
            }
            var ds = gem.s - p.s
            if (ds > len * 0.5f) ds -= len
            if (ds < -len * 0.5f) ds += len
            val dl = gem.lateral - p.lateral
            if (abs(ds) < 3.9f && abs(dl) < 3.05f) {
                gem.collected = true
                gem.respawnTimer = 24f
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
        val pProg = player.progress(track.totalLength)
        var rank = 1
        for (i in 1 until cars.size) {
            if (cars[i].progress(track.totalLength) > pProg) rank++
        }
        return rank
    }

    fun getSnapshot(): HudSnapshot {
        val mph = (player.speed * 2.23694f).toInt().coerceAtLeast(0)
        val cd = kotlin.math.ceil(countdownTimer).toInt().coerceIn(0, 3)
        return HudSnapshot(
            state = state,
            rank = getPlayerRank(),
            totalCars = cars.size,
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
            gemCoins = raceGemCoins
        )
    }
}
