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
import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.modes.DebriefResult
import com.aerostrike.sim.core.modes.FlightGate
import com.aerostrike.sim.core.modes.MissionSpec
import com.aerostrike.sim.core.modes.ObjectiveKind
import com.aerostrike.sim.core.physics.DronePhysics
import com.aerostrike.sim.core.physics.PilotInput
import com.aerostrike.sim.core.settings.AirframeType
import com.aerostrike.sim.core.settings.BombType
import com.aerostrike.sim.core.settings.CameraMode
import com.aerostrike.sim.core.settings.FlightMode
import com.aerostrike.sim.core.settings.OpticsMode
import com.aerostrike.sim.core.settings.SimSettings
import com.aerostrike.sim.core.settings.WeatherType
import com.aerostrike.sim.core.world.AtmosphereSolver
import com.aerostrike.sim.core.world.AtmosphereState
import com.aerostrike.sim.core.world.BiomeWorld
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

sealed interface AudioEvent {
    data object GunFire : AudioEvent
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

data class ScorchMark(val pos: Vec3, val radius: Float, val isWater: Boolean, val ageSec: Float)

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

data class ProjectileSnapshot(
    val pos: Vec3,
    val prevPos: Vec3,
    val isEnemy: Boolean
)

data class BombSnapshot(
    val pos: Vec3,
    val vel: Vec3,
    val type: BombType,
    val isSub: Boolean
)

/**
 * Immutable frame snapshot read by GLES 3.0 renderer & 60Hz HUD Canvas with zero lock contention.
 */
data class RenderSnapshot(
    val timeSec: Float,
    val airframe: AirframeType,
    val dronePos: Vec3,
    val droneVel: Vec3,
    val droneRot: com.aerostrike.sim.core.math.Quat,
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
    val alertSeverity: Int, // 0=Advisory, 1=Caution, 2=Warning
    val activeMissionCode: String
)

/**
 * Core orchestrator running fixed 120 Hz simulation loop independently of Android UI / GL threads.
 */
class SimulationEngine(
    @Volatile var settings: SimSettings = SimSettings()
) {
    var world: BiomeWorld = BiomeWorld(com.aerostrike.sim.core.settings.BiomeType.COAST)
        private set
    val physics = DronePhysics()
    val ballistics = BallisticsSystem()
    val ai = AiSystem()

    val audioEvents = ConcurrentLinkedQueue<AudioEvent>()
    val pendingExplosions = ConcurrentLinkedQueue<ExplosionEvent>()
    val pendingImpacts = ConcurrentLinkedQueue<ImpactEvent>()

    @Volatile var activeSpec: MissionSpec = com.aerostrike.sim.core.modes.MissionCatalog.openWorldSpec(
        com.aerostrike.sim.core.settings.BiomeType.COAST,
        WeatherType.CLEAR,
        com.aerostrike.sim.core.settings.TimeOfDayPreset.GOLDEN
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
        activeSpec = spec
        hangarPreview = hangarMode
        paused = false
        completedDebrief = null
        wasMissionEnded = false
        world = BiomeWorld(spec.biome)
        worldRevision++
        weather = spec.weather
        timeHour = spec.timeOfDay.hour
        weaponsArmed = false
        godMode = false
        infiniteAmmoOverride = spec.infiniteAmmo
        selectedBombType = BombType.HE_PRECISION
        opticsMode = if (spec.timeOfDay == com.aerostrike.sim.core.settings.TimeOfDayPreset.NIGHT && spec.id == "mis_blackout") {
            OpticsMode.NVG
        } else OpticsMode.NORMAL

        physics.airframe = airframe
        physics.flightMode = settings.defaultFlightMode
        physics.reset(world.spawnPos, 0f)
        ballistics.reset()
        ai.clear()
        gates.clear()
        audioEvents.clear()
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

        spawnMissionEntities(spec)
        latestSnapshot = buildSnapshot()
    }

    private fun spawnMissionEntities(spec: MissionSpec) {
        val densityScale = if (spec.category == com.aerostrike.sim.core.modes.PlayModeCategory.OPEN_WORLD) {
            settings.enemyAiDensity.coerceAtLeast(0.25f)
        } else 1f
        val rng = java.util.Random(spec.id.hashCode().toLong() + 42L)

        // Gates for training drills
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

        // Static range targets for training
        for (i in 0 until spec.rangeTargets) {
            val spreadX = (i - (spec.rangeTargets - 1) * 0.5f) * 48f
            val gz = world.spawnPos.z - 125f - (i % 2) * 55f
            val gy = world.surfaceHeightAt(world.spawnPos.x + spreadX, gz, 0f)
            ai.spawn(NpcType.TARGET_BUOY, Faction.ENEMY, Vec3(world.spawnPos.x + spreadX, gy + 1.5f, gz), isObjective = true)
        }

        // Turrets (placed near bunkers/rooftops/ridges)
        val nTurrets = (spec.enemyTurrets * densityScale).toInt().let { if (spec.enemyTurrets > 0) max(1, it) else 0 }
        for (i in 0 until nTurrets) {
            val pos = pickTacticalSpot(i, nTurrets, rng, preferRoof = (spec.biome == com.aerostrike.sim.core.settings.BiomeType.CITY))
            ai.spawn(NpcType.AA_TURRET, Faction.ENEMY, pos, isObjective = true)
        }

        // Radars
        val nRadars = (spec.enemyRadars * densityScale).toInt().let { if (spec.enemyRadars > 0) max(1, it) else 0 }
        for (i in 0 until nRadars) {
            val pos = pickTacticalSpot(i + 5, nRadars + 5, rng, preferRoof = (spec.biome == com.aerostrike.sim.core.settings.BiomeType.CITY))
            ai.spawn(NpcType.RADAR_SITE, Faction.ENEMY, pos, isObjective = true)
        }

        // Trucks
        val nTrucks = (spec.enemyTrucks * densityScale).toInt().let { if (spec.enemyTrucks > 0) max(1, it) else 0 }
        for (i in 0 until nTrucks) {
            val route = world.roadRoutes.getOrNull(i % max(1, world.roadRoutes.size))
            val start = route?.points?.getOrNull(i % route.points.size)
                ?: Vec3(-120f + i * 65f, world.heightAt(-120f + i * 65f, -60f), -60f)
            ai.spawn(NpcType.CONVOY_TRUCK, Faction.ENEMY, start + Vec3(0f, 1.2f, 0f), route = route, isObjective = true)
        }

        // Patrol boats (Coast)
        val nBoats = (spec.enemyBoats * densityScale).toInt().let { if (spec.enemyBoats > 0) max(1, it) else 0 }
        for (i in 0 until nBoats) {
            val route = world.seaRoutes.getOrNull(i % max(1, world.seaRoutes.size))
            val start = route?.points?.getOrNull((i * 2) % route.points.size) ?: Vec3(220f + i * 90f, 1f, 200f)
            ai.spawn(NpcType.PATROL_BOAT, Faction.ENEMY, start + Vec3(0f, 1f, 0f), route = route, isObjective = true)
        }

        // Enemy Intercept drones
        val nDrones = (spec.enemyInterceptors * densityScale).toInt().let { if (spec.enemyInterceptors > 0) max(1, it) else 0 }
        for (i in 0 until nDrones) {
            val a = i * 2.1f + 0.6f
            val r = 210f + i * 45f
            val x = cos(a) * r
            val z = -120f + sin(a) * r
            val y = world.supportHeightBelow(Vec3(x, 120f, z), 0f) + 34f + (i % 2) * 14f
            ai.spawn(NpcType.INTERCEPT_DRONE, Faction.ENEMY, Vec3(x, y, z), isObjective = true)
        }

        // Friendly Wingmen (only in Open World or multi-target Missions)
        if (spec.category != com.aerostrike.sim.core.modes.PlayModeCategory.TRAINING) {
            for (i in 0 until settings.friendlyAiCount) {
                ai.spawn(
                    NpcType.WINGMAN,
                    Faction.PLAYER,
                    world.spawnPos + Vec3(if (i % 2 == 0) 20f else -20f, 5f, 18f),
                    isObjective = false
                )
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
        var y = max(world.heightAt(x, z), world.waterLevel)
        if (world.hasWater && world.heightAt(x, z) < world.waterLevel + 1.5f) {
            // Pull back toward spawn island if spot landed in deep water
            return Vec3(-60f + idx * 32f, max(3f, world.heightAt(-60f + idx * 32f, -260f)), -260f)
        }
        return Vec3(x, y + 0.4f, z)
    }

    fun toggleArm() {
        weaponsArmed = !weaponsArmed
        audioEvents.add(AudioEvent.ArmToggle)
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
        physics.reset(world.spawnPos, 0f)
        ammo = physics.airframe.maxAmmo
        bombs = physics.airframe.maxBombs
        ballistics.reset()
        completedDebrief = null
        wasMissionEnded = false
    }

    /**
     * Advance simulation by wall-clock frame delta (seconds), internally subdivided to fixed 120 Hz ticks.
     */
    fun update(frameDtRaw: Float) {
        val frameDt = frameDtRaw.coerceIn(0f, 0.05f)
        if (paused) return

        simTimeSec += frameDt
        if (hitMarkerTimer > 0f) hitMarkerTimer = (hitMarkerTimer - frameDt * 3.8f).coerceAtLeast(0f)
        if (screenShake > 0f) screenShake = (screenShake - frameDt * 2.4f).coerceAtLeast(0f)
        if (damageFlash > 0f) damageFlash = (damageFlash - frameDt * 2.6f).coerceAtLeast(0f)
        if (lightningFlash > 0f) lightningFlash = (lightningFlash - frameDt * 3.2f).coerceAtLeast(0f)

        // Storm lightning strikes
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
            // Gentle idle rotor spin & camera showcase over live biome
            for (i in 0..3) physics.state.rotorRpmNorm[i] = 0.42f + 0.04f * sin(simTimeSec * 3f + i)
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
        }
        if (physics.state.speedMs > maxSpeedObserved) maxSpeedObserved = physics.state.speedMs

        // Handle player weapon inputs (enforces SAFE/ARM gate per MIL-STD-1472H [5.1.3.1.7])
        val inf = infiniteAmmoOverride || activeSpec.infiniteAmmo
        if (weaponsArmed && !physics.state.crashed) {
            if (effectiveInput.fireGun && (inf || ammo > 0)) {
                val noseDir = physics.state.rot.rotate(Vec3(0f, -0.06f, -1f)).normalized()
                val muzzlePos = physics.state.pos + noseDir * 0.9f + physics.state.rot.rotate(Vec3(0f, -0.2f, 0f))
                if (ballistics.fireAutocannon(muzzlePos, noseDir, physics.state.vel)) {
                    if (!inf) ammo = max(0, ammo - 1)
                    shotsFired++
                    physics.applyRecoil(noseDir * -0.35f)
                    screenShake = (screenShake + 0.06f).coerceAtMost(1f)
                    audioEvents.add(AudioEvent.GunFire)
                }
            }
            if (effectiveInput.dropBomb && !dropLatch && (inf || bombs > 0)) {
                if (ballistics.dropBomb(physics.state.pos, physics.state.vel, selectedBombType)) {
                    if (!inf) bombs = max(0, bombs - 1)
                    bombsDropped++
                    dropLatch = true
                    audioEvents.add(AudioEvent.BombDrop)
                }
            }
        }
        if (!effectiveInput.dropBomb) dropLatch = false

        // Compute wind-compensated CCIP reticle solution
        lastCcip = ballistics.computeCcip(
            physics.state.pos,
            physics.state.vel,
            physics.state.windAtDrone,
            selectedBombType,
            world,
            simTimeSec
        )

        // Step ballistics & collect explosions / impacts
        expBuffer.clear()
        impBuffer.clear()
        ballistics.step(dt, world, physics.state.windAtDrone, simTimeSec, expBuffer, impBuffer)

        // Resolve bullet hits against NPCs and player drone
        resolveProjectileEntityHits()

        // Resolve explosions (damage falloff + AI panic + audio + VFX)
        for (i in expBuffer.indices) {
            val e = expBuffer[i]
            pendingExplosions.add(e)
            ai.notifyExplosion(e.pos, e.radius)
            val dist = (e.pos - physics.state.pos).length()
            if (!e.isSmoke) {
                screenShake = (screenShake + (1f - dist / 180f).coerceIn(0f, 1f) * 0.95f).coerceAtMost(1.4f)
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
                // Self-splash check
                if (!godMode && settings.crashDamageEnabled && dist < e.radius * 0.85f) {
                    val dmg = e.damage * 0.35f * (1f - dist / (e.radius * 0.85f))
                    physics.applyDamage(dmg, true)
                    damageFlash = 0.7f
                }
            }
        }
        for (i in impBuffer.indices) {
            pendingImpacts.add(impBuffer[i])
        }

        // Step AI NPCs
        lastThreat = ai.step(
            dt, simTimeSec,
            physics.state.pos, physics.state.vel,
            !physics.state.crashed, world, ballistics, settings.aiAggression
        )

        // Check gate passes
        for (g in gates) {
            if (!g.passed && (physics.state.pos - g.pos).length() < g.radiusM) {
                g.passed = true
                gatesPassed++
                score += 200
                audioEvents.add(AudioEvent.GatePass)
            }
        }

        // Evaluate mission win/fail conditions
        evaluateMissionStatus()
    }

    private fun resolveProjectileEntityHits() {
        for (p in ballistics.projectiles) {
            if (!p.active) continue
            if (p.faction == Faction.PLAYER) {
                for (u in ai.units) {
                    if (!u.alive || u.faction == Faction.PLAYER) continue
                    val d = (p.pos - (u.pos + Vec3(0f, 1.5f, 0f))).length()
                    if (d <= u.type.radiusM + 1.2f) {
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
                val d = (p.pos - physics.state.pos).length()
                if (d < 2.2f) {
                    p.active = false
                    physics.applyDamage(p.damage, settings.crashDamageEnabled)
                    damageFlash = (damageFlash + 0.55f).coerceAtMost(1f)
                    screenShake = (screenShake + 0.35f).coerceAtMost(1.2f)
                    audioEvents.add(AudioEvent.CrashImpact)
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
        }
    }

    private fun evaluateMissionStatus() {
        if (wasMissionEnded || activeSpec.objectiveKind == ObjectiveKind.FREE_ROAM) return
        val totalObjectives = when (activeSpec.objectiveKind) {
            ObjectiveKind.PASS_GATES -> gates.size
            ObjectiveKind.DESTROY_TARGETS -> ai.units.count { it.isObjectiveTarget }
            else -> 0
        }
        val doneObjectives = when (activeSpec.objectiveKind) {
            ObjectiveKind.PASS_GATES -> gatesPassed
            ObjectiveKind.DESTROY_TARGETS -> ai.units.count { it.isObjectiveTarget && !it.alive }
            else -> 0
        }

        if (totalObjectives > 0 && doneObjectives >= totalObjectives) {
            wasMissionEnded = true
            val timeBonus = if (activeSpec.parTimeSec > 0f && missionTimeSec < activeSpec.parTimeSec) 400 else 0
            val finalScore = score + timeBonus
            val stars = when {
                finalScore >= activeSpec.goldScore || (missionTimeSec <= activeSpec.parTimeSec && physics.state.health > physics.airframe.maxHealth * 0.6f) -> 3
                missionTimeSec <= activeSpec.parTimeSec * 1.45f -> 2
                else -> 1
            }
            audioEvents.add(AudioEvent.MissionComplete)
            completedDebrief = DebriefResult(
                specId = activeSpec.id,
                title = activeSpec.title,
                victory = true,
                stars = stars,
                score = finalScore,
                flightTimeSec = missionTimeSec,
                targetsDestroyed = targetsDestroyed,
                gatesPassed = gatesPassed,
                shotsFired = shotsFired,
                shotsHit = shotsHit,
                bombsDropped = bombsDropped,
                damageTakenPct = (((physics.airframe.maxHealth - physics.state.health) / physics.airframe.maxHealth) * 100f).toInt(),
                maxSpeedMs = maxSpeedObserved
            )
        } else if (physics.state.crashed) {
            wasMissionEnded = true
            audioEvents.add(AudioEvent.MissionFailed)
            completedDebrief = DebriefResult(
                specId = activeSpec.id,
                title = activeSpec.title,
                victory = false,
                stars = 0,
                score = score,
                flightTimeSec = missionTimeSec,
                targetsDestroyed = targetsDestroyed,
                gatesPassed = gatesPassed,
                shotsFired = shotsFired,
                shotsHit = shotsHit,
                bombsDropped = bombsDropped,
                damageTakenPct = 100,
                maxSpeedMs = maxSpeedObserved
            )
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

        // Alert hierarchy per MIL-STD-1472H [5.7.1.7]: Warning(2) > Caution(1) > Advisory(0)
        val alertPair: Pair<String?, Int> = when {
            st.crashed -> "AIRFRAME LOST — PRESS RETRY" to 2
            lastThreat.anyEngaging -> "INCOMING AA FIRE — EVADE" to 2
            lastThreat.anyLocking -> "RADAR LOCK WARNING" to 2
            st.batteryPct < 15f && settings.batteryDrainEnabled -> "CRITICAL BATTERY" to 2
            st.vortexRingActive -> "CAUTION: VORTEX RING STATE" to 1
            ballistics.gunOverheated -> "CANNON OVERHEAT" to 1
            st.windAtDrone.length() > 12f -> "WIND SHEAR ${String.format(java.util.Locale.US, "%.0f", st.windAtDrone.length())} m/s" to 1
            st.batteryPct < 30f && settings.batteryDrainEnabled -> "LOW BATTERY" to 1
            !weaponsArmed && activeSpec.objectiveKind == ObjectiveKind.DESTROY_TARGETS -> "WEAPONS SAFE — TOGGLE ARM" to 0
            else -> null to 0
        }

        val unitSnaps = ArrayList<UnitSnapshot>(ai.units.size)
        for (u in ai.units) {
            if (!u.alive) continue
            unitSnaps.add(
                UnitSnapshot(
                    id = u.id,
                    type = u.type,
                    faction = u.faction,
                    pos = u.pos,
                    yawRad = u.yawRad,
                    pitchRad = u.pitchRad,
                    turretYawRad = u.turretYawRad,
                    hpRatio = (u.hp / u.type.maxHp).coerceIn(0f, 1f),
                    isLocking = u.state == com.aerostrike.sim.core.ai.AiState.LOCKING,
                    isEngaging = u.state == com.aerostrike.sim.core.ai.AiState.ENGAGE,
                    isObjective = u.isObjectiveTarget
                )
            )
        }

        val projSnaps = ArrayList<ProjectileSnapshot>()
        for (p in ballistics.projectiles) {
            if (p.active) projSnaps.add(ProjectileSnapshot(p.pos, p.prevPos, p.faction == Faction.ENEMY))
        }

        val bombSnaps = ArrayList<BombSnapshot>()
        for (b in ballistics.bombs) {
            if (b.active) bombSnaps.add(BombSnapshot(b.pos, b.vel, b.type, b.isSubmunition))
        }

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
            activeMissionCode = activeSpec.code
        )
    }
}
