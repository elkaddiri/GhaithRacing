package com.elkaddiri.rgaith.gl

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import com.elkaddiri.rgaith.audio.EngineAudio
import com.elkaddiri.rgaith.game.CarEntity
import com.elkaddiri.rgaith.game.GameEngine
import com.elkaddiri.rgaith.game.HudSnapshot
import com.elkaddiri.rgaith.game.RaceMode
import com.elkaddiri.rgaith.game.RaceState
import com.elkaddiri.rgaith.game.TimeOfDay
import com.elkaddiri.rgaith.game.TrackType
import com.elkaddiri.rgaith.game.WeatherMode
import com.elkaddiri.rgaith.math.MathUtil
import com.elkaddiri.rgaith.math.Vec3
import com.elkaddiri.rgaith.sensors.SensorController
import com.elkaddiri.rgaith.sensors.SensorHudInfo
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Six distinct racing camera angles & cinematic shots for GHAITH (غيث).
 */
enum class CameraMode(val labelAr: String, val labelEn: String) {
    CHASE("مطاردة", "CHASE"),
    FAR_CHASE("بعيدة", "WIDE"),
    HOOD("غطاء المحرك", "HOOD"),
    BUMPER("أرضية سريعة", "LOW"),
    WHEEL("جانبية", "SIDE"),
    CINEMATIC("سينمائية", "DRONE");

    fun next(): CameraMode {
        val all = values()
        return all[(ordinal + 1) % all.size]
    }
}

/**
 * Photorealistic OpenGL ES 3.0 multi-pass renderer:
 *  - Pass 1: 2048x2048 directional depth shadow map (3x3 PCF soft shadows under cars, wheels, cliffs & arches)
 *  - Pass 2: Offscreen HDR linear PBR pass (Rayleigh/Mie sky, Cook-Torrance GGX terrain & cars,
 *            Voronoi cracked mud normal maps, stratified canyon rock, Fresnel water caustics, SSS flags, sun-lit dust)
 *  - Pass 3: Full-screen cinematic post-processing (thresholded bloom, ACES filmic tone mapping, sRGB gamma & vignette)
 */
