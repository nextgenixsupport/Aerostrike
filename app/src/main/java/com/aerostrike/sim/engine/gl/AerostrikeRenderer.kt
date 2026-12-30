package com.aerostrike.sim.engine.gl

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.SystemClock
import com.aerostrike.sim.core.ai.NpcType
import com.aerostrike.sim.core.combat.ExplosionEvent
import com.aerostrike.sim.core.combat.Faction
import com.aerostrike.sim.core.combat.ImpactEvent
import com.aerostrike.sim.core.engine.RenderSnapshot
import com.aerostrike.sim.core.engine.SimulationEngine
import com.aerostrike.sim.core.math.DEG_TO_RAD
import com.aerostrike.sim.core.math.Mat4
import com.aerostrike.sim.core.math.Quat
import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.settings.AirframeType
import com.aerostrike.sim.core.settings.CameraMode
import com.aerostrike.sim.core.settings.OpticsMode
import com.aerostrike.sim.core.settings.WeatherType
import com.aerostrike.sim.core.world.PropKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Random
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

private class Particle {
    var active = false
    var x = 0f; var y = 0f; var z = 0f
    var vx = 0f; var vy = 0f; var vz = 0f
    var r = 1f; var g = 1f; var b = 1f; var a = 1f
    var size = 1f
    var sizeGrow = 0f
    var life = 0f
    var maxLife = 1f
    var gravity = 0f
}

/**
 * Multi-pass OpenGL ES 3.0 renderer for Aerostrike.
 * Exposes thread-safe camera View-Projection matrix for exact HUD reticle & target bracket projection.
 */
