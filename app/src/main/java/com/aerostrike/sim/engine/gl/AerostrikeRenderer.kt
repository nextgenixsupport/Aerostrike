package com.aerostrike.sim.engine.gl

import android.content.Context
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
import com.aerostrike.sim.core.settings.BiomeType
import com.aerostrike.sim.core.settings.CameraMode
import com.aerostrike.sim.core.settings.PlatformCategory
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
    var kind = 0 // 0=smoke/dust/spray (alpha), 1=fire/glow (additive), 2=shockwave ring
    var x = 0f; var y = 0f; var z = 0f
    var vx = 0f; var vy = 0f; var vz = 0f
    var r = 1f; var g = 1f; var b = 1f; var a = 1f
    var size = 1f; var sizeGrow = 0f
    var life = 0f; var maxLife = 1f; var gravity = 0f
}

/**
 * Upgraded AAA OpenGL ES 3.0 renderer featuring:
 *  - Real PBR textured + normal-mapped biomes (including CC0 Poly Haven concrete)
 *  - Dual-layer volumetric sky clouds + Fresnel sky/cloud reflections on water, glass & metal
 *  - Multi-part .obj meshes for all 5 drone platforms (Quad/Hex, pivoting VTOL, Fixed-Wing, Naval USV, Land UGV)
 *  - Individual platform VFX: contrails, afterburner glow, downwash dust, Kelvin boat wake, tank dust trails
 *  - Textured RGBA particle pools (volumetric smoke, additive fireballs, expanding shockwave rings)
 */
