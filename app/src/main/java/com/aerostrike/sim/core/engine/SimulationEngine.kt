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
    data object ArmToggle : AudioEvent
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
    val isObjective: Boolean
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
    // Individual 5-platform telemetry & animation state
    val nacelleTiltDeg: Float,
    val transitionAlpha: Float,
    val aoaDeg: Float,
    val stalling: Boolean,
    val engineSpool: Float,
    val turretYawOffsetRad: Float,
    val onSurface: Boolean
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

    @Volatile var activeSpec: MissionSpec = MissionCatalog.openWorldSpec(
        BiomeType.COAST, WeatherType.CLEAR, TimeOfDayPreset.GOLDEN
    )
        private set

    @Volatile var weather: WeatherType = WeatherType.CLEAR
    @Volatile var timeHour: Float = 17.3f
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
    private var lastCcip = CcipSolution(false, Vec3.ZERO, 0f, 16f, false)

    init {
        loadMission(activeSpec, AirframeType.RECON_QUAD, hangarMode = true)
    }

    fun loadMission(spec: MissionSpec, airframe: AirframeType, hangarMode: Boolean = false) {
        // Naval USV automatically deploys in Coast ocean biome if another biome had no sea
        val effectiveBiome = if (airframe.category == PlatformCategory.NAVAL_USV && spec.biome != BiomeType.COAST) {
            BiomeType.COAST
        } else spec.biome

        activeSpec = spec.copy(biome = effectiveBiome)
        hangarPreview = hangarMode
        paused = false
        completedDebrief = null
        wasMissionEnded = false
        world = BiomeWorld(effectiveBiome)
        worldRevision++
        weather = spec.weather
        timeHour = spec.timeOfDay.hour
        weaponsArmed = false
        godMode = false
        infiniteAmmoOverride = spec.infiniteAmmo
        selectedBombType = BombType.HE_PRECISION
        opticsMode = if (spec.timeOfDay == TimeOfDayPreset.NIGHT && spec.id == "mis_blackout") {
            OpticsMode.NVG
        } else OpticsMode.NORMAL

        physics.airframe = airframe
        physics.flightMode = settings.defaultFlightMode

        // Platform-appropriate spawn placement
        val spawn = when (airframe.category) {
            PlatformCategory.NAVAL_USV -> Vec3(110f, 0.35f, 340f)
            PlatformCategory.LAND_UGV -> {
                val p = world.padPositions.firstOrNull() ?: Vec3(0f, world.heightAt(0f, 220f), 220f)
                Vec3(p.x, world.heightAt(p.x, p.z) + 0.12f, p.z)
            }
            PlatformCategory.FIXED_WING -> world.spawnPos + Vec3(0f, 46f, 80f)
            else -> world.spawnPos
        }

        physics.reset(spawn, 0f)
        ballistics.reset()
        ai.clear()
        gates.clear()
        audioEvents.clear()
        hapticEvents.clear()
        pendingExplosions.clear()
        pendingImpacts.clear()

        ammo = airframe.maxAmmo
        bombs = airframe.maxBombs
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

        spawnMissionEntities(activeSpec)
        latestSnapshot = buildSnapshot()
    }

    private fun spawnMissionEntities(spec: MissionSpec) {
        val densityScale = if (spec.category == com.aerostrike.sim.core.modes.PlayModeCategory.OPEN_WORLD) {
            settings.enemyAiDensity.coerceAtLeast(0.25f)
        } else 1f
        val rng = java.util.Random(spec.id.hashCode().toLong() + 42L)

        if (spec.gateCount > 0) {
            for (i in 0 until spec.gateCount) {
                val t = (i + 1).toFloat()
                val gx = world.spawnPos.x + sin(t * 0.72f) * (if (spec.id == "trn_slalom") 34f else 55f)
                val gz = world.spawnPos.z - t * (if (spec.id == "trn_hover") 48f else 78f)
                val baseH = world.surfaceHeightAt(gx, gz, 0f)
                val altOff = if (spec.id == "trn_hover") 9f + (i % 2) * 5f else 22f + (i % 3) * 8f
                gates.add(FlightGate(i, Vec3(gx, max(baseH, world.waterLevel) + altOff, gz), 0f, 12f))
            }
        }
        for (i in 0 until spec.rangeTargets) {
            val spreadX = (i - (spec.rangeTargets - 1) * 0.5f) * 48f
            val gz = world.spawnPos.z - 125f - (i % 2) * 55f
            val gy = world.surfaceHeightAt(world.spawnPos.x + spreadX, gz, 0f)
            ai.spawn(NpcType.TARGET_BUOY, Faction.ENEMY, Vec3(world.spawnPos.x + spreadX, gy + 1.5f, gz), isObjective = true)
        }
        val nTurrets = (spec.enemyTurrets * densityScale).toInt().let { if (spec.enemyTurrets > 0) max(1, it) else 0 }
        for (i in 0 until nTurrets) {
            ai.spawn(NpcType.AA_TURRET, Faction.ENEMY, pickTacticalSpot(i, nTurrets, rng, spec.biome == BiomeType.CITY), isObjective = true)
        }
        val nRadars = (spec.enemyRadars * densityScale).toInt().let { if (spec.enemyRadars > 0) max(1, it) else 0 }
        for (i in 0 until nRadars) {
            ai.spawn(NpcType.RADAR_SITE, Faction.ENEMY, pickTacticalSpot(i + 5, nRadars + 5, rng, spec.biome == BiomeType.CITY), isObjective = true)
        }
        val nTrucks = (spec.enemyTrucks * densityScale).toInt().let { if (spec.enemyTrucks > 0) max(1, it) else 0 }
        for (i in 0 until nTrucks) {
            val route = world.roadRoutes.getOrNull(i % max(1, world.roadRoutes.size))
            val start = route?.points?.getOrNull(i % route.points.size)
                ?: Vec3(-120f + i * 65f, world.heightAt(-120f + i * 65f, -60f), -60f)
            ai.spawn(NpcType.CONVOY_TRUCK, Faction.ENEMY, start + Vec3(0f, 1.2f, 0f), route = route, isObjective = true)
        }
        val nBoats = (spec.enemyBoats * densityScale).toInt().let { if (spec.enemyBoats > 0) max(1, it) else 0 }
        for (i in 0 until nBoats) {
            val route = world.seaRoutes.getOrNull(i % max(1, world.seaRoutes.size))
            val start = route?.points?.getOrNull((i * 2) % route.points.size) ?: Vec3(220f + i * 90f, 1f, 200f)
            ai.spawn(NpcType.PATROL_BOAT, Faction.ENEMY, start + Vec3(0f, 1f, 0f), route = route, isObjective = true)
        }
        val nDrones = (spec.enemyInterceptors * densityScale).toInt().let { if (spec.enemyInterceptors > 0) max(1, it) else 0 }
        for (i in 0 until nDrones) {
            val a = i * 2.1f + 0.6f
            val r = 210f + i * 45f
            val x = cos(a) * r
            val z = -120f + sin(a) * r
            val y = world.supportHeightBelow(Vec3(x, 120f, z), 0f) + 34f + (i % 2) * 14f
            ai.spawn(NpcType.INTERCEPT_DRONE, Faction.ENEMY, Vec3(x, y, z), isObjective = true)
        }
        if (spec.category != com.aerostrike.sim.core.modes.PlayModeCategory.TRAINING) {
            for (i in 0 until settings.friendlyAiCount) {
                ai.spawn(NpcType.WINGMAN, Faction.PLAYER, world.spawnPos + Vec3(if (i % 2 == 0) 20f else -20f, 12f, 18f), isObjective = false)
            }
        }
    }

    private fun pickTacticalSpot(idx: Int, total: Int, rng: java.util.Random, preferRoof: Boolean): Vec3 {
        if (preferRoof) {
            val roofBoxes = world.boxes.filter { it.height > 20f && it.height < 95f }
            if (roofBoxes.isNotEmpty()) {
                val b = roofBoxes[(idx * 7 + 3) % roofBoxes.size]
                return Vec3(b.cx, b.topY + 0.5f, b.cz)
            }
        }
        val anchorBoxes = world.boxes.filter { it.height in 6f..14f }
        if (idx < anchorBoxes.size) {
            val b = anchorBoxes[idx]
            val ox = b.cx + (if (idx % 2 == 0) b.halfX + 10f else -(b.halfX + 10f))
            val oz = b.cz + 8f
            return Vec3(ox, max(world.heightAt(ox, oz), world.waterLevel) + 0.4f, oz)
        }
        val angle = -1.9f + (idx.toFloat() / max(1, total)) * 3.0f
        val dist = 175f + rng.nextFloat() * 190f
        val x = world.spawnPos.x + sin(angle) * dist
        val z = world.spawnPos.z - cos(angle) * dist
        if (world.hasWater && world.heightAt(x, z) < world.waterLevel + 1.5f) {
            return Vec3(-60f + idx * 32f, max(3f, world.heightAt(-60f + idx * 32f, -260f)), -260f)
        }
        return Vec3(x, max(world.heightAt(x, z), world.waterLevel) + 0.4f, z)
    }

    fun toggleArm() {
        weaponsArmed = !weaponsArmed
        audioEvents.add(AudioEvent.ArmToggle)
        hapticEvents.add(HapticEvent.ArmDoubleClick)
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
        loadMission(activeSpec, physics.airframe, hangarMode = false)
    }

    fun update(frameDtRaw: Float) {
        val frameDt = frameDtRaw.coerceIn(0f, 0.05f)
        if (paused) return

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
                audioEvents.add(AudioEvent.Thunder(0.35f + ((simTimeSec * 3f) % 1.4f), 0.7f))
            }
        }

        lastAtmosphere = AtmosphereSolver.compute(timeHour, world.biome, weather, lightningFlash)

        if (hangarPreview) {
            for (i in 0..3) physics.state.rotorRpmNorm[i] = 0.48f + 0.04f * sin(simTimeSec * 3f + i)
            if (physics.airframe.category == PlatformCategory.VTOL) {
                physics.state.nacelleTiltDeg = 22f + sin(simTimeSec * 0.7f) * 20f
            } else if (physics.airframe.category == PlatformCategory.LAND_UGV) {
                physics.state.turretYawOffsetRad = sin(simTimeSec * 0.6f) * 0.55f
            } else if (physics.airframe.category == PlatformCategory.NAVAL_USV) {
                val wy = world.waveHeightAt(physics.state.pos.x, physics.state.pos.z, simTimeSec)
                physics.state.pos = Vec3(physics.state.pos.x, wy + 0.35f, physics.state.pos.z)
                physics.state.rot = Quat.fromYawPitchRoll(0f, sin(simTimeSec * 1.1f) * 0.03f, cos(simTimeSec * 0.9f) * 0.04f)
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

    private fun fixedTick(dt: Float) {
        missionTimeSec += dt
        ballistics.updateTimers(dt)

        val effectiveInput = if (physics.state.crashed) PilotInput() else currentInput
        val collided = physics.step(dt, effectiveInput, world, settings, simTimeSec, weather)
        if (collided) {
            screenShake = (screenShake + 0.65f).coerceAtMost(1.2f)
            damageFlash = 0.85f
            audioEvents.add(AudioEvent.CrashImpact)
            hapticEvents.add(HapticEvent.HitImpact)
        }
        if (physics.state.speedMs > maxSpeedObserved) maxSpeedObserved = physics.state.speedMs

        val isSurfacePlatform = physics.airframe.category == PlatformCategory.NAVAL_USV || physics.airframe.category == PlatformCategory.LAND_UGV
        val aimRot = if (isSurfacePlatform) {
            physics.state.rot * Quat.fromAxisAngle(Vec3.UP, physics.state.turretYawOffsetRad)
        } else physics.state.rot

        val inf = infiniteAmmoOverride || activeSpec.infiniteAmmo
        if (weaponsArmed && !physics.state.crashed) {
            if (effectiveInput.fireGun && (inf || ammo > 0)) {
                val noseDir = aimRot.rotate(Vec3(0f, if (isSurfacePlatform) 0.04f else -0.05f, -1f)).normalized()
                val muzzlePos = physics.state.pos + noseDir * (if (isSurfacePlatform) 2.2f else 1.2f) +
                    aimRot.rotate(Vec3(0f, if (isSurfacePlatform) 1.3f else -0.2f, 0f))
                if (ballistics.fireAutocannon(muzzlePos, noseDir, physics.state.vel)) {
                    if (!inf) ammo = max(0, ammo - 1)
                    shotsFired++
                    physics.applyRecoil(noseDir * -0.45f)
                    screenShake = (screenShake + 0.06f).coerceAtMost(1f)
                    audioEvents.add(AudioEvent.GunFire)
                    hapticEvents.add(HapticEvent.GunTick)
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
                    audioEvents.add(if (isSurfacePlatform) AudioEvent.CannonBlast else AudioEvent.BombDrop)
                    hapticEvents.add(if (isSurfacePlatform) HapticEvent.CannonKick else HapticEvent.BombRelease)
                }
            }
        }
        if (!effectiveInput.dropBomb) dropLatch = false

        // CCIP predictor (air bomb drop OR parabolic mortar shell arc for USV/UGV!)
        val ccipStartPos = if (isSurfacePlatform) physics.state.pos + Vec3(0f, 2.2f, 0f) else physics.state.pos
        val ccipStartVel = if (isSurfacePlatform) {
            aimRot.rotate(Vec3(0f, 0f, -1f)) * 68f + Vec3(0f, 36.2f, 0f)
        } else physics.state.vel
        lastCcip = ballistics.computeCcip(ccipStartPos, ccipStartVel, physics.state.windAtDrone, selectedBombType, world, simTimeSec)

        expBuffer.clear()
        impBuffer.clear()
        ballistics.step(dt, world, physics.state.windAtDrone, simTimeSec, expBuffer, impBuffer)
        resolveProjectileEntityHits()

        for (i in expBuffer.indices) {
            val e = expBuffer[i]
            pendingExplosions.add(e)
            ai.notifyExplosion(e.pos, e.radius)
            val dist = (e.pos - physics.state.pos).length()
            val prox = (1f - dist / 190f).coerceIn(0f, 1f)
            if (!e.isSmoke) {
                screenShake = (screenShake + prox * 0.95f).coerceAtMost(1.4f)
                if (prox > 0.15f) hapticEvents.add(HapticEvent.ExplosionRumble(prox))
            }
            audioEvents.add(AudioEvent.Explosion(dist, e.isWater, e.isSmoke))
            if (!e.isSmoke && e.damage > 0f) {
                for (u in ai.units) {
                    if (!u.alive) continue
                    val d = (u.pos - e.pos).length()
                    if (d <= e.radius + u.type.radiusM) {
                        val falloff = (1f - d / (e.radius + u.type.radiusM + 1f)).coerceIn(0.25f, 1f)
                        damageUnit(u, e.damage * falloff)
                    }
                }
                if (!godMode && settings.crashDamageEnabled && dist < e.radius * 0.85f) {
                    physics.applyDamage(e.damage * 0.35f * (1f - dist / (e.radius * 0.85f)), true)
                    damageFlash = 0.7f
                    hapticEvents.add(HapticEvent.HitImpact)
                }
            }
        }
        for (i in impBuffer.indices) pendingImpacts.add(impBuffer[i])

        lastThreat = ai.step(dt, simTimeSec, physics.state.pos, physics.state.vel, !physics.state.crashed, world, ballistics, settings.aiAggression)

        for (g in gates) {
            if (!g.passed && (physics.state.pos - g.pos).length() < g.radiusM) {
                g.passed = true
                gatesPassed++
                score += 200
                audioEvents.add(AudioEvent.GatePass)
                hapticEvents.add(HapticEvent.ArmDoubleClick)
            }
        }
        evaluateMissionStatus()
    }

    private fun resolveProjectileEntityHits() {
        for (p in ballistics.projectiles) {
            if (!p.active) continue
            if (p.faction == Faction.PLAYER) {
                for (u in ai.units) {
                    if (!u.alive || u.faction == Faction.PLAYER) continue
                    if ((p.pos - (u.pos + Vec3(0f, 1.5f, 0f))).length() <= u.type.radiusM + 1.4f) {
                        p.active = false
                        shotsHit++
                        hitMarkerTimer = 1.0f
                        pendingImpacts.add(ImpactEvent(p.pos, false, true))
                        damageUnit(u, p.damage)
                        audioEvents.add(AudioEvent.HitConfirm)
                        break
                    }
                }
            } else if (!physics.state.crashed && !godMode) {
                if ((p.pos - physics.state.pos).length() < 2.6f) {
                    p.active = false
                    physics.applyDamage(p.damage, settings.crashDamageEnabled)
                    damageFlash = (damageFlash + 0.55f).coerceAtMost(1f)
                    screenShake = (screenShake + 0.35f).coerceAtMost(1.2f)
                    audioEvents.add(AudioEvent.CrashImpact)
                    hapticEvents.add(HapticEvent.HitImpact)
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
            pendingExplosions.add(ExplosionEvent(u.pos, 11f, 0f, false, false, true))
            audioEvents.add(AudioEvent.KillConfirm)
            audioEvents.add(AudioEvent.Explosion((u.pos - physics.state.pos).length(), false, false))
            hapticEvents.add(HapticEvent.KillPulse)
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
            audioEvents.add(AudioEvent.MissionComplete)
            completedDebrief = DebriefResult(activeSpec.id, activeSpec.title, true, stars, finalScore, missionTimeSec, targetsDestroyed, gatesPassed, shotsFired, shotsHit, bombsDropped, (((physics.airframe.maxHealth - physics.state.health) / physics.airframe.maxHealth) * 100f).toInt(), maxSpeedObserved)
        } else if (physics.state.crashed) {
            wasMissionEnded = true
            audioEvents.add(AudioEvent.MissionFailed)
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

        val alertPair: Pair<String?, Int> = when {
            st.crashed -> "PLATFORM LOST — PRESS RETRY" to 2
            lastThreat.anyEngaging -> "INCOMING AA FIRE — EVADE" to 2
            lastThreat.anyLocking -> "RADAR LOCK WARNING" to 2
            st.stalling -> "STALL WARNING — LOWER NOSE / THROTTLE UP" to 2
            st.batteryPct < 15f && settings.batteryDrainEnabled -> "CRITICAL POWER" to 2
            st.vortexRingActive -> "CAUTION: VORTEX RING STATE" to 1
            ballistics.gunOverheated -> "WEAPON OVERHEAT" to 1
            st.windAtDrone.length() > 12f -> "WIND SHEAR ${String.format(java.util.Locale.US, "%.0f", st.windAtDrone.length())} m/s" to 1
            !weaponsArmed && activeSpec.objectiveKind == ObjectiveKind.DESTROY_TARGETS -> "WEAPONS SAFE — TOGGLE ARM" to 0
            else -> null to 0
        }

        val unitSnaps = ArrayList<UnitSnapshot>(ai.units.size)
        for (u in ai.units) {
            if (!u.alive) continue
            unitSnaps.add(UnitSnapshot(u.id, u.type, u.faction, u.pos, u.yawRad, u.pitchRad, u.turretYawRad, (u.hp / u.type.maxHp).coerceIn(0f, 1f), u.state == com.aerostrike.sim.core.ai.AiState.LOCKING, u.state == com.aerostrike.sim.core.ai.AiState.ENGAGE, u.isObjectiveTarget))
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
            onSurface = st.onSurface
        )
    }
}