class AerostrikeRenderer(
    private val engine: SimulationEngine
) : GLSurfaceView.Renderer {

    @Volatile var lastVpMatrix: FloatArray = FloatArray(16)
    @Volatile var fpsMeasured: Float = 60f
    @Volatile var glRendererString: String = "GLES 3.0"

    private lateinit var shadowShader: ShaderProgram
    private lateinit var skyShader: ShaderProgram
    private lateinit var terrainShader: ShaderProgram
    private lateinit var litShader: ShaderProgram
    private lateinit var waterShader: ShaderProgram
    private lateinit var particleShader: ShaderProgram
    private lateinit var lineShader: ShaderProgram
    private lateinit var postShader: ShaderProgram

    private var terrainMesh: GlMesh? = null
    private lateinit var waterMesh: GlMesh
    private lateinit var cubeMesh: GlMesh
    private lateinit var cubeBottomMesh: GlMesh
    private lateinit var cylMesh: GlMesh
    private lateinit var coneMesh: GlMesh
    private lateinit var gateMesh: GlMesh
    private lateinit var boulderMesh: GlMesh
    private lateinit var skyMesh: GlMesh
    private var quadVao = 0

    // Offscreen scene FBO for post-processing (ACES / FLIR / NVG)
    private var sceneFbo = 0
    private var sceneColorTex = 0
    private var sceneDepthRb = 0
    private var fboWidth = 1
    private var fboHeight = 1

    // Shadow map FBO
    private var shadowFbo = 0
    private var shadowTex = 0
    private var shadowSize = 1024

    // Dynamic pooled particle & line buffers (zero per-frame allocations)
    private val maxParticles = 900
    private val particles = Array(maxParticles) { Particle() }
    private var particleCursor = 0
    private val particleFloats = FloatArray(maxParticles * 8)
    private var particleVao = 0
    private var particleVbo = 0
    private lateinit var particleBuf: FloatBuffer

    private val maxLines = 1200 // vertices (2 per segment)
    private val lineFloats = FloatArray(maxLines * 7)
    private var lineVao = 0
    private var lineVbo = 0
    private lateinit var lineBuf: FloatBuffer

    // Weather ambient particles around camera
    private val weatherCount = 340
    private val wxOff = FloatArray(weatherCount * 3)
    private val rng = Random(991L)

    // Reusable matrices
    private val mProj = FloatArray(16)
    private val mView = FloatArray(16)
    private val mVP = FloatArray(16)
    private val mViewNoTrans = FloatArray(16)
    private val mVPNoTrans = FloatArray(16)
    private val mLightProj = FloatArray(16)
    private val mLightView = FloatArray(16)
    private val mLightVP = FloatArray(16)
    private val mModel = FloatArray(16)
    private val mTemp = FloatArray(16)

    private var loadedWorldRev = -1
    private var camPos = Vec3(0f, 30f, 20f)
    private var smoothCamPos = Vec3(0f, 30f, 20f)
    private var smoothCamLook = Vec3(0f, 20f, 0f)
    private var lastFrameNs = 0L
    private var fpsAccumSec = 0f
    private var fpsFrames = 0
    private var screenW = 1280
    private var screenH = 720
    private var rotorSpinAngle = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        glRendererString = GLES30.glGetString(GLES30.GL_RENDERER) ?: "OpenGL ES 3.0"
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        shadowShader = ShaderProgram(Shaders.SHADOW_VERT, Shaders.SHADOW_FRAG, "shadow")
        skyShader = ShaderProgram(Shaders.SKY_VERT, Shaders.SKY_FRAG, "sky")
        terrainShader = ShaderProgram(Shaders.TERRAIN_VERT, Shaders.TERRAIN_FRAG, "terrain")
        litShader = ShaderProgram(Shaders.LIT_VERT, Shaders.LIT_FRAG, "lit")
        waterShader = ShaderProgram(Shaders.WATER_VERT, Shaders.WATER_FRAG, "water")
        particleShader = ShaderProgram(Shaders.PARTICLE_VERT, Shaders.PARTICLE_FRAG, "particle")
        lineShader = ShaderProgram(Shaders.LINE_VERT, Shaders.LINE_FRAG, "line")
        postShader = ShaderProgram(Shaders.POST_VERT, Shaders.POST_FRAG, "post")

        waterMesh = MeshBuilder.buildWaterPlane(1350f, 88)
        cubeMesh = MeshBuilder.buildUnitCube(originBottom = false)
        cubeBottomMesh = MeshBuilder.buildUnitCube(originBottom = true)
        cylMesh = MeshBuilder.buildCylinder(14, originBottom = true)
        coneMesh = MeshBuilder.buildCone(10)
        gateMesh = MeshBuilder.buildGateRing(1f, 0.085f, 24, 8)
        boulderMesh = MeshBuilder.buildOctahedron()
        skyMesh = MeshBuilder.buildSkyCube()
        quadVao = MeshBuilder.buildFullscreenQuadVao()

        initDynamicBuffers()
        initShadowFbo(1024)
        for (i in 0 until weatherCount) {
            wxOff[i * 3 + 0] = (rng.nextFloat() - 0.5f) * 90f
            wxOff[i * 3 + 1] = rng.nextFloat() * 55f
            wxOff[i * 3 + 2] = (rng.nextFloat() - 0.5f) * 90f
        }
        loadedWorldRev = -1
        lastFrameNs = SystemClock.elapsedRealtimeNanos()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        screenW = max(1, width)
        screenH = max(1, height)
        initSceneFbo(
            max(320, (screenW * engine.settings.renderScale).toInt()),
            max(180, (screenH * engine.settings.renderScale).toInt())
        )
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val dt = ((nowNs - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.05f)
        lastFrameNs = nowNs

        fpsAccumSec += dt
        fpsFrames++
        if (fpsAccumSec >= 0.5f) {
            fpsMeasured = fpsFrames / fpsAccumSec
            fpsAccumSec = 0f
            fpsFrames = 0
        }

        // Advance simulation engine cleanly each frame (subdivided internally at 120 Hz)
        engine.update(dt)
        val snap = engine.latestSnapshot ?: return

        // Rebuild terrain VBO only when biome/mission changes
        if (loadedWorldRev != engine.worldRevision) {
            terrainMesh?.release()
            terrainMesh = MeshBuilder.buildTerrain(engine.world, 108)
            loadedWorldRev = engine.worldRevision
            smoothCamPos = snap.dronePos + Vec3(0f, 5f, 14f)
            smoothCamLook = snap.dronePos
            for (p in particles) p.active = false
        }

        // Rebuild scene FBO if user changed render scale or shadow quality
        val desiredW = max(320, (screenW * engine.settings.renderScale).toInt())
        val desiredH = max(180, (screenH * engine.settings.renderScale).toInt())
        if (desiredW != fboWidth || desiredH != fboHeight) {
            initSceneFbo(desiredW, desiredH)
        }
        val desiredShadow = when (engine.settings.shadowQuality) {
            2 -> 2048
            1 -> 1024
            else -> 0
        }
        if (desiredShadow > 0 && desiredShadow != shadowSize) {
            initShadowFbo(desiredShadow)
        }

        drainSimVfxEvents(snap)
        updateParticles(dt, snap)
        rotorSpinAngle += dt * 42f

        updateCamera(snap, dt)
        val atm = snap.atmosphere
        val opticsInt = snap.opticsMode.ordinal
        val useShadow = if (engine.settings.shadowQuality > 0) 1 else 0

        // 1. Directional Shadow Map Pass
        if (useShadow == 1) {
            val lTarget = snap.dronePos
            val lEye = lTarget + atm.sunDir.normalized() * 210f
            Mat4.ortho(mLightProj, -160f, 160f, -160f, 160f, 20f, 480f)
            Mat4.lookAt(mLightView, lEye, lTarget, Vec3.UP)
            Mat4.multiply(mLightVP, mLightProj, mLightView)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glViewport(0, 0, shadowSize, shadowSize)
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glCullFace(GLES30.GL_FRONT)
            shadowShader.use()
            shadowShader.setMat4("uLightMVP", mLightVP)
            terrainMesh?.draw()
            for (b in engine.world.boxes) {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
                Mat4.multiply(mTemp, mLightVP, mModel)
                shadowShader.setMat4("uLightMVP", mTemp)
                cubeBottomMesh.draw()
            }
            GLES30.glCullFace(GLES30.GL_BACK)
        }

        // 2. Main Scene FBO Pass
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glViewport(0, 0, fboWidth, fboHeight)
        GLES30.glClearColor(atm.fogColor.x, atm.fogColor.y, atm.fogColor.z, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val effectiveFog = max(atm.fogDensity, 1.8f / engine.settings.viewDistanceM)

        // Sky dome
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        skyShader.use()
        System.arraycopy(mView, 0, mViewNoTrans, 0, 16)
        mViewNoTrans[12] = 0f; mViewNoTrans[13] = 0f; mViewNoTrans[14] = 0f
        Mat4.multiply(mVPNoTrans, mProj, mViewNoTrans)
        skyShader.setMat4("uVPNoTrans", mVPNoTrans)
        skyShader.setVec3("uSkyZenith", atm.skyZenith.x, atm.skyZenith.y, atm.skyZenith.z)
        skyShader.setVec3("uSkyHorizon", atm.skyHorizon.x, atm.skyHorizon.y, atm.skyHorizon.z)
        skyShader.setVec3("uSunDir", atm.sunDir.x, atm.sunDir.y, atm.sunDir.z)
        skyShader.setVec3("uSunColor", atm.sunColor.x, atm.sunColor.y, atm.sunColor.z)
        skyShader.setFloat("uTime", snap.timeSec)
        skyShader.setFloat("uCloudCov", atm.cloudCoverage)
        skyShader.setFloat("uNightFactor", atm.nightFactor)
        skyShader.setInt("uOpticsMode", opticsInt)
        skyMesh.draw()
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)

        // Shadow map texture bind on unit 0
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)

        // Terrain
        terrainShader.use()
        terrainShader.setMat4("uVP", mVP)
        terrainShader.setMat4("uLightVP", mLightVP)
        terrainShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
        terrainShader.setVec3("uSunDir", atm.sunDir.x, atm.sunDir.y, atm.sunDir.z)
        terrainShader.setVec3("uSunColor", atm.sunColor.x, atm.sunColor.y, atm.sunColor.z)
        terrainShader.setFloat("uSunIntensity", atm.sunIntensity)
        terrainShader.setVec3("uAmbientColor", atm.ambientColor.x, atm.ambientColor.y, atm.ambientColor.z)
        terrainShader.setVec3("uFogColor", atm.fogColor.x, atm.fogColor.y, atm.fogColor.z)
        terrainShader.setFloat("uFogDensity", effectiveFog)
        terrainShader.setInt("uBiome", engine.world.biome.ordinal)
        terrainShader.setInt("uUseShadow", useShadow)
        terrainShader.setInt("uShadowMap", 0)
        terrainShader.setInt("uOpticsMode", opticsInt)
        terrainShader.setFloat("uNightFactor", atm.nightFactor)
        terrainMesh?.draw()

        // Shared lit mesh shader uniforms
        litShader.use()
        litShader.setMat4("uVP", mVP)
        litShader.setMat4("uLightVP", mLightVP)
        litShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
        litShader.setVec3("uSunDir", atm.sunDir.x, atm.sunDir.y, atm.sunDir.z)
        litShader.setVec3("uSunColor", atm.sunColor.x, atm.sunColor.y, atm.sunColor.z)
        litShader.setFloat("uSunIntensity", atm.sunIntensity)
        litShader.setVec3("uAmbientColor", atm.ambientColor.x, atm.ambientColor.y, atm.ambientColor.z)
        litShader.setVec3("uFogColor", atm.fogColor.x, atm.fogColor.y, atm.fogColor.z)
        litShader.setFloat("uFogDensity", effectiveFog)
        litShader.setInt("uUseShadow", useShadow)
        litShader.setInt("uShadowMap", 0)
        litShader.setInt("uOpticsMode", opticsInt)
        litShader.setFloat("uNightFactor", atm.nightFactor)

        drawWorldBoxesAndProps(snap)
        drawGates(snap)
        drawNpcs(snap)
        drawBombs(snap)
        if (snap.cameraMode != CameraMode.FPV && snap.cameraMode != CameraMode.PAYLOAD) {
            drawPlayerDrone(snap)
        }

        // Animated Gerstner coastal ocean
        if (engine.world.hasWater) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            waterShader.use()
            waterShader.setMat4("uVP", mVP)
            waterShader.setFloat("uTime", snap.timeSec)
            waterShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
            waterShader.setVec3("uSunDir", atm.sunDir.x, atm.sunDir.y, atm.sunDir.z)
            waterShader.setVec3("uSunColor", atm.sunColor.x, atm.sunColor.y, atm.sunColor.z)
            waterShader.setFloat("uSunIntensity", atm.sunIntensity)
            waterShader.setVec3("uSkyHorizon", atm.skyHorizon.x, atm.skyHorizon.y, atm.skyHorizon.z)
            waterShader.setVec3("uSkyZenith", atm.skyZenith.x, atm.skyZenith.y, atm.skyZenith.z)
            waterShader.setVec3("uFogColor", atm.fogColor.x, atm.fogColor.y, atm.fogColor.z)
            waterShader.setFloat("uFogDensity", effectiveFog)
            waterShader.setInt("uOpticsMode", opticsInt)
            waterMesh.draw()
            GLES30.glDisable(GLES30.GL_BLEND)
        }

        // Lines: ballistic tracers, wind-angled rain streaks, laser lock beams
        drawLines(snap)

        // Pooled soft billboard particles (fireballs, smoke plumes, dust, snow, sand, splashes)
        drawParticles()

        // 3. Post-Process Optics Pass to Default Screen Framebuffer
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, screenW, screenH)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        postShader.use()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
        postShader.setInt("uSceneTex", 0)
        postShader.setInt("uOpticsMode", opticsInt)
        postShader.setFloat("uDamageFlash", snap.damageFlash)
        postShader.setFloat("uTime", snap.timeSec)
        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun updateCamera(snap: RenderSnapshot, dt: Float) {
        val aspect = screenW.toFloat() / screenH.toFloat()
        val fovBoost = if (engine.settings.dynamicFov) (snap.speedMs * 0.28f).coerceIn(0f, 12f) else 0f
        val fov = when (snap.cameraMode) {
            CameraMode.FPV -> 76f + fovBoost
            CameraMode.PAYLOAD -> 52f
            CameraMode.CHASE -> 64f + fovBoost * 0.6f
        }
        Mat4.perspective(mProj, fov, aspect, 0.35f, engine.settings.viewDistanceM * 1.45f)

        val shakeAmp = snap.screenShake * 0.42f
        val sx = if (shakeAmp > 0.01f) (rng.nextFloat() - 0.5f) * shakeAmp else 0f
        val sy = if (shakeAmp > 0.01f) (rng.nextFloat() - 0.5f) * shakeAmp else 0f

        if (engine.hangarPreview) {
            // Hero orbiting showcase around live drone in current biome
            val ang = snap.timeSec * 0.22f
            camPos = snap.dronePos + Vec3(cos(ang) * 7.8f, 3.1f + sin(snap.timeSec * 0.5f) * 0.4f, sin(ang) * 7.8f)
            Mat4.lookAt(mView, camPos, snap.dronePos + Vec3(0f, -0.1f, 0f), Vec3.UP)
        } else when (snap.cameraMode) {
            CameraMode.CHASE -> {
                val yawOnly = snap.droneRot.toYawPitchRoll().x
                val fwd = Quat.fromAxisAngle(Vec3.UP, yawOnly).rotate(Vec3.FORWARD)
                val targetPos = snap.dronePos - fwd * 8.4f + Vec3(0f, 3.2f, 0f)
                val targetLook = snap.dronePos + fwd * 14f + Vec3(0f, -1.6f, 0f)
                val alpha = (dt * 7.5f).coerceIn(0f, 1f)
                smoothCamPos = smoothCamPos.lerp(targetPos, alpha)
                smoothCamLook = smoothCamLook.lerp(targetLook, alpha)
                // Keep chase camera above ground
                val minCamY = engine.world.supportHeightBelow(smoothCamPos, snap.timeSec) + 1.8f
                if (smoothCamPos.y < minCamY) smoothCamPos = Vec3(smoothCamPos.x, minCamY, smoothCamPos.z)
                camPos = smoothCamPos + Vec3(sx, sy, 0f)
                Mat4.lookAt(mView, camPos, smoothCamLook, Vec3.UP)
            }
            CameraMode.FPV -> {
                val camFwd = snap.droneRot.rotate(Vec3(0f, -0.08f, -1f)).normalized()
                val camUp = snap.droneRot.rotate(Vec3.UP)
                camPos = snap.dronePos + camFwd * 0.42f + Vec3(sx * 0.4f, sy * 0.4f, 0f)
                Mat4.lookAt(mView, camPos, camPos + camFwd * 25f, camUp)
            }
            CameraMode.PAYLOAD -> {
                val yawOnly = snap.droneRot.toYawPitchRoll().x
                val fwd = Quat.fromAxisAngle(Vec3.UP, yawOnly).rotate(Vec3.FORWARD)
                camPos = snap.dronePos + Vec3(0f, -0.6f, 0f)
                val lookTarget = snap.dronePos + fwd * 18f + Vec3(0f, -55f, 0f)
                Mat4.lookAt(mView, camPos, lookTarget, fwd)
            }
        }
        Mat4.multiply(mVP, mProj, mView)
        lastVpMatrix = mVP.clone()
    }

    private fun drawWorldBoxesAndProps(snap: RenderSnapshot) {
        val drawDistSq = (engine.settings.viewDistanceM * 1.15f).let { it * it }
        litShader.setFloat("uEmissive", 0f)
        litShader.setFloat("uThermalHeat", 0.22f)

        // Helipads
        for (pad in engine.world.padPositions) {
            Mat4.translateScale(mModel, Vec3(pad.x, pad.y + 0.08f, pad.z), Vec3(14f, 0.25f, 14f))
            litShader.setMat4("uModel", mModel)
            litShader.setInt("uIsBuilding", 0)
            litShader.setVec4("uColor", 0.24f, 0.27f, 0.30f, 1f)
            cubeBottomMesh.draw()
            // Glowing corner markings
            Mat4.translateScale(mModel, Vec3(pad.x, pad.y + 0.34f, pad.z), Vec3(8.5f, 0.08f, 8.5f))
            litShader.setMat4("uModel", mModel)
            litShader.setFloat("uEmissive", 0.35f)
            litShader.setVec4("uColor", 0.92f, 0.72f, 0.16f, 1f)
            cubeBottomMesh.draw()
            litShader.setFloat("uEmissive", 0f)
        }

        // World boxes (buildings, lighthouse, bunkers, piers, towers)
        for (b in engine.world.boxes) {
            val dx = b.cx - camPos.x; val dz = b.cz - camPos.z
            if (dx * dx + dz * dz > drawDistSq) continue
            Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
            litShader.setMat4("uModel", mModel)
            litShader.setInt(
                "uIsBuilding",
                when (b.kind) {
                    PropKind.BUILDING_GLASS -> 1
                    PropKind.BUILDING_CONCRETE -> 2
                    else -> 0
                }
            )
            litShader.setVec4("uColor", b.colorR, b.colorG, b.colorB, 1f)
            cubeBottomMesh.draw()

            if (b.kind == PropKind.LIGHTHOUSE) {
                // Beacon lamp glowing at lighthouse summit
                val pulse = 0.65f + 0.35f * sin(snap.timeSec * 3.5f)
                Mat4.translateScale(mModel, Vec3(b.cx, b.topY, b.cz), Vec3(4.5f, 4.5f, 4.5f))
                litShader.setMat4("uModel", mModel)
                litShader.setInt("uIsBuilding", 0)
                litShader.setFloat("uEmissive", 0.9f + pulse * 0.4f)
                litShader.setVec4("uColor", 1.0f, 0.92f, 0.62f, 1f)
                cylMesh.draw()
                litShader.setFloat("uEmissive", 0f)
            } else if (b.kind == PropKind.RADIO_TOWER) {
                // Red aviation obstruction beacon
                val blink = if (sin(snap.timeSec * 4f) > 0f) 1.2f else 0.2f
                Mat4.translateScale(mModel, Vec3(b.cx, b.topY + 0.4f, b.cz), Vec3(1.8f, 1.8f, 1.8f))
                litShader.setMat4("uModel", mModel)
                litShader.setInt("uIsBuilding", 0)
                litShader.setFloat("uEmissive", blink)
                litShader.setVec4("uColor", 1.0f, 0.20f, 0.16f, 1f)
                boulderMesh.draw()
                litShader.setFloat("uEmissive", 0f)
            } else if (b.hasHelipad) {
                Mat4.translateScale(mModel, Vec3(b.cx, b.topY + 0.1f, b.cz), Vec3(b.halfX * 1.1f, 0.15f, b.halfZ * 1.1f))
                litShader.setMat4("uModel", mModel)
                litShader.setInt("uIsBuilding", 0)
                litShader.setVec4("uColor", 0.22f, 0.25f, 0.28f, 1f)
                cubeBottomMesh.draw()
            }
        }
        litShader.setInt("uIsBuilding", 0)

        // Trees & rocks
        val propDistSq = 680f * 680f
        for (p in engine.world.props) {
            val dx = p.x - camPos.x; val dz = p.z - camPos.z
            if (dx * dx + dz * dz > propDistSq) continue
            when (p.kind) {
                PropKind.PINE_TREE -> {
                    Mat4.translateScale(mModel, Vec3(p.x, p.y, p.z), Vec3(0.9f * p.scale, 3.6f * p.scale, 0.9f * p.scale))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.34f, 0.24f, 0.16f, 1f)
                    cylMesh.draw()
                    Mat4.translateScale(mModel, Vec3(p.x, p.y + 2.8f * p.scale, p.z), Vec3(4.6f * p.scale, 8.8f * p.scale, 4.6f * p.scale))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.14f, 0.30f, 0.15f, 1f)
                    coneMesh.draw()
                }
                PropKind.PALM_TREE -> {
                    Mat4.translateScale(mModel, Vec3(p.x, p.y, p.z), Vec3(0.85f * p.scale, 8.5f * p.scale, 0.85f * p.scale))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.48f, 0.36f, 0.22f, 1f)
                    cylMesh.draw()
                    Mat4.translateScale(mModel, Vec3(p.x, p.y + 8.0f * p.scale, p.z), Vec3(5.6f * p.scale, 2.2f * p.scale, 5.6f * p.scale))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.22f, 0.44f, 0.18f, 1f)
                    boulderMesh.draw()
                }
                PropKind.ROCK_BOULDER -> {
                    Mat4.translateScale(mModel, Vec3(p.x, p.y, p.z), Vec3(2.2f * p.scale, 1.5f * p.scale, 2.0f * p.scale))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.44f, 0.41f, 0.38f, 1f)
                    boulderMesh.draw()
                }
                else -> {}
            }
        }
    }

    private fun drawGates(snap: RenderSnapshot) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        for (g in snap.gates) {
            val rot = Quat.fromAxisAngle(Vec3.UP, g.yawRad)
            Mat4.trs(mModel, g.pos, rot, Vec3(g.radiusM, g.radiusM, g.radiusM))
            litShader.setMat4("uModel", mModel)
            litShader.setFloat("uEmissive", if (g.passed) 0.3f else 0.95f)
            litShader.setFloat("uThermalHeat", 0.55f)
            if (g.passed) {
                litShader.setVec4("uColor", 0.29f, 0.87f, 0.50f, 0.42f)
            } else {
                litShader.setVec4("uColor", 0.98f, 0.75f, 0.14f, 0.86f)
            }
            gateMesh.draw()
        }
        litShader.setFloat("uEmissive", 0f)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawNpcs(snap: RenderSnapshot) {
        for (u in snap.units) {
            val hot = if (u.type.isHot) 0.92f else 0.45f
            litShader.setFloat("uThermalHeat", hot)
            litShader.setFloat("uEmissive", 0f)
            val isEnemy = u.faction == Faction.ENEMY

            when (u.type) {
                NpcType.AA_TURRET -> {
                    // Base pedestal
                    Mat4.translateScale(mModel, u.pos, Vec3(4.2f, 2.6f, 4.2f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.34f, 0.36f, 0.33f, 1f)
                    cubeBottomMesh.draw()
                    // Rotating turret head
                    val tRot = Quat.fromAxisAngle(Vec3.UP, u.turretYawRad)
                    Mat4.trs(mModel, u.pos + Vec3(0f, 2.8f, 0f), tRot, Vec3(2.8f, 1.8f, 3.0f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", if (u.isLocking || u.isEngaging) 0.82f else 0.48f, 0.22f, 0.20f, 1f)
                    cubeMesh.draw()
                    // Twin elevated barrels
                    val bRot = Quat.fromYawPitchRoll(u.turretYawRad, u.pitchRad, 0f)
                    Mat4.trs(mModel, u.pos + Vec3(0f, 3.2f, 0f) + bRot.rotate(Vec3(0f, 0f, -2.5f)), bRot, Vec3(0.55f, 0.55f, 4.6f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.18f, 0.19f, 0.20f, 1f)
                    cubeMesh.draw()
                }
                NpcType.RADAR_SITE -> {
                    Mat4.translateScale(mModel, u.pos, Vec3(5.2f, 3.0f, 5.2f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.42f, 0.44f, 0.46f, 1f)
                    cylMesh.draw()
                    val rRot = Quat.fromAxisAngle(Vec3.UP, u.turretYawRad)
                    Mat4.trs(mModel, u.pos + Vec3(0f, 5.2f, 0f), rRot, Vec3(7.6f, 2.2f, 1.2f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.85f, 0.86f, 0.88f, 1f)
                    cubeMesh.draw()
                }
                NpcType.CONVOY_TRUCK -> {
                    val rot = Quat.fromAxisAngle(Vec3.UP, u.yawRad)
                    Mat4.trs(mModel, u.pos, rot, Vec3(2.8f, 2.4f, 6.8f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.44f, 0.40f, 0.31f, 1f)
                    cubeBottomMesh.draw()
                    // Cab
                    Mat4.trs(mModel, u.pos + rot.rotate(Vec3(0f, 1.2f, -2.5f)), rot, Vec3(2.5f, 1.8f, 2.2f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.32f, 0.34f, 0.30f, 1f)
                    cubeMesh.draw()
                }
                NpcType.PATROL_BOAT -> {
                    val rot = Quat.fromYawPitchRoll(u.yawRad, u.pitchRad, 0f)
                    // Hull
                    Mat4.trs(mModel, u.pos, rot, Vec3(4.6f, 2.2f, 14.0f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.25f, 0.30f, 0.34f, 1f)
                    cubeMesh.draw()
                    // Bridge cabin
                    Mat4.trs(mModel, u.pos + rot.rotate(Vec3(0f, 2.0f, -1.2f)), rot, Vec3(3.0f, 2.4f, 4.4f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.62f, 0.66f, 0.70f, 1f)
                    cubeMesh.draw()
                }
                NpcType.INTERCEPT_DRONE, NpcType.WINGMAN -> {
                    val rot = Quat.fromAxisAngle(Vec3.UP, u.yawRad)
                    Mat4.trs(mModel, u.pos, rot, Vec3(1.8f, 0.6f, 2.2f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setFloat("uEmissive", 0.25f)
                    if (isEnemy) litShader.setVec4("uColor", 0.85f, 0.24f, 0.20f, 1f)
                    else litShader.setVec4("uColor", 0.22f, 0.76f, 0.94f, 1f)
                    boulderMesh.draw()
                    litShader.setFloat("uEmissive", 0f)
                }
                NpcType.TARGET_BUOY -> {
                    val pulse = 0.6f + 0.4f * sin(snap.timeSec * 4f + u.id)
                    Mat4.translateScale(mModel, u.pos, Vec3(5.2f, 2.8f, 5.2f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setFloat("uEmissive", 0.55f + pulse * 0.3f)
                    litShader.setVec4("uColor", 0.96f, 0.42f, 0.14f, 1f)
                    cylMesh.draw()
                    litShader.setFloat("uEmissive", 0f)
                }
            }
        }
        litShader.setFloat("uThermalHeat", 0.22f)
    }

    private fun drawBombs(snap: RenderSnapshot) {
        litShader.setFloat("uThermalHeat", 0.85f)
        for (b in snap.activeBombs) {
            val s = if (b.isSub) 0.45f else 0.8f
            Mat4.translateScale(mModel, b.pos, Vec3(s * 0.65f, s * 1.4f, s * 0.65f))
            litShader.setMat4("uModel", mModel)
            litShader.setFloat("uEmissive", if (b.isSub) 0.4f else 0.15f)
            litShader.setVec4("uColor", 0.24f, 0.26f, 0.28f, 1f)
            boulderMesh.draw()
        }
        litShader.setFloat("uEmissive", 0f)
    }

    private fun drawPlayerDrone(snap: RenderSnapshot) {
        val pos = snap.dronePos
        val rot = snap.droneRot
        val span = snap.airframe.armLengthM * 3.1f
        val isHex = snap.airframe == AirframeType.STRIKE_HEX

        litShader.setFloat("uThermalHeat", 0.88f)
        litShader.setFloat("uEmissive", 0f)

        // Fuselage chassis
        val bodyScale = when (snap.airframe) {
            AirframeType.RECON_QUAD -> Vec3(0.68f, 0.28f, 1.15f)
            AirframeType.STRIKE_HEX -> Vec3(1.05f, 0.38f, 1.45f)
            AirframeType.FPV_INTERCEPTOR -> Vec3(0.50f, 0.22f, 0.86f)
        }
        Mat4.trs(mModel, pos, rot, bodyScale)
        litShader.setMat4("uModel", mModel)
        litShader.setVec4("uColor", 0.20f, 0.23f, 0.26f, 1f)
        cubeMesh.draw()

        // Forward tactical canopy visor
        val visorPos = pos + rot.rotate(Vec3(0f, 0.08f, -bodyScale.z * 0.42f))
        Mat4.trs(mModel, visorPos, rot, Vec3(bodyScale.x * 0.56f, 0.16f, 0.34f))
        litShader.setMat4("uModel", mModel)
        litShader.setFloat("uEmissive", 0.65f)
        litShader.setVec4("uColor", 0.29f, 0.88f, 0.82f, 1f)
        cubeMesh.draw()
        litShader.setFloat("uEmissive", 0f)

        // Arms & spinning rotors
        val armAngles = if (isHex) floatArrayOf(0.52f, 1.57f, 2.62f, -2.62f, -1.57f, -0.52f)
        else floatArrayOf(0.78f, 2.36f, -2.36f, -0.78f)

        for (i in armAngles.indices) {
            val a = armAngles[i]
            val localTip = Vec3(sin(a) * span, 0.06f, -cos(a) * span)
            val armCenter = pos + rot.rotate(localTip * 0.5f)
            val armRot = rot * Quat.fromAxisAngle(Vec3.UP, -a)
            Mat4.trs(mModel, armCenter, armRot, Vec3(0.11f, 0.09f, span))
            litShader.setMat4("uModel", mModel)
            litShader.setVec4("uColor", 0.14f, 0.16f, 0.19f, 1f)
            cubeMesh.draw()

            // Motor bell
            val tipWorld = pos + rot.rotate(localTip)
            Mat4.trs(mModel, tipWorld, rot, Vec3(0.22f, 0.16f, 0.22f))
            litShader.setMat4("uModel", mModel)
            litShader.setVec4("uColor", 0.32f, 0.35f, 0.39f, 1f)
            cylMesh.draw()

            // Nav LEDs (red left / green right / white tail strobe)
            val isRight = sin(a) > 0.1f
            val isLeft = sin(a) < -0.1f
            val ledCol = when {
                isLeft -> Vec3(1f, 0.18f, 0.15f)
                isRight -> Vec3(0.18f, 1f, 0.36f)
                else -> Vec3(0.95f, 0.96f, 1f)
            }
            Mat4.trs(mModel, tipWorld + rot.rotate(Vec3(0f, -0.04f, 0f)), rot, Vec3(0.10f, 0.08f, 0.10f))
            litShader.setMat4("uModel", mModel)
            litShader.setFloat("uEmissive", 1.15f)
            litShader.setVec4("uColor", ledCol.x, ledCol.y, ledCol.z, 1f)
            cubeMesh.draw()
            litShader.setFloat("uEmissive", 0f)
        }

        // Semi-transparent rotor blur discs
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        for (i in armAngles.indices) {
            val a = armAngles[i]
            val tipWorld = pos + rot.rotate(Vec3(sin(a) * span, 0.17f, -cos(a) * span))
            val spinQ = rot * Quat.fromAxisAngle(Vec3.UP, rotorSpinAngle * (if (i % 2 == 0) 1f else -1f))
            Mat4.trs(mModel, tipWorld, spinQ, Vec3(span * 0.72f, 0.025f, span * 0.72f))
            litShader.setMat4("uModel", mModel)
            litShader.setVec4("uColor", 0.78f, 0.86f, 0.92f, 0.30f)
            cylMesh.draw()
        }
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawLines(snap: RenderSnapshot) {
        var vc = 0
        fun addLine(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, r: Float, g: Float, b: Float, a: Float) {
            if (vc + 2 > maxLines) return
            var o = vc * 7
            lineFloats[o++] = x0; lineFloats[o++] = y0; lineFloats[o++] = z0
            lineFloats[o++] = r;  lineFloats[o++] = g;  lineFloats[o++] = b; lineFloats[o++] = a
            lineFloats[o++] = x1; lineFloats[o++] = y1; lineFloats[o++] = z1
            lineFloats[o++] = r;  lineFloats[o++] = g;  lineFloats[o++] = b; lineFloats[o++] = a
            vc += 2
        }

        // Tracer projectiles
        for (p in snap.projectiles) {
            val tail = p.prevPos - (p.pos - p.prevPos) * 1.4f
            if (p.isEnemy) addLine(tail.x, tail.y, tail.z, p.pos.x, p.pos.y, p.pos.z, 1.0f, 0.35f, 0.22f, 0.95f)
            else addLine(tail.x, tail.y, tail.z, p.pos.x, p.pos.y, p.pos.z, 1.0f, 0.92f, 0.45f, 0.95f)
        }

        // AA locking laser telegraph lines (clear visual warning!)
        for (u in snap.units) {
            if (u.isLocking) {
                addLine(u.pos.x, u.pos.y + 3.4f, u.pos.z, snap.dronePos.x, snap.dronePos.y, snap.dronePos.z, 1.0f, 0.20f, 0.16f, 0.48f)
            }
        }

        // Wind-angled rain / storm streaks
        if (snap.weather == WeatherType.RAIN || snap.weather == WeatherType.STORM) {
            val cnt = ((if (snap.weather == WeatherType.STORM) 220 else 140) * engine.settings.particleDensity).toInt().coerceAtMost(weatherCount)
            val wind = snap.windAtDrone
            for (i in 0 until cnt) {
                val base = i * 3
                val ox = wrap(wxOff[base + 0] + snap.timeSec * wind.x * 0.4f, 45f)
                val oy = wrap(wxOff[base + 1] - snap.timeSec * 36f, 30f)
                val oz = wrap(wxOff[base + 2] + snap.timeSec * wind.z * 0.4f, 45f)
                val x = camPos.x + ox; val y = camPos.y + oy; val z = camPos.z + oz
                addLine(x, y, z, x - wind.x * 0.08f, y + 2.4f, z - wind.z * 0.08f, 0.72f, 0.84f, 0.96f, 0.38f)
            }
        }

        if (vc == 0) return
        lineBuf.position(0)
        lineBuf.put(lineFloats, 0, vc * 7)
        lineBuf.position(0)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glLineWidth(2.6f)
        lineShader.use()
        lineShader.setMat4("uVP", mVP)
        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, vc * 7 * 4, lineBuf)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, vc)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drainSimVfxEvents(snap: RenderSnapshot) {
        val density = engine.settings.particleDensity
        while (true) {
            val e = engine.pendingExplosions.poll() ?: break
            spawnExplosionVfx(e, density)
        }
        while (true) {
            val im = engine.pendingImpacts.poll() ?: break
            spawnImpactVfx(im)
        }
        // Rotor downwash dust / sea spray ring when hovering low (Ground Effect cue!)
        if (snap.groundEffectActive && !snap.crashed && rng.nextFloat() < 0.75f * density) {
            val a = rng.nextFloat() * 6.283f
            val gy = snap.dronePos.y - snap.aglM + 0.3f
            val isWater = engine.world.hasWater && engine.world.heightAt(snap.dronePos.x, snap.dronePos.z) < 0f
            spawnParticle(
                snap.dronePos.x + cos(a) * 1.4f, gy, snap.dronePos.z + sin(a) * 1.4f,
                cos(a) * 5.8f, 0.9f, sin(a) * 5.8f,
                if (isWater) 0.85f else 0.72f, if (isWater) 0.92f else 0.65f, if (isWater) 0.96f else 0.54f,
                0.42f, 2.2f, 3.6f, 0.75f, 0f
            )
        }
        // Snow / Sand ambient particles around camera
        if (snap.weather == WeatherType.SNOW || snap.weather == WeatherType.SANDSTORM) {
            val isSand = snap.weather == WeatherType.SANDSTORM
            val spawns = ((if (isSand) 14 else 10) * density).toInt().coerceAtLeast(1)
            for (i in 0 until spawns) {
                val x = camPos.x + (rng.nextFloat() - 0.5f) * 65f
                val y = camPos.y + (rng.nextFloat() - 0.35f) * 32f
                val z = camPos.z + (rng.nextFloat() - 0.5f) * 65f
                val wind = snap.windAtDrone
                spawnParticle(
                    x, y, z,
                    wind.x * 0.7f, if (isSand) -0.4f else -3.8f, wind.z * 0.7f,
                    if (isSand) 0.82f else 0.94f, if (isSand) 0.62f else 0.96f, if (isSand) 0.38f else 1.0f,
                    if (isSand) 0.28f else 0.68f, if (isSand) 4.2f else 0.55f, if (isSand) 2.5f else 0f,
                    if (isSand) 1.6f else 2.6f, 0f
                )
            }
        }
    }

    private fun spawnExplosionVfx(e: ExplosionEvent, density: Float) {
        if (e.isSmoke) {
            val n = (28 * density).toInt().coerceAtLeast(10)
            for (i in 0 until n) {
                spawnParticle(
                    e.pos.x + (rng.nextFloat() - 0.5f) * 3f,
                    e.pos.y + rng.nextFloat() * 2f,
                    e.pos.z + (rng.nextFloat() - 0.5f) * 3f,
                    (rng.nextFloat() - 0.5f) * 4f, 2f + rng.nextFloat() * 5f, (rng.nextFloat() - 0.5f) * 4f,
                    0.92f, 0.92f, 0.94f, 0.55f, 4.5f, 6.0f, 3.8f, 0f
                )
            }
            return
        }
        val n = (38 * density).toInt().coerceAtLeast(14)
        for (i in 0 until n) {
            val a = rng.nextFloat() * 6.283f
            val spd = 4f + rng.nextFloat() * (if (e.isWater) 14f else 20f)
            val up = 3f + rng.nextFloat() * 18f
            if (e.isWater) {
                spawnParticle(
                    e.pos.x, e.pos.y + 0.6f, e.pos.z,
                    cos(a) * spd * 0.5f, up * 1.4f, sin(a) * spd * 0.5f,
                    0.82f, 0.92f, 0.98f, 0.85f, 3.8f, 5.2f, 1.45f, 14f
                )
            } else {
                val fire = i < n * 0.45
                spawnParticle(
                    e.pos.x, e.pos.y + 1.0f, e.pos.z,
                    cos(a) * spd * (if (fire) 0.55f else 0.85f), up * (if (fire) 0.7f else 0.9f), sin(a) * spd * (if (fire) 0.55f else 0.85f),
                    if (fire) 1.0f else 0.22f,
                    if (fire) 0.48f + rng.nextFloat() * 0.4f else 0.20f,
                    if (fire) 0.08f else 0.19f,
                    if (fire) 0.95f else 0.72f,
                    if (fire) 6.5f else 4.8f,
                    if (fire) 4.0f else 8.2f,
                    if (fire) 0.65f + rng.nextFloat() * 0.4f else 2.2f + rng.nextFloat() * 1.4f,
                    if (fire) -2f else -1.5f
                )
            }
        }
    }

    private fun spawnImpactVfx(im: ImpactEvent) {
        val count = if (im.isEntityHit) 7 else 5
        for (i in 0 until count) {
            spawnParticle(
                im.pos.x, im.pos.y + 0.4f, im.pos.z,
                (rng.nextFloat() - 0.5f) * 8f, 2f + rng.nextFloat() * 7f, (rng.nextFloat() - 0.5f) * 8f,
                if (im.isEntityHit) 1f else if (im.isWater) 0.85f else 0.65f,
                if (im.isEntityHit) 0.72f else if (im.isWater) 0.92f else 0.58f,
                if (im.isEntityHit) 0.20f else if (im.isWater) 0.98f else 0.46f,
                0.85f, 1.4f, 2.2f, 0.45f, 12f
            )
        }
    }

    private fun spawnParticle(
        x: Float, y: Float, z: Float,
        vx: Float, vy: Float, vz: Float,
        r: Float, g: Float, b: Float, a: Float,
        size: Float, sizeGrow: Float, life: Float, gravity: Float
    ) {
        val p = particles[particleCursor]
        particleCursor = (particleCursor + 1) % maxParticles
        p.active = true
        p.x = x; p.y = y; p.z = z
        p.vx = vx; p.vy = vy; p.vz = vz
        p.r = r; p.g = g; p.b = b; p.a = a
        p.size = size; p.sizeGrow = sizeGrow
        p.life = life; p.maxLife = life; p.gravity = gravity
    }

    private fun updateParticles(dt: Float, snap: RenderSnapshot) {
        var vc = 0
        for (p in particles) {
            if (!p.active) continue
            p.life -= dt
            if (p.life <= 0f) {
                p.active = false
                continue
            }
            p.vy -= p.gravity * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.z += p.vz * dt
            p.size += p.sizeGrow * dt
            val fade = (p.life / p.maxLife).coerceIn(0f, 1f)
            var o = vc * 8
            particleFloats[o++] = p.x; particleFloats[o++] = p.y; particleFloats[o++] = p.z
            particleFloats[o++] = p.r; particleFloats[o++] = p.g; particleFloats[o++] = p.b
            particleFloats[o++] = p.a * fade
            particleFloats[o++] = p.size
            vc++
        }
        particleActiveCount = vc
        if (vc > 0) {
            particleBuf.position(0)
            particleBuf.put(particleFloats, 0, vc * 8)
            particleBuf.position(0)
        }
    }

    private var particleActiveCount = 0

    private fun drawParticles() {
        if (particleActiveCount == 0) return
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        particleShader.use()
        particleShader.setMat4("uVP", mVP)
        particleShader.setFloat("uScreenHeight", fboHeight.toFloat())
        particleShader.setInt("uSoftCircle", 1)
        GLES30.glBindVertexArray(particleVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, particleActiveCount * 8 * 4, particleBuf)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, particleActiveCount)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun initDynamicBuffers() {
        particleBuf = ByteBuffer.allocateDirect(maxParticles * 8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val pVao = IntArray(1); val pVbo = IntArray(1)
        GLES30.glGenVertexArrays(1, pVao, 0); GLES30.glGenBuffers(1, pVbo, 0)
        particleVao = pVao[0]; particleVbo = pVbo[0]
        GLES30.glBindVertexArray(particleVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, maxParticles * 8 * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, 32, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, 32, 28)

        lineBuf = ByteBuffer.allocateDirect(maxLines * 7 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val lVao = IntArray(1); val lVbo = IntArray(1)
        GLES30.glGenVertexArrays(1, lVao, 0); GLES30.glGenBuffers(1, lVbo, 0)
        lineVao = lVao[0]; lineVbo = lVbo[0]
        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, maxLines * 7 * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 28, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, 28, 12)
        GLES30.glBindVertexArray(0)
    }

    private fun initSceneFbo(w: Int, h: Int) {
        if (sceneFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(sceneFbo), 0)
            GLES30.glDeleteTextures(1, intArrayOf(sceneColorTex), 0)
            GLES30.glDeleteRenderbuffers(1, intArrayOf(sceneDepthRb), 0)
        }
        fboWidth = w; fboHeight = h
        val fbos = IntArray(1); val texs = IntArray(1); val rbs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        GLES30.glGenRenderbuffers(1, rbs, 0)
        sceneFbo = fbos[0]; sceneColorTex = texs[0]; sceneDepthRb = rbs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, sceneDepthRb)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, w, h)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, sceneColorTex, 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, sceneDepthRb)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun initShadowFbo(size: Int) {
        if (shadowFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
            GLES30.glDeleteTextures(1, intArrayOf(shadowTex), 0)
        }
        shadowSize = size
        val fbos = IntArray(1); val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        shadowFbo = fbos[0]; shadowTex = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24, size, size, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, shadowTex, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun wrap(v: Float, half: Float): Float {
        val span = half * 2f
        var r = (v + half) % span
        if (r < 0f) r += span
        return r - half
    }
}
