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
 * Photorealistic OpenGL ES 3.0 Renderer (v3.0.0):
 *  - 22 real CC0 1.0 PBR .a3m 3D models (diffuse + tangent-space normal + ORM maps)
 *  - 12 real Poly Haven CC0 photographic terrain & architecture PBR texture sets (36 maps)
 *  - 6 real Poly Haven CC0 360° pure-sky HDRI panoramas driving skybox AND Fresnel IBL reflections
 *  - 9-tap soft PCF shadows cast by terrain, buildings, hero vehicles, NPCs, turrets, ships & landmarks
 *  - True linear-space lighting + ACES filmic tone mapping + sRGB gamma output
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

    // 22 Real CC0 PBR .a3m Models (each owns diffuse, normal & ORM maps!)
    private lateinit var mdlQuad: PbrAsset
    private lateinit var mdlStrike: PbrAsset
    private lateinit var mdlVtol: PbrAsset
    private lateinit var mdlFixedWing: PbrAsset
    private lateinit var mdlStealth: PbrAsset
    private lateinit var mdlFighter: PbrAsset
    private lateinit var mdlNaval: PbrAsset
    private lateinit var mdlWarship: PbrAsset
    private lateinit var mdlLand: PbrAsset
    private lateinit var mdlTruck: PbrAsset
    private lateinit var mdlAaTurret: PbrAsset
    private lateinit var mdlRadar: PbrAsset
    private lateinit var mdlLighthouse: PbrAsset
    private lateinit var mdlHangar: PbrAsset
    private lateinit var mdlBunker: PbrAsset
    private lateinit var mdlBldgSky: PbrAsset
    private lateinit var mdlBldgOffice: PbrAsset
    private lateinit var mdlBldgApt: PbrAsset
    private lateinit var mdlPine: PbrAsset
    private lateinit var mdlPalm: PbrAsset
    private lateinit var mdlRockGran: PbrAsset
    private lateinit var mdlRockDes: PbrAsset

    // 12 Real Poly Haven CC0 photographic terrain & architecture PBR sets (diff/nor/rough)
    private var phCoastSandD = 0; private var phCoastSandN = 0; private var phCoastSandR = 0
    private var phCoastGrassD = 0; private var phCoastGrassN = 0; private var phCoastGrassR = 0
    private var phCliffRockD = 0; private var phCliffRockN = 0; private var phCliffRockR = 0
    private var phDesertSandD = 0; private var phDesertSandN = 0; private var phDesertSandR = 0
    private var phDesertCliffD = 0; private var phDesertCliffN = 0; private var phDesertCliffR = 0
    private var phCityAsphaltD = 0; private var phCityAsphaltN = 0; private var phCityAsphaltR = 0
    private var phCityConcreteD = 0; private var phCityConcreteN = 0; private var phCityConcreteR = 0
    private var phCityFacadeD = 0; private var phCityFacadeN = 0; private var phCityFacadeR = 0
    private var phMtnGrassD = 0; private var phMtnGrassN = 0; private var phMtnGrassR = 0
    private var phMtnRockD = 0; private var phMtnRockN = 0; private var phMtnRockR = 0
    private var phMtnSnowD = 0; private var phMtnSnowN = 0; private var phMtnSnowR = 0
    private var phBunkerD = 0; private var phBunkerN = 0; private var phBunkerR = 0

    // 6 Real Poly Haven CC0 360° pure-sky HDRI panoramas
    private var skyCoast = 0
    private var skyDesert = 0
    private var skyCity = 0
    private var skyMountain = 0
    private var skyStorm = 0
    private var skyNight = 0

    // Existing utility textures & VFX sprites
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

        waterMesh = MeshBuilder.buildWaterPlane(1350f, 96)
        cubeMesh = MeshBuilder.buildUnitCube(false)
        cubeBottomMesh = MeshBuilder.buildUnitCube(true)
        cylMesh = MeshBuilder.buildCylinder(16, true)
        gateMesh = MeshBuilder.buildGateRing(1f, 0.085f, 24, 8)
        boulderMesh = MeshBuilder.buildOctahedron()
        skyMesh = MeshBuilder.buildSkyCube()
        quadVao = MeshBuilder.buildFullscreenQuadVao()

        // Load all 22 real CC0 PBR .a3m models
        mdlQuad = AssetGlLoader.loadPbrModel(context, "drone_quad")
        mdlStrike = AssetGlLoader.loadPbrModel(context, "drone_strike")
        mdlVtol = AssetGlLoader.loadPbrModel(context, "drone_vtol")
        mdlFixedWing = AssetGlLoader.loadPbrModel(context, "drone_fixedwing")
        mdlStealth = AssetGlLoader.loadPbrModel(context, "drone_stealth")
        mdlFighter = AssetGlLoader.loadPbrModel(context, "drone_fighter")
        mdlNaval = AssetGlLoader.loadPbrModel(context, "drone_naval")
        mdlWarship = AssetGlLoader.loadPbrModel(context, "prop_warship")
        mdlLand = AssetGlLoader.loadPbrModel(context, "drone_land")
        mdlTruck = AssetGlLoader.loadPbrModel(context, "prop_truck")
        mdlAaTurret = AssetGlLoader.loadPbrModel(context, "prop_aa_turret")
        mdlRadar = AssetGlLoader.loadPbrModel(context, "prop_radar")
        mdlLighthouse = AssetGlLoader.loadPbrModel(context, "prop_lighthouse")
        mdlHangar = AssetGlLoader.loadPbrModel(context, "prop_hangar")
        mdlBunker = AssetGlLoader.loadPbrModel(context, "prop_bunker")
        mdlBldgSky = AssetGlLoader.loadPbrModel(context, "bldg_sky")
        mdlBldgOffice = AssetGlLoader.loadPbrModel(context, "bldg_office")
        mdlBldgApt = AssetGlLoader.loadPbrModel(context, "bldg_apt")
        mdlPine = AssetGlLoader.loadPbrModel(context, "prop_pine")
        mdlPalm = AssetGlLoader.loadPbrModel(context, "prop_palm")
        mdlRockGran = AssetGlLoader.loadPbrModel(context, "prop_rock_gran")
        mdlRockDes = AssetGlLoader.loadPbrModel(context, "prop_rock_des")

        // Load all 12 real Poly Haven CC0 photographic terrain & architecture PBR sets
        phCoastSandD = AssetGlLoader.loadTexture(context, "textures/ph_coast_sand_diff.jpg")
        phCoastSandN = AssetGlLoader.loadTexture(context, "textures/ph_coast_sand_nor.jpg")
        phCoastSandR = AssetGlLoader.loadTexture(context, "textures/ph_coast_sand_rough.jpg")
        phCoastGrassD = AssetGlLoader.loadTexture(context, "textures/ph_coast_grass_diff.jpg")
        phCoastGrassN = AssetGlLoader.loadTexture(context, "textures/ph_coast_grass_nor.jpg")
        phCoastGrassR = AssetGlLoader.loadTexture(context, "textures/ph_coast_grass_rough.jpg")
        phCliffRockD = AssetGlLoader.loadTexture(context, "textures/ph_cliff_rock_diff.jpg")
        phCliffRockN = AssetGlLoader.loadTexture(context, "textures/ph_cliff_rock_nor.jpg")
        phCliffRockR = AssetGlLoader.loadTexture(context, "textures/ph_cliff_rock_rough.jpg")
        phDesertSandD = AssetGlLoader.loadTexture(context, "textures/ph_desert_sand_diff.jpg")
        phDesertSandN = AssetGlLoader.loadTexture(context, "textures/ph_desert_sand_nor.jpg")
        phDesertSandR = AssetGlLoader.loadTexture(context, "textures/ph_desert_sand_rough.jpg")
        phDesertCliffD = AssetGlLoader.loadTexture(context, "textures/ph_desert_cliff_diff.jpg")
        phDesertCliffN = AssetGlLoader.loadTexture(context, "textures/ph_desert_cliff_nor.jpg")
        phDesertCliffR = AssetGlLoader.loadTexture(context, "textures/ph_desert_cliff_rough.jpg")
        phCityAsphaltD = AssetGlLoader.loadTexture(context, "textures/ph_city_asphalt_diff.jpg")
        phCityAsphaltN = AssetGlLoader.loadTexture(context, "textures/ph_city_asphalt_nor.jpg")
        phCityAsphaltR = AssetGlLoader.loadTexture(context, "textures/ph_city_asphalt_rough.jpg")
        phCityConcreteD = AssetGlLoader.loadTexture(context, "textures/ph_city_concrete_diff.jpg")
        phCityConcreteN = AssetGlLoader.loadTexture(context, "textures/ph_city_concrete_nor.jpg")
        phCityConcreteR = AssetGlLoader.loadTexture(context, "textures/ph_city_concrete_rough.jpg")
        phCityFacadeD = AssetGlLoader.loadTexture(context, "textures/ph_city_facade_diff.jpg")
        phCityFacadeN = AssetGlLoader.loadTexture(context, "textures/ph_city_facade_nor.jpg")
        phCityFacadeR = AssetGlLoader.loadTexture(context, "textures/ph_city_facade_rough.jpg")
        phMtnGrassD = AssetGlLoader.loadTexture(context, "textures/ph_mtn_grass_diff.jpg")
        phMtnGrassN = AssetGlLoader.loadTexture(context, "textures/ph_mtn_grass_nor.jpg")
        phMtnGrassR = AssetGlLoader.loadTexture(context, "textures/ph_mtn_grass_rough.jpg")
        phMtnRockD = AssetGlLoader.loadTexture(context, "textures/ph_mtn_rock_diff.jpg")
        phMtnRockN = AssetGlLoader.loadTexture(context, "textures/ph_mtn_rock_nor.jpg")
        phMtnRockR = AssetGlLoader.loadTexture(context, "textures/ph_mtn_rock_rough.jpg")
        phMtnSnowD = AssetGlLoader.loadTexture(context, "textures/ph_mtn_snow_diff.jpg")
        phMtnSnowN = AssetGlLoader.loadTexture(context, "textures/ph_mtn_snow_nor.jpg")
        phMtnSnowR = AssetGlLoader.loadTexture(context, "textures/ph_mtn_snow_rough.jpg")
        phBunkerD = AssetGlLoader.loadTexture(context, "textures/ph_bunker_conc_diff.jpg")
        phBunkerN = AssetGlLoader.loadTexture(context, "textures/ph_bunker_conc_nor.jpg")
        phBunkerR = AssetGlLoader.loadTexture(context, "textures/ph_bunker_conc_rough.jpg")

        // Load 6 real Poly Haven 360° pure-sky HDRI panoramas
        skyCoast = AssetGlLoader.loadEquirectSky(context, "textures/sky_coast.jpg")
        skyDesert = AssetGlLoader.loadEquirectSky(context, "textures/sky_desert.jpg")
        skyCity = AssetGlLoader.loadEquirectSky(context, "textures/sky_city.jpg")
        skyMountain = AssetGlLoader.loadEquirectSky(context, "textures/sky_mountain.jpg")
        skyStorm = AssetGlLoader.loadEquirectSky(context, "textures/sky_storm.jpg")
        skyNight = AssetGlLoader.loadEquirectSky(context, "textures/sky_night.jpg")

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
            terrainMesh = MeshBuilder.buildTerrain(engine.world, 118)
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
        rotorSpinAngle += dt * 48f

        updateCamera(snap, dt)
        val atm = snap.atmosphere
        val biome = engine.world.biome
        val activeSkyTex = when {
            atm.nightFactor > 0.45f -> skyNight
            snap.weather == WeatherType.STORM || snap.weather == WeatherType.OVERCAST || snap.weather == WeatherType.RAIN -> skyStorm
            biome == BiomeType.COAST -> skyCoast
            biome == BiomeType.DESERT -> skyDesert
            biome == BiomeType.CITY -> skyCity
            else -> skyMountain
        }
        val opticsInt = snap.opticsMode.ordinal
        val useShadow = if (engine.settings.shadowQuality > 0) 1 else 0

        // 1. Directional Shadow Map Pass (Terrain + Buildings + Landmarks + NPCs + Player Vehicle!)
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
            drawShadowCasters(snap)
            GLES30.glCullFace(GLES30.GL_BACK)
        }

        // 2. Main Scene FBO Pass
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glViewport(0, 0, fboWidth, fboHeight)
        GLES30.glClearColor(atm.fogColor.x, atm.fogColor.y, atm.fogColor.z, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val effectiveFog = max(atm.fogDensity, 1.55f / engine.settings.viewDistanceM)

        // Real 360° Photographic HDRI Skybox
        GLES30.glDepthMask(false); GLES30.glDisable(GLES30.GL_CULL_FACE)
        bindTex(0, activeSkyTex)
        skyShader.use()
        System.arraycopy(mView, 0, mViewNoTrans, 0, 16)
        mViewNoTrans[12] = 0f; mViewNoTrans[13] = 0f; mViewNoTrans[14] = 0f
        Mat4.multiply(mVPNoTrans, mProj, mViewNoTrans)
        skyShader.setMat4("uVPNoTrans", mVPNoTrans)
        skyShader.setInt("uEnvMap", 0)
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

        // Real Anti-Tiled Poly Haven Aerial Photography Terrain
        val tTex = when (biome) {
            BiomeType.COAST -> intArrayOf(phCoastSandD, phCoastGrassD, phCliffRockD, phCoastSandN, phCliffRockN, phCoastSandR, phCliffRockR)
            BiomeType.DESERT -> intArrayOf(phDesertSandD, phDesertCliffD, phDesertSandD, phDesertSandN, phDesertCliffN, phDesertSandR, phDesertCliffR)
            BiomeType.CITY -> intArrayOf(phCityAsphaltD, phCityConcreteD, phCoastGrassD, phCityAsphaltN, phCityConcreteN, phCityAsphaltR, phCityConcreteR)
            BiomeType.MOUNTAIN -> intArrayOf(phMtnGrassD, phMtnRockD, phMtnSnowD, phMtnGrassN, phMtnRockN, phMtnGrassR, phMtnRockR)
        }
        bindTex(0, shadowTex); bindTex(1, activeSkyTex)
        bindTex(2, tTex[0]); bindTex(3, tTex[1]); bindTex(4, tTex[2])
        bindTex(5, tTex[3]); bindTex(6, tTex[4]); bindTex(7, tTex[5]); bindTex(8, tTex[6])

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
        terrainShader.setFloat("uShadowSize", shadowSize.toFloat())
        terrainShader.setInt("uShadowMap", 0)
        terrainShader.setInt("uEnvMap", 1)
        terrainShader.setInt("uTexA", 2); terrainShader.setInt("uTexB", 3); terrainShader.setInt("uTexC", 4)
        terrainShader.setInt("uNormA", 5); terrainShader.setInt("uNormB", 6)
        terrainShader.setInt("uRoughA", 7); terrainShader.setInt("uRoughB", 8)
        terrainShader.setInt("uOpticsMode", opticsInt)
        terrainShader.setFloat("uNightFactor", atm.nightFactor)
        terrainMesh?.draw()

        // Lit PBR Shader Shared Uniforms (with real 360° HDRI IBL + ORM maps!)
        bindTex(0, shadowTex); bindTex(1, activeSkyTex)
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
        litShader.setFloat("uShadowSize", shadowSize.toFloat())
        litShader.setInt("uShadowMap", 0)
        litShader.setInt("uEnvMap", 1)
        litShader.setInt("uAlbedoTex", 2)
        litShader.setInt("uNormalTex", 3)
        litShader.setInt("uOrmTex", 4)
        litShader.setInt("uOpticsMode", opticsInt)
        litShader.setFloat("uNightFactor", atm.nightFactor)

        drawWorldBoxesAndProps(snap)
        drawGates(snap)
        drawNpcs(snap)
        drawBombs(snap)
        if (snap.cameraMode != CameraMode.FPV && snap.cameraMode != CameraMode.PAYLOAD) {
            drawPlayerPlatform(snap)
        }

        // Gerstner Ocean with Real Equirectangular Sky/Cloud Reflections
        if (engine.world.hasWater) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            bindTex(0, activeSkyTex)
            bindTex(1, texWaterN)
            waterShader.use()
            waterShader.setMat4("uVP", mVP)
            waterShader.setFloat("uTime", snap.timeSec)
            waterShader.setVec3("uCamPos", camPos.x, camPos.y, camPos.z)
            waterShader.setVec3("uSunDir", atm.sunDir.x, atm.sunDir.y, atm.sunDir.z)
            waterShader.setVec3("uSunColor", atm.sunColor.x, atm.sunColor.y, atm.sunColor.z)
            waterShader.setFloat("uSunIntensity", atm.sunIntensity)
            waterShader.setVec3("uFogColor", atm.fogColor.x, atm.fogColor.y, atm.fogColor.z)
            waterShader.setFloat("uFogDensity", effectiveFog)
            waterShader.setInt("uEnvMap", 0)
            waterShader.setInt("uWaterNormalTex", 1)
            waterShader.setInt("uOpticsMode", opticsInt)
            waterMesh.draw()
            GLES30.glDisable(GLES30.GL_BLEND)
        }

        drawLines(snap)
        drawParticles()

        // 3. Post-Process ACES Tone Mapping + sRGB Gamma Encode + Optics Pass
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

    private fun drawShadowCasters(snap: RenderSnapshot) {
        val shadowSq = 185f * 185f
        for (b in engine.world.boxes) {
            val dx = b.cx - snap.dronePos.x; val dz = b.cz - snap.dronePos.z
            if (dx * dx + dz * dz > shadowSq) continue
            Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
            Mat4.multiply(mTemp, mLightVP, mModel)
            shadowShader.setMat4("uLightMVP", mTemp)
            cubeBottomMesh.draw()
        }
        // Cast real player vehicle shadow!
        val pAsset = playerPbrAsset(snap.airframe)
        Mat4.trs(mModel, snap.dronePos, snap.droneRot, Vec3(1f, 1f, 1f))
        Mat4.multiply(mTemp, mLightVP, mModel)
        shadowShader.setMat4("uLightMVP", mTemp)
        pAsset.mesh.draw()
        // Cast real NPC shadows!
        for (u in snap.units) {
            val dx = u.pos.x - snap.dronePos.x; val dz = u.pos.z - snap.dronePos.z
            if (dx * dx + dz * dz > shadowSq) continue
            Mat4.trs(mModel, u.pos, Quat.fromAxisAngle(Vec3.UP, if (u.type == NpcType.AA_TURRET) u.turretYawRad else u.yawRad), Vec3(1f, 1f, 1f))
            Mat4.multiply(mTemp, mLightVP, mModel)
            shadowShader.setMat4("uLightMVP", mTemp)
            npcPbrAsset(u.type, u.faction).mesh.draw()
        }
    }

    private fun drawPbr(asset: PbrAsset, modelMat: FloatArray, thermalHeat: Float = 0.28f, emissive: Float = 0f, tintR: Float = 1f, tintG: Float = 1f, tintB: Float = 1f) {
        bindTex(2, asset.texDiff)
        bindTex(3, asset.texNorm)
        bindTex(4, asset.texOrm)
        litShader.setInt("uTexMode", 3)
        litShader.setMat4("uModel", modelMat)
        litShader.setFloat("uThermalHeat", thermalHeat)
        litShader.setFloat("uEmissive", emissive)
        litShader.setVec4("uColor", tintR, tintG, tintB, 1f)
        asset.mesh.draw()
    }

    private fun playerPbrAsset(af: AirframeType): PbrAsset = when (af) {
        AirframeType.RECON_QUAD -> mdlQuad
        AirframeType.STRIKE_HEX -> mdlStrike
        AirframeType.VTOL_OSPREY -> mdlVtol
        AirframeType.FIXED_REAPER -> mdlFixedWing
        AirframeType.NAVAL_CORSAIR -> mdlNaval
        AirframeType.LAND_BADGER -> mdlLand
    }

    private fun npcPbrAsset(type: NpcType, faction: Faction): PbrAsset = when (type) {
        NpcType.AA_TURRET -> mdlAaTurret
        NpcType.RADAR_SITE -> mdlRadar
        NpcType.CONVOY_TRUCK -> mdlTruck
        NpcType.PATROL_BOAT -> mdlWarship
        NpcType.INTERCEPT_DRONE -> mdlStealth
        NpcType.WINGMAN -> mdlFighter
        NpcType.TARGET_BUOY -> mdlAaTurret
    }

    private fun updateCamera(snap: RenderSnapshot, dt: Float) {
        val aspect = screenW.toFloat() / screenH.toFloat()
        val fovBoost = if (engine.settings.dynamicFov) (snap.speedMs * 0.20f).coerceIn(0f, 12f) else 0f
        val fov = when (snap.cameraMode) { CameraMode.FPV -> 74f + fovBoost; CameraMode.PAYLOAD -> 52f; CameraMode.CHASE -> 60f + fovBoost * 0.55f }
        Mat4.perspective(mProj, fov, aspect, 0.35f, engine.settings.viewDistanceM * 1.45f)

        val shakeAmp = snap.screenShake * 0.38f
        val sx = if (shakeAmp > 0.01f) (rng.nextFloat() - 0.5f) * shakeAmp else 0f
        val sy = if (shakeAmp > 0.01f) (rng.nextFloat() - 0.5f) * shakeAmp else 0f

        if (engine.hangarPreview) {
            val orbitR = when (snap.airframe.category) {
                PlatformCategory.FIXED_WING -> 10.2f
                PlatformCategory.NAVAL_USV -> 11.4f
                PlatformCategory.LAND_UGV -> 7.8f
                PlatformCategory.VTOL -> 8.2f
                PlatformCategory.MULTIROTOR -> if (snap.airframe == AirframeType.STRIKE_HEX) 7.4f else 4.6f
            }
            val ang = snap.timeSec * 0.28f
            val liftY = if (snap.airframe.category == PlatformCategory.NAVAL_USV || snap.airframe.category == PlatformCategory.LAND_UGV) 1.3f else 0.1f
            camPos = snap.dronePos + Vec3(cos(ang) * orbitR, orbitR * 0.36f + liftY * 0.5f, sin(ang) * orbitR)
            Mat4.lookAt(mView, camPos, snap.dronePos + Vec3(0f, liftY, 0f), Vec3.UP)
        } else when (snap.cameraMode) {
            CameraMode.CHASE -> {
                val isSurface = snap.airframe.category == PlatformCategory.NAVAL_USV || snap.airframe.category == PlatformCategory.LAND_UGV
                val yawOnly = snap.droneRot.toYawPitchRoll().x + (if (isSurface) snap.turretYawOffsetRad * 0.7f else 0f)
                val fwd = Quat.fromAxisAngle(Vec3.UP, yawOnly).rotate(Vec3.FORWARD)
                val distBack = when (snap.airframe.category) {
                    PlatformCategory.FIXED_WING -> 12.2f
                    PlatformCategory.NAVAL_USV -> 14.0f
                    PlatformCategory.LAND_UGV -> 10.0f
                    PlatformCategory.VTOL -> 10.4f
                    PlatformCategory.MULTIROTOR -> if (snap.airframe == AirframeType.STRIKE_HEX) 8.6f else 5.8f
                }
                val heightUp = if (snap.airframe.category == PlatformCategory.LAND_UGV) 4.4f else 3.4f
                val targetPos = snap.dronePos - fwd * distBack + Vec3(0f, heightUp, 0f)
                val targetLook = snap.dronePos + fwd * 14f + Vec3(0f, if (isSurface) 1.2f else -0.8f, 0f)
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
                camPos = snap.dronePos + camRot.rotate(Vec3(0f, if (snap.onSurface) 2.2f else 0.1f, -0.8f)) + Vec3(sx * 0.4f, sy * 0.4f, 0f)
                Mat4.lookAt(mView, camPos, camPos + camFwd * 25f, camRot.rotate(Vec3.UP))
            }
            CameraMode.PAYLOAD -> {
                val yawOnly = snap.droneRot.toYawPitchRoll().x + snap.turretYawOffsetRad
                val fwd = Quat.fromAxisAngle(Vec3.UP, yawOnly).rotate(Vec3.FORWARD)
                camPos = snap.dronePos + Vec3(0f, if (snap.onSurface) 7.0f else -0.6f, 0f)
                Mat4.lookAt(mView, camPos, snap.dronePos + fwd * 22f + Vec3(0f, -55f, 0f), fwd)
            }
        }
        Mat4.multiply(mVP, mProj, mView)
        lastVpMatrix = mVP.clone()
    }

    private fun drawWorldBoxesAndProps(snap: RenderSnapshot) {
        val drawDistSq = (engine.settings.viewDistanceM * 1.15f).let { it * it }
        val heroBldgDistSq = 460f * 460f
        litShader.setFloat("uEmissive", 0f)
        litShader.setFloat("uThermalHeat", 0.22f)

        // Textured Military Helipads
        bindTex(2, texHelipad); bindTex(3, phBunkerN); bindTex(4, phBunkerR)
        litShader.setInt("uTexMode", 4); litShader.setFloat("uMetallic", 0.08f); litShader.setFloat("uRoughness", 0.80f)
        for (pad in engine.world.padPositions) {
            Mat4.translateScale(mModel, Vec3(pad.x, pad.y + 0.08f, pad.z), Vec3(14f, 0.25f, 14f))
            litShader.setMat4("uModel", mModel)
            litShader.setVec4("uColor", 1f, 1f, 1f, 1f)
            cubeBottomMesh.draw()
        }

        // Real CC0 Architectural Buildings, Lighthouse, Hangar & Bunkers!
        for (b in engine.world.boxes) {
            val dx = b.cx - camPos.x; val dz = b.cz - camPos.z
            val dSq = dx * dx + dz * dz
            if (dSq > drawDistSq) continue
            when (b.kind) {
                PropKind.LIGHTHOUSE -> {
                    Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(1f, 1f, 1f))
                    drawPbr(mdlLighthouse, mModel, thermalHeat = 0.26f)
                    val pulse = 0.7f + 0.4f * sin(snap.timeSec * 3.5f)
                    Mat4.translateScale(mModel, Vec3(b.cx, b.topY - 4.2f, b.cz), Vec3(3.0f, 3.0f, 3.0f))
                    litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 0)
                    litShader.setFloat("uEmissive", 1.35f + pulse * 0.5f); litShader.setVec4("uColor", 1.0f, 0.90f, 0.58f, 1f)
                    boulderMesh.draw(); litShader.setFloat("uEmissive", 0f)
                }
                PropKind.HANGAR_DEPOT -> {
                    val s = max(b.halfX * 2f, b.halfZ * 2f) / 28f
                    Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(s, b.height / 11.5f, s))
                    drawPbr(mdlHangar, mModel, thermalHeat = 0.30f)
                }
                PropKind.RADAR_BUNKER -> {
                    val s = max(b.halfX * 2f, b.halfZ * 2f) / 16f
                    Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(s, b.height / 7.2f, s))
                    drawPbr(mdlBunker, mModel, thermalHeat = 0.28f)
                }
                PropKind.BUILDING_GLASS, PropKind.BUILDING_CONCRETE -> {
                    Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
                    if (dSq < heroBldgDistSq) {
                        val bldg = when (b.id % 3) {
                            0 -> mdlBldgSky
                            1 -> mdlBldgOffice
                            else -> mdlBldgApt
                        }
                        drawPbr(bldg, mModel, thermalHeat = 0.25f)
                    } else {
                        bindTex(2, phCityFacadeD); bindTex(3, phCityFacadeN); bindTex(4, phCityFacadeR)
                        litShader.setMat4("uModel", mModel)
                        litShader.setInt("uTexMode", if (b.kind == PropKind.BUILDING_GLASS) 1 else 2)
                        litShader.setFloat("uMetallic", if (b.kind == PropKind.BUILDING_GLASS) 0.72f else 0.14f)
                        litShader.setFloat("uRoughness", if (b.kind == PropKind.BUILDING_GLASS) 0.14f else 0.68f)
                        litShader.setVec4("uColor", 0.85f, 0.88f, 0.92f, 1f)
                        cubeBottomMesh.draw()
                    }
                    if (b.hasHelipad) {
                        bindTex(2, texHelipad)
                        Mat4.translateScale(mModel, Vec3(b.cx, b.topY + 0.12f, b.cz), Vec3(b.halfX * 1.1f, 0.16f, b.halfZ * 1.1f))
                        litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 4)
                        litShader.setVec4("uColor", 1f, 1f, 1f, 1f)
                        cubeBottomMesh.draw()
                    }
                }
                else -> {
                    bindTex(2, phBunkerD); bindTex(3, phBunkerN); bindTex(4, phBunkerR)
                    Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
                    litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 2)
                    litShader.setFloat("uMetallic", 0.12f); litShader.setFloat("uRoughness", 0.76f)
                    litShader.setVec4("uColor", 0.80f, 0.78f, 0.74f, 1f)
                    cubeBottomMesh.draw()
                    if (b.kind == PropKind.RADIO_TOWER) {
                        val blink = if (sin(snap.timeSec * 4f) > 0f) 1.5f else 0.2f
                        Mat4.translateScale(mModel, Vec3(b.cx, b.topY + 0.5f, b.cz), Vec3(1.6f, 1.6f, 1.6f))
                        litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 0)
                        litShader.setFloat("uEmissive", blink); litShader.setVec4("uColor", 1.0f, 0.18f, 0.14f, 1f)
                        boulderMesh.draw(); litShader.setFloat("uEmissive", 0f)
                    }
                }
            }
        }

        // Real CC0 Pine Trees, Coconut Palms & Granite/Desert Rock Formations (Zero diamond octahedrons!)
        val propDistSq = 680f * 680f
        val isDesert = engine.world.biome == BiomeType.DESERT
        for (p in engine.world.props) {
            val dx = p.x - camPos.x; val dz = p.z - camPos.z
            if (dx * dx + dz * dz > propDistSq) continue
            when (p.kind) {
                PropKind.PINE_TREE -> {
                    Mat4.trs(mModel, Vec3(p.x, p.y - 0.3f, p.z), Quat.fromAxisAngle(Vec3.UP, p.rotY), Vec3(p.scale, p.scale, p.scale))
                    drawPbr(mdlPine, mModel, thermalHeat = 0.18f)
                }
                PropKind.PALM_TREE -> {
                    Mat4.trs(mModel, Vec3(p.x, p.y - 0.3f, p.z), Quat.fromAxisAngle(Vec3.UP, p.rotY), Vec3(p.scale, p.scale, p.scale))
                    drawPbr(mdlPalm, mModel, thermalHeat = 0.20f)
                }
                PropKind.ROCK_BOULDER -> {
                    val rock = if (isDesert) mdlRockDes else mdlRockGran
                    Mat4.trs(mModel, Vec3(p.x, p.y - 0.4f, p.z), Quat.fromAxisAngle(Vec3.UP, p.rotY), Vec3(p.scale, p.scale * 0.85f, p.scale))
                    drawPbr(rock, mModel, thermalHeat = 0.24f)
                }
                else -> {}
            }
        }
    }

    private fun drawGates(snap: RenderSnapshot) {
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        litShader.setInt("uTexMode", 0); litShader.setFloat("uMetallic", 0.3f); litShader.setFloat("uRoughness", 0.35f)
        for (g in snap.gates) {
            Mat4.trs(mModel, g.pos, Quat.fromAxisAngle(Vec3.UP, g.yawRad), Vec3(g.radiusM, g.radiusM, g.radiusM))
            litShader.setMat4("uModel", mModel)
            val isNext = g.index == snap.nextGateIndex
            litShader.setFloat("uEmissive", when { g.passed -> 0.22f; isNext -> 1.15f; else -> 0.65f })
            litShader.setVec4(
                "uColor",
                if (g.passed) 0.25f else if (isNext) 0.22f else 0.96f,
                if (g.passed) 0.82f else if (isNext) 0.95f else 0.68f,
                if (g.passed) 0.48f else if (isNext) 0.56f else 0.14f,
                if (g.passed) 0.30f else if (isNext) 0.92f else 0.68f
            )
            gateMesh.draw()
        }
        litShader.setFloat("uEmissive", 0f); GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawNpcs(snap: RenderSnapshot) {
        for (u in snap.units) {
            when (u.type) {
                NpcType.AA_TURRET -> {
                    Mat4.trs(mModel, u.pos, Quat.fromAxisAngle(Vec3.UP, u.turretYawRad), Vec3(1f, 1f, 1f))
                    val em = if (u.isLocking || u.isEngaging) 0.32f else 0f
                    drawPbr(mdlAaTurret, mModel, thermalHeat = 0.94f, emissive = em, tintR = if (u.isEngaging) 1.2f else 1f)
                }
                NpcType.RADAR_SITE -> {
                    Mat4.trs(mModel, u.pos, Quat.fromAxisAngle(Vec3.UP, u.turretYawRad), Vec3(1f, 1f, 1f))
                    drawPbr(mdlRadar, mModel, thermalHeat = 0.90f)
                }
                NpcType.CONVOY_TRUCK -> {
                    Mat4.trs(mModel, u.pos - Vec3(0f, 1.2f, 0f), Quat.fromAxisAngle(Vec3.UP, u.yawRad), Vec3(1f, 1f, 1f))
                    drawPbr(mdlTruck, mModel, thermalHeat = 0.86f)
                }
                NpcType.PATROL_BOAT -> {
                    Mat4.trs(mModel, u.pos - Vec3(0f, 0.9f, 0f), Quat.fromYawPitchRoll(u.yawRad, u.pitchRad, 0f), Vec3(1f, 1f, 1f))
                    drawPbr(mdlWarship, mModel, thermalHeat = 0.90f)
                }
                NpcType.INTERCEPT_DRONE -> {
                    Mat4.trs(mModel, u.pos, Quat.fromAxisAngle(Vec3.UP, u.yawRad), Vec3(1f, 1f, 1f))
                    drawPbr(mdlStealth, mModel, thermalHeat = 0.96f, emissive = 0.08f)
                }
                NpcType.WINGMAN -> {
                    Mat4.trs(mModel, u.pos, Quat.fromAxisAngle(Vec3.UP, u.yawRad), Vec3(1f, 1f, 1f))
                    drawPbr(mdlFighter, mModel, thermalHeat = 0.82f)
                }
                NpcType.TARGET_BUOY -> {
                    litShader.setInt("uTexMode", 0); litShader.setFloat("uThermalHeat", 0.98f)
                    Mat4.translateScale(mModel, u.pos, Vec3(5.6f, 3.2f, 5.6f))
                    litShader.setMat4("uModel", mModel); litShader.setFloat("uEmissive", 0.85f + 0.35f * sin(snap.timeSec * 4.2f + u.id))
                    litShader.setVec4("uColor", 0.98f, 0.42f, 0.12f, 1f); cylMesh.draw()
                    litShader.setFloat("uEmissive", 0f)
                }
            }
        }
    }

    private fun drawBombs(snap: RenderSnapshot) {
        litShader.setInt("uTexMode", 0); litShader.setFloat("uMetallic", 0.72f); litShader.setFloat("uRoughness", 0.32f); litShader.setFloat("uThermalHeat", 0.85f)
        for (b in snap.activeBombs) {
            val s = if (b.isSub) 0.48f else 0.86f
            Mat4.translateScale(mModel, b.pos, Vec3(s * 0.65f, s * 1.45f, s * 0.65f))
            litShader.setMat4("uModel", mModel); litShader.setFloat("uEmissive", if (b.isSub) 0.45f else 0.15f)
            litShader.setVec4("uColor", 0.24f, 0.26f, 0.30f, 1f); boulderMesh.draw()
        }
        litShader.setFloat("uEmissive", 0f)
    }

    private fun drawPlayerPlatform(snap: RenderSnapshot) {
        val pos = snap.dronePos
        val rot = snap.droneRot
        Mat4.trs(mModel, pos, rot, Vec3(1f, 1f, 1f))
        drawPbr(playerPbrAsset(snap.airframe), mModel, thermalHeat = 0.88f)

        // Subtle platform-specific dynamic rotors / exhaust glow
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        litShader.setInt("uTexMode", 0)
        when (snap.airframe.category) {
            PlatformCategory.MULTIROTOR -> {
                if (snap.airframe == AirframeType.RECON_QUAD) {
                    for (a in floatArrayOf(0.785f, 2.356f, -2.356f, -0.785f)) {
                        val tip = pos + rot.rotate(Vec3(sin(a) * 1.05f, 0.24f, -cos(a) * 0.92f))
                        Mat4.trs(mModel, tip, rot * Quat.fromAxisAngle(Vec3.UP, rotorSpinAngle), Vec3(0.95f, 0.015f, 0.95f))
                        litShader.setMat4("uModel", mModel); litShader.setFloat("uEmissive", 0.08f)
                        litShader.setVec4("uColor", 0.78f, 0.86f, 0.94f, 0.16f); cylMesh.draw()
                    }
                } else {
                    // Attack helicopter overhead rotor blur disc
                    val hub = pos + rot.rotate(Vec3(0f, 1.0f, 0.2f))
                    Mat4.trs(mModel, hub, rot * Quat.fromAxisAngle(Vec3.UP, rotorSpinAngle), Vec3(4.2f, 0.02f, 4.2f))
                    litShader.setMat4("uModel", mModel); litShader.setFloat("uEmissive", 0.06f)
                    litShader.setVec4("uColor", 0.72f, 0.78f, 0.84f, 0.14f); cylMesh.draw()
                }
            }
            PlatformCategory.FIXED_WING -> {
                val tailP = pos + rot.rotate(Vec3(0f, 0.1f, 3.0f))
                Mat4.trs(mModel, tailP, rot * Quat.fromAxisAngle(Vec3.RIGHT, 1.57f), Vec3(1.1f, 0.03f, 1.1f))
                litShader.setFloat("uEmissive", 0.85f * snap.engineSpool)
                litShader.setMat4("uModel", mModel); litShader.setVec4("uColor", 0.45f, 0.78f, 1.0f, 0.36f)
                cylMesh.draw()
            }
            else -> {}
        }
        litShader.setFloat("uEmissive", 0f)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun spawnPlatformTrails(snap: RenderSnapshot) {
        if (snap.crashed || engine.hangarPreview) return
        val density = engine.settings.particleDensity
        val rot = snap.droneRot; val pos = snap.dronePos
        when (snap.airframe.category) {
            PlatformCategory.FIXED_WING -> {
                if (snap.speedMs > 28f && rng.nextFloat() < 0.72f * density) {
                    for (sx in floatArrayOf(-3.65f, 3.65f)) {
                        val tip = pos + rot.rotate(Vec3(sx, 0.15f, 0.25f))
                        spawnParticle(0, tip.x, tip.y, tip.z, 0f, 0.15f, 0f, 0.92f, 0.95f, 1f, 0.24f, 0.85f, 1.6f, 0.85f, 0f)
                    }
                }
                if (snap.engineSpool > 0.55f && rng.nextFloat() < 0.6f * density) {
                    val exh = pos + rot.rotate(Vec3(0f, 0.05f, 3.1f))
                    spawnParticle(1, exh.x, exh.y, exh.z, (rng.nextFloat()-0.5f)*0.6f, (rng.nextFloat()-0.5f)*0.6f, (rng.nextFloat()-0.5f)*0.6f, 1f, 0.68f, 0.32f, 0.52f, 0.8f, 1.2f, 0.18f, 0f)
                }
            }
            PlatformCategory.NAVAL_USV -> {
                if (snap.speedMs > 2.5f && rng.nextFloat() < 0.85f * density) {
                    val stern = pos + rot.rotate(Vec3(0f, 0.35f, 3.8f))
                    spawnParticle(0, stern.x, stern.y, stern.z, (rng.nextFloat()-0.5f)*1.8f, 0.6f, (rng.nextFloat()-0.5f)*1.8f, 0.88f, 0.94f, 0.98f, 0.45f, 2.8f, 4.2f, 1.6f, 0.5f)
                    for (sx in floatArrayOf(-1.35f, 1.35f)) {
                        val bow = pos + rot.rotate(Vec3(sx, 0.40f, -2.8f))
                        spawnParticle(0, bow.x, bow.y, bow.z, sx*1.5f, 1.4f + rng.nextFloat(), 0f, 0.92f, 0.96f, 1f, 0.42f, 1.8f, 2.4f, 0.7f, 4f)
                    }
                }
            }
            PlatformCategory.LAND_UGV -> {
                if (snap.speedMs > 1.8f && rng.nextFloat() < 0.78f * density) {
                    val dc = if (engine.world.biome == BiomeType.DESERT) Vec3(0.84f, 0.68f, 0.46f) else Vec3(0.55f, 0.52f, 0.48f)
                    for (sx in floatArrayOf(-1.2f, 1.2f)) {
                        val rear = pos + rot.rotate(Vec3(sx, 0.35f, 2.4f))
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
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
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
