package com.aerostrike.sim.core.engine

import com.aerostrike.sim.core.ai.AiSystem
import com.aerostrike.sim.core.ai.AiThreatStatus
import com.aerostrike.sim.core.ai.NpcType
import com.aerostrike.sim.core.ai.NpcUnit
import com.aerostrike.sim.core.combat.BallisticsSystem
import com.aerostrike.sim.core.combat.CcipSolution
import com.aerostrike.sim.core.combat.ExplosionEvent
import com.aerostrike.sim.core.combat.Faction
import com.aerostrike.sim.core.combat.ImpactEvent
import com.aerostrike.sim.core.math.Quat
import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.modes.DebriefResult
import com.aerostrike.sim.core.modes.FlightGate
import com.aerostrike.sim.core.modes.MissionCatalog
import com.aerostrike.sim.core.modes.MissionSpec
import com.aerostrike.sim.core.modes.ObjectiveKind
import com.aerostrike.sim.core.physics.DronePhysics
import com.aerostrike.sim.core.physics.PilotInput
import com.aerostrike.sim.core.settings.AirframeType
import com.aerostrike.sim.core.settings.BiomeType
import com.aerostrike.sim.core.settings.BombType
import com.aerostrike.sim.core.settings.CameraMode
import com.aerostrike.sim.core.settings.FlightMode
import com.aerostrike.sim.core.settings.GraphicsPreset
import com.aerostrike.sim.core.settings.OpticsMode
import com.aerostrike.sim.core.settings.PlatformCategory
import com.aerostrike.sim.core.settings.SimSettings
import com.aerostrike.sim.core.settings.TimeOfDayPreset
import com.aerostrike.sim.core.settings.WeatherType
import com.aerostrike.sim.core.world.AtmosphereSolver
import com.aerostrike.sim.core.world.AtmosphereState
import com.aerostrike.sim.core.world.BiomeWorld
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

sealed interface AudioEvent {
    data object GunFire : AudioEvent
    data object CannonBlast : AudioEvent
    data object BombDrop : AudioEvent
    data class Explosion(val distM: Float, val isWater: Boolean, val isSmoke: Boolean) : AudioEvent
    data class Thunder(val delaySec: Float, val strength: Float) : AudioEvent
    data object HitConfirm : AudioEvent
    data object KillConfirm : AudioEvent
    data object GatePass : AudioEvent
    data class ArmToggle(val armed: Boolean = true) : AudioEvent
    data object TakeoffCleared : AudioEvent
    data object FlareDeploy : AudioEvent
    data object CrashImpact : AudioEvent
    data object MissionComplete : AudioEvent
    data object MissionFailed : AudioEvent
}

sealed interface HapticEvent {
    data object GunTick : HapticEvent
    data object CannonKick : HapticEvent
    data object BombRelease : HapticEvent
    data class ExplosionRumble(val intensity: Float) : HapticEvent
    data object HitImpact : HapticEvent
    data object ArmDoubleClick : HapticEvent
    data object KillPulse : HapticEvent
}

data class UnitSnapshot(
    val id: Int,
    val type: NpcType,
    val faction: Faction,
    val pos: Vec3,
    val yawRad: Float,
    val pitchRad: Float,
    val turretYawRad: Float,
    val hpRatio: Float,
    val isLocking: Boolean,
    val isEngaging: Boolean,
    val isObjective: Boolean,
    val wheelSpinRad: Float = 0f,
    val gunRecoil: Float = 0f,
    val rollRad: Float = 0f,
    val afterburnerOn: Boolean = false,
    val flareActive: Boolean = false
)

data class ProjectileSnapshot(val pos: Vec3, val prevPos: Vec3, val isEnemy: Boolean)
data class BombSnapshot(val pos: Vec3, val vel: Vec3, val type: BombType, val isSub: Boolean)

data class RenderSnapshot(
    val timeSec: Float,
    val airframe: AirframeType,
    val dronePos: Vec3,
    val droneVel: Vec3,
    val droneRot: Quat,
    val rotorRpm: FloatArray,
    val gimbalPitchDeg: Float,
    val aglM: Float,
    val groundEffectActive: Boolean,
    val crashed: Boolean,
    val headingDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float,
    val speedMs: Float,
    val climbRateMs: Float,
    val healthPct: Float,
    val batteryPct: Float,
    val ammo: Int,
    val maxAmmo: Int,
    val bombs: Int,
    val maxBombs: Int,
    val bombType: BombType,
    val gunHeat: Float,
    val gunOverheated: Boolean,
    val weaponsArmed: Boolean,
    val flightMode: FlightMode,
    val cameraMode: CameraMode,
    val opticsMode: OpticsMode,
    val windAtDrone: Vec3,
    val atmosphere: AtmosphereState,
    val weather: WeatherType,
    val ccip: CcipSolution,
    val units: List<UnitSnapshot>,
    val projectiles: List<ProjectileSnapshot>,
    val activeBombs: List<BombSnapshot>,
    val gates: List<FlightGate>,
    val threat: AiThreatStatus,
    val hitMarkerAlpha: Float,
    val screenShake: Float,
    val damageFlash: Float,
    val score: Int,
    val objectivesDone: Int,
    val objectivesTotal: Int,
    val vortexRingActive: Boolean,
    val missionTimeSec: Float,
    val alertBanner: String?,
    val alertSeverity: Int,
    val activeMissionCode: String,
    // Individual platform telemetry & animation state
    val nacelleTiltDeg: Float,
    val transitionAlpha: Float,
    val aoaDeg: Float,
    val stalling: Boolean,
    val engineSpool: Float,
    val turretYawOffsetRad: Float,
    val steeringAngle: Float,
    val wheelSpinRad: Float,
    val rotorSpinRad: Float,
    val braking: Boolean,
    val gunRecoil: Float,
    val gunPitchRad: Float,
    val muzzleFlash: Float,
    val onSurface: Boolean,
    // Fighter jet aerodynamics, gear, control surfaces & countermeasures
    val gLoad: Float,
    val machRatio: Float,
    val afterburner: Boolean,
    val gearDeploy: Float,
    val airbrake: Boolean,
    val aileronDefl: Float,
    val elevatorDefl: Float,
    val rudderDefl: Float,
    val flareCount: Int,
    val flaresActive: Boolean,
    // Gimbal lock & objective guidance telemetry
    val lockedTargetId: Int,
    val lockedTargetLabel: String?,
    val lockedTargetHpRatio: Float,
    val lockedTargetDistM: Float,
    val lockedLeadPos: Vec3?,
    val nextGateIndex: Int
)

