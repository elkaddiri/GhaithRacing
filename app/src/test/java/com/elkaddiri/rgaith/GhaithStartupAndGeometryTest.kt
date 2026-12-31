package com.elkaddiri.rgaith

import com.elkaddiri.rgaith.game.DesertTrack
import com.elkaddiri.rgaith.game.GameEngine
import com.elkaddiri.rgaith.game.RaceState
import com.elkaddiri.rgaith.game.TrackType
import com.elkaddiri.rgaith.gl.MeshBuilder
import com.elkaddiri.rgaith.gl.Shaders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GhaithStartupAndGeometryTest {

    private fun assertValidFloats(data: FloatArray, stride: Int, label: String, allowEmpty: Boolean = false) {
        if (!allowEmpty) {
            assertTrue("$label should not be empty", data.isNotEmpty())
        }
        assertEquals("$label float count must be divisible by stride $stride", 0, data.size % stride)
        for (i in data.indices) {
            val v = data[i]
            assertTrue("$label contains NaN/Infinite at index $i", v.isFinite())
        }
    }

    @Test
    fun allBiomesBuildTerrainAndWaterWithoutCrashOrNaN() {
        for (type in TrackType.values()) {
            val track = DesertTrack(type)
            assertTrue("${type.name} should have positive length", track.totalLength > 100f)
            assertTrue("${type.name} segments should exist", track.segmentCount >= 360)

            // Verify terrain mesh vertex buffer generation end-to-end (catches cols/array index bugs!)
            val terrainFloats = MeshBuilder.buildTerrainFloats(track)
            assertValidFloats(terrainFloats, 12, "Terrain(${type.name})")

            // Verify water mesh buffer
            val waterFloats = MeshBuilder.buildWaterFloats(track)
            assertValidFloats(waterFloats, 5, "Water(${type.name})", allowEmpty = (type == TrackType.OPEN_ERG))

            // Verify ground height & analytic normal sampling across interior and open-world outer grid
            val s0 = track.sampleAtIndex(0)
            val n0 = track.getWorldGroundNormal(s0.center.x, s0.center.z, s0)
            assertTrue("Normal length ~1", kotlin.math.abs(n0.length() - 1f) < 1e-2f)
            for (coord in floatArrayOf(-800f, -400f, 0f, 400f, 800f)) {
                val h = track.getWorldGroundHeight(coord, coord)
                val n = track.getWorldGroundNormal(coord, -coord)
                assertTrue("Height finite for ${type.name}", h.isFinite())
                assertTrue("Normal finite for ${type.name}", n.x.isFinite() && n.y.isFinite() && n.z.isFinite())
            }
        }
    }

    @Test
    fun allVehicleAndPropMeshesBuildWithValidStrides() {
        assertValidFloats(MeshBuilder.buildSkyDomeFloats(), 3, "SkyDome")
        assertValidFloats(MeshBuilder.buildPlayerCarFloats(), 10, "Defender110")
        assertValidFloats(MeshBuilder.buildLicensePlatesFloats(), 8, "Plates_2234-A-9")
        assertValidFloats(MeshBuilder.buildWheelFloats(), 10, "BeadlockWheel")
        assertValidFloats(MeshBuilder.buildFlagClothFloats(), 5, "FlagCloth")
        assertValidFloats(MeshBuilder.buildDiamondFloats(), 6, "Diamond")
        assertValidFloats(MeshBuilder.buildDiamondHaloFloats(), 6, "DiamondHalo")
        for (arch in 0..5) {
            assertValidFloats(MeshBuilder.buildRivalCarFloats(arch), 10, "RivalCar($arch)")
        }
    }

    @Test
    fun engineStartupSimulationAndBiomeSwitchingWorkCleanly() {
        val engine = GameEngine()
        assertEquals(RaceState.TITLE, engine.state)
        assertEquals(12, engine.cars.size)
        assertFalse("Player Defender 110 flag should be removed", engine.player.hasFlag)
        // Step TITLE screen frames (first launch!)
        repeat(30) {
            engine.step(0.016f)
        }
        // Switch through biomes and run live countdown + racing frames
        for (type in TrackType.values()) {
            engine.requestTrackType(type)
            engine.step(0.016f)
            assertEquals(type, engine.track.type)
            engine.startRace()
            repeat(60) {
                engine.inputSteer = 0.35f
                engine.inputBoost = (it % 10 < 5)
                engine.step(0.016f)
            }
            for (c in engine.cars) {
                assertTrue("${type.name} car pos finite", c.pos.x.isFinite() && c.pos.y.isFinite() && c.pos.z.isFinite())
            }
        }
    }

    @Test
    fun highSpeedAccelerationAndNoSlowMotionClamp() {
        for (type in arrayOf(TrackType.CANYON, TrackType.DESERT)) {
            val engine = GameEngine(DesertTrack(type))
            engine.startRace()
            // Advance past 2.6s countdown
            repeat(60) { engine.step(0.05f) }
            assertEquals(RaceState.RACING, engine.state)

            // Normal throttle (3.0 seconds) should reach >= 58 m/s (~130 mph)
            repeat(60) { engine.step(0.05f) }
            assertTrue(
                "${type.name} base speed (${engine.player.speed}) should exceed 58 m/s",
                engine.player.speed >= 58f
            )

            // Engage Nitro boost (1.5 seconds) -> should exceed 74 m/s (~165 mph)
            engine.inputBoost = true
            repeat(20) { engine.step(0.075f) }
            assertTrue(
                "${type.name} nitro speed (${engine.player.speed}) should exceed 74 m/s",
                engine.player.speed >= 74f
            )
            assertTrue(
                "0.075s frame step should not be clamped down to slow-motion 0.05s",
                engine.raceTime > 3.0f + 20 * 0.070f
            )
        }
    }

    @Test
    fun shaderSourcesContainNoLeftoverTyposAndMatchExpectedUniforms() {
        val terrain = Shaders.TERRAIN_FRAG
        assertTrue("roadOrganic must be used instead of undeclared rockOrganic", !terrain.contains("rockOrganic"))
        assertTrue(terrain.contains("uniform sampler2D uDetailAlbedo"))
        assertTrue(terrain.contains("uniform sampler2D uDetailNormal"))
        assertTrue(terrain.contains("uniform vec3 uCarPositions[12]"))
        assertTrue(terrain.contains("uniform float uRainWetness"))
        assertTrue(terrain.contains("uniform float uHeadlightPower"))
        assertTrue(Shaders.SKY_FRAG.contains("uniform float uNightFactor"))
        assertTrue(Shaders.WATER_FRAG.contains("uniform float uHeadlightPower"))
        assertTrue(Shaders.CAR_FRAG.contains("float isGlass"))
        assertTrue(Shaders.CAR_FRAG.contains("uniform float uUseBodyTint"))
        assertTrue(Shaders.CAR_FRAG.contains("uniform vec3 uBodyTint"))
        assertTrue(Shaders.CAR_FRAG.contains("uniform float uGhostMode"))
        assertTrue(Shaders.POST_FRAG.contains("sampleSceneFXAA"))
        assertTrue(Shaders.POST_FRAG.contains("edgeBlurAmt"))
    }

    @Test
    fun driftGearboxRadarAndRaceModesWorkCleanly() {
        // Test RALLY drift mechanics, nitro recharge, 6-speed gearbox & mini-map radar arrays
        val engine = GameEngine(DesertTrack(TrackType.OPEN_ERG))
        var driftRewardFired = false
        engine.onDriftComplete = { sec, coins ->
            if (sec >= 0.4f && coins > 0) driftRewardFired = true
        }
        engine.upgradeMods = com.elkaddiri.rgaith.game.UpgradeModifiers(
            engineLevel = 5, turboLevel = 5, tiresLevel = 5, suspensionLevel = 5
        )
        assertTrue(engine.upgradeMods.topSpeedBonusMs > 10f)
        assertTrue(engine.upgradeMods.nitroDrainMult < 0.7f)

        engine.startRace()
        repeat(60) { engine.step(0.05f) } // pass countdown -> RACING
        assertEquals(RaceState.RACING, engine.state)

        // Accelerate to high speed (upshift >= G3)
        repeat(45) { engine.step(0.05f) }
        val preSnap = engine.getSnapshot()
        assertTrue("Gear should upshift past G1 at speed", preSnap.gear >= 3)
        assertTrue("Track outline should populate mini-map", preSnap.trackOutlineXZ.size >= 40)
        assertTrue("Rivals radar should hold 11 opponents", preSnap.rivalsXZ.size == 22)

        // Initiate handbrake drift with steering and verify active drift + completion reward
        engine.inputDrift = true
        engine.inputSteer = 0.75f
        repeat(16) { engine.step(0.05f) } // 0.8s drift
        assertTrue("Player should register active drift", engine.isPlayerDrifting())
        engine.inputDrift = false
        engine.inputSteer = 0f
        engine.step(0.05f)
        assertTrue("Releasing drift >=0.45s should award drift coins", driftRewardFired)

        // Test TIME_TRIAL solo telemetry (ghost challenger, no AI racers on radar/grid)
        engine.raceMode = com.elkaddiri.rgaith.game.RaceMode.TIME_TRIAL
        engine.startRace()
        val ttSnap = engine.getSnapshot()
        assertEquals(1, ttSnap.totalCars)
        assertTrue(ttSnap.rivalsXZ.isEmpty())

        // Test FREE_HUNT 90-second timer mode & AI roaming pack
        engine.raceMode = com.elkaddiri.rgaith.game.RaceMode.FREE_HUNT
        engine.startRace()
        repeat(60) { engine.step(0.05f) } // finish countdown
        val huntSnap = engine.getSnapshot()
        assertTrue("Free Hunt timer should start <= 90s and tick down", huntSnap.huntRemainingSec in 85f..90f)
    }
}