class AerostrikeRenderer(
    private val context: Context,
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
    private lateinit var gateMesh: GlMesh
    private lateinit var boulderMesh: GlMesh
    private lateinit var skyMesh: GlMesh
    private var quadVao = 0

    // Loaded multi-part .obj assets
    private lateinit var meshQuad: GlMesh
    private lateinit var meshVtol: GlMesh
    private lateinit var meshVtolNacelle: GlMesh
    private lateinit var meshFixedWing: GlMesh
    private lateinit var meshNaval: GlMesh
    private lateinit var meshLand: GlMesh
    private lateinit var meshLandTurret: GlMesh
    private lateinit var meshLighthouse: GlMesh
    private lateinit var meshAaTurret: GlMesh
    private lateinit var meshTruck: GlMesh
    private lateinit var meshPatrolBoat: GlMesh
    private lateinit var meshPineTree: GlMesh

    // Loaded PBR textures & sprites
    private var texSand = 0; private var texSandN = 0
    private var texMesa = 0; private var texMesaN = 0
    private var texRock = 0; private var texRockN = 0
    private var texSnow = 0; private var texSnowN = 0
    private var texGrass = 0; private var texGrassN = 0
    private var texAsphalt = 0; private var texAsphaltN = 0
    private var texGlass = 0; private var texGlassN = 0
    private var texOfficeConcrete = 0; private var texOfficeConcreteN = 0
    private var texBunker = 0; private var texBunkerN = 0
    private var texCarbon = 0; private var texCarbonN = 0
    private var texHelipad = 0
    private var texWaterN = 0
    private var texSmokePuff = 0
    private var texFirePuff = 0
    private var texShockwave = 0

    private var sceneFbo = 0; private var sceneColorTex = 0; private var sceneDepthRb = 0
    private var fboWidth = 1; private var fboHeight = 1
    private var shadowFbo = 0; private var shadowTex = 0; private var shadowSize = 1024

    // 3 particle pools (smoke, additive fire, shockwaves)
    private val maxParticles = 1100
    private val particles = Array(maxParticles) { Particle() }
    private var particleCursor = 0
    private val smokeFloats = FloatArray(maxParticles * 8)
    private val fireFloats = FloatArray(maxParticles * 8)
    private val ringFloats = FloatArray(maxParticles * 8)
    private var particleVao = 0; private var particleVbo = 0
    private lateinit var particleBuf: FloatBuffer

    private val maxLines = 1400
    private val lineFloats = FloatArray(maxLines * 7)
    private var lineVao = 0; private var lineVbo = 0
    private lateinit var lineBuf: FloatBuffer

    private val weatherCount = 340
    private val wxOff = FloatArray(weatherCount * 3)
    private val rng = Random(991L)

    private val mProj = FloatArray(16); private val mView = FloatArray(16)
    private val mVP = FloatArray(16); private val mViewNoTrans = FloatArray(16)
    private val mVPNoTrans = FloatArray(16); private val mLightProj = FloatArray(16)
    private val mLightView = FloatArray(16); private val mLightVP = FloatArray(16)
    private val mModel = FloatArray(16); private val mTemp = FloatArray(16)

    private var loadedWorldRev = -1
    private var camPos = Vec3(0f, 30f, 20f)
    private var smoothCamPos = Vec3(0f, 30f, 20f)
    private var smoothCamLook = Vec3(0f, 20f, 0f)
    private var lastFrameNs = 0L
    private var fpsAccumSec = 0f; private var fpsFrames = 0
    private var screenW = 1280; private var screenH = 720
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

        waterMesh = MeshBuilder.buildWaterPlane(1350f, 92)
        cubeMesh = MeshBuilder.buildUnitCube(false)
        cubeBottomMesh = MeshBuilder.buildUnitCube(true)
        cylMesh = MeshBuilder.buildCylinder(14, true)
        gateMesh = MeshBuilder.buildGateRing(1f, 0.085f, 24, 8)
        boulderMesh = MeshBuilder.buildOctahedron()
        skyMesh = MeshBuilder.buildSkyCube()
        quadVao = MeshBuilder.buildFullscreenQuadVao()

        // Load high-craft multi-part .obj models
        meshQuad = AssetGlLoader.loadObjMesh(context, "models/drone_quad.obj")
        meshVtol = AssetGlLoader.loadObjMesh(context, "models/drone_vtol.obj")
        meshVtolNacelle = AssetGlLoader.loadObjMesh(context, "models/vtol_nacelle.obj")
        meshFixedWing = AssetGlLoader.loadObjMesh(context, "models/drone_fixedwing.obj")
        meshNaval = AssetGlLoader.loadObjMesh(context, "models/drone_naval.obj")
        meshLand = AssetGlLoader.loadObjMesh(context, "models/drone_land.obj")
        meshLandTurret = AssetGlLoader.loadObjMesh(context, "models/land_turret.obj")
        meshLighthouse = AssetGlLoader.loadObjMesh(context, "models/prop_lighthouse.obj")
        meshAaTurret = AssetGlLoader.loadObjMesh(context, "models/prop_aa_turret.obj")
        meshTruck = AssetGlLoader.loadObjMesh(context, "models/prop_truck.obj")
        meshPatrolBoat = AssetGlLoader.loadObjMesh(context, "models/prop_patrol_boat.obj")
        meshPineTree = AssetGlLoader.loadObjMesh(context, "models/prop_pine_tree.obj")

        // Load PBR textures + normal maps + VFX RGBA sprites
        texSand = AssetGlLoader.loadTexture(context, "textures/sand.jpg")
        texSandN = AssetGlLoader.loadTexture(context, "textures/sand_n.jpg")
        texMesa = AssetGlLoader.loadTexture(context, "textures/mesa.jpg")
        texMesaN = AssetGlLoader.loadTexture(context, "textures/mesa_n.jpg")
        texRock = AssetGlLoader.loadTexture(context, "textures/rock.jpg")
        texRockN = AssetGlLoader.loadTexture(context, "textures/rock_n.jpg")
        texSnow = AssetGlLoader.loadTexture(context, "textures/snow.jpg")
        texSnowN = AssetGlLoader.loadTexture(context, "textures/snow_n.jpg")
        texGrass = AssetGlLoader.loadTexture(context, "textures/grass.jpg")
        texGrassN = AssetGlLoader.loadTexture(context, "textures/grass_n.jpg")
        texAsphalt = AssetGlLoader.loadTexture(context, "textures/asphalt.jpg")
        texAsphaltN = AssetGlLoader.loadTexture(context, "textures/asphalt_n.jpg")
        texGlass = AssetGlLoader.loadTexture(context, "textures/glass_facade.jpg")
        texGlassN = AssetGlLoader.loadTexture(context, "textures/glass_facade_n.jpg")
        texOfficeConcrete = AssetGlLoader.loadTexture(context, "textures/office_concrete.jpg")
        texOfficeConcreteN = AssetGlLoader.loadTexture(context, "textures/office_concrete_n.jpg")
        texBunker = AssetGlLoader.loadTexture(context, "textures/bunker.jpg")
        texBunkerN = AssetGlLoader.loadTexture(context, "textures/bunker_n.jpg")
        texCarbon = AssetGlLoader.loadTexture(context, "textures/carbon.jpg")
        texCarbonN = AssetGlLoader.loadTexture(context, "textures/carbon_n.jpg")
        texHelipad = AssetGlLoader.loadTexture(context, "textures/helipad.jpg", repeat = false)
        texWaterN = AssetGlLoader.loadTexture(context, "textures/water_n.png")
        texSmokePuff = AssetGlLoader.loadTexture(context, "textures/smoke_puff.png", repeat = false)
        texFirePuff = AssetGlLoader.loadTexture(context, "textures/fire_puff.png", repeat = false)
        texShockwave = AssetGlLoader.loadTexture(context, "textures/shockwave_ring.png", repeat = false)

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
        screenW = max(1, width); screenH = max(1, height)
        initSceneFbo(max(320, (screenW * engine.settings.renderScale).toInt()), max(180, (screenH * engine.settings.renderScale).toInt()))
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val dt = ((nowNs - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.05f)
        lastFrameNs = nowNs
        fpsAccumSec += dt; fpsFrames++
        if (fpsAccumSec >= 0.5f) {
            fpsMeasured = fpsFrames / fpsAccumSec; fpsAccumSec = 0f; fpsFrames = 0
        }

        engine.update(dt)
        val snap = engine.latestSnapshot ?: return

        if (loadedWorldRev != engine.worldRevision) {
            terrainMesh?.release()
            terrainMesh = MeshBuilder.buildTerrain(engine.world, 112)
            loadedWorldRev = engine.worldRevision
            smoothCamPos = snap.dronePos + Vec3(0f, 5f, 14f)
            smoothCamLook = snap.dronePos
            for (p in particles) p.active = false
        }

        val desiredW = max(320, (screenW * engine.settings.renderScale).toInt())
        val desiredH = max(180, (screenH * engine.settings.renderScale).toInt())
        if (desiredW != fboWidth || desiredH != fboHeight) initSceneFbo(desiredW, desiredH)
        val desiredShadow = when (engine.settings.shadowQuality) { 2 -> 2048; 1 -> 1024; else -> 0 }
        if (desiredShadow > 0 && desiredShadow != shadowSize) initShadowFbo(desiredShadow)

        drainSimVfxEvents(snap)
        spawnPlatformTrails(snap)
        updateParticles(dt)
        rotorSpinAngle += dt * 44f

        updateCamera(snap, dt)
        val atm = snap.atmosphere
        val opticsInt = snap.opticsMode.ordinal
        val useShadow = if (engine.settings.shadowQuality > 0) 1 else 0

        // 1. Directional Shadow Map Pass
        if (useShadow == 1) {
            val lEye = snap.dronePos + atm.sunDir.normalized() * 210f
            Mat4.ortho(mLightProj, -165f, 165f, -165f, 165f, 20f, 480f)
            Mat4.lookAt(mLightView, lEye, snap.dronePos, Vec3.UP)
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
        val effectiveFog = max(atm.fogDensity, 1.85f / engine.settings.viewDistanceM)

        // Volumetric Sky & Clouds
        GLES30.glDepthMask(false); GLES30.glDisable(GLES30.GL_CULL_FACE)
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
        GLES30.glEnable(GLES30.GL_CULL_FACE); GLES30.glDepthMask(true)

        // Bind PBR Terrain Textures
        val biome = engine.world.biome
        val (tA, tB, tC, nA, nB) = when (biome) {
            BiomeType.COAST -> listOf(texSand, texGrass, texRock, texSandN, texRockN)
            BiomeType.DESERT -> listOf(texSand, texMesa, texSand, texSandN, texMesaN)
            BiomeType.CITY -> listOf(texAsphalt, texOfficeConcrete, texGrass, texAsphaltN, texOfficeConcreteN)
            BiomeType.MOUNTAIN -> listOf(texGrass, texRock, texSnow, texGrassN, texRockN)
        }
        bindTex(0, shadowTex); bindTex(1, tA); bindTex(2, tB); bindTex(3, tC); bindTex(4, nA); bindTex(5, nB)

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
        terrainShader.setInt("uBiome", biome.ordinal)
        terrainShader.setInt("uUseShadow", useShadow)
        terrainShader.setInt("uShadowMap", 0)
        terrainShader.setInt("uTexA", 1); terrainShader.setInt("uTexB", 2); terrainShader.setInt("uTexC", 3)
        terrainShader.setInt("uNormA", 4); terrainShader.setInt("uNormB", 5)
        terrainShader.setInt("uOpticsMode", opticsInt)
        terrainShader.setFloat("uNightFactor", atm.nightFactor)
        terrainMesh?.draw()

        // Lit PBR Meshes Shader Shared Uniforms
        litShader.use()
        litShader.setMat4("uVP", mVP)
        litShader.setMat4("uLightVP", mLightVP)
        litShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
        litShader.setVec3("uSunDir", atm.sunDir.x, atm.sunDir.y, atm.sunDir.z)
        litShader.setVec3("uSunColor", atm.sunColor.x, atm.sunColor.y, atm.sunColor.z)
        litShader.setFloat("uSunIntensity", atm.sunIntensity)
        litShader.setVec3("uAmbientColor", atm.ambientColor.x, atm.ambientColor.y, atm.ambientColor.z)
        litShader.setVec3("uSkyZenith", atm.skyZenith.x, atm.skyZenith.y, atm.skyZenith.z)
        litShader.setVec3("uFogColor", atm.fogColor.x, atm.fogColor.y, atm.fogColor.z)
        litShader.setFloat("uFogDensity", effectiveFog)
        litShader.setInt("uUseShadow", useShadow)
        litShader.setInt("uShadowMap", 0)
        litShader.setInt("uAlbedoTex", 1)
        litShader.setInt("uNormalTex", 2)
        litShader.setInt("uOpticsMode", opticsInt)
        litShader.setFloat("uNightFactor", atm.nightFactor)

        drawWorldBoxesAndProps(snap)
        drawGates(snap)
        drawNpcs(snap)
        drawBombs(snap)
        if (snap.cameraMode != CameraMode.FPV && snap.cameraMode != CameraMode.PAYLOAD) {
            drawPlayerPlatform(snap)
        }

        // Gerstner Ocean with Fresnel Sky Reflections & Scrolling Capillary Normal Map
        if (engine.world.hasWater) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            bindTex(0, texWaterN)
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
            waterShader.setInt("uWaterNormalTex", 0)
            waterShader.setInt("uOpticsMode", opticsInt)
            waterMesh.draw()
            GLES30.glDisable(GLES30.GL_BLEND)
        }

        drawLines(snap)
        drawParticles()

        // 3. Post-Process Optics Pass
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, screenW, screenH)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        postShader.use()
        bindTex(0, sceneColorTex)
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
        val fovBoost = if (engine.settings.dynamicFov) (snap.speedMs * 0.22f).coerceIn(0f, 14f) else 0f
        val fov = when (snap.cameraMode) { CameraMode.FPV -> 76f + fovBoost; CameraMode.PAYLOAD -> 52f; CameraMode.CHASE -> 62f + fovBoost * 0.6f }
        Mat4.perspective(mProj, fov, aspect, 0.35f, engine.settings.viewDistanceM * 1.45f)

        val shakeAmp = snap.screenShake * 0.42f
        val sx = if (shakeAmp > 0.01f) (rng.nextFloat() - 0.5f) * shakeAmp else 0f
        val sy = if (shakeAmp > 0.01f) (rng.nextFloat() - 0.5f) * shakeAmp else 0f

        if (engine.hangarPreview) {
            val orbitR = when (snap.airframe.category) {
                PlatformCategory.FIXED_WING -> 10.5f
                PlatformCategory.NAVAL_USV -> 11.2f
                PlatformCategory.LAND_UGV -> 8.2f
                PlatformCategory.VTOL -> 8.6f
                PlatformCategory.MULTIROTOR -> 5.6f
            }
            val ang = snap.timeSec * 0.26f
            camPos = snap.dronePos + Vec3(cos(ang) * orbitR, orbitR * 0.38f, sin(ang) * orbitR)
            Mat4.lookAt(mView, camPos, snap.dronePos + Vec3(0f, 0.4f, 0f), Vec3.UP)
        } else when (snap.cameraMode) {
            CameraMode.CHASE -> {
                val isSurface = snap.airframe.category == PlatformCategory.NAVAL_USV || snap.airframe.category == PlatformCategory.LAND_UGV
                val yawOnly = snap.droneRot.toYawPitchRoll().x + (if (isSurface) snap.turretYawOffsetRad * 0.7f else 0f)
                val fwd = Quat.fromAxisAngle(Vec3.UP, yawOnly).rotate(Vec3.FORWARD)
                val distBack = when (snap.airframe.category) {
                    PlatformCategory.FIXED_WING -> 12.2f
                    PlatformCategory.NAVAL_USV -> 13.5f
                    PlatformCategory.LAND_UGV -> 9.6f
                    PlatformCategory.VTOL -> 10.4f
                    PlatformCategory.MULTIROTOR -> 7.2f
                }
                val heightUp = if (snap.airframe.category == PlatformCategory.LAND_UGV) 4.2f else 3.8f
                val targetPos = snap.dronePos - fwd * distBack + Vec3(0f, heightUp, 0f)
                val targetLook = snap.dronePos + fwd * 14f + Vec3(0f, if (isSurface) 1.2f else -1.4f, 0f)
                val alpha = (dt * 7.8f).coerceIn(0f, 1f)
                smoothCamPos = smoothCamPos.lerp(targetPos, alpha)
                smoothCamLook = smoothCamLook.lerp(targetLook, alpha)
                val minCamY = engine.world.supportHeightBelow(smoothCamPos, snap.timeSec) + 1.8f
                if (smoothCamPos.y < minCamY) smoothCamPos = Vec3(smoothCamPos.x, minCamY, smoothCamPos.z)
                camPos = smoothCamPos + Vec3(sx, sy, 0f)
                Mat4.lookAt(mView, camPos, smoothCamLook, Vec3.UP)
            }
            CameraMode.FPV -> {
                val camRot = snap.droneRot * Quat.fromAxisAngle(Vec3.UP, snap.turretYawOffsetRad)
                val camFwd = camRot.rotate(Vec3(0f, -0.05f, -1f)).normalized()
                camPos = snap.dronePos + camRot.rotate(Vec3(0f, if (snap.onSurface) 1.9f else 0.1f, -0.6f)) + Vec3(sx * 0.4f, sy * 0.4f, 0f)
                Mat4.lookAt(mView, camPos, camPos + camFwd * 25f, camRot.rotate(Vec3.UP))
            }
            CameraMode.PAYLOAD -> {
                val yawOnly = snap.droneRot.toYawPitchRoll().x + snap.turretYawOffsetRad
                val fwd = Quat.fromAxisAngle(Vec3.UP, yawOnly).rotate(Vec3.FORWARD)
                camPos = snap.dronePos + Vec3(0f, if (snap.onSurface) 6.5f else -0.6f, 0f)
                Mat4.lookAt(mView, camPos, snap.dronePos + fwd * 22f + Vec3(0f, -55f, 0f), fwd)
            }
        }
        Mat4.multiply(mVP, mProj, mView)
        lastVpMatrix = mVP.clone()
    }

    private fun drawWorldBoxesAndProps(snap: RenderSnapshot) {
        val drawDistSq = (engine.settings.viewDistanceM * 1.15f).let { it * it }
        litShader.setFloat("uEmissive", 0f)
        litShader.setFloat("uThermalHeat", 0.22f)

        // Textured Military Helipads
        bindTex(1, texHelipad); bindTex(2, texBunkerN)
        litShader.setInt("uTexMode", 4); litShader.setFloat("uMetallic", 0.1f); litShader.setFloat("uRoughness", 0.78f)
        for (pad in engine.world.padPositions) {
            Mat4.translateScale(mModel, Vec3(pad.x, pad.y + 0.08f, pad.z), Vec3(14f, 0.25f, 14f))
            litShader.setMat4("uModel", mModel)
            litShader.setVec4("uColor", 1f, 1f, 1f, 1f)
            cubeBottomMesh.draw()
        }

        // World boxes with real skyscraper glass & CC0 Poly Haven concrete textures + Fresnel reflections
        for (b in engine.world.boxes) {
            val dx = b.cx - camPos.x; val dz = b.cz - camPos.z
            if (dx * dx + dz * dz > drawDistSq) continue
            if (b.kind == PropKind.LIGHTHOUSE) {
                bindTex(1, texBunker); bindTex(2, texBunkerN)
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(1f, 1f, 1f))
                litShader.setMat4("uModel", mModel)
                litShader.setInt("uTexMode", 3); litShader.setFloat("uMetallic", 0.1f); litShader.setFloat("uRoughness", 0.7f)
                litShader.setVec4("uColor", 0.94f, 0.94f, 0.95f, 1f)
                meshLighthouse.draw()
                val pulse = 0.65f + 0.35f * sin(snap.timeSec * 3.5f)
                Mat4.translateScale(mModel, Vec3(b.cx, b.topY - 0.5f, b.cz), Vec3(4.2f, 3.8f, 4.2f))
                litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 0)
                litShader.setFloat("uEmissive", 1.1f + pulse * 0.4f); litShader.setVec4("uColor", 1.0f, 0.92f, 0.62f, 1f)
                cylMesh.draw(); litShader.setFloat("uEmissive", 0f)
                continue
            }
            Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
            litShader.setMat4("uModel", mModel)
            when (b.kind) {
                PropKind.BUILDING_GLASS -> {
                    bindTex(1, texGlass); bindTex(2, texGlassN)
                    litShader.setInt("uTexMode", 1); litShader.setFloat("uMetallic", 0.72f); litShader.setFloat("uRoughness", 0.14f)
                }
                PropKind.BUILDING_CONCRETE -> {
                    bindTex(1, texOfficeConcrete); bindTex(2, texOfficeConcreteN)
                    litShader.setInt("uTexMode", 2); litShader.setFloat("uMetallic", 0.12f); litShader.setFloat("uRoughness", 0.65f)
                }
                else -> {
                    bindTex(1, texBunker); bindTex(2, texBunkerN)
                    litShader.setInt("uTexMode", 3); litShader.setFloat("uMetallic", 0.18f); litShader.setFloat("uRoughness", 0.74f)
                }
            }
            litShader.setVec4("uColor", b.colorR, b.colorG, b.colorB, 1f)
            cubeBottomMesh.draw()

            if (b.kind == PropKind.RADIO_TOWER) {
                val blink = if (sin(snap.timeSec * 4f) > 0f) 1.3f else 0.2f
                Mat4.translateScale(mModel, Vec3(b.cx, b.topY + 0.4f, b.cz), Vec3(1.8f, 1.8f, 1.8f))
                litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 0)
                litShader.setFloat("uEmissive", blink); litShader.setVec4("uColor", 1.0f, 0.20f, 0.16f, 1f)
                boulderMesh.draw(); litShader.setFloat("uEmissive", 0f)
            } else if (b.hasHelipad) {
                bindTex(1, texHelipad)
                Mat4.translateScale(mModel, Vec3(b.cx, b.topY + 0.12f, b.cz), Vec3(b.halfX * 1.15f, 0.16f, b.halfZ * 1.15f))
                litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 4)
                litShader.setVec4("uColor", 1f, 1f, 1f, 1f)
                cubeBottomMesh.draw()
            }
        }

        // Layered Pine Trees, Palms & Boulders
        litShader.setInt("uTexMode", 0); litShader.setFloat("uMetallic", 0.05f); litShader.setFloat("uRoughness", 0.85f)
        val propDistSq = 720f * 720f
        for (p in engine.world.props) {
            val dx = p.x - camPos.x; val dz = p.z - camPos.z
            if (dx * dx + dz * dz > propDistSq) continue
            when (p.kind) {
                PropKind.PINE_TREE -> {
                    Mat4.trs(mModel, Vec3(p.x, p.y, p.z), Quat.fromAxisAngle(Vec3.UP, p.rotY), Vec3(p.scale, p.scale, p.scale))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", 0.15f, 0.30f, 0.15f, 1f)
                    meshPineTree.draw()
                }
                PropKind.PALM_TREE -> {
                    Mat4.translateScale(mModel, Vec3(p.x, p.y, p.z), Vec3(0.85f * p.scale, 8.5f * p.scale, 0.85f * p.scale))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.46f, 0.34f, 0.21f, 1f); cylMesh.draw()
                    Mat4.translateScale(mModel, Vec3(p.x, p.y + 8.0f * p.scale, p.z), Vec3(5.8f * p.scale, 2.0f * p.scale, 5.8f * p.scale))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.22f, 0.44f, 0.18f, 1f); boulderMesh.draw()
                }
                PropKind.ROCK_BOULDER -> {
                    bindTex(1, texRock); bindTex(2, texRockN); litShader.setInt("uTexMode", 3)
                    Mat4.translateScale(mModel, Vec3(p.x, p.y, p.z), Vec3(2.2f * p.scale, 1.5f * p.scale, 2.0f * p.scale))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.72f, 0.68f, 0.64f, 1f); boulderMesh.draw()
                    litShader.setInt("uTexMode", 0)
                }
                else -> {}
            }
        }
    }

    private fun drawGates(snap: RenderSnapshot) {
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        litShader.setInt("uTexMode", 0); litShader.setFloat("uMetallic", 0.3f)
        for (g in snap.gates) {
            Mat4.trs(mModel, g.pos, Quat.fromAxisAngle(Vec3.UP, g.yawRad), Vec3(g.radiusM, g.radiusM, g.radiusM))
            litShader.setMat4("uModel", mModel)
            litShader.setFloat("uEmissive", if (g.passed) 0.35f else 0.95f)
            litShader.setVec4("uColor", if (g.passed) 0.29f else 0.98f, if (g.passed) 0.87f else 0.75f, if (g.passed) 0.50f else 0.14f, if (g.passed) 0.42f else 0.88f)
            gateMesh.draw()
        }
        litShader.setFloat("uEmissive", 0f); GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawNpcs(snap: RenderSnapshot) {
        bindTex(1, texCarbon); bindTex(2, texCarbonN)
        litShader.setInt("uTexMode", 3); litShader.setFloat("uMetallic", 0.48f); litShader.setFloat("uRoughness", 0.38f)
        for (u in snap.units) {
            litShader.setFloat("uThermalHeat", if (u.type.isHot) 0.94f else 0.45f)
            litShader.setFloat("uEmissive", 0f)
            when (u.type) {
                NpcType.AA_TURRET -> {
                    Mat4.trs(mModel, u.pos, Quat.fromAxisAngle(Vec3.UP, u.turretYawRad), Vec3(1f, 1f, 1f))
                    litShader.setMat4("uModel", mModel)
                    litShader.setVec4("uColor", if (u.isLocking || u.isEngaging) 0.90f else 0.56f, 0.34f, 0.30f, 1f)
                    meshAaTurret.draw()
                }
                NpcType.RADAR_SITE -> {
                    Mat4.translateScale(mModel, u.pos, Vec3(5.2f, 3.0f, 5.2f))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.52f, 0.54f, 0.56f, 1f); cylMesh.draw()
                    Mat4.trs(mModel, u.pos + Vec3(0f, 5.2f, 0f), Quat.fromAxisAngle(Vec3.UP, u.turretYawRad), Vec3(7.6f, 2.2f, 1.2f))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.88f, 0.90f, 0.92f, 1f); cubeMesh.draw()
                }
                NpcType.CONVOY_TRUCK -> {
                    Mat4.trs(mModel, u.pos, Quat.fromAxisAngle(Vec3.UP, u.yawRad), Vec3(1f, 1f, 1f))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.62f, 0.56f, 0.42f, 1f)
                    meshTruck.draw()
                }
                NpcType.PATROL_BOAT -> {
                    Mat4.trs(mModel, u.pos, Quat.fromYawPitchRoll(u.yawRad, u.pitchRad, 0f), Vec3(1f, 1f, 1f))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.48f, 0.54f, 0.60f, 1f)
                    meshPatrolBoat.draw()
                }
                NpcType.INTERCEPT_DRONE, NpcType.WINGMAN -> {
                    Mat4.trs(mModel, u.pos, Quat.fromAxisAngle(Vec3.UP, u.yawRad), Vec3(1.15f, 1.15f, 1.15f))
                    litShader.setMat4("uModel", mModel); litShader.setFloat("uEmissive", 0.25f)
                    if (u.faction == Faction.ENEMY) litShader.setVec4("uColor", 0.88f, 0.26f, 0.20f, 1f)
                    else litShader.setVec4("uColor", 0.22f, 0.78f, 0.96f, 1f)
                    meshQuad.draw(); litShader.setFloat("uEmissive", 0f)
                }
                NpcType.TARGET_BUOY -> {
                    litShader.setInt("uTexMode", 0)
                    Mat4.translateScale(mModel, u.pos, Vec3(5.2f, 2.8f, 5.2f))
                    litShader.setMat4("uModel", mModel); litShader.setFloat("uEmissive", 0.65f + 0.3f * sin(snap.timeSec * 4f + u.id))
                    litShader.setVec4("uColor", 0.96f, 0.42f, 0.14f, 1f); cylMesh.draw()
                    litShader.setFloat("uEmissive", 0f); litShader.setInt("uTexMode", 3)
                }
            }
        }
    }

    private fun drawBombs(snap: RenderSnapshot) {
        litShader.setInt("uTexMode", 0); litShader.setFloat("uMetallic", 0.65f); litShader.setFloat("uThermalHeat", 0.85f)
        for (b in snap.activeBombs) {
            val s = if (b.isSub) 0.48f else 0.86f
            Mat4.translateScale(mModel, b.pos, Vec3(s * 0.65f, s * 1.4f, s * 0.65f))
            litShader.setMat4("uModel", mModel); litShader.setFloat("uEmissive", if (b.isSub) 0.4f else 0.15f)
            litShader.setVec4("uColor", 0.26f, 0.28f, 0.32f, 1f); boulderMesh.draw()
        }
        litShader.setFloat("uEmissive", 0f)
    }

    /**
     * Renders all 5 distinct high-detail multi-part .obj platforms with animated pivoting nacelles,
     * independent tank turret, spinning rotor blur discs, and glossy carbon-titanium Fresnel reflections!
     */
    private fun drawPlayerPlatform(snap: RenderSnapshot) {
        val pos = snap.dronePos
        val rot = snap.droneRot
        bindTex(1, texCarbon); bindTex(2, texCarbonN)
        litShader.setInt("uTexMode", 3)
        litShader.setFloat("uMetallic", 0.72f)
        litShader.setFloat("uRoughness", 0.24f)
        litShader.setFloat("uThermalHeat", 0.90f)
        litShader.setFloat("uEmissive", 0f)

        when (snap.airframe.category) {
            PlatformCategory.MULTIROTOR -> {
                val sc = if (snap.airframe == AirframeType.STRIKE_HEX) 1.32f else 1.0f
                Mat4.trs(mModel, pos, rot, Vec3(sc, sc, sc))
                litShader.setMat4("uModel", mModel)
                litShader.setVec4("uColor", 0.68f, 0.72f, 0.76f, 1f)
                meshQuad.draw()
                // Spinning translucent rotor discs
                GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                litShader.setInt("uTexMode", 0)
                val span = 1.02f * sc
                for (a in floatArrayOf(0.785f, 2.356f, -2.356f, -0.785f)) {
                    val tip = pos + rot.rotate(Vec3(sin(a) * span, 0.16f * sc, -cos(a) * span))
                    Mat4.trs(mModel, tip, rot * Quat.fromAxisAngle(Vec3.UP, rotorSpinAngle), Vec3(0.95f * sc, 0.02f, 0.95f * sc))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.76f, 0.86f, 0.94f, 0.28f)
                    cylMesh.draw()
                }
                GLES30.glDisable(GLES30.GL_BLEND)
            }
            PlatformCategory.VTOL -> {
                Mat4.trs(mModel, pos, rot, Vec3(1f, 1f, 1f))
                litShader.setMat4("uModel", mModel)
                litShader.setVec4("uColor", 0.74f, 0.78f, 0.82f, 1f)
                meshVtol.draw()
                // Animated pivoting wingtip nacelles (0 deg vertical -> 88 deg horizontal cruise!)
                val tiltQ = Quat.fromAxisAngle(Vec3.RIGHT, -snap.nacelleTiltDeg * DEG_TO_RAD)
                for (sx in floatArrayOf(-2.05f, 2.05f)) {
                    val hinge = pos + rot.rotate(Vec3(sx, 0.30f, 0.10f))
                    val nRot = rot * tiltQ
                    Mat4.trs(mModel, hinge, nRot, Vec3(1f, 1f, 1f))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.56f, 0.60f, 0.65f, 1f)
                    meshVtolNacelle.draw()
                    GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                    litShader.setInt("uTexMode", 0)
                    Mat4.trs(mModel, hinge + nRot.rotate(Vec3(0f, 0.65f, 0f)), nRot, Vec3(1.85f, 0.03f, 1.85f))
                    litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.82f, 0.90f, 0.96f, 0.28f)
                    cylMesh.draw()
                    litShader.setInt("uTexMode", 3); GLES30.glDisable(GLES30.GL_BLEND)
                }
            }
            PlatformCategory.FIXED_WING -> {
                Mat4.trs(mModel, pos, rot, Vec3(1f, 1f, 1f))
                litShader.setMat4("uModel", mModel)
                litShader.setVec4("uColor", 0.78f, 0.82f, 0.86f, 1f)
                meshFixedWing.draw()
                // Pusher prop disc + glowing jet exhaust cone
                val tailP = pos + rot.rotate(Vec3(0f, 0.05f, 2.02f))
                Mat4.trs(mModel, tailP, rot * Quat.fromAxisAngle(Vec3.RIGHT, 1.57f), Vec3(1.1f, 0.03f, 1.1f))
                litShader.setInt("uTexMode", 0); litShader.setFloat("uEmissive", 0.95f * snap.engineSpool)
                litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.45f, 0.78f, 1.0f, 0.48f)
                cylMesh.draw(); litShader.setFloat("uEmissive", 0f)
            }
            PlatformCategory.NAVAL_USV -> {
                Mat4.trs(mModel, pos, rot, Vec3(1f, 1f, 1f))
                litShader.setMat4("uModel", mModel)
                litShader.setVec4("uColor", 0.56f, 0.62f, 0.68f, 1f)
                meshNaval.draw()
                // Pivoting bow deck gun turret
                val tRot = rot * Quat.fromAxisAngle(Vec3.UP, snap.turretYawOffsetRad)
                Mat4.trs(mModel, pos + rot.rotate(Vec3(0f, 0.82f, -1.65f)), tRot, Vec3(0.55f, 0.55f, 0.55f))
                litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.34f, 0.38f, 0.42f, 1f)
                meshLandTurret.draw()
            }
            PlatformCategory.LAND_UGV -> {
                Mat4.trs(mModel, pos, rot, Vec3(1f, 1f, 1f))
                litShader.setMat4("uModel", mModel)
                litShader.setVec4("uColor", 0.62f, 0.60f, 0.52f, 1f)
                meshLand.draw()
                // Independent rotating turret on top of armored hull!
                val tRot = rot * Quat.fromAxisAngle(Vec3.UP, snap.turretYawOffsetRad)
                Mat4.trs(mModel, pos + rot.rotate(Vec3(0f, 1.12f, 0.15f)), tRot, Vec3(1f, 1f, 1f))
                litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.46f, 0.48f, 0.44f, 1f)
                meshLandTurret.draw()
            }
        }
    }

    private fun spawnPlatformTrails(snap: RenderSnapshot) {
        if (snap.crashed || engine.hangarPreview) return
        val density = engine.settings.particleDensity
        val rot = snap.droneRot; val pos = snap.dronePos
        when (snap.airframe.category) {
            PlatformCategory.FIXED_WING -> {
                // Wingtip condensation contrails & hot jet exhaust
                if (snap.speedMs > 28f && rng.nextFloat() < 0.72f * density) {
                    for (sx in floatArrayOf(-3.15f, 3.15f)) {
                        val tip = pos + rot.rotate(Vec3(sx, 0.25f, 0.40f))
                        spawnParticle(0, tip.x, tip.y, tip.z, 0f, 0.15f, 0f, 0.92f, 0.95f, 1f, 0.24f, 0.85f, 1.6f, 0.85f, 0f)
                    }
                }
                if (snap.engineSpool > 0.55f && rng.nextFloat() < 0.6f * density) {
                    val exh = pos + rot.rotate(Vec3(0f, 0.05f, 2.25f))
                    spawnParticle(1, exh.x, exh.y, exh.z, (rng.nextFloat()-0.5f)*0.6f, (rng.nextFloat()-0.5f)*0.6f, (rng.nextFloat()-0.5f)*0.6f, 1f, 0.68f, 0.32f, 0.55f, 0.9f, 1.2f, 0.18f, 0f)
                }
            }
            PlatformCategory.NAVAL_USV -> {
                // Kelvin foam wake & bow spray splashing off wave-piercing hull!
                if (snap.speedMs > 2.5f && rng.nextFloat() < 0.85f * density) {
                    val stern = pos + rot.rotate(Vec3(0f, 0.25f, 3.4f))
                    spawnParticle(0, stern.x, stern.y, stern.z, (rng.nextFloat()-0.5f)*1.8f, 0.6f, (rng.nextFloat()-0.5f)*1.8f, 0.88f, 0.94f, 0.98f, 0.45f, 2.8f, 4.2f, 1.6f, 0.5f)
                    for (sx in floatArrayOf(-1.15f, 1.15f)) {
                        val bow = pos + rot.rotate(Vec3(sx, 0.35f, -2.1f))
                        spawnParticle(0, bow.x, bow.y, bow.z, sx*1.5f, 1.4f + rng.nextFloat(), 0f, 0.92f, 0.96f, 1f, 0.42f, 1.8f, 2.4f, 0.7f, 4f)
                    }
                }
            }
            PlatformCategory.LAND_UGV -> {
                // Twin armored track dirt rooster-tails
                if (snap.speedMs > 1.8f && rng.nextFloat() < 0.78f * density) {
                    val dc = if (engine.world.biome == BiomeType.DESERT) Vec3(0.84f, 0.68f, 0.46f) else Vec3(0.55f, 0.52f, 0.48f)
                    for (sx in floatArrayOf(-1.2f, 1.2f)) {
                        val rear = pos + rot.rotate(Vec3(sx, 0.35f, 1.75f))
                        spawnParticle(0, rear.x, rear.y, rear.z, (rng.nextFloat()-0.5f)*1.2f, 1.1f + rng.nextFloat(), (rng.nextFloat()-0.5f)*1.2f, dc.x, dc.y, dc.z, 0.42f, 1.7f, 2.8f, 1.2f, 0.2f)
                    }
                }
            }
            else -> {}
        }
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
        for (p in snap.projectiles) {
            val tail = p.prevPos - (p.pos - p.prevPos) * 1.6f
            if (p.isEnemy) addLine(tail.x, tail.y, tail.z, p.pos.x, p.pos.y, p.pos.z, 1f, 0.32f, 0.18f, 0.96f)
            else addLine(tail.x, tail.y, tail.z, p.pos.x, p.pos.y, p.pos.z, 1f, 0.93f, 0.46f, 0.96f)
        }
        for (u in snap.units) {
            if (u.isLocking) addLine(u.pos.x, u.pos.y + 3.4f, u.pos.z, snap.dronePos.x, snap.dronePos.y, snap.dronePos.z, 1f, 0.18f, 0.14f, 0.55f)
        }
        if (snap.weather == WeatherType.RAIN || snap.weather == WeatherType.STORM) {
            val cnt = ((if (snap.weather == WeatherType.STORM) 240 else 150) * engine.settings.particleDensity).toInt().coerceAtMost(weatherCount)
            val wind = snap.windAtDrone
            for (i in 0 until cnt) {
                val base = i * 3
                val ox = wrap(wxOff[base] + snap.timeSec * wind.x * 0.4f, 45f)
                val oy = wrap(wxOff[base + 1] - snap.timeSec * 38f, 30f)
                val oz = wrap(wxOff[base + 2] + snap.timeSec * wind.z * 0.4f, 45f)
                val x = camPos.x + ox; val y = camPos.y + oy; val z = camPos.z + oz
                addLine(x, y, z, x - wind.x * 0.08f, y + 2.5f, z - wind.z * 0.08f, 0.74f, 0.86f, 0.98f, 0.40f)
            }
        }
        if (vc == 0) return
        lineBuf.position(0); lineBuf.put(lineFloats, 0, vc * 7); lineBuf.position(0)
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glLineWidth(2.8f)
        lineShader.use(); lineShader.setMat4("uVP", mVP)
        GLES30.glBindVertexArray(lineVao); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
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
        if (snap.groundEffectActive && !snap.crashed && rng.nextFloat() < 0.78f * density) {
            val a = rng.nextFloat() * 6.283f
            val gy = snap.dronePos.y - snap.aglM + 0.35f
            val isWater = engine.world.hasWater && engine.world.heightAt(snap.dronePos.x, snap.dronePos.z) < 0f
            spawnParticle(0, snap.dronePos.x + cos(a) * 1.6f, gy, snap.dronePos.z + sin(a) * 1.6f, cos(a) * 6.2f, 0.9f, sin(a) * 6.2f,
                if (isWater) 0.88f else 0.74f, if (isWater) 0.94f else 0.66f, if (isWater) 0.98f else 0.55f, 0.38f, 2.8f, 4.2f, 0.85f, 0f)
        }
        if (snap.weather == WeatherType.SNOW || snap.weather == WeatherType.SANDSTORM) {
            val isSand = snap.weather == WeatherType.SANDSTORM
            val spawns = ((if (isSand) 14 else 10) * density).toInt().coerceAtLeast(1)
            for (i in 0 until spawns) {
                spawnParticle(0, camPos.x + (rng.nextFloat()-0.5f)*68f, camPos.y + (rng.nextFloat()-0.35f)*32f, camPos.z + (rng.nextFloat()-0.5f)*68f,
                    snap.windAtDrone.x * 0.7f, if (isSand) -0.4f else -3.8f, snap.windAtDrone.z * 0.7f,
                    if (isSand) 0.86f else 0.95f, if (isSand) 0.64f else 0.97f, if (isSand) 0.40f else 1f,
                    if (isSand) 0.25f else 0.65f, if (isSand) 5.5f else 0.9f, if (isSand) 3.0f else 0f, if (isSand) 1.6f else 2.6f, 0f)
            }
        }
    }

    private fun spawnExplosionVfx(e: ExplosionEvent, density: Float) {
        if (e.isSmoke) {
            for (i in 0 until (28 * density).toInt().coerceAtLeast(10)) {
                spawnParticle(0, e.pos.x+(rng.nextFloat()-0.5f)*3f, e.pos.y+rng.nextFloat()*2f, e.pos.z+(rng.nextFloat()-0.5f)*3f,
                    (rng.nextFloat()-0.5f)*4f, 2.5f+rng.nextFloat()*5f, (rng.nextFloat()-0.5f)*4f, 0.92f, 0.93f, 0.95f, 0.56f, 6.2f, 7.5f, 4.0f, 0f)
            }
            return
        }
        // Expanding shockwave ring
        spawnParticle(2, e.pos.x, e.pos.y + 1.2f, e.pos.z, 0f, 0f, 0f, 1f, 0.92f, 0.78f, 0.85f, 4f, e.radius * 3.8f, 0.45f, 0f)
        val n = (38 * density).toInt().coerceAtLeast(14)
        for (i in 0 until n) {
            val a = rng.nextFloat() * 6.283f
            val spd = 4f + rng.nextFloat() * (if (e.isWater) 14f else 20f)
            val up = 3f + rng.nextFloat() * 19f
            if (e.isWater) {
                spawnParticle(0, e.pos.x, e.pos.y + 0.8f, e.pos.z, cos(a)*spd*0.45f, up*1.45f, sin(a)*spd*0.45f, 0.86f, 0.94f, 0.99f, 0.78f, 4.8f, 6.4f, 1.55f, 14f)
            } else if (i < n * 0.48) {
                spawnParticle(1, e.pos.x, e.pos.y + 1.2f, e.pos.z, cos(a)*spd*0.55f, up*0.65f, sin(a)*spd*0.55f, 1f, 0.88f, 0.72f, 0.95f, 8.8f, 6.5f, 0.65f + rng.nextFloat()*0.35f, -2f)
            } else {
                spawnParticle(0, e.pos.x, e.pos.y + 1.5f, e.pos.z, cos(a)*spd*0.80f, up*0.85f, sin(a)*spd*0.80f, 0.28f, 0.26f, 0.25f, 0.76f, 6.8f, 11.2f, 2.4f + rng.nextFloat()*1.4f, -1.8f)
            }
        }
    }

    private fun spawnImpactVfx(im: ImpactEvent) {
        for (i in 0 until (if (im.isEntityHit) 7 else 5)) {
            spawnParticle(if (im.isEntityHit) 1 else 0, im.pos.x, im.pos.y + 0.4f, im.pos.z,
                (rng.nextFloat()-0.5f)*8f, 2f+rng.nextFloat()*7f, (rng.nextFloat()-0.5f)*8f,
                if (im.isEntityHit) 1f else if (im.isWater) 0.86f else 0.72f,
                if (im.isEntityHit) 0.78f else if (im.isWater) 0.93f else 0.62f,
                if (im.isEntityHit) 0.28f else if (im.isWater) 0.99f else 0.48f, 0.85f, 2.1f, 3.0f, 0.45f, 12f)
        }
    }

    private fun spawnParticle(kind: Int, x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, r: Float, g: Float, b: Float, a: Float, size: Float, sizeGrow: Float, life: Float, gravity: Float) {
        val p = particles[particleCursor]
        particleCursor = (particleCursor + 1) % maxParticles
        p.active = true; p.kind = kind
        p.x = x; p.y = y; p.z = z; p.vx = vx; p.vy = vy; p.vz = vz
        p.r = r; p.g = g; p.b = b; p.a = a
        p.size = size; p.sizeGrow = sizeGrow; p.life = life; p.maxLife = life; p.gravity = gravity
    }

    private var smokeCount = 0; private var fireCount = 0; private var ringCount = 0
    private fun updateParticles(dt: Float) {
        smokeCount = 0; fireCount = 0; ringCount = 0
        for (p in particles) {
            if (!p.active) continue
            p.life -= dt
            if (p.life <= 0f) { p.active = false; continue }
            p.vy -= p.gravity * dt
            p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt
            p.size += p.sizeGrow * dt
            val fade = (p.life / p.maxLife).coerceIn(0f, 1f)
            when (p.kind) {
                0 -> {
                    var o = smokeCount * 8
                    smokeFloats[o++]=p.x; smokeFloats[o++]=p.y; smokeFloats[o++]=p.z
                    smokeFloats[o++]=p.r; smokeFloats[o++]=p.g; smokeFloats[o++]=p.b; smokeFloats[o++]=p.a*fade; smokeFloats[o++]=p.size
                    smokeCount++
                }
                1 -> {
                    var o = fireCount * 8
                    fireFloats[o++]=p.x; fireFloats[o++]=p.y; fireFloats[o++]=p.z
                    fireFloats[o++]=p.r; fireFloats[o++]=p.g; fireFloats[o++]=p.b; fireFloats[o++]=p.a*fade; fireFloats[o++]=p.size
                    fireCount++
                }
                else -> {
                    var o = ringCount * 8
                    ringFloats[o++]=p.x; ringFloats[o++]=p.y; ringFloats[o++]=p.z
                    ringFloats[o++]=p.r; ringFloats[o++]=p.g; ringFloats[o++]=p.b; ringFloats[o++]=p.a*fade; ringFloats[o++]=p.size
                    ringCount++
                }
            }
        }
    }

    private fun drawParticles() {
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glDepthMask(false)
        particleShader.use()
        particleShader.setMat4("uVP", mVP)
        particleShader.setFloat("uScreenHeight", fboHeight.toFloat())
        particleShader.setInt("uSpriteTex", 0)
        GLES30.glBindVertexArray(particleVao); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleVbo)

        if (smokeCount > 0) {
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            bindTex(0, texSmokePuff)
            particleBuf.position(0); particleBuf.put(smokeFloats, 0, smokeCount * 8); particleBuf.position(0)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, smokeCount * 8 * 4, particleBuf)
            GLES30.glDrawArrays(GLES30.GL_POINTS, 0, smokeCount)
        }
        if (fireCount > 0) {
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE) // Additive incandescent flames!
            bindTex(0, texFirePuff)
            particleBuf.position(0); particleBuf.put(fireFloats, 0, fireCount * 8); particleBuf.position(0)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, fireCount * 8 * 4, particleBuf)
            GLES30.glDrawArrays(GLES30.GL_POINTS, 0, fireCount)
        }
        if (ringCount > 0) {
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            bindTex(0, texShockwave)
            particleBuf.position(0); particleBuf.put(ringFloats, 0, ringCount * 8); particleBuf.position(0)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, ringCount * 8 * 4, particleBuf)
            GLES30.glDrawArrays(GLES30.GL_POINTS, 0, ringCount)
        }
        GLES30.glDepthMask(true); GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun bindTex(unit: Int, texId: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
    }

    private fun initDynamicBuffers() {
        particleBuf = ByteBuffer.allocateDirect(maxParticles * 8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val pVao = IntArray(1); val pVbo = IntArray(1)
        GLES30.glGenVertexArrays(1, pVao, 0); GLES30.glGenBuffers(1, pVbo, 0)
        particleVao = pVao[0]; particleVbo = pVbo[0]
        GLES30.glBindVertexArray(particleVao); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, maxParticles * 8 * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, 32, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, 32, 28)

        lineBuf = ByteBuffer.allocateDirect(maxLines * 7 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val lVao = IntArray(1); val lVbo = IntArray(1)
        GLES30.glGenVertexArrays(1, lVao, 0); GLES30.glGenBuffers(1, lVbo, 0)
        lineVao = lVao[0]; lineVbo = lVbo[0]
        GLES30.glBindVertexArray(lineVao); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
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
        GLES30.glGenFramebuffers(1, fbos, 0); GLES30.glGenTextures(1, texs, 0); GLES30.glGenRenderbuffers(1, rbs, 0)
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
        GLES30.glGenFramebuffers(1, fbos, 0); GLES30.glGenTextures(1, texs, 0)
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