class SimulationEngine(
    @Volatile var settings: SimSettings = SimSettings()
) {
    var world: BiomeWorld = BiomeWorld(BiomeType.COAST)
        private set
    val physics = DronePhysics()
    val ballistics = BallisticsSystem()
    val ai = AiSystem()

    val audioEvents = ConcurrentLinkedQueue<AudioEvent>()
    val hapticEvents = ConcurrentLinkedQueue<HapticEvent>()
    val pendingExplosions = ConcurrentLinkedQueue<ExplosionEvent>()
    val pendingImpacts = ConcurrentLinkedQueue<ImpactEvent>()
    val pendingFlares = ConcurrentLinkedQueue<Vec3>()

    private fun <T> offerCapped(q: ConcurrentLinkedQueue<T>, item: T, maxItems: Int) {
        if (q.size >= maxItems) q.poll()
        q.add(item)
    }

    private fun chunkRadiusForPreset(): Int = when (settings.graphicsPreset) {
        GraphicsPreset.PERFORMANCE -> 3
        GraphicsPreset.ULTRA -> 5
        else -> 4
    }

    @Volatile var activeSpec: MissionSpec = MissionCatalog.openWorldSpec(
        BiomeType.COAST, WeatherType.CLEAR, TimeOfDayPreset.NOON
    )
        private set

    @Volatile var weather: WeatherType = WeatherType.CLEAR
    @Volatile var timeHour: Float = TimeOfDayPreset.NOON.hour
    @Volatile var weaponsArmed: Boolean = false
    @Volatile var selectedBombType: BombType = BombType.HE_PRECISION
    @Volatile var cameraMode: CameraMode = CameraMode.CHASE
    @Volatile var opticsMode: OpticsMode = OpticsMode.NORMAL
    @Volatile var godMode: Boolean = false
    @Volatile var infiniteAmmoOverride: Boolean = false
    @Volatile var paused: Boolean = false
    @Volatile var hangarPreview: Boolean = true

    @Volatile var currentInput: PilotInput = PilotInput()
    @Volatile var latestSnapshot: RenderSnapshot? = null
    @Volatile var completedDebrief: DebriefResult? = null
    @Volatile var worldRevision: Int = 1

    private var simTimeSec = 0f
    private var missionTimeSec = 0f
    private var accumulator = 0f
    private val fixedDt = 1f / 120f

    private var ammo = 240
    private var bombs = 4
    private var flareCount = 24
    private var flareTimer = 0f
    private var score = 0
    private var targetsDestroyed = 0
    private var gatesPassed = 0
    private var shotsFired = 0
    private var shotsHit = 0
    private var bombsDropped = 0
    private var maxSpeedObserved = 0f
    private var hitMarkerTimer = 0f
    private var screenShake = 0f
    private var damageFlash = 0f
    private var lightningTimer = 6f
    private var lightningFlash = 0f
    private var dropLatch = false
    private var wasMissionEnded = false

    private val gates = ArrayList<FlightGate>()
    private val expBuffer = ArrayList<ExplosionEvent>()
    private val impBuffer = ArrayList<ImpactEvent>()
    private var lastThreat = AiThreatStatus(false, false, 0f, -1f, -1)
    private var lastAtmosphere = AtmosphereSolver.compute(timeHour, world.biome, weather)
    private var lastCcip = CcipSolution(false, Vec3.ZERO, 0f, 18f, false)
    private var lockedTargetId = -1
    private var lockedTargetLabel: String? = null
    private var lockedTargetHpRatio = 0f
    private var lockedTargetDistM = -1f
    private var lockedLeadPos: Vec3? = null

    init {
        loadMission(activeSpec, AirframeType.RECON_QUAD, hangarMode = true)
    }

    fun loadMission(
        spec: MissionSpec,
        airframe: AirframeType,
        hangarMode: Boolean = false,
        preserveSandboxFlags: Boolean = false
    ) {
        // Naval USV automatically deploys in Coast ocean biome if another biome had no sea
        val effectiveBiome = if (airframe.category == PlatformCategory.NAVAL_USV && spec.biome != BiomeType.COAST) {
            BiomeType.COAST
        } else spec.biome

        val prevGod = godMode
        val prevInf = infiniteAmmoOverride
        val prevWeather = weather
        val prevHour = timeHour

        activeSpec = spec.copy(biome = effectiveBiome)
        hangarPreview = hangarMode
        paused = false
        completedDebrief = null
        wasMissionEnded = false
        world = BiomeWorld(effectiveBiome)
        worldRevision++
        weather = if (preserveSandboxFlags) prevWeather else spec.weather
        timeHour = if (preserveSandboxFlags) prevHour else spec.timeOfDay.hour
        weaponsArmed = false
        godMode = if (preserveSandboxFlags) prevGod else false
        infiniteAmmoOverride = if (preserveSandboxFlags) prevInf else spec.infiniteAmmo
        selectedBombType = BombType.HE_PRECISION
        opticsMode = if (spec.timeOfDay == TimeOfDayPreset.NIGHT && spec.id == "mis_blackout") {
            OpticsMode.NVG
        } else OpticsMode.NORMAL

        physics.airframe = airframe
        physics.flightMode = settings.defaultFlightMode

        val spawn = computeSpawnPosition(activeSpec, airframe)
        val startAirborne = airframe.category == PlatformCategory.FIGHTER_JET && activeSpec.requiresAirPlatform
        world.chunkStreamer.setRadius(chunkRadiusForPreset())
        world.chunkStreamer.update(spawn)

        currentInput = PilotInput()
        physics.reset(spawn, 0f, startAirborne = startAirborne)
        ballistics.reset()
        ai.clear()
        gates.clear()
        audioEvents.clear()
        hapticEvents.clear()
        pendingExplosions.clear()
        pendingImpacts.clear()
        pendingFlares.clear()

        ammo = airframe.maxAmmo
        bombs = airframe.maxBombs
        flareCount = 24
        flareTimer = 0f
        score = 0
        targetsDestroyed = 0
        gatesPassed = 0
        shotsFired = 0
        shotsHit = 0
        bombsDropped = 0
        maxSpeedObserved = 0f
        missionTimeSec = 0f
        hitMarkerTimer = 0f
        screenShake = 0f
        damageFlash = 0f
        lightningFlash = 0f
        dropLatch = false
        lockedTargetId = -1
        lockedTargetLabel = null
        lockedTargetHpRatio = 0f
        lockedTargetDistM = -1f
        lockedLeadPos = null

        spawnMissionEntities(activeSpec, spawn)
        if (!hangarMode) {
            offerCapped(audioEvents, AudioEvent.TakeoffCleared, 48)
        }
        latestSnapshot = buildSnapshot()
    }

    private fun computeSpawnPosition(spec: MissionSpec, airframe: AirframeType): Vec3 = when (airframe.category) {
        PlatformCategory.NAVAL_USV -> {
            val candidates = listOf(
                Vec3(150f, 0.35f, 360f),
                Vec3(110f, 0.35f, 340f),
                Vec3(220f, 0.35f, 380f)
            )
            candidates.firstOrNull { !world.hasWater || world.heightAt(it.x, it.z) < -1.5f } ?: Vec3(150f, 0.35f, 360f)
        }
        PlatformCategory.LAND_UGV -> {
            val p = world.padPositions.firstOrNull() ?: Vec3(0f, world.heightAt(0f, 220f), 220f)
            Vec3(p.x, world.heightAt(p.x, p.z) + 0.12f, p.z)
        }
        PlatformCategory.FIGHTER_JET -> {
            if (spec.requiresAirPlatform) {
                world.spawnPos + Vec3(0f, 38f, 120f)
            } else {
                // Spawn lined up on Runway 36 threshold facing North (-Z) for real takeoff roll!
                val apt = world.airport
                Vec3(apt.takeoffSpawnX, apt.elevationY + 2.35f, apt.takeoffSpawnZ)
            }
        }
        PlatformCategory.FIXED_WING -> {
            val altBoost = if (spec.id == "trn_hover") 8f else 36f
            world.spawnPos + Vec3(0f, altBoost, 80f)
        }
        else -> {
            val altBoost = if (spec.id == "trn_ccip") 18f else 0f
            world.spawnPos + Vec3(0f, altBoost, 0f)
        }
    }

    fun respawnOpenWorldEnemies() {
        if (activeSpec.category != com.aerostrike.sim.core.modes.PlayModeCategory.OPEN_WORLD) return
        ai.clear()
        spawnEnemyWaves(activeSpec, physics.state.pos)
        latestSnapshot = buildSnapshot()
    }

    fun switchAirframeInPlace(airframe: AirframeType) {
        if (airframe.category == PlatformCategory.NAVAL_USV && world.biome != BiomeType.COAST) {
            loadMission(
                MissionCatalog.openWorldSpec(BiomeType.COAST, weather, TimeOfDayPreset.NOON),
                airframe,
                hangarMode = false,
                preserveSandboxFlags = true
            )
            return
        }
        physics.airframe = airframe
        val spawn = computeSpawnPosition(activeSpec, airframe)
        val startAirborne = airframe.category == PlatformCategory.FIGHTER_JET && activeSpec.requiresAirPlatform
        world.chunkStreamer.setRadius(chunkRadiusForPreset())
        world.chunkStreamer.update(spawn)
        currentInput = PilotInput()
        physics.reset(spawn, 0f, startAirborne = startAirborne)
        ammo = airframe.maxAmmo
        bombs = airframe.maxBombs
        flareCount = 24
        flareTimer = 0f
        lockedTargetId = -1
        lockedLeadPos = null
        latestSnapshot = buildSnapshot()
    }

    fun deployFlares() {
        if (physics.state.crashed || flareTimer > 0.3f) return
        val inf = infiniteAmmoOverride || activeSpec.infiniteAmmo
        if (!inf && flareCount <= 0) return
        if (!inf) flareCount--
        flareTimer = 2.8f
        offerCapped(pendingFlares, physics.state.pos, 16)
        offerCapped(audioEvents, AudioEvent.FlareDeploy, 48)
        offerCapped(hapticEvents, HapticEvent.ArmDoubleClick, 32)
    }

    private fun spawnMissionEntities(spec: MissionSpec, playerSpawn: Vec3) {
        if (spec.gateCount > 0) {
            val rawPoints = ArrayList<Vec3>(spec.gateCount)
            for (i in 0 until spec.gateCount) {
                val t = (i + 1).toFloat()
                val spacingZ = when (spec.id) {
                    "trn_hover" -> 52f
                    "trn_slalom" -> 76f
                    else -> 82f
                }
                val gz = world.spawnPos.z - t * spacingZ
                var gx = when (spec.id) {
                    "trn_slalom" -> {
                        // Follow the clear x=+52m skyscraper avenue between block columns gx=0 and gx=1
                        val entryBlend = ((i + 1) / 2f).coerceAtMost(1f)
                        52f * entryBlend + sin(t * 0.9f) * 7f
                    }
                    "trn_hover" -> world.spawnPos.x + sin(t * 0.85f) * 28f
                    else -> world.spawnPos.x + sin(t * 0.85f) * 46f
                }
                // Verify zero overlap with any building/obstacle box
                for (attempt in 0 until 8) {
                    var hit = false
                    for (b in world.boxes) {
                        val pad = 16f
                        if (gx > b.minX - pad && gx < b.maxX + pad && gz > b.minZ - pad && gz < b.maxZ + pad) {
                            gx = if (kotlin.math.abs(52f - (b.minX - pad)) < kotlin.math.abs(52f - (b.maxX + pad))) {
                                b.minX - pad - 2f
                            } else {
                                b.maxX + pad + 2f
                            }
                            hit = true
                        }
                    }
                    if (!hit) break
                }
                val baseH = world.surfaceHeightAt(gx, gz, 0f)
                val altOff = when (spec.id) {
                    "trn_hover" -> 10f + (i % 2) * 5f
                    "trn_slalom" -> 22f + (i % 3) * 6f
                    else -> 24f + (i % 3) * 8f
                }
                rawPoints.add(Vec3(gx, max(baseH, world.waterLevel) + altOff, gz))
            }
            val gateRadius = if (spec.id == "trn_hover") 15f else 16f
            for (i in rawPoints.indices) {
                val p = rawPoints[i]
                val next = rawPoints.getOrNull(i + 1) ?: (p + Vec3(0f, 0f, -20f))
                val dir = next - p
                val yaw = kotlin.math.atan2(-dir.x, -dir.z)
                gates.add(FlightGate(i, p, yaw, gateRadius))
            }
        }
        spawnEnemyWaves(spec, playerSpawn)
    }

    private fun spawnEnemyWaves(spec: MissionSpec, playerSpawn: Vec3) {
        val densityScale = if (spec.category == com.aerostrike.sim.core.modes.PlayModeCategory.OPEN_WORLD) {
            settings.enemyAiDensity.coerceAtLeast(0.25f)
        } else 1f
        val rng = java.util.Random(spec.id.hashCode().toLong() + 42L + (simTimeSec * 100f).toLong())
        val minSpawnClearance = 125f

        for (i in 0 until spec.rangeTargets) {
            val spreadX = (i - (spec.rangeTargets - 1) * 0.5f) * 42f
            val tx = world.spawnPos.x + spreadX
            val tz = world.spawnPos.z - 120f - (i % 2) * 48f
            val gy = world.surfaceHeightAt(tx, tz, 0f)
            ai.spawn(NpcType.TARGET_BUOY, Faction.ENEMY, Vec3(tx, gy + 1.5f, tz), isObjective = true)
        }
        val nTurrets = (spec.enemyTurrets * densityScale).toInt().let { if (spec.enemyTurrets > 0) max(1, it) else 0 }
        for (i in 0 until nTurrets) {
            ai.spawn(
                NpcType.AA_TURRET, Faction.ENEMY,
                pickTacticalSpot(i, nTurrets, rng, spec.biome == BiomeType.CITY, playerSpawn, minSpawnClearance),
                isObjective = true
            )
        }
        val nRadars = (spec.enemyRadars * densityScale).toInt().let { if (spec.enemyRadars > 0) max(1, it) else 0 }
        for (i in 0 until nRadars) {
            ai.spawn(
                NpcType.RADAR_SITE, Faction.ENEMY,
                pickTacticalSpot(i + 5, nRadars + 5, rng, spec.biome == BiomeType.CITY, playerSpawn, minSpawnClearance),
                isObjective = true
            )
        }
        val nTrucks = (spec.enemyTrucks * densityScale).toInt().let { if (spec.enemyTrucks > 0) max(1, it) else 0 }
        for (i in 0 until nTrucks) {
            val route = world.roadRoutes.getOrNull(i % max(1, world.roadRoutes.size))
            val start = route?.points?.firstOrNull { (it - playerSpawn).lengthXZ() >= minSpawnClearance }
                ?: route?.points?.getOrNull(i % max(1, route.points.size))
                ?: Vec3(-140f + i * 75f, world.heightAt(-140f + i * 75f, -90f), -90f)
            val startIdx = route?.points?.indexOf(start)?.coerceAtLeast(0) ?: 0
            val u = ai.spawn(NpcType.CONVOY_TRUCK, Faction.ENEMY, start + Vec3(0f, 1.2f, 0f), route = route, isObjective = true)
            u.waypointIdx = startIdx
        }
        val nTanks = (spec.enemyTanks * densityScale).toInt().let { if (spec.enemyTanks > 0) max(1, it) else 0 }
        for (i in 0 until nTanks) {
            val route = world.roadRoutes.getOrNull((i + 1) % max(1, world.roadRoutes.size))
            val farPts = route?.points?.filter { (it - playerSpawn).lengthXZ() >= minSpawnClearance + 30f }
            val start = farPts?.getOrNull((i + 1) % max(1, farPts.size))
                ?: route?.points?.lastOrNull()
                ?: Vec3(120f + i * 85f, world.heightAt(120f + i * 85f, -150f), -150f)
            val startIdx = route?.points?.indexOf(start)?.coerceAtLeast(0) ?: 0
            val u = ai.spawn(NpcType.ENEMY_TANK, Faction.ENEMY, start + Vec3(0f, 1.2f, 0f), route = route, isObjective = true)
            u.waypointIdx = startIdx
        }
        val nBoats = (spec.enemyBoats * densityScale).toInt().let { if (spec.enemyBoats > 0) max(1, it) else 0 }
        for (i in 0 until nBoats) {
            val route = world.seaRoutes.getOrNull(i % max(1, world.seaRoutes.size))
            val farPts = route?.points?.filter { (it - playerSpawn).lengthXZ() >= minSpawnClearance + 40f }
            val start = farPts?.getOrNull(i % max(1, farPts.size))
                ?: route?.points?.getOrNull((i * 2 + 1) % max(1, route.points.size))
                ?: Vec3(260f + i * 95f, 1f, -120f)
            val startIdx = route?.points?.indexOf(start)?.coerceAtLeast(0) ?: 0
            val u = ai.spawn(NpcType.PATROL_BOAT, Faction.ENEMY, start + Vec3(0f, 1f, 0f), route = route, isObjective = true)
            u.waypointIdx = startIdx
        }
        val nDrones = (spec.enemyInterceptors * densityScale).toInt().let { if (spec.enemyInterceptors > 0) max(1, it) else 0 }
        for (i in 0 until nDrones) {
            val a = i * 2.1f + 0.6f
            val r = 220f + i * 48f
            val x = cos(a) * r
            val z = -140f + sin(a) * r
            val y = world.supportHeightBelow(Vec3(x, 120f, z), 0f) + 32f + (i % 2) * 12f
            ai.spawn(NpcType.INTERCEPT_DRONE, Faction.ENEMY, Vec3(x, y, z), isObjective = true)
        }
        val nJets = (spec.enemyJets * densityScale).toInt().let { if (spec.enemyJets > 0) max(1, it) else 0 }
        for (i in 0 until nJets) {
            val apt = world.airport
            val a = i * 3.14f + 0.5f
            val x = apt.cx + cos(a) * 520f
            val z = apt.cz + sin(a) * 620f
            val y = apt.elevationY + 110f + i * 34f
            ai.spawn(NpcType.FIGHTER_JET, Faction.ENEMY, Vec3(x, y, z), isObjective = true)
        }
        if (spec.category == com.aerostrike.sim.core.modes.PlayModeCategory.OPEN_WORLD) {
            val apt = world.airport
            ai.spawn(NpcType.FIGHTER_JET, Faction.PLAYER, Vec3(apt.cx - 320f, apt.elevationY + 125f, apt.cz - 480f), isObjective = false)
        }
        if (spec.category != com.aerostrike.sim.core.modes.PlayModeCategory.TRAINING) {
            for (i in 0 until settings.friendlyAiCount) {
                ai.spawn(NpcType.WINGMAN, Faction.PLAYER, playerSpawn + Vec3(if (i % 2 == 0) 20f else -20f, 12f, 18f), isObjective = false)
            }
        }
    }

    private fun pickTacticalSpot(
        idx: Int,
        total: Int,
        rng: java.util.Random,
        preferRoof: Boolean,
        playerSpawn: Vec3,
        minClearance: Float
    ): Vec3 {
        if (preferRoof) {
            val midRoofs = world.boxes.filter {
                it.height in 18f..58f && kotlin.math.hypot(it.cx - playerSpawn.x, it.cz - playerSpawn.z) >= minClearance
            }.ifEmpty {
                world.boxes.filter { it.height in 16f..95f }
            }
            if (midRoofs.isNotEmpty()) {
                val b = midRoofs[(idx * 5 + 2) % midRoofs.size]
                return Vec3(b.cx, b.topY + 0.5f, b.cz)
            }
        }
        val anchorBoxes = world.boxes.filter { it.height in 6f..14f }
        if (idx < anchorBoxes.size) {
            val b = anchorBoxes[idx]
            val ox = b.cx + (if (idx % 2 == 0) b.halfX + 12f else -(b.halfX + 12f))
            val oz = b.cz + 10f
            if (kotlin.math.hypot(ox - playerSpawn.x, oz - playerSpawn.z) >= minClearance) {
                return Vec3(ox, max(world.heightAt(ox, oz), world.waterLevel) + 0.4f, oz)
            }
        }
        for (attempt in 0 until 8) {
            val angle = -1.7f + ((idx + attempt * 0.37f) / max(1, total)) * 3.0f
            val dist = 175f + rng.nextFloat() * 190f
            val x = world.spawnPos.x + sin(angle) * dist
            val z = world.spawnPos.z - cos(angle) * dist
            if (kotlin.math.hypot(x - playerSpawn.x, z - playerSpawn.z) < minClearance) continue
            if (world.hasWater && world.heightAt(x, z) < world.waterLevel + 1.5f) {
                val fx = -140f + idx * 38f
                val fz = -280f + (idx % 2) * 36f
                return Vec3(fx, max(3f, world.heightAt(fx, fz)), fz)
            }
            return Vec3(x, max(world.heightAt(x, z), world.waterLevel) + 0.4f, z)
        }
        val fx = -100f + idx * 38f
        val fz = -240f
        return Vec3(fx, max(world.heightAt(fx, fz), world.waterLevel) + 0.4f, fz)
    }

    fun toggleArm() {
        weaponsArmed = !weaponsArmed
        offerCapped(audioEvents, AudioEvent.ArmToggle(weaponsArmed), 48)
        offerCapped(hapticEvents, HapticEvent.ArmDoubleClick, 32)
    }

    fun cycleFlightMode() {
        val all = FlightMode.entries
        physics.flightMode = all[(physics.flightMode.ordinal + 1) % all.size]
    }

    fun cycleCameraMode() {
        val all = CameraMode.entries
        cameraMode = all[(cameraMode.ordinal + 1) % all.size]
    }

    fun cycleOpticsMode() {
        val all = OpticsMode.entries
        opticsMode = all[(opticsMode.ordinal + 1) % all.size]
    }

    fun cycleBombType() {
        val all = BombType.entries
        selectedBombType = all[(selectedBombType.ordinal + 1) % all.size]
    }

    fun repairAndRearm() {
        physics.state.health = physics.airframe.maxHealth
        physics.state.batteryPct = 100f
        physics.state.crashed = false
        ammo = physics.airframe.maxAmmo
        bombs = physics.airframe.maxBombs
    }

    fun respawnAtPad() {
        loadMission(activeSpec, physics.airframe, hangarMode = false, preserveSandboxFlags = activeSpec.category == com.aerostrike.sim.core.modes.PlayModeCategory.OPEN_WORLD)
    }

    fun update(frameDtRaw: Float) {
        val frameDt = frameDtRaw.coerceIn(0f, 0.05f)
        if (paused) return

        world.chunkStreamer.setRadius(chunkRadiusForPreset())
        simTimeSec += frameDt
        if (hitMarkerTimer > 0f) hitMarkerTimer = (hitMarkerTimer - frameDt * 3.8f).coerceAtLeast(0f)
        if (screenShake > 0f) screenShake = (screenShake - frameDt * 2.4f).coerceAtLeast(0f)
        if (damageFlash > 0f) damageFlash = (damageFlash - frameDt * 2.6f).coerceAtLeast(0f)
        if (lightningFlash > 0f) lightningFlash = (lightningFlash - frameDt * 3.2f).coerceAtLeast(0f)

        if (weather == WeatherType.STORM) {
            lightningTimer -= frameDt
            if (lightningTimer <= 0f) {
                lightningFlash = 0.95f
                lightningTimer = 4.5f + ((simTimeSec * 17f) % 8f)
                offerCapped(audioEvents, AudioEvent.Thunder(0.35f + ((simTimeSec * 3f) % 1.4f), 0.7f), 48)
            }
        }

        lastAtmosphere = AtmosphereSolver.compute(timeHour, world.biome, weather, lightningFlash)

        if (hangarPreview) {
            physics.state.rotorSpinRad = (physics.state.rotorSpinRad + frameDt * 32f) % 628.3185f
            for (i in 0..3) physics.state.rotorRpmNorm[i] = 0.48f + 0.04f * sin(simTimeSec * 3f + i)
            if (physics.airframe.category == PlatformCategory.VTOL) {
                physics.state.nacelleTiltDeg = 44f + sin(simTimeSec * 0.85f) * 44f
            } else if (physics.airframe.category == PlatformCategory.LAND_UGV) {
                physics.state.turretYawOffsetRad = sin(simTimeSec * 0.65f) * 0.65f
                physics.state.steeringAngle = sin(simTimeSec * 0.9f) * 0.55f
                physics.state.wheelSpinRad = 0f
                physics.state.gunPitchRad = sin(simTimeSec * 0.5f) * 0.12f
            } else if (physics.airframe.category == PlatformCategory.NAVAL_USV) {
                val wy = world.waveHeightAt(physics.state.pos.x, physics.state.pos.z, simTimeSec)
                physics.state.pos = Vec3(physics.state.pos.x, wy + 0.35f, physics.state.pos.z)
                physics.state.rot = Quat.fromYawPitchRoll(0f, sin(simTimeSec * 1.1f) * 0.03f, cos(simTimeSec * 0.9f) * 0.04f)
            } else if (physics.airframe.category == PlatformCategory.FIGHTER_JET) {
                physics.state.engineSpool = 0.72f + 0.24f * sin(simTimeSec * 0.9f)
                physics.state.afterburner = physics.state.engineSpool > 0.82f
                physics.state.aileronDefl = sin(simTimeSec * 1.4f) * 0.65f
                physics.state.elevatorDefl = cos(simTimeSec * 1.1f) * 0.55f
                physics.state.rudderDefl = sin(simTimeSec * 0.85f) * 0.60f
                physics.state.gearDeploy = 1f
            }
            latestSnapshot = buildSnapshot()
            return
        }

        accumulator += frameDt
        var steps = 0
        while (accumulator >= fixedDt && steps < 4) {
            fixedTick(fixedDt)
            accumulator -= fixedDt
            steps++
        }
        latestSnapshot = buildSnapshot()
    }

    /**
     * Gimbaled weapon target lock: acquires best alive enemy within forward sight cone
     * (independent of quadcopter forward pitch tilt!) and computes 1st-order ballistic lead.
     */
    private fun updateGimbalLock(isSurfacePlatform: Boolean, yawOnly: Float): Vec3 {
        val baseDir = if (isSurfacePlatform) {
            Quat.fromAxisAngle(Vec3.UP, yawOnly + physics.state.turretYawOffsetRad).rotate(Vec3(0f, 0.03f, -1f)).normalized()
        } else {
            // Level forward sightline matching chase/HUD forward look rather than pitching into dirt!
            Quat.fromAxisAngle(Vec3.UP, yawOnly).rotate(Vec3(0f, -0.06f, -1f)).normalized()
        }
        val muzzleOrigin = physics.state.pos + Vec3(0f, if (isSurfacePlatform) 1.3f else -0.2f, 0f)
        if (!settings.aimAssistEnabled || physics.state.crashed) {
            lockedTargetId = -1; lockedTargetLabel = null; lockedTargetHpRatio = 0f; lockedTargetDistM = -1f; lockedLeadPos = null
            return baseDir
        }

        val maxRange = if (isSurfacePlatform) 460f else 420f
        val minCos = cos((if (isSurfacePlatform) 24.0 else 25.0) * Math.PI / 180.0).toFloat()
        var bestUnit: NpcUnit? = null
        var bestScore = Float.NEGATIVE_INFINITY
        var bestAimPt = Vec3.ZERO
        var bestDist = 0f

        for (i in ai.units.indices) {
            val u = ai.units[i]
            if (!u.alive || u.faction != Faction.ENEMY) continue
            val center = u.pos + Vec3(0f, u.type.hitCenterY, 0f)
            val toU = center - muzzleOrigin
            val dist = toU.length()
            if (dist < 4f || dist > maxRange) continue
            val dirU = toU / dist
            val align = dirU.dot(baseDir)
            if (align < minCos) continue
            // Slight bias toward objectives & closer threats within the sight cone
            val objBonus = if (u.isObjectiveTarget) 0.03f else 0f
            val scoreVal = align + objBonus - (dist / maxRange) * 0.06f
            if (scoreVal > bestScore) {
                bestScore = scoreVal
                bestUnit = u
                bestDist = dist
                // 1st-order lead + slight gravity drop compensation for 310 m/s rounds
                val flightT = (dist / 310f).coerceIn(0f, 1.6f)
                bestAimPt = center + u.vel * flightT + Vec3(0f, 0.5f * 9.81f * flightT * flightT * 0.65f, 0f)
            }
        }

        return if (bestUnit != null) {
            lockedTargetId = bestUnit.id
            lockedTargetLabel = bestUnit.type.label
            lockedTargetHpRatio = (bestUnit.hp / bestUnit.type.maxHp).coerceIn(0f, 1f)
            lockedTargetDistM = bestDist
            lockedLeadPos = bestAimPt
            (bestAimPt - muzzleOrigin).normalized()
        } else {
            lockedTargetId = -1; lockedTargetLabel = null; lockedTargetHpRatio = 0f; lockedTargetDistM = -1f; lockedLeadPos = null
            baseDir
        }
    }

    private fun fixedTick(dt: Float) {
        missionTimeSec += dt
        ballistics.updateTimers(dt)

        val effectiveInput = if (physics.state.crashed) PilotInput() else currentInput
        val collided = physics.step(dt, effectiveInput, world, settings, simTimeSec, weather)
        world.chunkStreamer.update(physics.state.pos)
        if (flareTimer > 0f) flareTimer = (flareTimer - dt).coerceAtLeast(0f)
        if (collided) {
            screenShake = (screenShake + 0.65f).coerceAtMost(1.2f)
            damageFlash = 0.85f
            offerCapped(audioEvents, AudioEvent.CrashImpact, 48)
            offerCapped(hapticEvents, HapticEvent.HitImpact, 32)
        }
        if (physics.state.speedMs > maxSpeedObserved) maxSpeedObserved = physics.state.speedMs

        val isSurfacePlatform = physics.airframe.category == PlatformCategory.NAVAL_USV || physics.airframe.category == PlatformCategory.LAND_UGV
        val yawOnly = physics.state.rot.toYawPitchRoll().x
        val aimRot = if (isSurfacePlatform) {
            Quat.fromAxisAngle(Vec3.UP, yawOnly + physics.state.turretYawOffsetRad)
        } else {
            Quat.fromAxisAngle(Vec3.UP, yawOnly)
        }
        val gunAimDir = updateGimbalLock(isSurfacePlatform, yawOnly)
        physics.state.gunPitchRad = kotlin.math.asin(gunAimDir.y.coerceIn(-0.22f, 0.55f))

        val inf = infiniteAmmoOverride || activeSpec.infiniteAmmo
        if (weaponsArmed && !physics.state.crashed) {
            if (effectiveInput.fireGun && (inf || ammo > 0)) {
                val muzzlePos = physics.state.pos + gunAimDir * (if (isSurfacePlatform) 2.2f else 1.2f) +
                    Vec3(0f, if (isSurfacePlatform) 1.3f else -0.2f, 0f)
                if (ballistics.fireAutocannon(muzzlePos, gunAimDir, physics.state.vel)) {
                    if (!inf) ammo = max(0, ammo - 1)
                    shotsFired++
                    physics.state.gunRecoil = (physics.state.gunRecoil + 0.45f).coerceAtMost(1f)
                    physics.state.muzzleFlash = 1.0f
                    physics.applyRecoil(gunAimDir * -0.35f)
                    screenShake = (screenShake + 0.045f).coerceAtMost(1f)
                    offerCapped(audioEvents, AudioEvent.GunFire, 48)
                    offerCapped(hapticEvents, HapticEvent.GunTick, 32)
                }
            }
            if (effectiveInput.dropBomb && !dropLatch && (inf || bombs > 0)) {
                val released = if (isSurfacePlatform) {
                    val launchVel = aimRot.rotate(Vec3(0f, 0f, -1f)) * 68f + Vec3(0f, 34f, 0f)
                    ballistics.launchMortar(physics.state.pos, launchVel, selectedBombType)
                } else {
                    ballistics.dropBomb(physics.state.pos, physics.state.vel, selectedBombType)
                }
                if (released) {
                    if (!inf) bombs = max(0, bombs - 1)
                    bombsDropped++
                    dropLatch = true
                    if (isSurfacePlatform) {
                        physics.state.gunRecoil = 1.0f
                        physics.state.muzzleFlash = 1.0f
                        physics.applyRecoil(aimRot.rotate(Vec3(0f, 0f, 1f)) * 220f)
                    }
                    offerCapped(audioEvents, if (isSurfacePlatform) AudioEvent.CannonBlast else AudioEvent.BombDrop, 48)
                    offerCapped(hapticEvents, if (isSurfacePlatform) HapticEvent.CannonKick else HapticEvent.BombRelease, 32)
                }
            }
        }
        if (!effectiveInput.dropBomb) dropLatch = false

        // Exact CCIP predictor (air bomb drop OR parabolic mortar shell arc matching launchMortar 1:1!)
        val ccipStartVel = if (isSurfacePlatform) {
            aimRot.rotate(Vec3(0f, 0f, -1f)) * 68f + Vec3(0f, 34f, 0f)
        } else physics.state.vel
        lastCcip = ballistics.computeCcip(
            dropPos = physics.state.pos,
            droneVel = ccipStartVel,
            wind = physics.state.windAtDrone,
            type = selectedBombType,
            world = world,
            timeSec = simTimeSec,
            isMortar = isSurfacePlatform
        )

        expBuffer.clear()
        impBuffer.clear()
        ballistics.step(dt, world, physics.state.windAtDrone, simTimeSec, expBuffer, impBuffer)
        resolveProjectileEntityHits()

        for (i in expBuffer.indices) {
            val e = expBuffer[i]
            offerCapped(pendingExplosions, e, 24)
            ai.notifyExplosion(e.pos, e.radius)
            val dist = (e.pos - physics.state.pos).length()
            val prox = (1f - dist / 190f).coerceIn(0f, 1f)
            if (!e.isSmoke) {
                screenShake = (screenShake + prox * 0.95f).coerceAtMost(1.4f)
                if (prox > 0.15f) offerCapped(hapticEvents, HapticEvent.ExplosionRumble(prox), 32)
            }
            offerCapped(audioEvents, AudioEvent.Explosion(dist, e.isWater, e.isSmoke), 48)
            if (!e.isSmoke && e.damage > 0f) {
                for (u in ai.units) {
                    if (!u.alive) continue
                    val uCenter = u.pos + Vec3(0f, u.type.hitCenterY, 0f)
                    val d = (uCenter - e.pos).length()
                    val maxR = e.radius + u.type.radiusM
                    if (d <= maxR) {
                        // Inner lethal core (45% of radius deals full damage!)
                        val coreR = maxR * 0.45f
                        val falloff = if (d <= coreR) 1f else (1f - (d - coreR) / (maxR - coreR)).coerceIn(0.35f, 1f)
                        damageUnit(u, e.damage * falloff)
                    }
                }
                if (!godMode && settings.crashDamageEnabled && dist < e.radius * 0.72f) {
                    physics.applyDamage(e.damage * 0.25f * (1f - dist / (e.radius * 0.72f)), true)
                    damageFlash = 0.6f
                    offerCapped(hapticEvents, HapticEvent.HitImpact, 32)
                }
            }
        }
        for (i in impBuffer.indices) offerCapped(pendingImpacts, impBuffer[i], 48)

        lastThreat = ai.step(dt, simTimeSec, physics.state.pos, physics.state.vel, !physics.state.crashed, world, ballistics, settings.aiAggression, playerFlaresActive = flareTimer > 0f)

        for (g in gates) {
            if (!g.passed && (physics.state.pos - g.pos).length() < g.radiusM) {
                g.passed = true
                gatesPassed++
                score += 200
                offerCapped(audioEvents, AudioEvent.GatePass, 48)
                offerCapped(hapticEvents, HapticEvent.ArmDoubleClick, 32)
            }
        }
        evaluateMissionStatus()
    }

    private fun resolveProjectileEntityHits() {
        val assistBonus = if (settings.aimAssistEnabled) 1.8f else 0.8f
        for (p in ballistics.projectiles) {
            if (!p.active) continue
            if (p.faction == Faction.PLAYER) {
                for (u in ai.units) {
                    if (!u.alive || u.faction == Faction.PLAYER) continue
                    val hit = ballistics.segmentHitsTargetCylinder(
                        p.prevPos, p.pos,
                        u.pos.x, u.pos.y + u.type.hitCenterY, u.pos.z,
                        u.type.hitHalfH + 0.6f,
                        u.type.radiusM + assistBonus
                    )
                    if (hit) {
                        p.active = false
                        shotsHit++
                        hitMarkerTimer = 1.0f
                        offerCapped(pendingImpacts, ImpactEvent(p.pos, false, true), 48)
                        damageUnit(u, p.damage)
                        offerCapped(audioEvents, AudioEvent.HitConfirm, 48)
                        break
                    }
                }
            } else if (!physics.state.crashed && !godMode) {
                val hitPlayer = ballistics.segmentHitsTargetCylinder(
                    p.prevPos, p.pos,
                    physics.state.pos.x, physics.state.pos.y, physics.state.pos.z,
                    1.2f, 2.2f
                )
                if (hitPlayer) {
                    p.active = false
                    physics.applyDamage(p.damage, settings.crashDamageEnabled)
                    damageFlash = (damageFlash + 0.45f).coerceAtMost(1f)
                    screenShake = (screenShake + 0.28f).coerceAtMost(1.2f)
                    offerCapped(audioEvents, AudioEvent.CrashImpact, 48)
                    offerCapped(hapticEvents, HapticEvent.HitImpact, 32)
                }
            }
        }
    }

    private fun damageUnit(u: NpcUnit, amount: Float) {
        if (!u.alive) return
        u.hp = (u.hp - amount).coerceAtLeast(0f)
        if (u.hp <= 0f) {
            u.state = com.aerostrike.sim.core.ai.AiState.DESTROYED
            targetsDestroyed++
            score += u.type.scoreValue
            hitMarkerTimer = 1.0f
            offerCapped(pendingExplosions, ExplosionEvent(u.pos, 11f, 0f, false, false, true), 24)
            offerCapped(audioEvents, AudioEvent.KillConfirm, 48)
            offerCapped(audioEvents, AudioEvent.Explosion((u.pos - physics.state.pos).length(), false, false), 48)
            offerCapped(hapticEvents, HapticEvent.KillPulse, 32)
        }
    }

    private fun evaluateMissionStatus() {
        if (wasMissionEnded || activeSpec.objectiveKind == ObjectiveKind.FREE_ROAM) return
        val total = when (activeSpec.objectiveKind) {
            ObjectiveKind.PASS_GATES -> gates.size
            ObjectiveKind.DESTROY_TARGETS -> ai.units.count { it.isObjectiveTarget }
            else -> 0
        }
        val done = when (activeSpec.objectiveKind) {
            ObjectiveKind.PASS_GATES -> gatesPassed
            ObjectiveKind.DESTROY_TARGETS -> ai.units.count { it.isObjectiveTarget && !it.alive }
            else -> 0
        }
        if (total > 0 && done >= total) {
            wasMissionEnded = true
            val finalScore = score + if (activeSpec.parTimeSec > 0f && missionTimeSec < activeSpec.parTimeSec) 400 else 0
            val stars = when {
                finalScore >= activeSpec.goldScore || (missionTimeSec <= activeSpec.parTimeSec && physics.state.health > physics.airframe.maxHealth * 0.6f) -> 3
                missionTimeSec <= activeSpec.parTimeSec * 1.45f -> 2
                else -> 1
            }
            offerCapped(audioEvents, AudioEvent.MissionComplete, 48)
            completedDebrief = DebriefResult(activeSpec.id, activeSpec.title, true, stars, finalScore, missionTimeSec, targetsDestroyed, gatesPassed, shotsFired, shotsHit, bombsDropped, (((physics.airframe.maxHealth - physics.state.health) / physics.airframe.maxHealth) * 100f).toInt(), maxSpeedObserved)
        } else if (physics.state.crashed) {
            wasMissionEnded = true
            offerCapped(audioEvents, AudioEvent.MissionFailed, 48)
            completedDebrief = DebriefResult(activeSpec.id, activeSpec.title, false, 0, score, missionTimeSec, targetsDestroyed, gatesPassed, shotsFired, shotsHit, bombsDropped, 100, maxSpeedObserved)
        }
    }

    private fun buildSnapshot(): RenderSnapshot {
        val st = physics.state
        val totalObj = when (activeSpec.objectiveKind) {
            ObjectiveKind.PASS_GATES -> gates.size
            ObjectiveKind.DESTROY_TARGETS -> ai.units.count { it.isObjectiveTarget }
            else -> 0
        }
        val doneObj = when (activeSpec.objectiveKind) {
            ObjectiveKind.PASS_GATES -> gatesPassed
            ObjectiveKind.DESTROY_TARGETS -> ai.units.count { it.isObjectiveTarget && !it.alive }
            else -> 0
        }
        val nextGateIdx = gates.firstOrNull { !it.passed }?.index ?: -1

        val alertPair: Pair<String?, Int> = when {
            st.crashed -> "PLATFORM LOST — PRESS RETRY" to 2
            flareTimer > 0.1f -> "FLARES DEPLOYED — LOCK BROKEN" to 0
            lastThreat.anyEngaging -> "INCOMING FIRE — EVADE / FLARES" to 2
            lastThreat.anyLocking -> "RADAR LOCK WARNING" to 2
            st.stalling -> "STALL WARNING — LOWER NOSE / THROTTLE UP" to 2
            st.gLoad > 7.5f -> "HIGH G-LOAD ${String.format(java.util.Locale.US, "%.1f", st.gLoad)}G" to 1
            st.batteryPct < 15f && settings.batteryDrainEnabled -> "CRITICAL POWER" to 2
            st.vortexRingActive -> "CAUTION: VORTEX RING STATE" to 1
            ballistics.gunOverheated -> "WEAPON OVERHEAT" to 1
            st.windAtDrone.length() > 12f -> "WIND SHEAR ${String.format(java.util.Locale.US, "%.0f", st.windAtDrone.length())} m/s" to 1
            st.afterburner -> "AFTERBURNER ACTIVE · M ${String.format(java.util.Locale.US, "%.2f", st.machRatio)}" to 0
            !weaponsArmed && activeSpec.objectiveKind == ObjectiveKind.DESTROY_TARGETS -> "TAP SAFE → ARMED TO FIRE" to 0
            else -> null to 0
        }

        val unitSnaps = ArrayList<UnitSnapshot>(ai.units.size)
        for (u in ai.units) {
            if (!u.alive) continue
            unitSnaps.add(UnitSnapshot(u.id, u.type, u.faction, u.pos, u.yawRad, u.pitchRad, u.turretYawRad, (u.hp / u.type.maxHp).coerceIn(0f, 1f), u.state == com.aerostrike.sim.core.ai.AiState.LOCKING, u.state == com.aerostrike.sim.core.ai.AiState.ENGAGE, u.isObjectiveTarget, u.wheelSpinRad, u.gunRecoil, u.rollRad, u.afterburnerOn, u.flareTimer > 0f))
        }
        val projSnaps = ArrayList<ProjectileSnapshot>()
        for (p in ballistics.projectiles) if (p.active) projSnaps.add(ProjectileSnapshot(p.pos, p.prevPos, p.faction == Faction.ENEMY))
        val bombSnaps = ArrayList<BombSnapshot>()
        for (b in ballistics.bombs) if (b.active) bombSnaps.add(BombSnapshot(b.pos, b.vel, b.type, b.isSubmunition))

        return RenderSnapshot(
            timeSec = simTimeSec,
            airframe = physics.airframe,
            dronePos = st.pos,
            droneVel = st.vel,
            droneRot = st.rot,
            rotorRpm = st.rotorRpmNorm.clone(),
            gimbalPitchDeg = st.gimbalPitchDeg,
            aglM = st.aglM,
            groundEffectActive = st.groundEffectActive,
            crashed = st.crashed,
            headingDeg = st.headingDeg,
            pitchDeg = st.pitchDeg,
            rollDeg = st.rollDeg,
            speedMs = st.speedMs,
            climbRateMs = st.climbRateMs,
            healthPct = (st.health / physics.airframe.maxHealth * 100f).coerceIn(0f, 100f),
            batteryPct = st.batteryPct,
            ammo = if (infiniteAmmoOverride || activeSpec.infiniteAmmo) 999 else ammo,
            maxAmmo = physics.airframe.maxAmmo,
            bombs = if (infiniteAmmoOverride || activeSpec.infiniteAmmo) 99 else bombs,
            maxBombs = physics.airframe.maxBombs,
            bombType = selectedBombType,
            gunHeat = ballistics.gunHeat,
            gunOverheated = ballistics.gunOverheated,
            weaponsArmed = weaponsArmed,
            flightMode = physics.flightMode,
            cameraMode = cameraMode,
            opticsMode = opticsMode,
            windAtDrone = st.windAtDrone,
            atmosphere = lastAtmosphere,
            weather = weather,
            ccip = lastCcip,
            units = unitSnaps,
            projectiles = projSnaps,
            activeBombs = bombSnaps,
            gates = gates.map { it.copy() },
            threat = lastThreat,
            hitMarkerAlpha = hitMarkerTimer,
            screenShake = screenShake,
            damageFlash = damageFlash,
            score = score,
            objectivesDone = doneObj,
            objectivesTotal = totalObj,
            vortexRingActive = st.vortexRingActive,
            missionTimeSec = missionTimeSec,
            alertBanner = alertPair.first,
            alertSeverity = alertPair.second,
            activeMissionCode = activeSpec.code,
            nacelleTiltDeg = st.nacelleTiltDeg,
            transitionAlpha = st.transitionAlpha,
            aoaDeg = st.aoaDeg,
            stalling = st.stalling,
            engineSpool = st.engineSpool,
            turretYawOffsetRad = st.turretYawOffsetRad,
            steeringAngle = st.steeringAngle,
            wheelSpinRad = st.wheelSpinRad,
            rotorSpinRad = st.rotorSpinRad,
            braking = st.braking,
            gunRecoil = st.gunRecoil,
            gunPitchRad = st.gunPitchRad,
            muzzleFlash = st.muzzleFlash,
            onSurface = st.onSurface,
            gLoad = st.gLoad,
            machRatio = st.machRatio,
            afterburner = st.afterburner,
            gearDeploy = st.gearDeploy,
            airbrake = st.airbrake,
            aileronDefl = st.aileronDefl,
            elevatorDefl = st.elevatorDefl,
            rudderDefl = st.rudderDefl,
            flareCount = if (infiniteAmmoOverride || activeSpec.infiniteAmmo) 99 else flareCount,
            flaresActive = flareTimer > 0f,
            lockedTargetId = lockedTargetId,
            lockedTargetLabel = lockedTargetLabel,
            lockedTargetHpRatio = lockedTargetHpRatio,
            lockedTargetDistM = lockedTargetDistM,
            lockedLeadPos = lockedLeadPos,
            nextGateIndex = nextGateIdx
        )
    }
}
