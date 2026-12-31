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
import com.aerostrike.sim.core.settings.GraphicsPreset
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
 * Photorealistic OpenGL ES 3.0 Renderer (v7.0.0):
 *  - 80 real CC0 1.0 PBR .a3m 3D meshes (articulated sub-meshes sharing parent textures)
 *  - Lazy-loaded active-biome Poly Haven CC0 PBR terrain sets (evicts inactive biomes)
 *  - Lazy-loaded active 360° pure-sky HDRI panorama (~53–61 MiB VRAM saved!)
 *  - RGB_565 roughness/ORM/opaque utility maps + OOM-safe terrain & FBO fallback + onTrimMemory support
 *  - 9-tap soft PCF shadows + ACES filmic tone mapping + sRGB gamma output
 */
class AerostrikeRenderer(
    private val context: Context,
    private val engine: SimulationEngine
) : GLSurfaceView.Renderer {

    @Volatile var lastVpMatrix: FloatArray = FloatArray(16)
    @Volatile var fpsMeasured: Float = 60f
    @Volatile var glRendererString: String = "GLES 3.0"
    @Volatile private var pendingTrimMemory: Boolean = false
    @Volatile private var lowRamMode: Boolean = false

    fun requestTrimMemory(aggressive: Boolean = false) {
        if (aggressive) lowRamMode = true
        pendingTrimMemory = true
    }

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
    private lateinit var wheelMesh: GlMesh
    private lateinit var gateMesh: GlMesh
    private lateinit var boulderMesh: GlMesh
    private lateinit var skyMesh: GlMesh
    private var quadVao = 0

    // Real CC0 PBR .a3m Meshes (articulated bodies + split moving props/rotors/wheels/turrets share parent GPU textures!)
    private lateinit var mdlQuadBody: PbrAsset
    private lateinit var mdlQuadPropFL: PbrAsset
    private lateinit var mdlQuadPropFR: PbrAsset
    private lateinit var mdlQuadPropRL: PbrAsset
    private lateinit var mdlQuadPropRR: PbrAsset
    private lateinit var mdlStrikeBody: PbrAsset
    private lateinit var mdlVtolBody: PbrAsset
    private lateinit var mdlVtolRotorL: PbrAsset
    private lateinit var mdlVtolRotorR: PbrAsset
    private lateinit var mdlFixedWingBody: PbrAsset
    private lateinit var mdlFixedWingProp: PbrAsset
    private lateinit var mdlStealth: PbrAsset
    private lateinit var mdlFighter: PbrAsset
    private lateinit var mdlNaval: PbrAsset
    private lateinit var mdlWarship: PbrAsset
    private lateinit var mdlLandBody: PbrAsset
    private lateinit var mdlLandWheels: Array<PbrAsset>
    private lateinit var mdlMbtHull: PbrAsset
    private lateinit var mdlMbtTurret: PbrAsset
    private lateinit var mdlJltvBody: PbrAsset
    private lateinit var mdlJltvTurret: PbrAsset
    private lateinit var mdlJltvWheels: Array<PbrAsset>
    private lateinit var mdlMrapBody: PbrAsset
    private lateinit var mdlMrapWheels: Array<PbrAsset>
    private lateinit var mdlBuggyBody: PbrAsset
    private lateinit var mdlBuggyWheels: Array<PbrAsset>
    private lateinit var mdlTruck: PbrAsset
    private lateinit var mdlAaBase: PbrAsset
    private lateinit var mdlAaHead: PbrAsset
    private lateinit var mdlRadar: PbrAsset
    private lateinit var mdlLighthouse: PbrAsset
    private lateinit var mdlHangar: PbrAsset
    private lateinit var mdlBunker: PbrAsset
    private lateinit var mdlBldgSky: PbrAsset
    private lateinit var mdlBldgOffice: PbrAsset
    private lateinit var mdlBldgApt: PbrAsset
    private lateinit var mdlBldgGlassTwr: PbrAsset
    private lateinit var mdlBldgModSky: PbrAsset
    private lateinit var mdlBldgComm: PbrAsset
    private lateinit var mdlBldgMidOff: PbrAsset
    private lateinit var mdlBldgTownhouse: PbrAsset
    private lateinit var mdlWarehouse: PbrAsset
    private lateinit var mdlCtrlTwr: PbrAsset
    private lateinit var mdlBarracks: PbrAsset
    private lateinit var mdlCheckpt: PbrAsset
    private lateinit var mdlContainer: PbrAsset
    private lateinit var mdlCrane: PbrAsset
    private lateinit var mdlTurbineTower: PbrAsset
    private lateinit var mdlTurbineBlades: PbrAsset
    private lateinit var mdlWaterTwr: PbrAsset
    private lateinit var mdlSolar: PbrAsset
    private lateinit var mdlGasStn: PbrAsset
    private lateinit var mdlLamp: PbrAsset
    private lateinit var mdlBarrier: PbrAsset
    private lateinit var mdlPine: PbrAsset
    private lateinit var mdlPalm: PbrAsset
    private lateinit var mdlRockGran: PbrAsset
    private lateinit var mdlRockDes: PbrAsset
    private lateinit var mdlAirliner: PbrAsset
    private lateinit var mdlFireTrk: PbrAsset
    private lateinit var mdlShuttle: PbrAsset
    private lateinit var mdlFactory: PbrAsset
    private lateinit var mdlRefinery: PbrAsset
    private lateinit var mdlStadium: PbrAsset

    // Always-resident shared architecture & airport PBR maps (roughness in RGB_565)
    private var phCityAsphaltD = 0; private var phCityAsphaltN = 0; private var phCityAsphaltR = 0
    private var phCityConcreteD = 0
    private var phCityFacadeD = 0; private var phCityFacadeN = 0; private var phCityFacadeR = 0
    private var phBunkerD = 0; private var phBunkerN = 0; private var phBunkerR = 0

    // Lazy active-biome terrain PBR texture cache (evicts unused biomes on switch!)
    private var activeTerrainBiome: BiomeType? = null
    private val activeTerrainTex = IntArray(7)
    private val ownedTerrainTex = ArrayList<Int>(7)

    // Lazy active 360° pure-sky HDRI panorama cache (only 1 skybox in VRAM at a time!)
    private var activeSkyPath: String = ""
    private var activeSkyLowMem: Boolean = false
    private var activeSkyTex: Int = 0

    // Utility textures & VFX sprites
    private var texHelipad = 0
    private var texRunway = 0
    private var texWaterN = 0
    private var texSmokePuff = 0
    private var texFirePuff = 0
    private var texShockwave = 0

    private var sceneFbo = 0; private var sceneColorTex = 0; private var sceneDepthRb = 0
    private var fboWidth = 1; private var fboHeight = 1
    private var shadowFbo = 0; private var shadowTex = 0; private var shadowSize = 1024

    // 3 particle pools (smoke, additive fire, shockwaves)
    private val maxParticles = 1500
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
    private val vpOutA = FloatArray(16); private val vpOutB = FloatArray(16)
    private var vpToggle = false

    // Pre-allocated hot-loop constants (eliminates per-frame array/Vec3 GC churn)
    private val unitScale = Vec3(1f, 1f, 1f)
    private val axisZ = Vec3(0f, 0f, 1f)
    private val pairSign = floatArrayOf(-1f, 1f)
    private val taxiTurnoffZ = FloatArray(3)
    private val apcAxleZ = floatArrayOf(-1.78f, -0.58f, 0.62f, 1.82f)
    private val endZPair = FloatArray(2)
    private val quadPropOff = arrayOf(
        Vec3(-0.882f, 0.310f, -0.716f),
        Vec3( 0.875f, 0.310f, -0.734f),
        Vec3(-0.920f, 0.310f,  0.710f),
        Vec3( 0.911f, 0.310f,  0.698f)
    )
    private val quadPropDir = floatArrayOf(1f, -1f, -1f, 1f)
    private val vtolHubTmp = arrayOf(Vec3.ZERO, Vec3.ZERO)

    private var loadedWorldRev = -1
    private var loadedTerrainGrid = 0
    private var camPos = Vec3(0f, 30f, 20f)
    private var smoothCamPos = Vec3(0f, 30f, 20f)
    private var smoothCamLook = Vec3(0f, 20f, 0f)
    private var lastFrameNs = 0L
    private var fpsAccumSec = 0f; private var fpsFrames = 0
    private var screenW = 1280; private var screenH = 720
    private var rotorSpinAngle = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Reset GL handle caches cleanly on fresh surface / EGL context loss
        activeTerrainBiome = null
        ownedTerrainTex.clear()
        for (i in 0..6) activeTerrainTex[i] = 0
        activeSkyPath = ""
        activeSkyLowMem = false
        activeSkyTex = 0
        sceneFbo = 0; sceneColorTex = 0; sceneDepthRb = 0
        shadowFbo = 0; shadowTex = 0
        terrainMesh = null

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

        waterMesh = MeshBuilder.buildWaterPlane(4200f, 128)
        cubeMesh = MeshBuilder.buildUnitCube(false)
        cubeBottomMesh = MeshBuilder.buildUnitCube(true)
        cylMesh = MeshBuilder.buildCylinder(16, true)
        wheelMesh = MeshBuilder.buildCylinder(18, false)
        gateMesh = MeshBuilder.buildGateRing(1f, 0.085f, 24, 8)
        boulderMesh = MeshBuilder.buildOctahedron()
        skyMesh = MeshBuilder.buildSkyCube()
        quadVao = MeshBuilder.buildFullscreenQuadVao()

        // Load real CC0 PBR .a3m meshes (articulated pairs share parent GPU textures -> 0 extra texture RAM!)
        mdlQuadBody = AssetGlLoader.loadPbrModelShared(context, "quad_body", "drone_quad")
        mdlQuadPropFL = mdlQuadBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/quad_prop_fl.a3m"))
        mdlQuadPropFR = mdlQuadBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/quad_prop_fr.a3m"))
        mdlQuadPropRL = mdlQuadBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/quad_prop_rl.a3m"))
        mdlQuadPropRR = mdlQuadBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/quad_prop_rr.a3m"))
        mdlStrikeBody = AssetGlLoader.loadPbrModelShared(context, "drone_strike_body", "drone_strike")
        mdlVtolBody = AssetGlLoader.loadPbrModelShared(context, "vtol_body", "drone_vtol")
        mdlVtolRotorL = mdlVtolBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/vtol_rotor_l.a3m"))
        mdlVtolRotorR = mdlVtolBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/vtol_rotor_r.a3m"))
        mdlFixedWingBody = AssetGlLoader.loadPbrModelShared(context, "fixedwing_body", "drone_fixedwing")
        mdlFixedWingProp = mdlFixedWingBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/fixedwing_prop.a3m"))
        mdlStealth = AssetGlLoader.loadPbrModel(context, "drone_stealth")
        mdlFighter = AssetGlLoader.loadPbrModel(context, "drone_fighter")
        mdlNaval = AssetGlLoader.loadPbrModel(context, "drone_naval")
        mdlWarship = AssetGlLoader.loadPbrModel(context, "prop_warship")
        mdlLandBody = AssetGlLoader.loadPbrModelShared(context, "drone_land_body", "drone_land")
        mdlLandWheels = arrayOf(
            "drone_land_w0l", "drone_land_w0r", "drone_land_w1l", "drone_land_w1r",
            "drone_land_w2l", "drone_land_w2r", "drone_land_w3l", "drone_land_w3r"
        ).map { mdlLandBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/$it.a3m")) }.toTypedArray()
        mdlMbtHull = AssetGlLoader.loadPbrModelShared(context, "mbt_hull", "mbt_tank")
        mdlMbtTurret = mdlMbtHull.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/mbt_turret.a3m"))
        mdlJltvBody = AssetGlLoader.loadPbrModelShared(context, "drone_jltv_body", "drone_jltv")
        mdlJltvTurret = mdlJltvBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/drone_jltv_turret.a3m"))
        mdlJltvWheels = arrayOf("drone_jltv_wfl", "drone_jltv_wfr", "drone_jltv_wrl", "drone_jltv_wrr")
            .map { mdlJltvBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/$it.a3m")) }.toTypedArray()
        mdlMrapBody = AssetGlLoader.loadPbrModelShared(context, "mrap_body", "drone_mrap")
        mdlMrapWheels = arrayOf("mrap_wheel_fl", "mrap_wheel_fr", "mrap_wheel_rl", "mrap_wheel_rr")
            .map { mdlMrapBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/$it.a3m")) }.toTypedArray()
        mdlBuggyBody = AssetGlLoader.loadPbrModelShared(context, "buggy_body", "drone_buggy")
        mdlBuggyWheels = arrayOf("buggy_wheel_fl", "buggy_wheel_fr", "buggy_wheel_rl", "buggy_wheel_rr")
            .map { mdlBuggyBody.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/$it.a3m")) }.toTypedArray()
        mdlTruck = AssetGlLoader.loadPbrModel(context, "prop_truck")
        mdlAaBase = AssetGlLoader.loadPbrModelShared(context, "prop_aa_base", "prop_aa_turret")
        mdlAaHead = mdlAaBase.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/prop_aa_head.a3m"))
        mdlRadar = AssetGlLoader.loadPbrModel(context, "prop_radar")
        mdlLighthouse = AssetGlLoader.loadPbrModel(context, "prop_lighthouse")
        mdlHangar = AssetGlLoader.loadPbrModel(context, "prop_hangar")
        mdlBunker = AssetGlLoader.loadPbrModel(context, "prop_bunker")
        mdlBldgSky = AssetGlLoader.loadPbrModel(context, "bldg_sky")
        mdlBldgOffice = AssetGlLoader.loadPbrModel(context, "bldg_office")
        mdlBldgApt = AssetGlLoader.loadPbrModel(context, "bldg_apt")
        mdlBldgGlassTwr = AssetGlLoader.loadPbrModel(context, "bldg_glass_twr")
        mdlBldgModSky = AssetGlLoader.loadPbrModel(context, "bldg_mod_sky")
        mdlBldgComm = AssetGlLoader.loadPbrModel(context, "bldg_comm")
        mdlBldgMidOff = AssetGlLoader.loadPbrModel(context, "bldg_mid_off")
        mdlBldgTownhouse = AssetGlLoader.loadPbrModel(context, "bldg_townhouse")
        mdlWarehouse = AssetGlLoader.loadPbrModel(context, "prop_warehouse")
        mdlCtrlTwr = AssetGlLoader.loadPbrModel(context, "prop_ctrl_twr")
        mdlBarracks = AssetGlLoader.loadPbrModel(context, "prop_barracks")
        mdlCheckpt = AssetGlLoader.loadPbrModel(context, "prop_checkpt")
        mdlContainer = AssetGlLoader.loadPbrModel(context, "prop_container")
        mdlCrane = AssetGlLoader.loadPbrModel(context, "prop_crane")
        mdlTurbineTower = AssetGlLoader.loadPbrModelShared(context, "prop_turbine_tower", "prop_turbine")
        mdlTurbineBlades = mdlTurbineTower.copy(mesh = AssetGlLoader.loadA3mMesh(context, "models/prop_turbine_blades.a3m"))
        mdlWaterTwr = AssetGlLoader.loadPbrModel(context, "prop_water_twr")
        mdlSolar = AssetGlLoader.loadPbrModel(context, "prop_solar")
        mdlGasStn = AssetGlLoader.loadPbrModel(context, "prop_gas_stn")
        mdlLamp = AssetGlLoader.loadPbrModel(context, "prop_lamp")
        mdlBarrier = AssetGlLoader.loadPbrModel(context, "prop_barrier")
        mdlPine = AssetGlLoader.loadPbrModel(context, "prop_pine")
        mdlPalm = AssetGlLoader.loadPbrModel(context, "prop_palm")
        mdlRockGran = AssetGlLoader.loadPbrModel(context, "prop_rock_gran")
        mdlRockDes = AssetGlLoader.loadPbrModel(context, "prop_rock_des")
        mdlAirliner = AssetGlLoader.loadPbrModel(context, "prop_airliner")
        mdlFireTrk = AssetGlLoader.loadPbrModel(context, "prop_fire_trk")
        mdlShuttle = AssetGlLoader.loadPbrModel(context, "prop_shuttle")
        mdlFactory = AssetGlLoader.loadPbrModel(context, "prop_factory")
        mdlRefinery = AssetGlLoader.loadPbrModel(context, "prop_refinery")
        mdlStadium = AssetGlLoader.loadPbrModel(context, "prop_stadium")

        // Always-resident shared airport & building-LOD PBR sets (roughness in RGB_565 saves 50% VRAM!)
        phCityAsphaltD = AssetGlLoader.loadTexture(context, "textures/ph_city_asphalt_diff.jpg")
        phCityAsphaltN = AssetGlLoader.loadTexture(context, "textures/ph_city_asphalt_nor.jpg")
        phCityAsphaltR = AssetGlLoader.loadTexture(context, "textures/ph_city_asphalt_rough.jpg", preferRgb565 = true)
        phCityConcreteD = AssetGlLoader.loadTexture(context, "textures/ph_city_concrete_diff.jpg")
        phCityFacadeD = AssetGlLoader.loadTexture(context, "textures/ph_city_facade_diff.jpg")
        phCityFacadeN = AssetGlLoader.loadTexture(context, "textures/ph_city_facade_nor.jpg")
        phCityFacadeR = AssetGlLoader.loadTexture(context, "textures/ph_city_facade_rough.jpg", preferRgb565 = true)
        phBunkerD = AssetGlLoader.loadTexture(context, "textures/ph_bunker_conc_diff.jpg")
        phBunkerN = AssetGlLoader.loadTexture(context, "textures/ph_bunker_conc_nor.jpg")
        phBunkerR = AssetGlLoader.loadTexture(context, "textures/ph_bunker_conc_rough.jpg", preferRgb565 = true)

        // Pre-warm initial skybox & terrain lazily (only 1 skybox + 1 biome resident at any time!)
        ensureSkyTexture("textures/sky_coast.jpg", lowMem = engine.settings.graphicsPreset == GraphicsPreset.PERFORMANCE)
        ensureBiomeTerrainTextures(engine.world.biome)

        texHelipad = AssetGlLoader.loadTexture(context, "textures/helipad.jpg", repeat = false, preferRgb565 = true)
        texRunway = AssetGlLoader.loadTexture(context, "textures/runway.jpg", repeat = false, preferRgb565 = true)
        texWaterN = AssetGlLoader.loadTexture(context, "textures/water_n.png")
        texSmokePuff = AssetGlLoader.loadTexture(context, "textures/smoke_puff.png", repeat = false)
        texFirePuff = AssetGlLoader.loadTexture(context, "textures/fire_puff.png", repeat = false)
        texShockwave = AssetGlLoader.loadTexture(context, "textures/shockwave_ring.png", repeat = false)

        initDynamicBuffers()
        val initShadow = when (engine.settings.shadowQuality) { 2 -> 2048; 1 -> 1024; else -> 32 }
        initShadowFbo(initShadow)
        for (i in 0 until weatherCount) {
            wxOff[i * 3 + 0] = (rng.nextFloat() - 0.5f) * 90f
            wxOff[i * 3 + 1] = rng.nextFloat() * 55f
            wxOff[i * 3 + 2] = (rng.nextFloat() - 0.5f) * 90f
        }
        loadedWorldRev = -1
        loadedTerrainGrid = 0
        lastFrameNs = SystemClock.elapsedRealtimeNanos()
    }

    private fun ensureSkyTexture(path: String, lowMem: Boolean): Int {
        if (activeSkyPath == path && activeSkyLowMem == lowMem && activeSkyTex != 0) return activeSkyTex
        if (activeSkyTex != 0) {
            AssetGlLoader.deleteTexture(activeSkyTex)
            activeSkyTex = 0
        }
        activeSkyTex = AssetGlLoader.loadEquirectSky(context, path, lowMemory = lowMem)
        activeSkyPath = path
        activeSkyLowMem = lowMem
        return activeSkyTex
    }

    private fun ensureBiomeTerrainTextures(biome: BiomeType) {
        if (activeTerrainBiome == biome && activeTerrainTex[0] != 0) return
        for (id in ownedTerrainTex) AssetGlLoader.deleteTexture(id)
        ownedTerrainTex.clear()

        fun ownTex(path: String, rough: Boolean = false): Int {
            val id = AssetGlLoader.loadTexture(context, path, preferRgb565 = rough)
            if (id != 0) ownedTerrainTex.add(id)
            return id
        }

        when (biome) {
            BiomeType.COAST -> {
                activeTerrainTex[0] = ownTex("textures/ph_coast_sand_diff.jpg")
                activeTerrainTex[1] = ownTex("textures/ph_coast_grass_diff.jpg")
                activeTerrainTex[2] = ownTex("textures/ph_cliff_rock_diff.jpg")
                activeTerrainTex[3] = ownTex("textures/ph_coast_sand_nor.jpg")
                activeTerrainTex[4] = ownTex("textures/ph_cliff_rock_nor.jpg")
                activeTerrainTex[5] = ownTex("textures/ph_coast_sand_rough.jpg", rough = true)
                activeTerrainTex[6] = ownTex("textures/ph_cliff_rock_rough.jpg", rough = true)
            }
            BiomeType.DESERT -> {
                val sandD = ownTex("textures/ph_desert_sand_diff.jpg")
                activeTerrainTex[0] = sandD
                activeTerrainTex[1] = ownTex("textures/ph_desert_cliff_diff.jpg")
                activeTerrainTex[2] = sandD
                activeTerrainTex[3] = ownTex("textures/ph_desert_sand_nor.jpg")
                activeTerrainTex[4] = ownTex("textures/ph_desert_cliff_nor.jpg")
                activeTerrainTex[5] = ownTex("textures/ph_desert_sand_rough.jpg", rough = true)
                activeTerrainTex[6] = ownTex("textures/ph_desert_cliff_rough.jpg", rough = true)
            }
            BiomeType.CITY -> {
                // Reuses already-resident asphalt & concrete diffuse maps -> only 4 extra textures!
                activeTerrainTex[0] = phCityAsphaltD
                activeTerrainTex[1] = phCityConcreteD
                activeTerrainTex[2] = ownTex("textures/ph_coast_grass_diff.jpg")
                activeTerrainTex[3] = phCityAsphaltN
                activeTerrainTex[4] = ownTex("textures/ph_city_concrete_nor.jpg")
                activeTerrainTex[5] = phCityAsphaltR
                activeTerrainTex[6] = ownTex("textures/ph_city_concrete_rough.jpg", rough = true)
            }
            BiomeType.MOUNTAIN -> {
                activeTerrainTex[0] = ownTex("textures/ph_mtn_grass_diff.jpg")
                activeTerrainTex[1] = ownTex("textures/ph_mtn_rock_diff.jpg")
                activeTerrainTex[2] = ownTex("textures/ph_mtn_snow_diff.jpg")
                activeTerrainTex[3] = ownTex("textures/ph_mtn_grass_nor.jpg")
                activeTerrainTex[4] = ownTex("textures/ph_mtn_rock_nor.jpg")
                activeTerrainTex[5] = ownTex("textures/ph_mtn_grass_rough.jpg", rough = true)
                activeTerrainTex[6] = ownTex("textures/ph_mtn_rock_rough.jpg", rough = true)
            }
        }
        activeTerrainBiome = biome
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

        if (pendingTrimMemory) {
            pendingTrimMemory = false
            for (p in particles) p.active = false
            if (shadowSize > 512) initShadowFbo(512)
            if (lowRamMode && activeSkyPath.isNotEmpty() && !activeSkyLowMem) {
                ensureSkyTexture(activeSkyPath, lowMem = true)
            }
        }

        engine.update(dt)
        val snap = engine.latestSnapshot ?: return

        val desiredGrid = if (engine.settings.graphicsPreset == GraphicsPreset.PERFORMANCE || lowRamMode) 128 else 168
        if (loadedWorldRev != engine.worldRevision || loadedTerrainGrid != desiredGrid) {
            terrainMesh?.release()
            terrainMesh = try {
                MeshBuilder.buildTerrain(engine.world, desiredGrid)
            } catch (_: OutOfMemoryError) {
                System.gc()
                MeshBuilder.buildTerrain(engine.world, 96)
            }
            loadedWorldRev = engine.worldRevision
            loadedTerrainGrid = desiredGrid
            smoothCamPos = snap.dronePos + Vec3(0f, 5f, 14f)
            smoothCamLook = snap.dronePos
            for (p in particles) p.active = false
        }

        val desiredW = max(320, (screenW * engine.settings.renderScale).toInt())
        val desiredH = max(180, (screenH * engine.settings.renderScale).toInt())
        if (desiredW != fboWidth || desiredH != fboHeight) initSceneFbo(desiredW, desiredH)
        val desiredShadow = when {
            engine.settings.shadowQuality == 0 -> 32
            lowRamMode -> 512
            engine.settings.shadowQuality == 2 -> 2048
            else -> 1024
        }
        if (desiredShadow != shadowSize) initShadowFbo(desiredShadow)

        drainSimVfxEvents(snap)
        spawnPlatformTrails(snap)
        updateParticles(dt)
        rotorSpinAngle += dt * 48f

        updateCamera(snap, dt)
        val atm = snap.atmosphere
        val biome = engine.world.biome
        val hr = engine.timeHour
        val isGoldenBand = hr in 5.2f..7.2f || hr in 16.5f..19.8f
        val skyPath = when {
            atm.nightFactor > 0.45f -> "textures/sky_night.jpg"
            snap.weather == WeatherType.STORM || snap.weather == WeatherType.OVERCAST || snap.weather == WeatherType.RAIN -> "textures/sky_storm.jpg"
            isGoldenBand && snap.weather == WeatherType.CLEAR -> "textures/sky_sunset.jpg"
            biome == BiomeType.COAST -> "textures/sky_coast.jpg"
            biome == BiomeType.DESERT -> "textures/sky_desert.jpg"
            biome == BiomeType.CITY -> "textures/sky_city.jpg"
            else -> "textures/sky_mountain.jpg"
        }
        val lowSky = engine.settings.graphicsPreset == GraphicsPreset.PERFORMANCE || lowRamMode
        val curSkyTex = ensureSkyTexture(skyPath, lowMem = lowSky)
        ensureBiomeTerrainTextures(biome)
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

        // Real 360° Photographic HDRI Skybox (GL_DEPTH_TEST off + GL_LEQUAL guarantees 100% sky coverage on all mobile GPUs!)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        bindTex(0, curSkyTex)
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
        GLES30.glDepthFunc(GLES30.GL_LESS)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)

        // Real Anti-Tiled Poly Haven Aerial Photography Terrain (lazy active biome!)
        bindTex(0, shadowTex); bindTex(1, curSkyTex)
        bindTex(2, activeTerrainTex[0]); bindTex(3, activeTerrainTex[1]); bindTex(4, activeTerrainTex[2])
        bindTex(5, activeTerrainTex[3]); bindTex(6, activeTerrainTex[4]); bindTex(7, activeTerrainTex[5]); bindTex(8, activeTerrainTex[6])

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
        val sBoxes = engine.world.chunkStreamer.activeBoxes
        for (i in sBoxes.indices) {
            val b = sBoxes[i]
            val dx = b.cx - snap.dronePos.x; val dz = b.cz - snap.dronePos.z
            if (dx * dx + dz * dz > shadowSq) continue
            Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
            Mat4.multiply(mTemp, mLightVP, mModel)
            shadowShader.setMat4("uLightMVP", mTemp)
            cubeBottomMesh.draw()
        }
        val pAsset = playerPbrAsset(snap.airframe)
        Mat4.trs(mModel, snap.dronePos, snap.droneRot, unitScale)
        Mat4.multiply(mTemp, mLightVP, mModel)
        shadowShader.setMat4("uLightMVP", mTemp)
        pAsset.mesh.draw()
        for (u in snap.units) {
            val dx = u.pos.x - snap.dronePos.x; val dz = u.pos.z - snap.dronePos.z
            if (dx * dx + dz * dz > shadowSq) continue
            val uRot = if (u.type == NpcType.FIGHTER_JET || u.type == NpcType.WINGMAN) {
                Quat.fromYawPitchRoll(u.yawRad, u.pitchRad, u.rollRad)
            } else Quat.fromAxisAngle(Vec3.UP, if (u.type == NpcType.AA_TURRET) u.turretYawRad else u.yawRad)
            Mat4.trs(mModel, u.pos, uRot, unitScale)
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

    private fun drawSolidPart(mesh: GlMesh, modelMat: FloatArray, r: Float, g: Float, b: Float, a: Float = 1f, metal: Float = 0.65f, rough: Float = 0.35f, emissive: Float = 0f) {
        litShader.setInt("uTexMode", 0)
        litShader.setMat4("uModel", modelMat)
        litShader.setFloat("uMetallic", metal)
        litShader.setFloat("uRoughness", rough)
        litShader.setFloat("uEmissive", emissive)
        litShader.setVec4("uColor", r, g, b, a)
        mesh.draw()
    }

    private fun drawA3mWheel(wheelAsset: PbrAsset, parentPos: Vec3, parentRot: Quat, lx: Float, ly: Float, lz: Float, spinRad: Float, steerRad: Float) {
        val wp = parentPos + parentRot.rotate(Vec3(lx, ly, lz))
        val wRot = parentRot * Quat.fromAxisAngle(Vec3.UP, steerRad) * Quat.fromAxisAngle(Vec3.RIGHT, -spinRad)
        Mat4.trs(mModel, wp, wRot, unitScale)
        drawPbr(wheelAsset, mModel, thermalHeat = 0.72f)
    }

    private fun drawMiniRwsTurret(parentPos: Vec3, parentRot: Quat, lx: Float, ly: Float, lz: Float, yawOffset: Float, recoil: Float, flash: Float, scale: Float = 0.22f) {
        val baseP = parentPos + parentRot.rotate(Vec3(lx, ly, lz))
        // Bolted dark-steel turret collar ring flush on hull roof/foredeck (zero floating air gap!)
        Mat4.trs(mModel, baseP, parentRot, Vec3(scale * 3.2f, scale * 0.85f, scale * 3.2f))
        drawSolidPart(cylMesh, mModel, 0.16f, 0.17f, 0.18f, metal = 0.82f, rough = 0.34f)
        val turRot = parentRot * Quat.fromAxisAngle(Vec3.UP, yawOffset)
        val recOff = recoil * 0.18f
        Mat4.trs(mModel, baseP + turRot.rotate(Vec3(0f, scale * 0.65f, recOff)), turRot, Vec3(scale, scale, scale))
        drawPbr(mdlAaHead, mModel, thermalHeat = 0.86f, tintR = 0.90f, tintG = 0.92f, tintB = 0.95f)
        if (flash > 0.08f) {
            GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            Mat4.trs(mModel, baseP + turRot.rotate(Vec3(0f, scale * 1.45f, -scale * 4.2f + recOff)), turRot, Vec3(0.32f * flash, 0.32f * flash, 0.68f * flash))
            drawSolidPart(boulderMesh, mModel, 1f, 0.84f, 0.35f, a = 0.92f, emissive = 2.8f)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    private fun drawTacticalMainRotor(hubPos: Vec3, hubRot: Quat, radius: Float, spinRad: Float) {
        // Domed matte-gunmetal rotor mast & swashplate collar
        Mat4.trs(mModel, hubPos - hubRot.rotate(Vec3(0f, 0.10f, 0f)), hubRot, Vec3(0.24f, 0.28f, 0.24f))
        drawSolidPart(cylMesh, mModel, 0.14f, 0.15f, 0.16f, metal = 0.82f, rough = 0.32f)
        val rRot = hubRot * Quat.fromAxisAngle(Vec3.UP, spinRad)
        Mat4.trs(mModel, hubPos + hubRot.rotate(Vec3(0f, 0.14f, 0f)), rRot, Vec3(0.46f, 0.14f, 0.46f))
        drawSolidPart(wheelMesh, mModel, 0.18f, 0.19f, 0.21f, metal = 0.85f, rough = 0.28f)
        // 4 clean symmetrical tapered matte-charcoal blades with high-vis yellow warning tips
        for (i in 0 until 4) {
            val bRot = rRot * Quat.fromAxisAngle(Vec3.UP, i * 1.5707963f)
            Mat4.trs(mModel, hubPos + bRot.rotate(Vec3(radius * 0.48f, 0.14f, 0f)), bRot, Vec3(radius * 0.88f, 0.028f, 0.17f))
            drawSolidPart(cubeMesh, mModel, 0.11f, 0.12f, 0.13f, metal = 0.45f, rough = 0.42f)
            Mat4.trs(mModel, hubPos + bRot.rotate(Vec3(radius * 0.94f, 0.14f, 0f)), bRot, Vec3(radius * 0.12f, 0.030f, 0.175f))
            drawSolidPart(cubeMesh, mModel, 0.95f, 0.78f, 0.12f, metal = 0.15f, rough = 0.48f)
        }
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        Mat4.trs(mModel, hubPos + hubRot.rotate(Vec3(0f, 0.14f, 0f)), hubRot, Vec3(radius * 2.02f, 0.012f, radius * 2.02f))
        drawSolidPart(wheelMesh, mModel, 0.72f, 0.76f, 0.82f, a = 0.14f, emissive = 0.04f)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawVehicleLights(pos: Vec3, rot: Quat, halfW: Float, frontZ: Float, rearZ: Float, yFront: Float, yRear: Float, nightFactor: Float, braking: Boolean, strobeBar: Boolean = false, timeSec: Float = 0f) {
        val headEm = 0.25f + nightFactor * 2.2f
        val tailEm = if (braking) 2.4f else (0.18f + nightFactor * 0.9f)
        for (i in 0..1) {
            val sx = pairSign[i] * halfW
            Mat4.trs(mModel, pos + rot.rotate(Vec3(sx, yFront, frontZ)), rot, Vec3(0.28f, 0.14f, 0.08f))
            drawSolidPart(cubeMesh, mModel, 1.0f, 0.96f, 0.82f, emissive = headEm)
            Mat4.trs(mModel, pos + rot.rotate(Vec3(sx, yRear, rearZ)), rot, Vec3(0.28f, 0.14f, 0.08f))
            drawSolidPart(cubeMesh, mModel, 1.0f, 0.14f, 0.10f, emissive = tailEm)
        }
        if (strobeBar) {
            val leftOn = sin(timeSec * 12f) > 0f
            Mat4.trs(mModel, pos + rot.rotate(Vec3(-0.35f, yFront + 2.0f, -0.45f)), rot, Vec3(0.42f, 0.14f, 0.18f))
            drawSolidPart(cubeMesh, mModel, 0.18f, 0.45f, 1.0f, emissive = if (leftOn) 2.4f else 0.15f)
            Mat4.trs(mModel, pos + rot.rotate(Vec3(0.35f, yFront + 2.0f, -0.45f)), rot, Vec3(0.42f, 0.14f, 0.18f))
            drawSolidPart(cubeMesh, mModel, 1.0f, 0.16f, 0.14f, emissive = if (!leftOn) 2.4f else 0.15f)
        }
    }

    private fun drawAfterburnerNozzles(pos: Vec3, rot: Quat, nozX: Float, nozY: Float, nozZ: Float, spool: Float, abOn: Boolean, timeSec: Float) {
        if (spool < 0.15f) return
        val flicker = 0.90f + 0.14f * sin(timeSec * 52f)
        val len = (if (abOn) 3.4f else 1.35f) * spool * flicker
        val rad = if (abOn) 0.34f else 0.24f
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        for (i in 0..1) {
            val sx = pairSign[i] * nozX
            // Outer translucent fiery orange/amber plume sheath
            val coreP = pos + rot.rotate(Vec3(sx, nozY, nozZ + len * 0.44f))
            Mat4.trs(mModel, coreP, rot, Vec3(rad, rad * 0.92f, len * 0.56f))
            drawSolidPart(boulderMesh, mModel, if (abOn) 1.0f else 0.24f, if (abOn) 0.36f else 0.56f, if (abOn) 0.04f else 0.98f, a = 0.62f, emissive = if (abOn) 0.95f else 0.65f)
            // Inner hot blue-white exhaust core + Mach shock diamonds
            Mat4.trs(mModel, pos + rot.rotate(Vec3(sx, nozY, nozZ + len * 0.28f)), rot, Vec3(rad * 0.58f, rad * 0.54f, len * 0.34f))
            drawSolidPart(boulderMesh, mModel, 0.86f, 0.92f, 1.0f, a = 0.82f, emissive = if (abOn) 1.25f else 0.85f)
            if (abOn) {
                for (d in 1..3) {
                    val dz = nozZ + d * (len * 0.22f)
                    val s = rad * (0.48f - d * 0.09f)
                    Mat4.trs(mModel, pos + rot.rotate(Vec3(sx, nozY, dz)), rot, Vec3(s, s, s * 1.45f))
                    drawSolidPart(boulderMesh, mModel, 1.0f, 0.88f, 0.52f, a = 0.86f, emissive = 1.45f)
                }
            }
        }
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun playerPbrAsset(af: AirframeType): PbrAsset = when (af) {
        AirframeType.RECON_QUAD -> mdlQuadBody
        AirframeType.STRIKE_HEX -> mdlStrikeBody
        AirframeType.VTOL_OSPREY -> mdlVtolBody
        AirframeType.FIXED_REAPER -> mdlFixedWingBody
        AirframeType.JET_RAPTOR -> mdlStealth
        AirframeType.JET_VIPER -> mdlFighter
        AirframeType.NAVAL_CORSAIR -> mdlNaval
        AirframeType.LAND_BADGER -> mdlLandBody
        AirframeType.LAND_TITAN -> mdlMbtHull
        AirframeType.LAND_VIPER -> mdlJltvBody
        AirframeType.LAND_BASTION -> mdlMrapBody
        AirframeType.LAND_NOMAD -> mdlBuggyBody
    }

    private fun npcPbrAsset(type: NpcType, faction: Faction): PbrAsset = when (type) {
        NpcType.AA_TURRET -> mdlAaBase
        NpcType.RADAR_SITE -> mdlRadar
        NpcType.CONVOY_TRUCK -> mdlTruck
        NpcType.ENEMY_TANK -> mdlMbtHull
        NpcType.PATROL_BOAT -> mdlWarship
        NpcType.INTERCEPT_DRONE -> mdlStealth
        NpcType.FIGHTER_JET -> if (faction == Faction.PLAYER) mdlFighter else mdlStealth
        NpcType.WINGMAN -> mdlFighter
        NpcType.TARGET_BUOY -> mdlAaBase
    }

    private fun updateCamera(snap: RenderSnapshot, dt: Float) {
        val aspect = screenW.toFloat() / screenH.toFloat()
        val fovBoost = if (engine.settings.dynamicFov) (snap.speedMs * 0.14f + if (snap.afterburner) 4.5f else 0f).coerceIn(0f, 18f) else 0f
        val fov = when (snap.cameraMode) { CameraMode.FPV -> 74f + fovBoost; CameraMode.PAYLOAD -> 52f; CameraMode.CHASE -> 60f + fovBoost * 0.65f }
        Mat4.perspective(mProj, fov, aspect, 0.35f, engine.settings.viewDistanceM * 1.48f)

        val shakeAmp = (snap.screenShake * 0.38f) + if (snap.afterburner) 0.08f else 0f
        val sx = if (shakeAmp > 0.01f) (rng.nextFloat() - 0.5f) * shakeAmp else 0f
        val sy = if (shakeAmp > 0.01f) (rng.nextFloat() - 0.5f) * shakeAmp else 0f

        if (engine.hangarPreview) {
            val orbitR = when (snap.airframe) {
                AirframeType.JET_RAPTOR -> 16.5f
                AirframeType.JET_VIPER -> 16.0f
                AirframeType.FIXED_REAPER -> 10.2f
                AirframeType.NAVAL_CORSAIR -> 11.4f
                AirframeType.LAND_TITAN -> 10.4f
                AirframeType.LAND_BASTION -> 9.6f
                AirframeType.LAND_BADGER -> 8.6f
                AirframeType.LAND_VIPER -> 7.6f
                AirframeType.LAND_NOMAD -> 6.8f
                AirframeType.VTOL_OSPREY -> 8.4f
                AirframeType.STRIKE_HEX -> 7.6f
                AirframeType.RECON_QUAD -> 4.6f
            }
            val ang = snap.timeSec * 0.30f
            val liftY = if (snap.airframe.category == PlatformCategory.NAVAL_USV || snap.airframe.category == PlatformCategory.LAND_UGV) 1.55f else 0.1f
            camPos = snap.dronePos + Vec3(cos(ang) * orbitR, orbitR * 0.34f + liftY * 0.45f, sin(ang) * orbitR)
            Mat4.lookAt(mView, camPos, snap.dronePos + Vec3(0f, liftY, 0f), Vec3.UP)
        } else when (snap.cameraMode) {
            CameraMode.CHASE -> {
                val isSurface = snap.airframe.category == PlatformCategory.NAVAL_USV || snap.airframe.category == PlatformCategory.LAND_UGV
                val isJet = snap.airframe.category == PlatformCategory.FIGHTER_JET
                val yawOnly = snap.droneRot.toYawPitchRoll().x + (if (isSurface) snap.turretYawOffsetRad * 0.7f else 0f)
                val fwd = Quat.fromAxisAngle(Vec3.UP, yawOnly).rotate(Vec3.FORWARD)
                val distBack = when (snap.airframe) {
                    AirframeType.JET_RAPTOR -> 20.5f + if (snap.afterburner) 2.5f else 0f
                    AirframeType.JET_VIPER -> 19.5f + if (snap.afterburner) 2.5f else 0f
                    AirframeType.FIXED_REAPER -> 12.2f
                    AirframeType.NAVAL_CORSAIR -> 14.0f
                    AirframeType.LAND_TITAN -> 12.2f
                    AirframeType.LAND_BASTION -> 11.2f
                    AirframeType.LAND_BADGER -> 10.0f
                    AirframeType.LAND_VIPER -> 9.0f
                    AirframeType.LAND_NOMAD -> 8.2f
                    AirframeType.VTOL_OSPREY -> 10.4f
                    AirframeType.STRIKE_HEX -> 8.8f
                    AirframeType.RECON_QUAD -> 5.8f
                }
                val heightUp = when {
                    isJet -> 5.4f
                    snap.airframe == AirframeType.LAND_TITAN -> 5.2f
                    snap.airframe.category == PlatformCategory.LAND_UGV -> 4.4f
                    else -> 3.4f
                }
                val targetPos = snap.dronePos - fwd * distBack + Vec3(0f, heightUp, 0f)
                val targetLook = snap.dronePos + fwd * (if (isJet) 28f else 14f) + Vec3(0f, if (isSurface) 1.5f else -0.8f, 0f)
                val alpha = (dt * (if (isJet) 9.5f else 7.8f)).coerceIn(0f, 1f)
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
                val noseOff = if (snap.airframe.category == PlatformCategory.FIGHTER_JET) Vec3(0f, 0.85f, -3.2f) else Vec3(0f, if (snap.onSurface) 2.5f else 0.1f, -0.8f)
                camPos = snap.dronePos + camRot.rotate(noseOff) + Vec3(sx * 0.4f, sy * 0.4f, 0f)
                Mat4.lookAt(mView, camPos, camPos + camFwd * 40f, camRot.rotate(Vec3.UP))
            }
            CameraMode.PAYLOAD -> {
                val yawOnly = snap.droneRot.toYawPitchRoll().x + snap.turretYawOffsetRad
                val fwd = Quat.fromAxisAngle(Vec3.UP, yawOnly).rotate(Vec3.FORWARD)
                camPos = snap.dronePos + Vec3(0f, if (snap.onSurface) 7.5f else -0.6f, 0f)
                Mat4.lookAt(mView, camPos, snap.dronePos + fwd * 22f + Vec3(0f, -55f, 0f), fwd)
            }
        }
        Mat4.multiply(mVP, mProj, mView)
        val outBuf = if (vpToggle) vpOutA else vpOutB
        vpToggle = !vpToggle
        System.arraycopy(mVP, 0, outBuf, 0, 16)
        lastVpMatrix = outBuf
    }

    private fun drawAirportRunwayAndLights(snap: RenderSnapshot) {
        val apt = engine.world.airport
        val ay = apt.elevationY
        val side = if (apt.taxiwayOffsetX >= 0f) 1f else -1f

        // 1. Textured main runway surface (36 south -> 18 north exact UV match!)
        bindTex(2, texRunway); bindTex(3, phCityAsphaltN); bindTex(4, phCityAsphaltR)
        litShader.setInt("uTexMode", 4); litShader.setFloat("uMetallic", 0.05f); litShader.setFloat("uRoughness", 0.78f)
        litShader.setFloat("uEmissive", 0f); litShader.setVec4("uColor", 1f, 1f, 1f, 1f)
        Mat4.translateScale(mModel, Vec3(apt.cx, ay + 0.06f, apt.cz), Vec3(apt.widthM, 0.16f, apt.lengthM))
        litShader.setMat4("uModel", mModel); cubeBottomMesh.draw()

        // 2. Parallel asphalt taxiway, connecting turnoffs & hangar apron concrete slab
        val taxiX = apt.cx + apt.taxiwayOffsetX
        bindTex(2, phCityAsphaltD)
        Mat4.translateScale(mModel, Vec3(taxiX, ay + 0.04f, apt.cz), Vec3(14f, 0.12f, apt.lengthM - 16f))
        litShader.setMat4("uModel", mModel); cubeBottomMesh.draw()
        taxiTurnoffZ[0] = -apt.lengthM * 0.42f; taxiTurnoffZ[1] = 0f; taxiTurnoffZ[2] = apt.lengthM * 0.42f
        for (ti in 0..2) {
            val kz = taxiTurnoffZ[ti]
            Mat4.translateScale(mModel, Vec3((apt.cx + taxiX) * 0.5f, ay + 0.04f, apt.cz + kz), Vec3(kotlin.math.abs(apt.taxiwayOffsetX), 0.12f, 14f))
            litShader.setMat4("uModel", mModel); cubeBottomMesh.draw()
        }
        bindTex(2, phCityConcreteD)
        val apronCenterX = taxiX + side * 46f
        Mat4.translateScale(mModel, Vec3(apronCenterX, ay + 0.03f, apt.cz - 24f), Vec3(84f, 0.10f, 360f))
        litShader.setMat4("uModel", mModel); cubeBottomMesh.draw()

        // 3. Runway edge white lights, green thresholds, red stop-bars & sequential "rabbit" approach strobes!
        val edgeEm = 1.6f + snap.atmosphere.nightFactor * 2.2f
        val halfW = apt.widthM * 0.5f + 2.2f
        var z = apt.runwayNorthZ + 12f
        while (z <= apt.runwaySouthZ - 12f) {
            for (i in 0..1) {
                val sx = pairSign[i] * halfW
                Mat4.translateScale(mModel, Vec3(apt.cx + sx, ay + 0.55f, z), Vec3(0.55f, 0.55f, 0.55f))
                drawSolidPart(boulderMesh, mModel, 1f, 0.96f, 0.84f, emissive = edgeEm)
            }
            z += 48f
        }
        endZPair[0] = apt.runwaySouthZ - 1f; endZPair[1] = apt.runwayNorthZ + 1f
        for (ei in 0..1) {
            val endZ = endZPair[ei]
            val stopZ = if (endZ > apt.cz) endZ + 3.5f else endZ - 3.5f
            for (tx in -3..3) {
                Mat4.translateScale(mModel, Vec3(apt.cx + tx * 5.6f, ay + 0.52f, endZ), Vec3(0.65f, 0.5f, 0.65f))
                drawSolidPart(boulderMesh, mModel, 0.16f, 1.0f, 0.42f, emissive = 2.6f)
                Mat4.translateScale(mModel, Vec3(apt.cx + tx * 5.6f, ay + 0.48f, stopZ), Vec3(0.55f, 0.45f, 0.55f))
                drawSolidPart(boulderMesh, mModel, 1.0f, 0.16f, 0.12f, emissive = 2.2f)
            }
        }
        // Sequential running "rabbit" approach lights leading in from south to Runway 36
        val activeStrobe = ((snap.timeSec * 8f).toInt()) % 7
        for (si in 0 until 7) {
            val sz = apt.runwaySouthZ + 38f + si * 38f
            val on = (6 - si) == activeStrobe
            Mat4.translateScale(mModel, Vec3(apt.cx, ay + 1.0f, sz), Vec3(if (on) 1.8f else 0.7f, if (on) 1.8f else 0.7f, if (on) 1.8f else 0.7f))
            drawSolidPart(boulderMesh, mModel, 0.95f, 0.98f, 1f, emissive = if (on) 4.2f else 0.55f)
        }
        // 4-light PAPI visual glide-slope indicator beside Runway 36 touchdown zone
        val distToTdz = max(35f, snap.dronePos.z - (apt.runwaySouthZ - 90f))
        val approachDeg = Math.toDegrees(kotlin.math.atan2((snap.dronePos.y - ay).toDouble(), distToTdz.toDouble())).toFloat()
        val papiX = apt.cx - side * (apt.widthM * 0.5f + 7f)
        for (pi in 0 until 4) {
            val threshDeg = 2.4f + pi * 0.45f
            val isWhite = approachDeg > threshDeg
            Mat4.translateScale(mModel, Vec3(papiX - side * pi * 2.4f, ay + 0.85f, apt.runwaySouthZ - 90f), Vec3(0.95f, 0.65f, 0.95f))
            drawSolidPart(cubeMesh, mModel, if (isWhite) 1f else 1f, if (isWhite) 0.98f else 0.14f, if (isWhite) 0.90f else 0.12f, emissive = 3.2f)
        }
        // Live wind-aligned animated orange/white windsock beside Runway 36!
        val wsX = apt.cx + side * (apt.widthM * 0.5f + 12f)
        val wsZ = apt.runwaySouthZ - 140f
        Mat4.translateScale(mModel, Vec3(wsX, ay, wsZ), Vec3(0.28f, 9.5f, 0.28f))
        drawSolidPart(cylMesh, mModel, 0.72f, 0.75f, 0.78f, metal = 0.75f, rough = 0.35f)
        val wSpd = snap.windAtDrone.length()
        val windYaw = kotlin.math.atan2(snap.windAtDrone.x, snap.windAtDrone.z)
        val droop = (1.15f - wSpd * 0.065f).coerceIn(0.08f, 1.05f)
        val flutter = sin(snap.timeSec * (4f + wSpd * 0.6f)) * 0.10f
        val wsRot = Quat.fromYawPitchRoll(windYaw + flutter, droop, 0f)
        val sockBase = Vec3(wsX, ay + 9.2f, wsZ)
        for (seg in 0 until 4) {
            val isOrange = seg % 2 == 0
            val sOff = wsRot.rotate(Vec3(0f, 0f, 0.65f + seg * 0.92f))
            val r = 0.52f - seg * 0.08f
            Mat4.trs(mModel, sockBase + sOff, wsRot * Quat.fromAxisAngle(Vec3.RIGHT, 1.5707963f), Vec3(r * 2f, 0.90f, r * 2f))
            drawSolidPart(wheelMesh, mModel, if (isOrange) 0.98f else 0.95f, if (isOrange) 0.38f else 0.95f, if (isOrange) 0.10f else 0.95f, emissive = 0.08f)
        }
    }

    private fun drawSingleWorldBox(b: com.aerostrike.sim.core.world.WorldBox, snap: RenderSnapshot, dSq: Float, heroBldgDistSq: Float) {
        when (b.kind) {
            PropKind.LIGHTHOUSE -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), unitScale)
                drawPbr(mdlLighthouse, mModel, thermalHeat = 0.26f)
                val pulse = 0.7f + 0.4f * sin(snap.timeSec * 3.5f)
                Mat4.translateScale(mModel, Vec3(b.cx, b.topY - 4.2f, b.cz), Vec3(3.0f, 3.0f, 3.0f))
                drawSolidPart(boulderMesh, mModel, 1.0f, 0.90f, 0.58f, emissive = 1.35f + pulse * 0.5f)
            }
            PropKind.CONTROL_TOWER -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(1f, b.height / 34f, 1f))
                drawPbr(mdlCtrlTwr, mModel, thermalHeat = 0.28f)
                val blink = if (sin(snap.timeSec * 3.2f) > 0.2f) 2.2f else 0.2f
                Mat4.translateScale(mModel, Vec3(b.cx, b.topY + 0.6f, b.cz), Vec3(1.4f, 1.4f, 1.4f))
                drawSolidPart(boulderMesh, mModel, 1.0f, 0.22f, 0.14f, emissive = blink)
            }
            PropKind.WAREHOUSE -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3((b.halfX * 2f) / 25.87f, b.height / 11.04f, (b.halfZ * 2f) / 19f))
                drawPbr(mdlWarehouse, mModel, thermalHeat = 0.26f)
            }
            PropKind.BARRACKS -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3((b.halfX * 2f) / 27.02f, b.height / 11.99f, (b.halfZ * 2f) / 14f))
                drawPbr(mdlBarracks, mModel, thermalHeat = 0.30f)
            }
            PropKind.CHECKPOINT -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3((b.halfX * 2f) / 14f, b.height / 8.32f, (b.halfZ * 2f) / 15f))
                drawPbr(mdlCheckpt, mModel, thermalHeat = 0.28f)
            }
            PropKind.PORT_CRANE -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(1f, b.height / 34f, 1f))
                drawPbr(mdlCrane, mModel, thermalHeat = 0.24f)
            }
            PropKind.WATER_TOWER -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(1f, b.height / 22f, 1f))
                drawPbr(mdlWaterTwr, mModel, thermalHeat = 0.22f)
            }
            PropKind.GAS_STATION -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3((b.halfX * 2f) / 20.73f, b.height / 7.24f, (b.halfZ * 2f) / 18f))
                drawPbr(mdlGasStn, mModel, thermalHeat = 0.28f)
            }
            PropKind.HANGAR_DEPOT -> {
                val sx = (b.halfX * 2f) / 24.65f; val sz = (b.halfZ * 2f) / 28f
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(sx, b.height / 11.61f, sz))
                drawPbr(mdlHangar, mModel, thermalHeat = 0.30f)
            }
            PropKind.RADAR_BUNKER -> {
                val s = max(b.halfX * 2f, b.halfZ * 2f) / 16f
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(s, b.height / 7.2f, s))
                drawPbr(mdlBunker, mModel, thermalHeat = 0.28f)
            }
            PropKind.FACTORY -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3((b.halfX * 2f) / 44.46f, b.height / 21.7f, (b.halfZ * 2f) / 28f))
                drawPbr(mdlFactory, mModel, thermalHeat = 0.32f)
            }
            PropKind.REFINERY -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3((b.halfX * 2f) / 39.43f, b.height / 40.16f, (b.halfZ * 2f) / 34f))
                drawPbr(mdlRefinery, mModel, thermalHeat = 0.38f)
            }
            PropKind.STADIUM -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3((b.halfX * 2f) / 71.94f, b.height / 19.93f, (b.halfZ * 2f) / 68f))
                drawPbr(mdlStadium, mModel, thermalHeat = 0.26f)
            }
            PropKind.BLDG_MID_OFF -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
                if (dSq < heroBldgDistSq) drawPbr(mdlBldgMidOff, mModel, thermalHeat = 0.24f)
                else {
                    bindTex(2, phCityFacadeD); bindTex(3, phCityFacadeN); bindTex(4, phCityFacadeR)
                    litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 1)
                    litShader.setFloat("uMetallic", 0.55f); litShader.setFloat("uRoughness", 0.24f)
                    litShader.setVec4("uColor", 0.85f, 0.88f, 0.92f, 1f); cubeBottomMesh.draw()
                }
            }
            PropKind.BLDG_TOWNHOUSE -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
                if (dSq < heroBldgDistSq) drawPbr(mdlBldgTownhouse, mModel, thermalHeat = 0.22f)
                else {
                    bindTex(2, phBunkerD); bindTex(3, phBunkerN); bindTex(4, phBunkerR)
                    litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 2)
                    litShader.setFloat("uMetallic", 0.08f); litShader.setFloat("uRoughness", 0.78f)
                    litShader.setVec4("uColor", 0.86f, 0.82f, 0.76f, 1f); cubeBottomMesh.draw()
                }
            }
            PropKind.BUILDING_GLASS, PropKind.BUILDING_CONCRETE -> {
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
                if (dSq < heroBldgDistSq) {
                    val bldg = when (b.id % 6) {
                        0 -> mdlBldgSky; 1 -> mdlBldgOffice; 2 -> mdlBldgApt
                        3 -> mdlBldgGlassTwr; 4 -> mdlBldgModSky; else -> mdlBldgComm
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
                    litShader.setVec4("uColor", 1f, 1f, 1f, 1f); cubeBottomMesh.draw()
                }
            }
            else -> {
                bindTex(2, phBunkerD); bindTex(3, phBunkerN); bindTex(4, phBunkerR)
                Mat4.translateScale(mModel, Vec3(b.cx, b.baseY, b.cz), Vec3(b.halfX * 2f, b.height, b.halfZ * 2f))
                litShader.setMat4("uModel", mModel); litShader.setInt("uTexMode", 2)
                litShader.setFloat("uMetallic", 0.12f); litShader.setFloat("uRoughness", 0.76f)
                litShader.setVec4("uColor", 0.80f, 0.78f, 0.74f, 1f); cubeBottomMesh.draw()
                if (b.kind == PropKind.RADIO_TOWER) {
                    val blink = if (sin(snap.timeSec * 4f) > 0f) 1.8f else 0.2f
                    Mat4.translateScale(mModel, Vec3(b.cx, b.topY + 0.5f, b.cz), Vec3(1.6f, 1.6f, 1.6f))
                    drawSolidPart(boulderMesh, mModel, 1.0f, 0.18f, 0.14f, emissive = blink)
                }
            }
        }
    }

    private fun drawSingleProp(p: com.aerostrike.sim.core.world.SceneryProp, snap: RenderSnapshot, isDesert: Boolean, windSpd: Float) {
        when (p.kind) {
            PropKind.AIRLINER -> {
                Mat4.trs(mModel, Vec3(p.x, p.y, p.z), Quat.fromAxisAngle(Vec3.UP, p.rotY), Vec3(p.scale, p.scale, p.scale))
                drawPbr(mdlAirliner, mModel, thermalHeat = 0.26f)
            }
            PropKind.FIRE_TRUCK -> {
                val fRot = Quat.fromAxisAngle(Vec3.UP, p.rotY)
                Mat4.trs(mModel, Vec3(p.x, p.y, p.z), fRot, Vec3(p.scale, p.scale, p.scale))
                drawPbr(mdlFireTrk, mModel, thermalHeat = 0.28f)
                val beaconOn = sin(snap.timeSec * 8f) > 0f
                Mat4.trs(mModel, Vec3(p.x, p.y + 4.9f, p.z) + fRot.rotate(Vec3(0f, 0f, -2.1f)), fRot, Vec3(0.9f, 0.35f, 0.5f))
                drawSolidPart(boulderMesh, mModel, 1f, 0.16f, 0.12f, emissive = if (beaconOn) 2.8f else 0.2f)
            }
            PropKind.SHUTTLE_BUS -> {
                Mat4.trs(mModel, Vec3(p.x, p.y, p.z), Quat.fromAxisAngle(Vec3.UP, p.rotY), Vec3(p.scale, p.scale, p.scale))
                drawPbr(mdlShuttle, mModel, thermalHeat = 0.24f)
            }
            PropKind.WIND_TURBINE -> {
                val tRot = Quat.fromAxisAngle(Vec3.UP, p.rotY)
                Mat4.trs(mModel, Vec3(p.x, p.y, p.z), tRot, Vec3(p.scale, p.scale, p.scale))
                drawPbr(mdlTurbineTower, mModel, thermalHeat = 0.20f)
                val hubWorld = Vec3(p.x, p.y, p.z) + tRot.rotate(Vec3(0f, 30.33f * p.scale, -2.35f * p.scale))
                val bladeRot = tRot * Quat.fromAxisAngle(Vec3.FORWARD, snap.timeSec * windSpd + p.x * 0.1f)
                Mat4.trs(mModel, hubWorld, bladeRot, Vec3(p.scale, p.scale, p.scale))
                drawPbr(mdlTurbineBlades, mModel, thermalHeat = 0.18f)
            }
            PropKind.CONTAINER -> {
                Mat4.trs(mModel, Vec3(p.x, p.y, p.z), Quat.fromAxisAngle(Vec3.UP, p.rotY), Vec3(p.scale, p.scale, p.scale))
                drawPbr(mdlContainer, mModel, thermalHeat = 0.22f)
            }
            PropKind.SOLAR_PANEL -> {
                Mat4.trs(mModel, Vec3(p.x, p.y, p.z), Quat.fromAxisAngle(Vec3.UP, p.rotY), Vec3(p.scale, p.scale, p.scale))
                drawPbr(mdlSolar, mModel, thermalHeat = 0.26f)
            }
            PropKind.STREET_LAMP -> {
                val lRot = Quat.fromAxisAngle(Vec3.UP, p.rotY)
                Mat4.trs(mModel, Vec3(p.x, p.y, p.z), lRot, Vec3(p.scale, p.scale, p.scale))
                drawPbr(mdlLamp, mModel, thermalHeat = 0.18f)
                if (snap.atmosphere.nightFactor > 0.2f) {
                    for (i in 0..1) {
                        val sx = pairSign[i] * 2.2f
                        Mat4.trs(mModel, Vec3(p.x, p.y + 9.0f, p.z) + lRot.rotate(Vec3(sx, 0f, 0f)), lRot, Vec3(0.65f, 0.35f, 0.65f))
                        drawSolidPart(boulderMesh, mModel, 1.0f, 0.84f, 0.52f, emissive = 1.9f * snap.atmosphere.nightFactor)
                    }
                }
            }
            PropKind.BARRIER -> {
                Mat4.trs(mModel, Vec3(p.x, p.y, p.z), Quat.fromAxisAngle(Vec3.UP, p.rotY), Vec3(p.scale, p.scale, p.scale))
                drawPbr(mdlBarrier, mModel, thermalHeat = 0.20f)
            }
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

    private fun drawWorldBoxesAndProps(snap: RenderSnapshot) {
        val drawDistSq = (engine.settings.viewDistanceM * 1.18f).let { it * it }
        val heroBldgDistSq = 680f * 680f
        litShader.setFloat("uEmissive", 0f)
        litShader.setFloat("uThermalHeat", 0.22f)

        // Airport Runway, Taxiway, Apron, PAPI, Approach Strobes & Animated Windsock!
        drawAirportRunwayAndLights(snap)

        // Textured Military Helipads
        bindTex(2, texHelipad); bindTex(3, phBunkerN); bindTex(4, phBunkerR)
        litShader.setInt("uTexMode", 4); litShader.setFloat("uMetallic", 0.08f); litShader.setFloat("uRoughness", 0.80f)
        for (pad in engine.world.padPositions) {
            Mat4.translateScale(mModel, Vec3(pad.x, pad.y + 0.08f, pad.z), Vec3(14f, 0.25f, 14f))
            litShader.setMat4("uModel", mModel)
            litShader.setVec4("uColor", 1f, 1f, 1f, 1f)
            cubeBottomMesh.draw()
        }

        // Core handcrafted + dynamically streamed procedural buildings!
        for (b in engine.world.boxes) {
            val dx = b.cx - camPos.x; val dz = b.cz - camPos.z
            val dSq = dx * dx + dz * dz
            if (dSq <= drawDistSq) drawSingleWorldBox(b, snap, dSq, heroBldgDistSq)
        }
        val sBoxes = engine.world.chunkStreamer.activeBoxes
        for (i in sBoxes.indices) {
            val b = sBoxes[i]
            val dx = b.cx - camPos.x; val dz = b.cz - camPos.z
            val dSq = dx * dx + dz * dz
            if (dSq <= drawDistSq) drawSingleWorldBox(b, snap, dSq, heroBldgDistSq)
        }

        val propDistSq = 1100f * 1100f
        val isDesert = engine.world.biome == BiomeType.DESERT
        val windSpd = (0.4f + snap.windAtDrone.length() * 0.16f).coerceIn(0.6f, 3.2f)
        for (p in engine.world.props) {
            val dx = p.x - camPos.x; val dz = p.z - camPos.z
            if (dx * dx + dz * dz <= propDistSq) drawSingleProp(p, snap, isDesert, windSpd)
        }
        val sProps = engine.world.chunkStreamer.activeProps
        for (i in sProps.indices) {
            val p = sProps[i]
            val dx = p.x - camPos.x; val dz = p.z - camPos.z
            if (dx * dx + dz * dz <= propDistSq) drawSingleProp(p, snap, isDesert, windSpd)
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
        val night = snap.atmosphere.nightFactor
        for (u in snap.units) {
            when (u.type) {
                NpcType.AA_TURRET -> {
                    // Planted armored base + independent rotating CC0 turret head around (0.10, 1.32, 0.91)!
                    Mat4.trs(mModel, u.pos, Quat.IDENTITY, unitScale)
                    drawPbr(mdlAaBase, mModel, thermalHeat = 0.86f)
                    val headRot = Quat.fromAxisAngle(Vec3.UP, u.turretYawRad)
                    val rec = u.gunRecoil * 0.28f
                    val headPos = u.pos + Vec3(0.10f, 1.32f, 0.91f) + headRot.rotate(Vec3(0f, 0f, rec))
                    Mat4.trs(mModel, headPos, headRot, unitScale)
                    val em = if (u.isLocking || u.isEngaging) 0.35f else 0f
                    drawPbr(mdlAaHead, mModel, thermalHeat = 0.96f, emissive = em, tintR = if (u.isEngaging) 1.25f else 1f)
                }
                NpcType.RADAR_SITE -> {
                    Mat4.trs(mModel, u.pos, Quat.fromAxisAngle(Vec3.UP, u.turretYawRad), unitScale)
                    drawPbr(mdlRadar, mModel, thermalHeat = 0.90f)
                }
                NpcType.CONVOY_TRUCK -> {
                    val base = u.pos - Vec3(0f, 1.2f, 0f)
                    val rot = Quat.fromAxisAngle(Vec3.UP, u.yawRad)
                    Mat4.trs(mModel, base, rot, unitScale)
                    drawPbr(mdlTruck, mModel, thermalHeat = 0.86f)
                    drawVehicleLights(base, rot, 0.88f, -3.52f, 3.52f, 1.15f, 1.0f, night, false)
                }
                NpcType.ENEMY_TANK -> {
                    val base = u.pos - Vec3(0f, 1.2f, 0f)
                    val hullRot = Quat.fromAxisAngle(Vec3.UP, u.yawRad)
                    Mat4.trs(mModel, base, hullRot, unitScale)
                    drawPbr(mdlMbtHull, mModel, thermalHeat = 0.92f)
                    val turRot = Quat.fromAxisAngle(Vec3.UP, u.turretYawRad)
                    val turPos = base + hullRot.rotate(Vec3(-0.02f, 2.82f, -0.42f)) + turRot.rotate(Vec3(0f, 0f, u.gunRecoil * 0.42f))
                    Mat4.trs(mModel, turPos, turRot, unitScale)
                    drawPbr(mdlMbtTurret, mModel, thermalHeat = 0.96f, emissive = if (u.isEngaging) 0.25f else 0f)
                }
                NpcType.PATROL_BOAT -> {
                    val base = u.pos - Vec3(0f, 0.9f, 0f)
                    val rot = Quat.fromYawPitchRoll(u.yawRad, u.pitchRad, 0f)
                    Mat4.trs(mModel, base, rot, unitScale)
                    drawPbr(mdlWarship, mModel, thermalHeat = 0.90f)
                    val rRot = rot * Quat.fromAxisAngle(Vec3.UP, snap.timeSec * 3.8f + u.id)
                    Mat4.trs(mModel, base + rot.rotate(Vec3(0f, 6.8f, -0.4f)), rRot, Vec3(3.4f, 0.24f, 0.36f))
                    drawSolidPart(cubeMesh, mModel, 0.85f, 0.88f, 0.92f)
                }
                NpcType.INTERCEPT_DRONE -> {
                    val rot = Quat.fromAxisAngle(Vec3.UP, u.yawRad)
                    Mat4.trs(mModel, u.pos, rot, unitScale)
                    drawPbr(mdlStealth, mModel, thermalHeat = 0.96f, emissive = 0.08f)
                    drawAfterburnerNozzles(u.pos, rot, 0.73f, -0.32f, 5.15f, 0.72f, false, snap.timeSec)
                }
                NpcType.FIGHTER_JET -> {
                    val rot = Quat.fromYawPitchRoll(u.yawRad, u.pitchRad, u.rollRad)
                    Mat4.trs(mModel, u.pos, rot, unitScale)
                    val asset = if (u.faction == Faction.PLAYER) mdlFighter else mdlStealth
                    drawPbr(asset, mModel, thermalHeat = 0.98f)
                    val isFgt = u.faction == Faction.PLAYER
                    drawAfterburnerNozzles(
                        u.pos, rot,
                        if (isFgt) 0.50f else 0.73f,
                        if (isFgt) -0.38f else -0.32f,
                        if (isFgt) 4.92f else 5.15f,
                        if (u.afterburnerOn) 1.0f else 0.72f,
                        u.afterburnerOn,
                        snap.timeSec + u.id
                    )
                }
                NpcType.WINGMAN -> {
                    val rot = Quat.fromYawPitchRoll(u.yawRad, u.pitchRad, u.rollRad)
                    Mat4.trs(mModel, u.pos, rot, unitScale)
                    drawPbr(mdlFighter, mModel, thermalHeat = 0.82f)
                    drawAfterburnerNozzles(u.pos, rot, 0.50f, -0.38f, 4.92f, 0.68f, false, snap.timeSec)
                }
                NpcType.TARGET_BUOY -> {
                    Mat4.translateScale(mModel, u.pos, Vec3(5.6f, 3.2f, 5.6f))
                    drawSolidPart(cylMesh, mModel, 0.98f, 0.42f, 0.12f, emissive = 0.85f + 0.35f * sin(snap.timeSec * 4.2f + u.id))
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

    private fun drawFighterJetDetails(snap: RenderSnapshot, isRaptor: Boolean) {
        val pos = snap.dronePos; val rot = snap.droneRot
        val nozX = if (isRaptor) 0.73f else 0.50f
        val nozY = if (isRaptor) -0.32f else -0.38f
        val nozZ = if (isRaptor) 5.15f else 4.92f

        // 1. Twin pulsing afterburner plumes + Mach shock diamonds recessed right inside real nozzles
        drawAfterburnerNozzles(pos, rot, nozX, nozY, nozZ, snap.engineSpool, snap.afterburner, snap.timeSec)

        // 2. Clean retracting tricycle landing gear (retracted flush in flight, only visible on runway/low approach!)
        if (snap.gearDeploy > 0.08f) {
            val ext = snap.gearDeploy
            val strutLen = 1.45f * ext
            val wheelY = -0.88f - strutLen * 0.78f
            val noseZ = if (isRaptor) -3.05f else -2.95f
            val mainZ = if (isRaptor) 1.10f else 1.25f
            val mainX = if (isRaptor) 1.48f else 1.28f
            val noseP = pos + rot.rotate(Vec3(0f, -0.78f - strutLen * 0.36f, noseZ))
            Mat4.trs(mModel, noseP, rot, Vec3(0.14f, strutLen, 0.14f))
            drawSolidPart(cylMesh, mModel, 0.72f, 0.75f, 0.78f, metal = 0.85f, rough = 0.28f)
            Mat4.trs(mModel, pos + rot.rotate(Vec3(0f, wheelY, noseZ)), rot * Quat.fromAxisAngle(axisZ, 1.5707963f), Vec3(0.62f * ext, 0.20f, 0.62f * ext))
            drawSolidPart(wheelMesh, mModel, 0.12f, 0.12f, 0.13f, metal = 0.15f, rough = 0.78f)
            for (i in 0..1) {
                val sx = pairSign[i] * mainX
                val mp = pos + rot.rotate(Vec3(sx, -0.74f - strutLen * 0.36f, mainZ))
                Mat4.trs(mModel, mp, rot, Vec3(0.17f, strutLen, 0.17f))
                drawSolidPart(cylMesh, mModel, 0.72f, 0.75f, 0.78f, metal = 0.85f, rough = 0.28f)
                Mat4.trs(mModel, pos + rot.rotate(Vec3(sx, wheelY, mainZ)), rot * Quat.fromAxisAngle(axisZ, 1.5707963f), Vec3(0.76f * ext, 0.26f, 0.76f * ext))
                drawSolidPart(wheelMesh, mModel, 0.12f, 0.12f, 0.13f, metal = 0.15f, rough = 0.78f)
            }
        }

        // 3. Flush wingtip nav strobes (red port / green starboard) aligned to exact measured wingtip coordinates
        val tipX = if (isRaptor) 5.59f else 4.26f
        val tipY = if (isRaptor) -0.64f else -0.39f
        val tipZ = if (isRaptor) 3.34f else 3.14f
        val blink = sin(snap.timeSec * 8f) > 0.65f
        Mat4.trs(mModel, pos + rot.rotate(Vec3(-tipX, tipY, tipZ)), rot, Vec3(0.18f, 0.18f, 0.18f))
        drawSolidPart(boulderMesh, mModel, 1f, 0.14f, 0.12f, emissive = if (blink) 3.2f else 0.9f)
        Mat4.trs(mModel, pos + rot.rotate(Vec3(tipX, tipY, tipZ)), rot, Vec3(0.18f, 0.18f, 0.18f))
        drawSolidPart(boulderMesh, mModel, 0.14f, 1f, 0.28f, emissive = if (blink) 3.2f else 0.9f)

        // 4. Prandtl-Glauert transonic vapor cone skirt at high speed!
        if (snap.machRatio > 0.56f && !snap.onSurface) {
            val strength = ((snap.machRatio - 0.56f) / 0.16f).coerceIn(0f, 1f)
            GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            Mat4.trs(mModel, pos + rot.rotate(Vec3(0f, 0.1f, 0.65f)), rot * Quat.fromAxisAngle(Vec3.RIGHT, 1.5707963f), Vec3(4.8f + strength * 2.2f, 2.2f, 4.8f + strength * 2.2f))
            drawSolidPart(gateMesh, mModel, 0.92f, 0.96f, 1.0f, a = 0.22f * strength, emissive = 0.55f)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    private fun drawPlayerPlatform(snap: RenderSnapshot) {
        val pos = snap.dronePos
        val rot = snap.droneRot
        val night = snap.atmosphere.nightFactor
        val spin = snap.rotorSpinRad
        Mat4.trs(mModel, pos, rot, unitScale)
        drawPbr(playerPbrAsset(snap.airframe), mModel, thermalHeat = 0.88f)

        when (snap.airframe) {
            AirframeType.RECON_QUAD -> {
                for (idx in 0..3) {
                    val hubLocal = quadPropOff[idx]
                    val dir = quadPropDir[idx]
                    val asset = when (idx) {
                        0 -> mdlQuadPropFL; 1 -> mdlQuadPropFR; 2 -> mdlQuadPropRL; else -> mdlQuadPropRR
                    }
                    val hp = pos + rot.rotate(hubLocal)
                    Mat4.trs(mModel, hp, rot * Quat.fromAxisAngle(Vec3.UP, spin * dir), unitScale)
                    drawPbr(asset, mModel, thermalHeat = 0.65f)
                    val isFront = hubLocal.z < 0f
                    Mat4.trs(mModel, hp - rot.rotate(Vec3(0f, 0.14f, 0f)), rot, Vec3(0.08f, 0.06f, 0.08f))
                    drawSolidPart(boulderMesh, mModel, if (isFront) (if (hubLocal.x < 0f) 1f else 0.18f) else 1f, if (isFront) (if (hubLocal.x < 0f) 0.18f else 1f) else 1f, if (isFront) 0.18f else 1f, emissive = if (sin(snap.timeSec * 8f + idx) > -0.2f) 2.2f else 0.2f)
                }
            }
            AirframeType.STRIKE_HEX -> {
                // Clean symmetrical 4-blade matte-charcoal tactical main rotor + yellow warning tips!
                val mainHub = pos + rot.rotate(Vec3(0.02f, 1.00f, -0.35f))
                drawTacticalMainRotor(mainHub, rot, 2.75f, spin)
                // Clean subtle spinning blur disc flush on the sculpted tail rotor hub
                val tailHub = pos + rot.rotate(Vec3(0.24f, 0.30f, 2.38f))
                val tailPlane = rot * Quat.fromAxisAngle(axisZ, 1.5707963f)
                GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                Mat4.trs(mModel, tailHub, tailPlane, Vec3(0.92f, 0.014f, 0.92f))
                drawSolidPart(wheelMesh, mModel, 0.68f, 0.72f, 0.76f, a = 0.22f, emissive = 0.04f)
                GLES30.glDisable(GLES30.GL_BLEND)
            }
            AirframeType.VTOL_OSPREY -> {
                // Real sculpted red-tipped 4-blade black proprotors spinning cleanly flat in-plane!
                val lHub = pos + rot.rotate(Vec3(-1.767f, 0.72f, -1.500f))
                val rHub = pos + rot.rotate(Vec3( 1.775f, 0.72f, -1.503f))
                val tiltVisual = (snap.nacelleTiltDeg / 90f) * 0.28f // subtle forward pitch accent preserving nacelle seal
                val nacL = rot * Quat.fromAxisAngle(Vec3.RIGHT, -tiltVisual)
                val nacR = rot * Quat.fromAxisAngle(Vec3.RIGHT, -tiltVisual)
                Mat4.trs(mModel, lHub, nacL * Quat.fromAxisAngle(Vec3.UP, spin), unitScale)
                drawPbr(mdlVtolRotorL, mModel, thermalHeat = 0.68f)
                Mat4.trs(mModel, rHub, nacR * Quat.fromAxisAngle(Vec3.UP, -spin), unitScale)
                drawPbr(mdlVtolRotorR, mModel, thermalHeat = 0.68f)
                GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                vtolHubTmp[0] = lHub; vtolHubTmp[1] = rHub
                for (hi in 0..1) {
                    Mat4.trs(mModel, vtolHubTmp[hi], nacL, Vec3(2.85f, 0.012f, 2.85f))
                    drawSolidPart(wheelMesh, mModel, 0.80f, 0.84f, 0.88f, a = 0.13f, emissive = 0.04f)
                }
                GLES30.glDisable(GLES30.GL_BLEND)
            }
            AirframeType.FIXED_REAPER -> {
                // Real sculpted 4-blade pusher propeller spinning cleanly behind the V-tail!
                val propHub = pos + rot.rotate(Vec3(0f, 0.06f, 2.98f))
                Mat4.trs(mModel, propHub, rot * Quat.fromAxisAngle(Vec3.FORWARD, spin * 1.6f), unitScale)
                drawPbr(mdlFixedWingProp, mModel, thermalHeat = 0.72f)
                val jetLen = 0.55f + snap.engineSpool * 1.4f
                GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
                Mat4.trs(mModel, pos + rot.rotate(Vec3(0f, 0.06f, 3.12f + jetLen * 0.45f)), rot, Vec3(0.32f, 0.32f, jetLen))
                drawSolidPart(boulderMesh, mModel, 0.45f, 0.78f, 1.0f, a = 0.45f, emissive = 1.4f * snap.engineSpool)
                GLES30.glDisable(GLES30.GL_BLEND)
                val blink = sin(snap.timeSec * 9f) > 0.6f
                Mat4.trs(mModel, pos + rot.rotate(Vec3(-3.75f, 0f, 0.2f)), rot, Vec3(0.16f, 0.16f, 0.16f))
                drawSolidPart(boulderMesh, mModel, 1f, 0.16f, 0.14f, emissive = if (blink) 2.5f else 0.7f)
                Mat4.trs(mModel, pos + rot.rotate(Vec3(3.75f, 0f, 0.2f)), rot, Vec3(0.16f, 0.16f, 0.16f))
                drawSolidPart(boulderMesh, mModel, 0.18f, 1f, 0.25f, emissive = if (blink) 2.5f else 0.7f)
            }
            AirframeType.JET_RAPTOR -> drawFighterJetDetails(snap, isRaptor = true)
            AirframeType.JET_VIPER -> drawFighterJetDetails(snap, isRaptor = false)
            AirframeType.NAVAL_CORSAIR -> {
                // Pedestal & spinning marine radar bar mounted cleanly ABOVE the cabin roof (y = 3.79)
                Mat4.trs(mModel, pos + rot.rotate(Vec3(0f, 3.78f, -0.05f)), rot, Vec3(0.22f, 0.24f, 0.22f))
                drawSolidPart(cylMesh, mModel, 0.80f, 0.82f, 0.85f, metal = 0.7f, rough = 0.35f)
                val rRot = rot * Quat.fromAxisAngle(Vec3.UP, snap.timeSec * 4.2f)
                Mat4.trs(mModel, pos + rot.rotate(Vec3(0f, 3.96f, -0.05f)), rRot, Vec3(1.85f, 0.13f, 0.22f))
                drawSolidPart(cubeMesh, mModel, 0.88f, 0.90f, 0.92f)
                drawMiniRwsTurret(pos, rot, 0f, 1.92f, -2.95f, snap.turretYawOffsetRad, snap.gunRecoil, snap.muzzleFlash, scale = 0.22f)
                Mat4.trs(mModel, pos + rot.rotate(Vec3(-1.35f, 1.85f, -0.9f)), rot, Vec3(0.15f, 0.15f, 0.15f))
                drawSolidPart(boulderMesh, mModel, 1f, 0.15f, 0.15f, emissive = 1.6f)
                Mat4.trs(mModel, pos + rot.rotate(Vec3(1.35f, 1.85f, -0.9f)), rot, Vec3(0.15f, 0.15f, 0.15f))
                drawSolidPart(boulderMesh, mModel, 0.15f, 1f, 0.25f, emissive = 1.6f)
            }
            AirframeType.LAND_BADGER -> {
                // 8 real split PBR olive APC tires with Ackermann 4-wheel steering!
                val steer = -snap.steeringAngle * 0.42f
                for (i in 0 until 4) {
                    val sAng = if (i == 0) steer else if (i == 1) steer * 0.52f else 0f
                    drawA3mWheel(mdlLandWheels[i * 2], pos, rot, -1.10f, 0.48f, apcAxleZ[i], snap.wheelSpinRad, sAng)
                    drawA3mWheel(mdlLandWheels[i * 2 + 1], pos, rot, 1.10f, 0.48f, apcAxleZ[i], snap.wheelSpinRad, sAng)
                }
                drawVehicleLights(pos, rot, 0.92f, -2.92f, 2.92f, 1.15f, 1.25f, night, snap.braking)
            }
            AirframeType.LAND_TITAN -> {
                // Real sculpted tank treads + rotating MBT turret + cannon recoil flash (zero goofy car rims!)
                val turRot = rot * Quat.fromAxisAngle(Vec3.UP, snap.turretYawOffsetRad)
                val rec = snap.gunRecoil * 0.48f
                val turPos = pos + rot.rotate(Vec3(-0.02f, 2.82f, -0.42f)) + turRot.rotate(Vec3(0f, 0f, rec))
                Mat4.trs(mModel, turPos, turRot, unitScale)
                drawPbr(mdlMbtTurret, mModel, thermalHeat = 0.94f)
                if (snap.muzzleFlash > 0.08f) {
                    val mf = snap.muzzleFlash
                    GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
                    Mat4.trs(mModel, turPos + turRot.rotate(Vec3(0f, 0.52f, -3.1f + rec)), turRot, Vec3(0.95f * mf, 0.95f * mf, 1.8f * mf))
                    drawSolidPart(boulderMesh, mModel, 1f, 0.85f, 0.35f, a = 0.92f, emissive = 3.0f)
                    GLES30.glDisable(GLES30.GL_BLEND)
                }
                drawVehicleLights(pos, rot, 1.15f, -3.38f, 3.38f, 1.55f, 1.48f, night, snap.braking)
            }
            AirframeType.LAND_VIPER -> {
                // 4 real split PBR sandy JLTV tires + real rotating sculpted tan roof MG!
                val steer = -snap.steeringAngle * 0.48f
                drawA3mWheel(mdlJltvWheels[0], pos, rot, -0.96f, 0.50f, -1.51f, snap.wheelSpinRad, steer)
                drawA3mWheel(mdlJltvWheels[1], pos, rot,  0.96f, 0.50f, -1.51f, snap.wheelSpinRad, steer)
                drawA3mWheel(mdlJltvWheels[2], pos, rot, -0.96f, 0.50f,  1.38f, snap.wheelSpinRad, 0f)
                drawA3mWheel(mdlJltvWheels[3], pos, rot,  0.96f, 0.50f,  1.38f, snap.wheelSpinRad, 0f)
                val turRot = rot * Quat.fromAxisAngle(Vec3.UP, snap.turretYawOffsetRad)
                val rec = snap.gunRecoil * 0.22f
                val turPos = pos + rot.rotate(Vec3(0f, 2.18f, -0.05f)) + turRot.rotate(Vec3(0f, 0f, rec))
                Mat4.trs(mModel, turPos, turRot, unitScale)
                drawPbr(mdlJltvTurret, mModel, thermalHeat = 0.88f)
                if (snap.muzzleFlash > 0.08f) {
                    val mf = snap.muzzleFlash
                    GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
                    Mat4.trs(mModel, turPos + turRot.rotate(Vec3(0f, 0.36f, -1.15f + rec)), turRot, Vec3(0.32f * mf, 0.32f * mf, 0.72f * mf))
                    drawSolidPart(boulderMesh, mModel, 1f, 0.84f, 0.35f, a = 0.90f, emissive = 2.6f)
                    GLES30.glDisable(GLES30.GL_BLEND)
                }
                drawVehicleLights(pos, rot, 0.88f, -2.52f, 2.52f, 1.05f, 1.18f, night, snap.braking)
            }
            AirframeType.LAND_BASTION -> {
                // 4 detached-island real PBR armored SUV tires + gunmetal mini-RWS turret bolted flush on roof!
                val steer = -snap.steeringAngle * 0.44f
                drawA3mWheel(mdlMrapWheels[0], pos, rot, -1.480f, 0.694f, -1.681f, snap.wheelSpinRad, steer)
                drawA3mWheel(mdlMrapWheels[1], pos, rot,  1.488f, 0.694f, -1.677f, snap.wheelSpinRad, steer)
                drawA3mWheel(mdlMrapWheels[2], pos, rot, -1.481f, 0.693f,  1.929f, snap.wheelSpinRad, 0f)
                drawA3mWheel(mdlMrapWheels[3], pos, rot,  1.486f, 0.693f,  1.929f, snap.wheelSpinRad, 0f)
                drawMiniRwsTurret(pos, rot, 0f, 3.44f, -0.15f, snap.turretYawOffsetRad, snap.gunRecoil, snap.muzzleFlash, scale = 0.22f)
                drawVehicleLights(pos, rot, 1.25f, -3.22f, 3.22f, 1.48f, 1.55f, night, snap.braking, strobeBar = true, timeSec = snap.timeSec)
            }
            AirframeType.LAND_NOMAD -> {
                // 4 real split PBR dusty dune-buggy tires + gunmetal mini-RWS turret bolted flush on roll-cage!
                val steer = -snap.steeringAngle * 0.56f
                drawA3mWheel(mdlBuggyWheels[0], pos, rot, -1.050f, 0.634f, -1.647f, snap.wheelSpinRad, steer)
                drawA3mWheel(mdlBuggyWheels[1], pos, rot,  1.049f, 0.633f, -1.644f, snap.wheelSpinRad, steer)
                drawA3mWheel(mdlBuggyWheels[2], pos, rot, -1.157f, 0.605f,  1.589f, snap.wheelSpinRad, 0f)
                drawA3mWheel(mdlBuggyWheels[3], pos, rot,  1.154f, 0.607f,  1.596f, snap.wheelSpinRad, 0f)
                drawMiniRwsTurret(pos, rot, 0f, 1.92f, 0.35f, snap.turretYawOffsetRad, snap.gunRecoil, snap.muzzleFlash, scale = 0.18f)
                drawVehicleLights(pos, rot, 0.72f, -2.18f, 2.18f, 0.96f, 0.98f, night, snap.braking)
            }
        }
        litShader.setFloat("uEmissive", 0f)
    }

    private fun spawnFlareDecoys(origin: Vec3, density: Float) {
        val count = (12 * density).toInt().coerceAtLeast(6)
        for (i in 0 until count) {
            val a = rng.nextFloat() * 6.283f
            val spd = 6f + rng.nextFloat() * 14f
            spawnParticle(1, origin.x, origin.y, origin.z, cos(a) * spd, -2f - rng.nextFloat() * 4f, sin(a) * spd, 1f, 0.92f, 0.62f, 1f, 3.2f, 0.4f, 1.4f, 9f)
            spawnParticle(0, origin.x, origin.y, origin.z, cos(a) * spd * 0.7f, 0.5f, sin(a) * spd * 0.7f, 0.92f, 0.92f, 0.90f, 0.55f, 2.2f, 4.5f, 1.8f, -0.8f)
        }
    }

    private fun spawnPlatformTrails(snap: RenderSnapshot) {
        if (snap.crashed || engine.hangarPreview) return
        val density = engine.settings.particleDensity
        val rot = snap.droneRot; val pos = snap.dronePos
        when (snap.airframe.category) {
            PlatformCategory.FIXED_WING -> {
                if (snap.speedMs > 28f && rng.nextFloat() < 0.72f * density) {
                    for (i in 0..1) {
                        val tip = pos + rot.rotate(Vec3(pairSign[i] * 3.65f, 0.15f, 0.25f))
                        spawnParticle(0, tip.x, tip.y, tip.z, 0f, 0.15f, 0f, 0.92f, 0.95f, 1f, 0.24f, 0.85f, 1.6f, 0.85f, 0f)
                    }
                }
                if (snap.engineSpool > 0.55f && rng.nextFloat() < 0.6f * density) {
                    val exh = pos + rot.rotate(Vec3(0f, 0.05f, 3.1f))
                    spawnParticle(1, exh.x, exh.y, exh.z, (rng.nextFloat()-0.5f)*0.6f, (rng.nextFloat()-0.5f)*0.6f, (rng.nextFloat()-0.5f)*0.6f, 1f, 0.68f, 0.32f, 0.52f, 0.8f, 1.2f, 0.18f, 0f)
                }
            }
            PlatformCategory.FIGHTER_JET -> {
                val isRaptor = snap.airframe == AirframeType.JET_RAPTOR
                val tipX = if (isRaptor) 5.59f else 4.26f
                val tipY = if (isRaptor) -0.64f else -0.39f
                val tipZ = if (isRaptor) 3.34f else 3.14f
                // Wingtip contrails & LEX vortex ribbons on high-G turns / high speed!
                if ((snap.speedMs > 46f || kotlin.math.abs(snap.gLoad) > 2.0f) && rng.nextFloat() < 0.92f * density) {
                    for (i in 0..1) {
                        val tip = pos + rot.rotate(Vec3(pairSign[i] * tipX, tipY, tipZ))
                        spawnParticle(0, tip.x, tip.y, tip.z, 0f, 0.08f, 0f, 0.96f, 0.98f, 1f, 0.32f + (kotlin.math.abs(snap.gLoad) * 0.05f).coerceAtMost(0.35f), 0.95f, 2.2f, 1.55f, 0f)
                    }
                }
                if (snap.afterburner && rng.nextFloat() < 0.9f * density) {
                    val nozX = if (isRaptor) 0.73f else 0.50f
                    val nozY = if (isRaptor) -0.32f else -0.38f
                    val nozZ = if (isRaptor) 5.15f else 4.92f
                    for (i in 0..1) {
                        val e = pos + rot.rotate(Vec3(pairSign[i] * nozX, nozY, nozZ))
                        spawnParticle(1, e.x, e.y, e.z, (rng.nextFloat()-0.5f)*1.2f, (rng.nextFloat()-0.5f)*1.2f, (rng.nextFloat()-0.5f)*1.2f, 1f, 0.64f, 0.24f, 0.72f, 1.4f, 2.8f, 0.22f, 0f)
                    }
                }
            }
            PlatformCategory.NAVAL_USV -> {
                if (snap.speedMs > 2.5f && rng.nextFloat() < 0.85f * density) {
                    val stern = pos + rot.rotate(Vec3(0f, 0.35f, 3.8f))
                    spawnParticle(0, stern.x, stern.y, stern.z, (rng.nextFloat()-0.5f)*1.8f, 0.6f, (rng.nextFloat()-0.5f)*1.8f, 0.88f, 0.94f, 0.98f, 0.45f, 2.8f, 4.2f, 1.6f, 0.5f)
                    for (i in 0..1) {
                        val sx = pairSign[i] * 1.35f
                        val bow = pos + rot.rotate(Vec3(sx, 0.40f, -2.8f))
                        spawnParticle(0, bow.x, bow.y, bow.z, sx*1.5f, 1.4f + rng.nextFloat(), 0f, 0.92f, 0.96f, 1f, 0.42f, 1.8f, 2.4f, 0.7f, 4f)
                    }
                }
            }
            PlatformCategory.LAND_UGV -> {
                if (snap.speedMs > 1.8f && rng.nextFloat() < 0.78f * density) {
                    val dc = if (engine.world.biome == BiomeType.DESERT) Vec3(0.84f, 0.68f, 0.46f) else Vec3(0.55f, 0.52f, 0.48f)
                    for (i in 0..1) {
                        val rear = pos + rot.rotate(Vec3(pairSign[i] * 1.2f, 0.35f, 2.4f))
                        spawnParticle(0, rear.x, rear.y, rear.z, (rng.nextFloat()-0.5f)*1.2f, 1.1f + rng.nextFloat(), (rng.nextFloat()-0.5f)*1.2f, dc.x, dc.y, dc.z, 0.42f, 1.7f, 2.8f, 1.2f, 0.2f)
                    }
                }
            }
            else -> {}
        }
        // Player damage smoke plume when below 45% HP!
        if (snap.healthPct < 45f && rng.nextFloat() < 0.72f * density) {
            spawnParticle(0, pos.x, pos.y + 0.6f, pos.z, (rng.nextFloat()-0.5f)*1.6f, 2.2f + rng.nextFloat(), (rng.nextFloat()-0.5f)*1.6f, 0.22f, 0.20f, 0.20f, 0.62f, 2.4f, 5.2f, 1.9f, -1.2f)
        }
        // NPC jet contrails, defensive flares, truck dust, boat wakes & damage smoke plumes!
        for (u in snap.units) {
            val dx = u.pos.x - camPos.x; val dz = u.pos.z - camPos.z
            if (dx * dx + dz * dz > 1100f * 1100f) continue
            if (u.hpRatio < 0.45f && rng.nextFloat() < 0.28f * density) {
                spawnParticle(0, u.pos.x, u.pos.y + 1.8f, u.pos.z, (rng.nextFloat()-0.5f)*1.4f, 2.8f, (rng.nextFloat()-0.5f)*1.4f, 0.20f, 0.19f, 0.18f, 0.58f, 2.8f, 6.0f, 2.2f, -1.0f)
            }
            when (u.type) {
                NpcType.FIGHTER_JET, NpcType.WINGMAN -> {
                    val rotU = Quat.fromYawPitchRoll(u.yawRad, u.pitchRad, u.rollRad)
                    if (rng.nextFloat() < 0.65f * density) {
                        for (i in 0..1) {
                            val tip = u.pos + rotU.rotate(Vec3(pairSign[i] * 4.2f, -0.4f, 2.6f))
                            spawnParticle(0, tip.x, tip.y, tip.z, 0f, 0f, 0f, 0.94f, 0.96f, 1f, 0.24f, 1.1f, 2.6f, 2.1f, 0f)
                        }
                    }
                    if (u.flareActive && rng.nextFloat() < 0.35f * density) {
                        spawnParticle(1, u.pos.x, u.pos.y, u.pos.z, (rng.nextFloat()-0.5f)*14f, -3f, (rng.nextFloat()-0.5f)*14f, 1f, 0.90f, 0.58f, 0.95f, 3.0f, 0.5f, 1.1f, 8f)
                    }
                }
                NpcType.CONVOY_TRUCK, NpcType.ENEMY_TANK -> {
                    if (rng.nextFloat() < 0.25f * density) {
                        spawnParticle(0, u.pos.x, u.pos.y - 0.6f, u.pos.z, (rng.nextFloat()-0.5f)*1.2f, 0.8f, (rng.nextFloat()-0.5f)*1.2f, 0.72f, 0.64f, 0.50f, 0.30f, 1.8f, 3.4f, 1.1f, 0f)
                    }
                }
                NpcType.PATROL_BOAT -> {
                    if (rng.nextFloat() < 0.32f * density) {
                        spawnParticle(0, u.pos.x, u.pos.y + 0.1f, u.pos.z, (rng.nextFloat()-0.5f)*1.5f, 0.6f, (rng.nextFloat()-0.5f)*1.5f, 0.90f, 0.95f, 1f, 0.36f, 3.0f, 4.8f, 1.4f, 0.4f)
                    }
                }
                else -> {}
            }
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
        while (true) {
            val fl = engine.pendingFlares.poll() ?: break
            spawnFlareDecoys(fl, density)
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
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT16, w, h)
        }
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
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE && size > 512) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            initShadowFbo(512)
            return
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun wrap(v: Float, half: Float): Float {
        val span = half * 2f
        var r = (v + half) % span
        if (r < 0f) r += span
        return r - half
    }
}