class GameRenderer(
    val engine: GameEngine,
    private val audio: EngineAudio,
    private val sensors: SensorController,
    private val onHudUpdate: (HudSnapshot, SensorHudInfo) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile
    var cameraMode: CameraMode = CameraMode.CHASE

    @Volatile
    var timeOfDay: TimeOfDay = TimeOfDay.AUTO

    @Volatile
    var liveryRgb: FloatArray = floatArrayOf(0.18f, 0.36f, 0.23f)

    @Volatile
    private var pendingLandingBurst = false

    fun triggerJumpLandingBurst() {
        pendingLandingBurst = true
    }

    @Volatile
    private var snapCameraNextFrame = false

    fun cycleCamera(): CameraMode {
        val nextMode = cameraMode.next()
        cameraMode = nextMode
        snapCameraNextFrame = true
        return nextMode
    }

    private lateinit var shadowShader: ShaderProgram
    private lateinit var skyShader: ShaderProgram
    private lateinit var terrainShader: ShaderProgram
    private lateinit var waterShader: ShaderProgram
    private lateinit var carShader: ShaderProgram
    private lateinit var flagShader: ShaderProgram
    private lateinit var particleShader: ShaderProgram
    private lateinit var postShader: ShaderProgram
    private lateinit var plateShader: ShaderProgram
    private lateinit var diamondShader: ShaderProgram

    private lateinit var skyMesh: GpuMesh
    private lateinit var terrainMesh: GpuMesh
    private lateinit var waterMesh: GpuMesh
    private lateinit var playerCarMesh: GpuMesh
    private lateinit var platesMesh: GpuMesh
    private val rivalMeshes = ArrayList<GpuMesh>(6)
    private lateinit var wheelMesh: GpuMesh
    private lateinit var flagMesh: GpuMesh
    private lateinit var diamondMesh: GpuMesh
    private lateinit var diamondHaloMesh: GpuMesh
    private lateinit var quadMesh: GpuMesh
    private val particles = ParticleSystem(1600)
    private val gemBurstScratch = ArrayList<GameEngine.GemBurstEvent>(8)

    private lateinit var roadTex: ProceduralTextures.RoadTextures
    private lateinit var rockTex: ProceduralTextures.RockTextures
    private lateinit var detailTex: ProceduralTextures.DetailTextures
    private val carShadowData = FloatArray(36)
    private var weatherTex = 0
    private var plateTex = 0

    // Shadow Map FBO
    private val shadowSize = 1024
    private var shadowFbo = 0
    private var shadowDepthTex = 0

    // Scene Offscreen FBO (for Bloom + ACES Post-Processing)
    private var sceneFbo = 0
    private var sceneColorTex = 0
    private var sceneDepthRbo = 0
    private var useHalfFloatFbo = false
    private var fboWidth = 0
    private var fboHeight = 0

    private val projMat = FloatArray(16)
    private val viewMat = FloatArray(16)
    private val viewProjMat = FloatArray(16)
    private val skyViewMat = FloatArray(16)
    private val skyViewProjMat = FloatArray(16)
    private val lightViewMat = FloatArray(16)
    private val lightProjMat = FloatArray(16)
    private val lightSpaceMat = FloatArray(16)
    private val lightMvpMat = FloatArray(16)
    private val modelMat = FloatArray(16)
    private val wheelMat = FloatArray(16)
    private val flagMat = FloatArray(16)
    private val flagLocalMat = FloatArray(16)
    private val wheelLocalMat = FloatArray(16)
    private val identityMat = FloatArray(16)

    private var camPos = Vec3(0f, 5f, -10f)
    private var camTarget = Vec3(0f, 2f, 10f)
    private var camFov = 58f
    private var camRoll = 0f
    private var lastCinematicShot = -1
    private var boostSmooth = 0f
    private var builtTrackType: TrackType = engine.track.type
    private var screenWidth = 1080
    private var screenHeight = 2400

    private var lastFrameNs = System.nanoTime()
    private var hudAccum = 0f
    private var emitAccum = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // EGL context recreation invalidates all prior GL object handles
        shadowFbo = 0
        shadowDepthTex = 0
        sceneFbo = 0
        sceneColorTex = 0
        sceneDepthRbo = 0
        fboWidth = 0
        fboHeight = 0

        GLES30.glClearColor(0.86f, 0.56f, 0.28f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        Matrix.setIdentityM(identityMat, 0)

        val exts = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        useHalfFloatFbo = exts.contains("EXT_color_buffer_half_float") || exts.contains("EXT_color_buffer_float")

        shadowShader = ShaderProgram(Shaders.SHADOW_VERT, Shaders.SHADOW_FRAG, "shadow")
        skyShader = ShaderProgram(Shaders.SKY_VERT, Shaders.SKY_FRAG, "sky")
        terrainShader = ShaderProgram(Shaders.TERRAIN_VERT, Shaders.TERRAIN_FRAG, "terrain")
        waterShader = ShaderProgram(Shaders.WATER_VERT, Shaders.WATER_FRAG, "water")
        carShader = ShaderProgram(Shaders.CAR_VERT, Shaders.CAR_FRAG, "car")
        flagShader = ShaderProgram(Shaders.FLAG_VERT, Shaders.FLAG_FRAG, "flag")
        particleShader = ShaderProgram(Shaders.PARTICLE_VERT, Shaders.PARTICLE_FRAG, "particle")
        postShader = ShaderProgram(Shaders.POST_VERT, Shaders.POST_FRAG, "post")
        plateShader = ShaderProgram(Shaders.PLATE_VERT, Shaders.PLATE_FRAG, "plate")
        diamondShader = ShaderProgram(Shaders.DIAMOND_VERT, Shaders.DIAMOND_FRAG, "diamond")

        // Generate 512x512 seamless PBR procedural textures + 2234-A-9 license plate
        roadTex = ProceduralTextures.createRoadTextures(512)
        rockTex = ProceduralTextures.createRockTextures(512)
        detailTex = ProceduralTextures.createDetailTextures(512)
        weatherTex = ProceduralTextures.createWeatheringTexture(256)
        plateTex = ProceduralTextures.createLicensePlateTexture("2234-A-9")

        skyMesh = MeshBuilder.buildSkyDome(960f)
        terrainMesh = MeshBuilder.buildCanyonTerrain(engine.track)
        waterMesh = MeshBuilder.buildWaterSurface(engine.track)
        playerCarMesh = MeshBuilder.buildPlayerCarBody()
        platesMesh = MeshBuilder.buildLicensePlatesMesh()
        rivalMeshes.clear()
        for (arch in 0..5) {
            rivalMeshes.add(MeshBuilder.buildRivalCarBody(arch))
        }
        wheelMesh = MeshBuilder.buildWheel()
        flagMesh = MeshBuilder.buildFlagCloth()
        diamondMesh = MeshBuilder.buildDiamond()
        diamondHaloMesh = MeshBuilder.buildDiamondHalo()
        quadMesh = MeshBuilder.buildFullscreenQuad()
        particles.initGL()

        initShadowFbo()
        lastFrameNs = System.nanoTime()
    }

    private fun initShadowFbo() {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        shadowFbo = fbos[0]
        shadowDepthTex = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
            shadowSize, shadowSize, 0,
            GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_TEXTURE_2D, shadowDepthTex, 0
        )
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.w("GhaithRenderer", "Shadow FBO incomplete: $status")
            shadowFbo = 0
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun ensureSceneFbo(width: Int, height: Int) {
        val targetPixels = 1_150_000f
        val rawPixels = width.toFloat() * height.toFloat()
        val scale = if (rawPixels > targetPixels) {
            kotlin.math.sqrt(targetPixels / rawPixels).coerceIn(0.68f, 1.0f)
        } else {
            1.0f
        }
        val scaledW = (width * scale).toInt().coerceAtLeast(360)
        val scaledH = (height * scale).toInt().coerceAtLeast(480)
        if (sceneFbo != 0 && fboWidth == scaledW && fboHeight == scaledH) return
        if (sceneFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(sceneFbo), 0)
            GLES30.glDeleteTextures(1, intArrayOf(sceneColorTex), 0)
            GLES30.glDeleteRenderbuffers(1, intArrayOf(sceneDepthRbo), 0)
            sceneFbo = 0
        }

        fboWidth = scaledW
        fboHeight = scaledH

        val fbos = IntArray(1)
        val texs = IntArray(1)
        val rbos = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        GLES30.glGenRenderbuffers(1, rbos, 0)
        sceneFbo = fbos[0]
        sceneColorTex = texs[0]
        sceneDepthRbo = rbos[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
        val internalFmt = if (useHalfFloatFbo) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
        val pixType = if (useHalfFloatFbo) GLES30.GL_HALF_FLOAT else GLES30.GL_UNSIGNED_BYTE
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, internalFmt,
            scaledW, scaledH, 0, GLES30.GL_RGBA, pixType, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, sceneDepthRbo)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, scaledW, scaledH)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, sceneColorTex, 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, sceneDepthRbo)

        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE && useHalfFloatFbo) {
            Log.w("GhaithRenderer", "Half-float scene FBO failed ($status), falling back to RGBA8")
            useHalfFloatFbo = false
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            sceneFbo = 0
            ensureSceneFbo(width, height)
            return
        }
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.w("GhaithRenderer", "Scene FBO incomplete: $status")
            sceneFbo = 0
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        screenWidth = width.coerceAtLeast(1)
        screenHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, screenWidth, screenHeight)
        ensureSceneFbo(screenWidth, screenHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = ((now - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.10f)
        lastFrameNs = now

        // Update all hardware sensors & feed live steering / brake / nitro / daylight into engine
        sensors.updateFrame(dt)
        engine.sensorSteer = sensors.sensorSteer
        engine.sensorBrake = sensors.sensorBrake
        engine.sensorBoost = sensors.sensorBoost
        engine.ambientDaylight = sensors.ambientDaylight

        engine.step(dt)
        engine.drainGemBursts(gemBurstScratch)
        if (gemBurstScratch.isNotEmpty()) {
            for (b in gemBurstScratch) {
                particles.emitGemBurst(b.x, b.y, b.z, b.r, b.g, b.b, b.count)
            }
            gemBurstScratch.clear()
        }
        emitCarParticles(dt)
        particles.update(dt)

        val p = engine.player
        val effectiveSteer = if (abs(engine.inputSteer) > 0.05f) engine.inputSteer else engine.sensorSteer
        val isBoosting = (engine.inputBoost || engine.sensorBoost) && engine.nitro > 0.02f && engine.state == RaceState.RACING
        boostSmooth = MathUtil.lerp(boostSmooth, if (isBoosting) 1f else 0f, dt * 6f)

        val rpmMix = ((p.speed / 62f) * 0.58f + engine.getPlayerRpmNorm() * 0.45f).coerceIn(0f, 1.15f)
        audio.setParams(
            speedNorm = rpmMix,
            isBoosting = isBoosting,
            isInWater = p.inWater,
            isActive = (engine.state == RaceState.RACING || engine.state == RaceState.COUNTDOWN),
            isDrifting = engine.isPlayerDrifting()
        )

        // Multi-angle camera system with dynamic FOV, subtle banking & suspension feel
        val speedNorm = (p.speed / 74f).coerceIn(0f, 1.15f)
        val activeMode = cameraMode
        val modeFovOffset = when (activeMode) {
            CameraMode.CHASE -> 0f
            CameraMode.FAR_CHASE -> 5f
            CameraMode.HOOD -> 6f
            CameraMode.BUMPER -> 10f
            CameraMode.WHEEL -> 2f
            CameraMode.CINEMATIC -> 1f
        }
        val targetFov = 57f + modeFovOffset + speedNorm * 10.5f + boostSmooth * 12.0f

        val aspect = screenWidth.toFloat() / screenHeight.toFloat()
        val forwardX = sin(p.yaw)
        val forwardZ = cos(p.yaw)
        val rightX = cos(p.yaw)
        val rightZ = -sin(p.yaw)
        val totalPitch = p.slopePitch + p.pitch

        val desiredCam: Vec3
        val desiredTarget: Vec3
        var desiredRoll = 0f
        var hardAttach = false
        var posSmooth = if (engine.state == RaceState.COUNTDOWN) 10f else 8.8f
        var targetSmooth = 10.5f

        if (engine.state == RaceState.TITLE) {
            val orbit = sin(engine.time * 0.28f) * 0.36f
            val dist = 8.4f
            desiredCam = Vec3(
                p.pos.x - sin(p.yaw + orbit) * dist,
                p.pos.y + 3.25f + sin(engine.time * 0.45f) * 0.22f,
                p.pos.z - cos(p.yaw + orbit) * dist
            )
            desiredTarget = Vec3(
                p.pos.x + forwardX * 5.2f,
                p.pos.y + 1.48f,
                p.pos.z + forwardZ * 5.2f
            )
            desiredRoll = 0f
            lastCinematicShot = -1
        } else {
            val baseShake = if (p.inWater) 0.075f else if (isBoosting) 0.055f else 0.015f
            when (activeMode) {
                CameraMode.CHASE -> {
                    val dist = 7.25f - boostSmooth * 0.40f
                    val shakeX = sin(engine.time * 43f) * baseShake
                    val shakeY = cos(engine.time * 51f) * baseShake * 0.7f
                    desiredCam = Vec3(
                        p.pos.x - forwardX * dist + rightX * (shakeX - effectiveSteer * 0.45f),
                        p.pos.y + 2.95f + shakeY - p.slopePitch * 1.4f,
                        p.pos.z - forwardZ * dist + rightZ * (shakeX - effectiveSteer * 0.45f)
                    )
                    desiredTarget = Vec3(
                        p.pos.x + forwardX * 9.8f,
                        p.pos.y + 1.42f - p.slopePitch * 3.0f,
                        p.pos.z + forwardZ * 9.8f
                    )
                    desiredRoll = -effectiveSteer * 0.042f
                }
                CameraMode.FAR_CHASE -> {
                    val dist = 11.4f - boostSmooth * 0.55f
                    val shakeX = sin(engine.time * 39f) * baseShake * 0.75f
                    val shakeY = cos(engine.time * 47f) * baseShake * 0.5f
                    desiredCam = Vec3(
                        p.pos.x - forwardX * dist + rightX * (shakeX - effectiveSteer * 0.75f),
                        p.pos.y + 4.95f + shakeY - p.slopePitch * 1.8f,
                        p.pos.z - forwardZ * dist + rightZ * (shakeX - effectiveSteer * 0.75f)
                    )
                    desiredTarget = Vec3(
                        p.pos.x + forwardX * 12.6f,
                        p.pos.y + 1.65f - p.slopePitch * 4.0f,
                        p.pos.z + forwardZ * 12.6f
                    )
                    desiredRoll = -effectiveSteer * 0.028f
                    posSmooth = 7.2f
                    targetSmooth = 9.0f
                }
                CameraMode.HOOD -> {
                    // Mounted solidly atop the Defender 110 bonnet, looking over the bull-bar & A-pillar snorkel
                    val fwd = 1.18f
                    val shakeX = sin(engine.time * 52f) * baseShake * 0.35f
                    val shakeY = cos(engine.time * 63f) * baseShake * 0.30f
                    desiredCam = Vec3(
                        p.pos.x + forwardX * fwd + rightX * shakeX,
                        p.pos.y + 1.58f - totalPitch * fwd + shakeY,
                        p.pos.z + forwardZ * fwd + rightZ * shakeX
                    )
                    desiredTarget = Vec3(
                        p.pos.x + forwardX * 22.0f,
                        p.pos.y + 1.48f - totalPitch * 22.0f,
                        p.pos.z + forwardZ * 22.0f
                    )
                    desiredRoll = p.roll * 0.65f - effectiveSteer * 0.020f
                    hardAttach = true
                }
                CameraMode.BUMPER -> {
                    // Ground-hugging high-speed lens just ahead of the winch bull-bar bumper
                    val fwd = 2.68f
                    val shakeAmp = baseShake * 1.25f
                    val shakeX = sin(engine.time * 58f) * shakeAmp * 0.45f
                    val shakeY = cos(engine.time * 71f) * shakeAmp * 0.45f
                    desiredCam = Vec3(
                        p.pos.x + forwardX * fwd + rightX * shakeX,
                        p.pos.y + 0.90f - totalPitch * fwd + shakeY,
                        p.pos.z + forwardZ * fwd + rightZ * shakeX
                    )
                    desiredTarget = Vec3(
                        p.pos.x + forwardX * 24.0f,
                        p.pos.y + 1.00f - totalPitch * 24.0f,
                        p.pos.z + forwardZ * 24.0f
                    )
                    desiredRoll = p.roll * 0.45f - effectiveSteer * 0.018f
                    hardAttach = true
                }
                CameraMode.WHEEL -> {
                    // Low 3/4 side action cam hugging the right flank (snorkel, side ladder & knobby tires)
                    val shakeX = sin(engine.time * 48f) * baseShake * 0.55f
                    val shakeY = cos(engine.time * 55f) * baseShake * 0.45f
                    val sideOff = -3.15f + effectiveSteer * 0.28f
                    val backOff = -2.85f
                    desiredCam = Vec3(
                        p.pos.x + rightX * (sideOff + shakeX) + forwardX * backOff,
                        p.pos.y + 1.48f + shakeY - p.slopePitch * backOff,
                        p.pos.z + rightZ * (sideOff + shakeX) + forwardZ * backOff
                    )
                    desiredTarget = Vec3(
                        p.pos.x + forwardX * 5.2f + rightX * 0.15f,
                        p.pos.y + 1.15f - p.slopePitch * 4.0f,
                        p.pos.z + forwardZ * 5.2f + rightZ * 0.15f
                    )
                    desiredRoll = -effectiveSteer * 0.030f
                    posSmooth = 12f
                    targetSmooth = 12f
                }
                CameraMode.CINEMATIC -> {
                    // Auto-director drone cycling smoothly through 4 heroic shots every 5.5s
                    val shot = ((engine.time / 5.5f).toInt()) and 3
                    if (shot != lastCinematicShot) {
                        lastCinematicShot = shot
                        snapCameraNextFrame = true
                    }
                    when (shot) {
                        0 -> {
                            // High sweeping rear-quarter drone orbit
                            val sweep = sin(engine.time * 0.52f) * 0.85f
                            val radius = 12.2f
                            desiredCam = Vec3(
                                p.pos.x - sin(p.yaw + sweep) * radius,
                                p.pos.y + 6.9f + cos(engine.time * 0.42f) * 0.65f,
                                p.pos.z - cos(p.yaw + sweep) * radius
                            )
                            desiredTarget = Vec3(
                                p.pos.x + forwardX * 3.8f,
                                p.pos.y + 1.38f,
                                p.pos.z + forwardZ * 3.8f
                            )
                        }
                        1 -> {
                            // Heroic low front 3/4 shot highlighting heritage grille, headlamps & front plate 2234-A-9
                            val pan = sin(engine.time * 0.7f) * 0.9f
                            desiredCam = Vec3(
                                p.pos.x + forwardX * 6.9f - rightX * (2.6f + pan),
                                p.pos.y + 1.68f - p.slopePitch * 4.5f,
                                p.pos.z + forwardZ * 6.9f - rightZ * (2.6f + pan)
                            )
                            desiredTarget = Vec3(
                                p.pos.x,
                                p.pos.y + 1.24f,
                                p.pos.z
                            )
                        }
                        2 -> {
                            // Low side tracking boom showing expedition roof rack, jerry cans & dust roost
                            val slide = cos(engine.time * 0.65f) * 1.4f
                            desiredCam = Vec3(
                                p.pos.x + rightX * 6.6f + forwardX * (-1.4f + slide),
                                p.pos.y + 2.05f,
                                p.pos.z + rightZ * 6.6f + forwardZ * (-1.4f + slide)
                            )
                            desiredTarget = Vec3(
                                p.pos.x + forwardX * 1.6f,
                                p.pos.y + 1.28f,
                                p.pos.z + forwardZ * 1.6f
                            )
                        }
                        else -> {
                            // High aerial rally chopper view overlooking the 12-car pack
                            desiredCam = Vec3(
                                p.pos.x - forwardX * 14.5f + rightX * 5.2f,
                                p.pos.y + 8.6f,
                                p.pos.z - forwardZ * 14.5f + rightZ * 5.2f
                            )
                            desiredTarget = Vec3(
                                p.pos.x + forwardX * 6.0f,
                                p.pos.y + 1.32f,
                                p.pos.z + forwardZ * 6.0f
                            )
                        }
                    }
                    desiredRoll = 0f
                    posSmooth = 10f
                    targetSmooth = 12f
                }
            }
        }

        val snapNow = snapCameraNextFrame || hardAttach
        snapCameraNextFrame = false
        if (snapNow) {
            camPos.copyFrom(desiredCam)
            camTarget.copyFrom(desiredTarget)
            camFov = targetFov
            camRoll = desiredRoll
        } else {
            camFov = MathUtil.lerp(camFov, targetFov, dt * 6f)
            camPos.x = MathUtil.lerp(camPos.x, desiredCam.x, (dt * posSmooth).coerceAtMost(1f))
            camPos.y = MathUtil.lerp(camPos.y, desiredCam.y, (dt * posSmooth).coerceAtMost(1f))
            camPos.z = MathUtil.lerp(camPos.z, desiredCam.z, (dt * posSmooth).coerceAtMost(1f))
            camTarget.x = MathUtil.lerp(camTarget.x, desiredTarget.x, (dt * targetSmooth).coerceAtMost(1f))
            camTarget.y = MathUtil.lerp(camTarget.y, desiredTarget.y, (dt * targetSmooth).coerceAtMost(1f))
            camTarget.z = MathUtil.lerp(camTarget.z, desiredTarget.z, (dt * targetSmooth).coerceAtMost(1f))
            camRoll = MathUtil.lerp(camRoll, desiredRoll, (dt * 6f).coerceAtMost(1f))
        }

        Matrix.perspectiveM(projMat, 0, camFov, aspect, if (hardAttach) 0.20f else 0.35f, 1300f)

        val upX = sin(camRoll) * rightX
        val upZ = sin(camRoll) * rightZ
        val upY = cos(camRoll)
        Matrix.setLookAtM(
            viewMat, 0,
            camPos.x, camPos.y, camPos.z,
            camTarget.x, camTarget.y, camTarget.z,
            upX, upY, upZ
        )
        Matrix.multiplyMM(viewProjMat, 0, projMat, 0, viewMat, 0)

        // Rebuild terrain & water GPU meshes safely on the GL thread when user switches track biome
        val currentTrack = engine.track
        val tr = currentTrack.type
        if (tr != builtTrackType) {
            val newTerrain = MeshBuilder.buildCanyonTerrain(currentTrack)
            val newWater = MeshBuilder.buildWaterSurface(currentTrack)
            terrainMesh.release()
            waterMesh.release()
            terrainMesh = newTerrain
            waterMesh = newWater
            builtTrackType = tr
            snapCameraNextFrame = true
        }

        // Time-of-day & Weather lighting computation (zero fog inflation in clear daylight!)
        val nightFactor = when (timeOfDay) {
            TimeOfDay.DAY -> 0f
            TimeOfDay.SUNSET -> 0.34f
            TimeOfDay.NIGHT -> 1.0f
            TimeOfDay.AUTO -> ((0.35f - engine.ambientDaylight) / 0.30f).coerceIn(0f, 1f)
        }
        val sunsetAmt = when (timeOfDay) {
            TimeOfDay.SUNSET -> 1.0f
            TimeOfDay.AUTO -> (1f - abs(nightFactor - 0.35f) * 3.0f).coerceIn(0f, 0.7f)
            else -> 0f
        }
        val isRain = engine.weatherMode == WeatherMode.RAIN
        val isSandstorm = engine.weatherMode == WeatherMode.SANDSTORM
        val rainWetness = if (isRain) 1.0f else 0f
        val hlT = ((nightFactor - 0.20f) / 0.65f).coerceIn(0f, 1f)
        val headlightPower = hlT * hlT * (3f - 2f * hlT)

        val rawElev = (tr.sunElevBase + MathUtil.lerp(-0.04f, 0.14f, engine.ambientDaylight) - sunsetAmt * 0.14f).coerceIn(0.14f, 0.62f)
        val sunElev = MathUtil.lerp(rawElev, 0.34f, nightFactor)
        val sunDir = Vec3(
            forwardX * 0.72f + rightX * 0.48f,
            sunElev,
            forwardZ * 0.72f + rightZ * 0.48f
        ).normalized()

        var horR = tr.skyHorizon[0]; var horG = tr.skyHorizon[1]; var horB = tr.skyHorizon[2]
        var midR = tr.skyMid[0]; var midG = tr.skyMid[1]; var midB = tr.skyMid[2]
        var zenR = tr.skyZenith[0]; var zenG = tr.skyZenith[1]; var zenB = tr.skyZenith[2]
        var sunR = tr.sunColor[0]; var sunG = tr.sunColor[1]; var sunB = tr.sunColor[2]
        var fogR = tr.fogColor[0]; var fogG = tr.fogColor[1]; var fogB = tr.fogColor[2]
        var fogSunR = tr.fogSunColor[0]; var fogSunG = tr.fogSunColor[1]; var fogSunB = tr.fogSunColor[2]

        if (sunsetAmt > 0.01f) {
            horR = MathUtil.lerp(horR, 0.96f, sunsetAmt * 0.78f)
            horG = MathUtil.lerp(horG, 0.48f, sunsetAmt * 0.78f)
            horB = MathUtil.lerp(horB, 0.28f, sunsetAmt * 0.78f)
            midR = MathUtil.lerp(midR, 0.56f, sunsetAmt * 0.65f)
            midG = MathUtil.lerp(midG, 0.38f, sunsetAmt * 0.65f)
            midB = MathUtil.lerp(midB, 0.52f, sunsetAmt * 0.65f)
            zenR = MathUtil.lerp(zenR, 0.14f, sunsetAmt * 0.55f)
            zenG = MathUtil.lerp(zenG, 0.18f, sunsetAmt * 0.55f)
            zenB = MathUtil.lerp(zenB, 0.36f, sunsetAmt * 0.55f)
            sunR = MathUtil.lerp(sunR, 1.25f, sunsetAmt * 0.70f)
            sunG = MathUtil.lerp(sunG, 0.62f, sunsetAmt * 0.70f)
            sunB = MathUtil.lerp(sunB, 0.36f, sunsetAmt * 0.70f)
            fogR = MathUtil.lerp(fogR, 0.88f, sunsetAmt * 0.65f)
            fogG = MathUtil.lerp(fogG, 0.52f, sunsetAmt * 0.65f)
            fogB = MathUtil.lerp(fogB, 0.36f, sunsetAmt * 0.65f)
        }
        if (isRain) {
            horR *= 0.76f; horG *= 0.82f; horB *= 0.90f
            midR *= 0.68f; midG *= 0.74f; midB *= 0.84f
            zenR *= 0.62f; zenG *= 0.68f; zenB *= 0.78f
            sunR *= 0.72f; sunG *= 0.78f; sunB *= 0.86f
            fogR *= 0.74f; fogG *= 0.80f; fogB *= 0.88f
        }
        if (isSandstorm) {
            horR = MathUtil.lerp(horR, 0.85f, 0.70f); horG = MathUtil.lerp(horG, 0.65f, 0.70f); horB = MathUtil.lerp(horB, 0.42f, 0.70f)
            midR = MathUtil.lerp(midR, 0.72f, 0.55f); midG = MathUtil.lerp(midG, 0.55f, 0.55f); midB = MathUtil.lerp(midB, 0.36f, 0.55f)
            sunR *= 0.88f; sunG *= 0.80f; sunB *= 0.64f
            fogR = MathUtil.lerp(fogR, 0.82f, 0.75f); fogG = MathUtil.lerp(fogG, 0.62f, 0.75f); fogB = MathUtil.lerp(fogB, 0.38f, 0.75f)
        }
        if (nightFactor > 0.01f) {
            horR = MathUtil.lerp(horR, 0.055f, nightFactor); horG = MathUtil.lerp(horG, 0.075f, nightFactor); horB = MathUtil.lerp(horB, 0.135f, nightFactor)
            midR = MathUtil.lerp(midR, 0.028f, nightFactor); midG = MathUtil.lerp(midG, 0.042f, nightFactor); midB = MathUtil.lerp(midB, 0.090f, nightFactor)
            zenR = MathUtil.lerp(zenR, 0.012f, nightFactor); zenG = MathUtil.lerp(zenG, 0.020f, nightFactor); zenB = MathUtil.lerp(zenB, 0.050f, nightFactor)
            sunR = MathUtil.lerp(sunR, 0.18f, nightFactor); sunG = MathUtil.lerp(sunG, 0.24f, nightFactor); sunB = MathUtil.lerp(sunB, 0.38f, nightFactor)
            fogR = MathUtil.lerp(fogR, 0.032f, nightFactor); fogG = MathUtil.lerp(fogG, 0.045f, nightFactor); fogB = MathUtil.lerp(fogB, 0.082f, nightFactor)
            fogSunR = MathUtil.lerp(fogSunR, 0.14f, nightFactor); fogSunG = MathUtil.lerp(fogSunG, 0.18f, nightFactor); fogSunB = MathUtil.lerp(fogSunB, 0.28f, nightFactor)
        }

        val fogDensity = tr.fogDensity * (if (isSandstorm) 2.25f else if (isRain) 1.35f else 1f)
        val fogBoost = (tr.baseFogBoost + (if (isSandstorm) 0.45f else if (isRain) 0.18f else 0f)).coerceIn(0f, 0.72f)
        val headPosX = p.pos.x + forwardX * 2.15f
        val headPosY = p.pos.y + 1.05f
        val headPosZ = p.pos.z + forwardZ * 2.15f
        val headDirVec = Vec3(forwardX, (sin(p.slopePitch + p.pitch) - 0.13f).coerceIn(-0.45f, 0.25f), forwardZ).normalized()

        // === PASS 1: Real-Time Directional Shadow Map ===
        if (shadowFbo != 0) {
            renderShadowPass(p, forwardX, forwardZ, sunDir)
        }

        // === PASS 2: Main Linear PBR Render Pass (into Offscreen Scene FBO) ===
        val targetFbo = if (sceneFbo != 0) sceneFbo else 0
        val targetW = if (targetFbo != 0) fboWidth else screenWidth
        val targetH = if (targetFbo != 0) fboHeight else screenHeight
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, targetW, targetH)
        GLES30.glClearColor(horR, horG, horB, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // 2a. Sky Dome (crisp Rayleigh gradient, night starfield, clouds)
        System.arraycopy(viewMat, 0, skyViewMat, 0, 16)
        skyViewMat[12] = 0f; skyViewMat[13] = 0f; skyViewMat[14] = 0f
        Matrix.multiplyMM(skyViewProjMat, 0, projMat, 0, skyViewMat, 0)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        skyShader.use()
        skyShader.setMat4("uViewProj", skyViewProjMat)
        skyShader.setVec3("uSunDir", sunDir.x, sunDir.y, sunDir.z)
        skyShader.setVec3("uSkyHorizon", horR, horG, horB)
        skyShader.setVec3("uSkyMid", midR, midG, midB)
        skyShader.setVec3("uSkyZenith", zenR, zenG, zenB)
        skyShader.setFloat("uTime", engine.time)
        skyShader.setFloat("uFogBoost", fogBoost)
        skyShader.setFloat("uNightFactor", nightFactor)
        skyMesh.draw()
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthFunc(GLES30.GL_LESS)

        // Bind shared shadow map to unit 5
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)

        // 2b. Normal-mapped biome terrain + cliffs/dunes/peaks + snow caps + rain puddles + headlight beams
        terrainShader.use()
        terrainShader.setMat4("uModel", identityMat)
        terrainShader.setMat4("uViewProj", viewProjMat)
        terrainShader.setMat4("uLightSpaceMatrix", lightSpaceMat)
        terrainShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
        terrainShader.setVec3("uSunDir", sunDir.x, sunDir.y, sunDir.z)
        terrainShader.setVec3("uSunColor", sunR, sunG, sunB)
        terrainShader.setVec3("uSkyHorizon", horR, horG, horB)
        terrainShader.setVec3("uSkyZenith", zenR, zenG, zenB)
        terrainShader.setVec3("uFogColor", fogR, fogG, fogB)
        terrainShader.setVec3("uFogSunColor", fogSunR, fogSunG, fogSunB)
        terrainShader.setVec3("uRockTintLow", tr.rockTintLow[0], tr.rockTintLow[1], tr.rockTintLow[2])
        terrainShader.setVec3("uRockTintHigh", tr.rockTintHigh[0], tr.rockTintHigh[1], tr.rockTintHigh[2])
        terrainShader.setVec3("uLedgeDustColor", tr.ledgeDustColor[0], tr.ledgeDustColor[1], tr.ledgeDustColor[2])
        terrainShader.setFloat("uSnowCap", tr.snowCap)
        terrainShader.setFloat("uGrassAmount", tr.grassAmount)
        terrainShader.setFloat("uSandRipple", tr.sandRipple)
        val hideRivals = (engine.raceMode == RaceMode.TIME_TRIAL && engine.state != RaceState.TITLE)
        val carsList = engine.cars
        for (ci in 0 until 12) {
            val base = ci * 3
            if (ci < carsList.size && (!hideRivals || carsList[ci].isPlayer)) {
                val cp = carsList[ci].pos
                carShadowData[base] = cp.x
                carShadowData[base + 1] = cp.y
                carShadowData[base + 2] = cp.z
            } else {
                carShadowData[base] = 0f
                carShadowData[base + 1] = -9999f
                carShadowData[base + 2] = 0f
            }
        }
        terrainShader.setVec3Array("uCarPositions", 12, carShadowData)
        terrainShader.setFloat("uTime", engine.time)
        terrainShader.setFloat("uWaterY", currentTrack.getWaterSurfaceY())
        terrainShader.setFloat("uFogDensity", fogDensity)
        terrainShader.setFloat("uFogBoost", fogBoost)
        terrainShader.setFloat("uNightFactor", nightFactor)
        terrainShader.setFloat("uRainWetness", rainWetness)
        terrainShader.setVec3("uHeadlightPos", headPosX, headPosY, headPosZ)
        terrainShader.setVec3("uHeadlightDir", headDirVec.x, headDirVec.y, headDirVec.z)
        terrainShader.setFloat("uHeadlightPower", headlightPower)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roadTex.albedo)
        terrainShader.setInt("uRoadAlbedo", 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roadTex.normal)
        terrainShader.setInt("uRoadNormal", 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roadTex.roughness)
        terrainShader.setInt("uRoadRough", 2)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, rockTex.albedo)
        terrainShader.setInt("uRockAlbedo", 3)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, rockTex.normal)
        terrainShader.setInt("uRockNormal", 4)
        terrainShader.setInt("uShadowMap", 5)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE6)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, detailTex.albedo)
        terrainShader.setInt("uDetailAlbedo", 6)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE7)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, detailTex.normal)
        terrainShader.setInt("uDetailNormal", 7)
        terrainMesh.draw()

        // 2c. Sculpted PBR Weathered Vehicles & 5-spoke Knobby Off-Road Wheels (12 racers!)
        carShader.use()
        carShader.setMat4("uViewProj", viewProjMat)
        carShader.setMat4("uLightSpaceMatrix", lightSpaceMat)
        carShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
        carShader.setVec3("uSunDir", sunDir.x, sunDir.y, sunDir.z)
        carShader.setVec3("uSunColor", sunR, sunG, sunB)
        carShader.setVec3("uSkyHorizon", horR, horG, horB)
        carShader.setVec3("uSkyZenith", zenR, zenG, zenB)
        carShader.setVec3("uFogColor", fogR, fogG, fogB)
        carShader.setVec3("uFogSunColor", fogSunR, fogSunG, fogSunB)
        carShader.setFloat("uFogDensity", fogDensity)
        carShader.setFloat("uFogBoost", fogBoost)
        carShader.setFloat("uNightFactor", nightFactor)
        carShader.setFloat("uRainWetness", rainWetness)
        carShader.setFloat("uGhostMode", 0f)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, weatherTex)
        carShader.setInt("uWeatherTex", 0)
        carShader.setInt("uShadowMap", 5)

        for (car in engine.cars) {
            if (hideRivals && !car.isPlayer) continue
            drawCar(car, shadowPass = false)
        }

        // 2c-ghost. Translucent cyan Ghost Defender 110 during Time Trial
        val ghostPose = engine.activeGhostPose
        if (ghostPose != null && engine.state == RaceState.RACING) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            MathUtil.setTransform(
                modelMat,
                ghostPose.x, ghostPose.y, ghostPose.z,
                ghostPose.yaw, ghostPose.slopePitch, ghostPose.roll
            )
            carShader.setMat4("uModel", modelMat)
            carShader.setFloat("uBrakeGlow", 0.25f)
            carShader.setFloat("uWetness", 0f)
            carShader.setFloat("uUseBodyTint", 0f)
            carShader.setFloat("uGhostMode", 1f)
            playerCarMesh.draw()
            val ghostOffsets = arrayOf(
                floatArrayOf(-1.06f, 0.48f, 1.52f),
                floatArrayOf(1.06f, 0.48f, 1.52f),
                floatArrayOf(-1.06f, 0.48f, -1.48f),
                floatArrayOf(1.06f, 0.48f, -1.48f)
            )
            for (wo in ghostOffsets) {
                Matrix.setIdentityM(wheelLocalMat, 0)
                Matrix.translateM(wheelLocalMat, 0, wo[0], wo[1], wo[2])
                Matrix.multiplyMM(wheelMat, 0, modelMat, 0, wheelLocalMat, 0)
                carShader.setMat4("uModel", wheelMat)
                wheelMesh.draw()
            }
            carShader.setFloat("uGhostMode", 0f)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }

        // 2c-ii. Crisp stamped license plate "2234-A-9" on rear & front of the player's Defender 110
        MathUtil.setTransform(
            modelMat,
            p.pos.x, p.pos.y, p.pos.z,
            p.yaw, p.slopePitch + p.pitch, p.roll
        )
        plateShader.use()
        plateShader.setMat4("uModel", modelMat)
        plateShader.setMat4("uViewProj", viewProjMat)
        plateShader.setMat4("uLightSpaceMatrix", lightSpaceMat)
        plateShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
        plateShader.setVec3("uSunDir", sunDir.x, sunDir.y, sunDir.z)
        plateShader.setVec3("uFogColor", fogR, fogG, fogB)
        plateShader.setFloat("uFogDensity", fogDensity)
        plateShader.setFloat("uFogBoost", fogBoost)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, plateTex)
        plateShader.setInt("uPlateTex", 0)
        plateShader.setInt("uShadowMap", 5)
        platesMesh.draw()

        // 2c-iii. Collectible Brilliant-Cut 3D Diamonds (Copper, Silver, Gold, Emerald, Sapphire, Ruby, Royal Diamond)
        val activeGems = engine.gems
        if (activeGems.isNotEmpty()) {
            diamondShader.use()
            diamondShader.setMat4("uViewProj", viewProjMat)
            diamondShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
            diamondShader.setVec3("uSunDir", sunDir.x, sunDir.y, sunDir.z)
            diamondShader.setVec3("uSkyHorizon", horR, horG, horB)
            diamondShader.setVec3("uSkyZenith", zenR, zenG, zenB)
            diamondShader.setVec3("uFogColor", fogR, fogG, fogB)
            diamondShader.setFloat("uFogDensity", fogDensity)
            diamondShader.setFloat("uFogBoost", fogBoost)
            diamondShader.setFloat("uTime", engine.time)

            for (gem in activeGems) {
                if (gem.collected) continue
                val t = gem.tier
                val bob = sin(engine.time * 3.1f + gem.phase) * 0.24f
                val spin = engine.time * (1.85f + t.ordinal * 0.25f) + gem.phase
                val s = t.scale
                // Draw crisp faceted spinning diamond
                MathUtil.setTransform(
                    modelMat,
                    gem.pos.x, gem.pos.y + bob, gem.pos.z,
                    spin, 0.14f * sin(engine.time * 2.2f + gem.phase), 0f,
                    s, s, s
                )
                diamondShader.setMat4("uModel", modelMat)
                diamondShader.setVec3("uGemColor", t.r, t.g, t.b)
                diamondShader.setFloat("uGlow", t.glow)
                diamondMesh.draw()

                // Draw glowing ground beacon ring right beneath the gem for easy targeting at high speed
                val ringPulse = s * (0.95f + 0.14f * sin(engine.time * 4.5f + gem.phase))
                MathUtil.setTransform(
                    modelMat,
                    gem.pos.x, gem.pos.y - 1.24f, gem.pos.z,
                    -spin * 0.6f, 0f, 0f,
                    ringPulse, 1f, ringPulse
                )
                diamondShader.setMat4("uModel", modelMat)
                diamondShader.setFloat("uGlow", t.glow * 0.72f)
                diamondHaloMesh.draw()
            }
        }

        // 2d. Wind-Simulated Tattered Flags with Backlit Subsurface Scattering (SSS)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        flagShader.use()
        flagShader.setMat4("uViewProj", viewProjMat)
        flagShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
        flagShader.setVec3("uSunDir", sunDir.x, sunDir.y, sunDir.z)
        flagShader.setVec3("uFogColor", fogR, fogG, fogB)
        flagShader.setFloat("uFogDensity", fogDensity)
        flagShader.setFloat("uFogBoost", fogBoost)
        flagShader.setFloat("uTime", engine.time)

        for (car in engine.cars) {
            if (!car.hasFlag || (hideRivals && !car.isPlayer)) continue
            MathUtil.setTransform(
                modelMat,
                car.pos.x, car.pos.y, car.pos.z,
                car.yaw, car.slopePitch + car.pitch, car.roll
            )
            Matrix.setIdentityM(flagLocalMat, 0)
            if (car.isPlayer) {
                Matrix.translateM(flagLocalMat, 0, 0.92f, 3.24f, -2.30f)
                Matrix.scaleM(flagLocalMat, 0, 0.92f, 0.92f, 0.92f)
            } else if (car.archetype == 3) {
                Matrix.translateM(flagLocalMat, 0, 1.08f, 3.68f, -2.42f)
                Matrix.scaleM(flagLocalMat, 0, 0.85f, 0.85f, 0.85f)
            } else {
                Matrix.translateM(flagLocalMat, 0, -0.95f, 3.05f, -2.02f)
                Matrix.scaleM(flagLocalMat, 0, 0.78f, 0.78f, 0.78f)
            }
            Matrix.multiplyMM(flagMat, 0, modelMat, 0, flagLocalMat, 0)
            flagShader.setMat4("uModel", flagMat)
            flagShader.setFloat("uSpeedFactor", (car.speed / 48f).coerceIn(0.12f, 1.35f))
            flagShader.setVec3("uFlagColor", car.flagColor[0], car.flagColor[1], car.flagColor[2])
            flagMesh.draw()
        }
        GLES30.glEnable(GLES30.GL_CULL_FACE)

        // 2e. Oasis / Stream / Mud / Ocean Water Surface with Fresnel Reflections, Caustics & Foam
        if (waterMesh.vertexCount > 0) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            waterShader.use()
            waterShader.setMat4("uViewProj", viewProjMat)
            waterShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
            waterShader.setVec3("uSunDir", sunDir.x, sunDir.y, sunDir.z)
            waterShader.setVec3("uSkyHorizon", horR, horG, horB)
            waterShader.setVec3("uSkyZenith", zenR, zenG, zenB)
            waterShader.setVec3("uWaterTint", tr.waterTint[0], tr.waterTint[1], tr.waterTint[2])
            waterShader.setVec3("uFogColor", fogR, fogG, fogB)
            waterShader.setFloat("uTime", engine.time)
            waterShader.setFloat("uFogDensity", fogDensity)
            waterShader.setFloat("uFogBoost", fogBoost)
            waterShader.setFloat("uNightFactor", nightFactor)
            waterShader.setVec3("uHeadlightPos", headPosX, headPosY, headPosZ)
            waterShader.setVec3("uHeadlightDir", headDirVec.x, headDirVec.y, headDirVec.z)
            waterShader.setFloat("uHeadlightPower", headlightPower)
            waterMesh.draw()
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }

        // 2f. Sun-lit Dust Plumes, Oasis Water Sprays & Nitro Exhaust Flames
        particles.draw(
            particleShader, viewProjMat, targetH.toFloat(),
            camPos.x, camPos.y, camPos.z,
            sunDir.x, sunDir.y, sunDir.z
        )

        // === PASS 3: Full-Screen Cinematic Bloom + ACES Filmic Tone Mapping ===
        if (sceneFbo != 0) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, screenWidth, screenHeight)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)

            postShader.use()
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
            postShader.setInt("uSceneTex", 0)
            postShader.setVec2("uTexelSize", 1f / fboWidth.toFloat(), 1f / fboHeight.toFloat())
            postShader.setFloat("uBoostAmt", boostSmooth)
            postShader.setFloat("uSpeedNorm", speedNorm)
            quadMesh.draw()

            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }

        // HUD updates at ~30Hz
        hudAccum += dt
        if (hudAccum >= 0.033f) {
            hudAccum = 0f
            onHudUpdate(engine.getSnapshot(), sensors.getHudInfo())
        }
    }

    private fun renderShadowPass(player: CarEntity, fx: Float, fz: Float, sunDir: Vec3) {
        val focusX = player.pos.x + fx * 10f
        val focusY = player.pos.y
        val focusZ = player.pos.z + fz * 10f

        val sunPosX = focusX + sunDir.x * 68f
        val sunPosY = focusY + sunDir.y * 68f
        val sunPosZ = focusZ + sunDir.z * 68f

        Matrix.setLookAtM(lightViewMat, 0, sunPosX, sunPosY, sunPosZ, focusX, focusY, focusZ, 0f, 1f, 0f)
        Matrix.orthoM(lightProjMat, 0, -24f, 24f, -24f, 24f, 10f, 160f)
        Matrix.multiplyMM(lightSpaceMat, 0, lightProjMat, 0, lightViewMat, 0)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glViewport(0, 0, shadowSize, shadowSize)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glCullFace(GLES30.GL_FRONT) // Reduces shadow acne on thin car panels

        shadowShader.use()
        // Render terrain shadows (for canyon wall overhang/boulder/arch cast shadows)
        Matrix.multiplyMM(lightMvpMat, 0, lightSpaceMat, 0, identityMat, 0)
        shadowShader.setMat4("uLightSpaceMVP", lightMvpMat)
        terrainMesh.draw()

        // Render all active cars & wheels into the shadow map
        val hideRivals = (engine.raceMode == RaceMode.TIME_TRIAL && engine.state != RaceState.TITLE)
        for (car in engine.cars) {
            if (hideRivals && !car.isPlayer) continue
            drawCar(car, shadowPass = true)
        }

        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun drawCar(car: CarEntity, shadowPass: Boolean) {
        MathUtil.setTransform(
            modelMat,
            car.pos.x, car.pos.y, car.pos.z,
            car.yaw, car.slopePitch + car.pitch, car.roll
        )

        if (shadowPass) {
            Matrix.multiplyMM(lightMvpMat, 0, lightSpaceMat, 0, modelMat, 0)
            shadowShader.setMat4("uLightSpaceMVP", lightMvpMat)
        } else {
            carShader.setMat4("uModel", modelMat)
            carShader.setFloat("uBrakeGlow", if (car.isPlayer && (engine.inputBrake || engine.sensorBrake)) 1.0f else 0.16f)
            carShader.setFloat("uWetness", car.wetness)
            if (car.isPlayer) {
                carShader.setFloat("uUseBodyTint", 1f)
                carShader.setVec3("uBodyTint", liveryRgb[0], liveryRgb[1], liveryRgb[2])
            } else {
                carShader.setFloat("uUseBodyTint", 0f)
            }
        }

        if (car.isPlayer) {
            playerCarMesh.draw()
            if (!shadowPass) carShader.setFloat("uUseBodyTint", 0f)
        } else {
            rivalMeshes[car.archetype.coerceIn(0, rivalMeshes.size - 1)].draw()
        }

        // Four chunky off-road 5-spoke wheels
        val wheelOffsets = when (car.archetype) {
            -1 -> arrayOf( // Classic Land Rover Defender 110 long wheelbase
                floatArrayOf(-1.06f, 0.48f, 1.52f, 1f),
                floatArrayOf(1.06f, 0.48f, 1.52f, 1f),
                floatArrayOf(-1.06f, 0.48f, -1.48f, 0f),
                floatArrayOf(1.06f, 0.48f, -1.48f, 0f)
            )
            0 -> arrayOf( // Armored SUV
                floatArrayOf(-1.14f, 0.48f, 1.44f, 1f),
                floatArrayOf(1.14f, 0.48f, 1.44f, 1f),
                floatArrayOf(-1.14f, 0.48f, -1.44f, 0f),
                floatArrayOf(1.14f, 0.48f, -1.44f, 0f)
            )
            2 -> arrayOf( // Rusty Hot-Rod Buggy
                floatArrayOf(-1.02f, 0.45f, 1.32f, 1f),
                floatArrayOf(1.02f, 0.45f, 1.32f, 1f),
                floatArrayOf(-1.10f, 0.48f, -1.28f, 0f),
                floatArrayOf(1.10f, 0.48f, -1.28f, 0f)
            )
            3 -> arrayOf( // Dakar Heavy Raid Truck (long wheelbase wide track)
                floatArrayOf(-1.18f, 0.56f, 1.66f, 1f),
                floatArrayOf(1.18f, 0.56f, 1.66f, 1f),
                floatArrayOf(-1.18f, 0.56f, -1.52f, 0f),
                floatArrayOf(1.18f, 0.56f, -1.52f, 0f)
            )
            4 -> arrayOf( // Baja Trophy Pickup Truck (wide stance)
                floatArrayOf(-1.16f, 0.50f, 1.48f, 1f),
                floatArrayOf(1.16f, 0.50f, 1.48f, 1f),
                floatArrayOf(-1.18f, 0.50f, -1.38f, 0f),
                floatArrayOf(1.18f, 0.50f, -1.38f, 0f)
            )
            5 -> arrayOf( // Cobalt Dune Rail Buggy
                floatArrayOf(-1.00f, 0.44f, 1.34f, 1f),
                floatArrayOf(1.00f, 0.44f, 1.34f, 1f),
                floatArrayOf(-1.12f, 0.48f, -1.24f, 0f),
                floatArrayOf(1.12f, 0.48f, -1.24f, 0f)
            )
            else -> arrayOf( // Muscle Coupe
                floatArrayOf(-1.08f, 0.46f, 1.36f, 1f),
                floatArrayOf(1.08f, 0.46f, 1.36f, 1f),
                floatArrayOf(-1.10f, 0.46f, -1.34f, 0f),
                floatArrayOf(1.10f, 0.46f, -1.34f, 0f)
            )
        }

        for (wo in wheelOffsets) {
            Matrix.setIdentityM(wheelLocalMat, 0)
            Matrix.translateM(wheelLocalMat, 0, wo[0], wo[1], wo[2])
            if (wo[3] > 0.5f) {
                Matrix.rotateM(wheelLocalMat, 0, -car.steerAngle * MathUtil.RAD_TO_DEG, 0f, 1f, 0f)
            }
            Matrix.rotateM(wheelLocalMat, 0, car.wheelSpin * MathUtil.RAD_TO_DEG, 1f, 0f, 0f)
            Matrix.multiplyMM(wheelMat, 0, modelMat, 0, wheelLocalMat, 0)

            if (shadowPass) {
                Matrix.multiplyMM(lightMvpMat, 0, lightSpaceMat, 0, wheelMat, 0)
                shadowShader.setMat4("uLightSpaceMVP", lightMvpMat)
            } else {
                carShader.setMat4("uModel", wheelMat)
            }
            wheelMesh.draw()
        }
    }

    private fun emitCarParticles(dt: Float) {
        if (pendingLandingBurst) {
            pendingLandingBurst = false
            val p = engine.player
            val dc = engine.track.type.dustColor
            particles.emitLandingBurst(p.pos.x, p.pos.y, p.pos.z, dc[0], dc[1], dc[2])
        }

        emitAccum += dt
        if (emitAccum < 0.024f) return
        emitAccum = 0f

        val hideRivals = (engine.raceMode == RaceMode.TIME_TRIAL && engine.state != RaceState.TITLE)
        val driftBoost = if (engine.isPlayerDrifting()) 1.55f else 1.0f
        for (car in engine.cars) {
            if (hideRivals && !car.isPlayer) continue
            if (car.speed < 7f) continue
            val fx = sin(car.yaw)
            val fz = cos(car.yaw)
            val rx = cos(car.yaw)
            val rz = -sin(car.yaw)
            val mult = if (car.isPlayer) driftBoost else 1.0f
            val intensity = ((car.speed / 46f) * mult).coerceIn(0.28f, 1.55f)

            if (!car.isAirborne) {
                for (side in floatArrayOf(-1.04f, 1.04f)) {
                    val wx = car.pos.x - fx * 1.48f + rx * side
                    val wz = car.pos.z - fz * 1.48f + rz * side
                    if (car.inWater) {
                        particles.emitWaterSplash(wx, engine.track.getWaterSurfaceY(), wz, intensity)
                    } else {
                        val dc = engine.track.type.dustColor
                        particles.emitDust(wx, car.pos.y, wz, intensity, dc[0], dc[1], dc[2])
                    }
                }
            }

            if (car.isPlayer && (engine.inputBoost || engine.sensorBoost) && engine.nitro > 0.02f && engine.state == RaceState.RACING) {
                // Match Defender 110 twin rear exhausts on left side (+X = 0.56f, 0.72f)
                for (ex in floatArrayOf(0.56f, 0.72f)) {
                    particles.emitNitro(
                        car.pos.x - fx * 2.56f + rx * ex,
                        car.pos.y + 0.36f,
                        car.pos.z - fz * 2.56f + rz * ex,
                        fx, fz
                    )
                }
            }
        }

        val pfX = sin(engine.player.yaw)
        val pfZ = cos(engine.player.yaw)
        when (engine.weatherMode) {
            WeatherMode.RAIN -> {
                for (ri in 0 until 8) {
                    particles.emitRainDrop(camPos.x, camPos.y, camPos.z, pfX, pfZ)
                }
            }
            WeatherMode.SANDSTORM -> {
                for (si in 0 until 6) {
                    particles.emitSandstorm(camPos.x, camPos.y, camPos.z, pfX, pfZ)
                }
            }
            WeatherMode.CLEAR -> Unit
        }
    }
}
