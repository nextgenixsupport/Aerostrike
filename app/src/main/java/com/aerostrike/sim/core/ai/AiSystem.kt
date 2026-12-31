package com.aerostrike.sim.core.ai

import com.aerostrike.sim.core.combat.BallisticsSystem
import com.aerostrike.sim.core.combat.Faction
import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.world.BiomeWorld
import com.aerostrike.sim.core.world.WaypointRoute
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

enum class NpcType(
    val label: String,
    val maxHp: Float,
    val scoreValue: Int,
    val radiusM: Float,
    val isHot: Boolean,
    val hitCenterY: Float = 1.6f,
    val hitHalfH: Float = 2.0f
) {
    AA_TURRET("AA TURRET", 75f, 350, 4.4f, true, hitCenterY = 2.2f, hitHalfH = 2.5f),
    RADAR_SITE("RADAR", 95f, 400, 6.0f, true, hitCenterY = 3.2f, hitHalfH = 3.8f),
    CONVOY_TRUCK("TRUCK", 60f, 250, 4.8f, true, hitCenterY = 1.6f, hitHalfH = 2.0f),
    ENEMY_TANK("BATTLE TANK", 145f, 500, 5.4f, true, hitCenterY = 2.0f, hitHalfH = 2.6f),
    PATROL_BOAT("PATROL BOAT", 105f, 450, 7.6f, true, hitCenterY = 1.8f, hitHalfH = 2.4f),
    INTERCEPT_DRONE("INTERCEPTOR", 42f, 300, 3.0f, true, hitCenterY = 0.2f, hitHalfH = 1.8f),
    FIGHTER_JET("FIGHTER JET", 115f, 650, 5.8f, true, hitCenterY = 0.3f, hitHalfH = 2.6f),
    WINGMAN("WINGMAN", 140f, 0, 4.4f, true, hitCenterY = 0.2f, hitHalfH = 2.0f),
    TARGET_BUOY("RANGE TGT", 30f, 150, 5.5f, true, hitCenterY = 1.6f, hitHalfH = 2.6f)
}

enum class AiState {
    PATROL,
    ALERT,
    LOCKING,
    ENGAGE,
    EVADE,
    DESTROYED
}

data class NpcUnit(
    val id: Int,
    val type: NpcType,
    val faction: Faction,
    var pos: Vec3,
    var vel: Vec3 = Vec3.ZERO,
    var yawRad: Float = 0f,
    var pitchRad: Float = 0f,
    var rollRad: Float = 0f,
    var turretYawRad: Float = 0f,
    var wheelSpinRad: Float = 0f,
    var gunRecoil: Float = 0f,
    var afterburnerOn: Boolean = false,
    var flareTimer: Float = 0f,
    var hp: Float = type.maxHp,
    var state: AiState = AiState.PATROL,
    var lockTimer: Float = 0f,
    var fireTimer: Float = 0f,
    var stateTimer: Float = 0f,
    var route: WaypointRoute? = null,
    var waypointIdx: Int = 0,
    var evadeDir: Vec3 = Vec3.ZERO,
    var isObjectiveTarget: Boolean = false
) {
    val alive: Boolean get() = state != AiState.DESTROYED && hp > 0f
}

/**
 * Callback events emitted by AI FSM for audio alerts & HUD threat indicators.
 */
data class AiThreatStatus(
    val anyLocking: Boolean,
    val anyEngaging: Boolean,
    val nearestThreatDirRad: Float,
    val nearestThreatDistM: Float,
    val lockingUnitId: Int
)

/**
 * Deterministic FSM + 3D Steering AI manager for AA turrets, intercept drones,
 * convoy vehicles, wave-buoyant patrol boats, and friendly wingmen.
 */
class AiSystem {
    val units = ArrayList<NpcUnit>()
    private var nextId = 1

    fun clear() {
        units.clear()
        nextId = 1
    }

    fun spawn(
        type: NpcType,
        faction: Faction,
        pos: Vec3,
        route: WaypointRoute? = null,
        isObjective: Boolean = false
    ): NpcUnit {
        val u = NpcUnit(
            id = nextId++,
            type = type,
            faction = faction,
            pos = pos,
            route = route,
            isObjectiveTarget = isObjective
        )
        units.add(u)
        return u
    }

    fun notifyExplosion(pos: Vec3, radius: Float) {
        val panicRange = radius * 3.2f
        for (i in units.indices) {
            val u = units[i]
            if (!u.alive || u.faction == Faction.PLAYER) continue
            val d = (u.pos - pos).length()
            if (d < panicRange && (u.type == NpcType.CONVOY_TRUCK || u.type == NpcType.INTERCEPT_DRONE)) {
                u.state = AiState.EVADE
                u.stateTimer = 3.5f
                u.evadeDir = (u.pos - pos).normalized()
            }
        }
    }

    fun step(
        dt: Float,
        timeSec: Float,
        playerPos: Vec3,
        playerVel: Vec3,
        playerAlive: Boolean,
        world: BiomeWorld,
        ballistics: BallisticsSystem,
        aggression: Float,
        playerFlaresActive: Boolean = false
    ): AiThreatStatus {
        var anyLock = false
        var anyEngage = false
        var nearestDist = Float.MAX_VALUE
        var nearestDir = 0f
        var lockId = -1

        val effectivePlayerAlive = playerAlive && !playerFlaresActive

        for (i in units.indices) {
            val u = units[i]
            if (!u.alive) continue
            if (u.gunRecoil > 0f) u.gunRecoil = (u.gunRecoil - dt * 4.5f).coerceAtLeast(0f)
            if (u.flareTimer > 0f) u.flareTimer = (u.flareTimer - dt).coerceAtLeast(0f)

            val toPlayer = playerPos - u.pos
            val dist = toPlayer.length()

            when (u.type) {
                NpcType.AA_TURRET -> updateTurret(u, dt, toPlayer, dist, playerPos, playerVel, effectivePlayerAlive, world, ballistics, aggression, 320f)
                NpcType.RADAR_SITE -> {
                    u.turretYawRad += dt * 1.4f
                    if (effectivePlayerAlive && dist < 440f && world.hasLineOfSight(u.pos + Vec3(0f, 8f, 0f), playerPos, 12)) {
                        u.state = AiState.ALERT
                    } else {
                        u.state = AiState.PATROL
                    }
                }
                NpcType.CONVOY_TRUCK -> updateTruck(u, dt, world, 10.2f)
                NpcType.ENEMY_TANK -> {
                    updateTruck(u, dt, world, 6.6f)
                    if (u.faction == Faction.ENEMY) {
                        updateTurret(u, dt, toPlayer, dist, playerPos, playerVel, effectivePlayerAlive, world, ballistics, aggression * 0.85f, 340f)
                    }
                }
                NpcType.PATROL_BOAT -> updateBoat(u, dt, timeSec, toPlayer, dist, playerPos, playerVel, effectivePlayerAlive, world, ballistics, aggression)
                NpcType.INTERCEPT_DRONE -> updateInterceptor(u, dt, timeSec, toPlayer, dist, playerPos, playerVel, effectivePlayerAlive, world, ballistics, aggression)
                NpcType.FIGHTER_JET -> updateFighterJet(u, dt, timeSec, toPlayer, dist, playerPos, playerVel, effectivePlayerAlive, world, ballistics, aggression)
                NpcType.WINGMAN -> updateWingman(u, dt, timeSec, playerPos, world, ballistics)
                NpcType.TARGET_BUOY -> {
                    if (world.hasWater && world.heightAt(u.pos.x, u.pos.z) < world.waterLevel) {
                        u.pos = Vec3(u.pos.x, world.waveHeightAt(u.pos.x, u.pos.z, timeSec) + 0.8f, u.pos.z)
                    }
                }
            }

            if (u.faction == Faction.ENEMY && u.alive) {
                if (u.state == AiState.LOCKING) {
                    anyLock = true
                    lockId = u.id
                }
                if (u.state == AiState.ENGAGE) anyEngage = true
                if ((u.state == AiState.LOCKING || u.state == AiState.ENGAGE) && dist < nearestDist) {
                    nearestDist = dist
                    nearestDir = atan2(u.pos.x - playerPos.x, -(u.pos.z - playerPos.z))
                }
            }
        }

        return AiThreatStatus(anyLock, anyEngage, nearestDir, if (nearestDist == Float.MAX_VALUE) -1f else nearestDist, lockId)
    }

    private fun updateTurret(
        u: NpcUnit, dt: Float, toPlayer: Vec3, dist: Float,
        playerPos: Vec3, playerVel: Vec3, playerAlive: Boolean,
        world: BiomeWorld, ballistics: BallisticsSystem, aggression: Float, range: Float
    ) {
        if (!playerAlive || dist > range) {
            u.state = AiState.PATROL
            u.lockTimer = 0f
            u.turretYawRad += dt * 0.45f
            return
        }
        val muzzleBase = u.pos + Vec3(0f, 3.6f, 0f)
        val los = world.hasLineOfSight(muzzleBase, playerPos, 14)
        if (!los) {
            u.state = AiState.PATROL
            u.lockTimer = (u.lockTimer - dt * 1.5f).coerceAtLeast(0f)
            return
        }

        // Smooth turret azimuth toward lead point (moderate lead so player can evade!)
        val bulletSpeed = 180f
        val leadTime = (dist / bulletSpeed).coerceIn(0f, 1.4f)
        val leadPos = playerPos + playerVel * (leadTime * (0.28f + aggression * 0.36f))
        val leadDir = (leadPos - muzzleBase).normalized()
        u.turretYawRad = atan2(-leadDir.x, -leadDir.z)
        u.pitchRad = kotlin.math.asin(leadDir.y.coerceIn(-0.4f, 0.95f))

        when (u.state) {
            AiState.PATROL, AiState.ALERT -> {
                u.state = AiState.LOCKING
                u.lockTimer = 0f
            }
            AiState.LOCKING -> {
                u.lockTimer += dt * (0.7f + aggression * 0.6f)
                if (u.lockTimer >= 1.85f) {
                    u.state = AiState.ENGAGE
                    u.stateTimer = 2.2f
                    u.fireTimer = 0.10f
                }
            }
            AiState.ENGAGE -> {
                u.stateTimer -= dt
                u.fireTimer -= dt
                if (u.fireTimer <= 0f) {
                    val spread = 0.088f * (1.30f - aggression * 0.45f)
                    val jDir = (leadDir + Vec3(
                        ((u.id * 17 + (u.stateTimer * 99).toInt()) % 11 - 5) * spread * 0.2f,
                        ((u.id * 13 + (u.stateTimer * 71).toInt()) % 11 - 5) * spread * 0.2f,
                        ((u.id * 23 + (u.stateTimer * 53).toInt()) % 11 - 5) * spread * 0.2f
                    )).normalized()
                    ballistics.fireEnemyBullet(muzzleBase + jDir * 2.5f, jDir * bulletSpeed, 5.0f * (0.55f + aggression * 0.55f), u.id)
                    u.gunRecoil = 1.0f
                    u.fireTimer = 0.36f + (1f - aggression) * 0.22f
                }
                if (u.stateTimer <= 0f) {
                    u.state = AiState.LOCKING
                    u.lockTimer = 0.35f
                }
            }
            else -> u.state = AiState.PATROL
        }
    }

    private fun updateTruck(u: NpcUnit, dt: Float, world: BiomeWorld, baseSpeed: Float = 10.2f) {
        if (u.state == AiState.EVADE && u.type != NpcType.ENEMY_TANK) {
            u.stateTimer -= dt
            val spd = baseSpeed * 1.35f
            val next = u.pos + u.evadeDir * (spd * dt)
            val gy = world.heightAt(next.x, next.z)
            u.pos = Vec3(next.x, gy + 1.2f, next.z)
            u.yawRad = atan2(-u.evadeDir.x, -u.evadeDir.z)
            u.wheelSpinRad = (u.wheelSpinRad + spd * dt / 0.52f) % 628.3185f
            if (u.stateTimer <= 0f) u.state = AiState.PATROL
            return
        }
        val r = u.route ?: return
        if (r.points.isEmpty()) return
        val target = r.points[u.waypointIdx % r.points.size]
        val d = Vec3(target.x - u.pos.x, 0f, target.z - u.pos.z)
        if (d.length() < 12f) {
            u.waypointIdx = (u.waypointIdx + 1) % r.points.size
        } else {
            val dir = d.normalized()
            u.vel = dir * baseSpeed
            val nx = u.pos.x + dir.x * baseSpeed * dt
            val nz = u.pos.z + dir.z * baseSpeed * dt
            u.pos = Vec3(nx, world.heightAt(nx, nz) + 1.2f, nz)
            u.yawRad = atan2(-dir.x, -dir.z)
            u.wheelSpinRad = (u.wheelSpinRad + baseSpeed * dt / 0.52f) % 628.3185f
        }
    }

    private fun updateBoat(
        u: NpcUnit, dt: Float, timeSec: Float, toPlayer: Vec3, dist: Float,
        playerPos: Vec3, playerVel: Vec3, playerAlive: Boolean,
        world: BiomeWorld, ballistics: BallisticsSystem, aggression: Float
    ) {
        val r = u.route
        if (r != null && r.points.isNotEmpty()) {
            val target = r.points[u.waypointIdx % r.points.size]
            val d = Vec3(target.x - u.pos.x, 0f, target.z - u.pos.z)
            if (d.length() < 18f) {
                u.waypointIdx = (u.waypointIdx + 1) % r.points.size
            } else {
                val dir = d.normalized()
                val spd = 8.4f
                u.vel = dir * spd
                val nx = u.pos.x + dir.x * spd * dt
                val nz = u.pos.z + dir.z * spd * dt
                val waveY = world.waveHeightAt(nx, nz, timeSec)
                u.pos = Vec3(nx, waveY + 0.9f, nz)
                u.yawRad = atan2(-dir.x, -dir.z)
                val aheadY = world.waveHeightAt(nx + dir.x * 4f, nz + dir.z * 4f, timeSec)
                u.pitchRad = atan2(aheadY - waveY, 4f) * 0.6f
            }
        }
        // Deck gun defense against nearby player
        if (u.faction == Faction.ENEMY) {
            updateTurret(u, dt, toPlayer, dist, playerPos, playerVel, playerAlive, world, ballistics, aggression * 0.70f, 260f)
        }
    }

    private fun updateInterceptor(
        u: NpcUnit, dt: Float, timeSec: Float, toPlayer: Vec3, dist: Float,
        playerPos: Vec3, playerVel: Vec3, playerAlive: Boolean,
        world: BiomeWorld, ballistics: BallisticsSystem, aggression: Float
    ) {
        var desiredVel = Vec3.ZERO
        if (u.state == AiState.EVADE) {
            u.stateTimer -= dt
            desiredVel = (u.evadeDir + Vec3(0f, 0.35f, 0f)).normalized() * 20f
            if (u.stateTimer <= 0f) u.state = AiState.PATROL
        } else if (playerAlive && dist < 440f) {
            // Readable orbit-strafe pursuit steering (keeps target in forward arcs longer)
            val dir = toPlayer.normalized()
            val tangent = Vec3(-dir.z, 0f, dir.x) * (if (u.id % 2 == 0) 1f else -1f)
            val targetDist = 115f
            val radialWeight = ((dist - targetDist) / 70f).coerceIn(-1f, 1f)
            val altAdjust = ((playerPos.y + 4f) - u.pos.y).coerceIn(-12f, 12f) * 0.5f
            desiredVel = (dir * radialWeight + tangent * 0.62f + Vec3(0f, altAdjust * 0.08f, 0f)).normalized() *
                (13f + aggression * 6f)

            if (dist < 210f && world.hasLineOfSight(u.pos, playerPos, 10)) {
                u.state = AiState.ENGAGE
                u.fireTimer -= dt
                if (u.fireTimer <= 0f) {
                    val bulletSpd = 160f
                    val lead = playerPos + playerVel * (dist / bulletSpd * 0.38f)
                    val baseDir = (lead - u.pos).normalized()
                    val spread = 0.075f
                    val shotDir = (baseDir + Vec3(
                        ((u.id * 19 + (timeSec * 31).toInt()) % 11 - 5) * spread * 0.2f,
                        ((u.id * 11 + (timeSec * 23).toInt()) % 11 - 5) * spread * 0.2f,
                        ((u.id * 29 + (timeSec * 17).toInt()) % 11 - 5) * spread * 0.2f
                    )).normalized()
                    ballistics.fireEnemyBullet(u.pos + shotDir * 2f, shotDir * bulletSpd, 4.0f, u.id)
                    u.fireTimer = 0.95f + (1f - aggression) * 0.65f
                }
            } else {
                u.state = AiState.ALERT
            }
        } else {
            // Patrol figure-8 around initial anchor
            val a = timeSec * 0.28f + u.id * 1.9f
            desiredVel = Vec3(cos(a) * 12f, sin(a * 1.4f) * 2.0f, sin(a) * 12f)
            u.state = AiState.PATROL
        }

        // Separation from other AI drones
        for (j in units.indices) {
            val o = units[j]
            if (o.id == u.id || !o.alive || (o.type != NpcType.INTERCEPT_DRONE && o.type != NpcType.WINGMAN)) continue
            val sep = u.pos - o.pos
            val sd = sep.length()
            if (sd in 0.1f..18f) {
                desiredVel = desiredVel + sep.normalized() * ((18f - sd) * 1.4f)
            }
        }

        // Ground & building avoidance
        val groundY = world.supportHeightBelow(u.pos + desiredVel * 0.8f, timeSec)
        if (u.pos.y < groundY + 12f) {
            desiredVel = Vec3(desiredVel.x, max(desiredVel.y, 11f), desiredVel.z)
        }

        u.vel = u.vel.lerp(desiredVel, (dt * 2.5f).coerceIn(0f, 1f))
        u.pos = u.pos + u.vel * dt
        val curFloor = world.supportHeightBelow(u.pos, timeSec) + 5f
        if (u.pos.y < curFloor) u.pos = Vec3(u.pos.x, curFloor, u.pos.z)
        if (u.vel.lengthXZ() > 1f) {
            u.yawRad = atan2(-u.vel.x, -u.vel.z)
        }
    }

    private fun updateFighterJet(
        u: NpcUnit, dt: Float, timeSec: Float, toPlayer: Vec3, dist: Float,
        playerPos: Vec3, playerVel: Vec3, playerAlive: Boolean,
        world: BiomeWorld, ballistics: BallisticsSystem, aggression: Float
    ) {
        val prevYaw = u.yawRad
        val cruiseSpd = if (u.faction == Faction.PLAYER) 68f else (62f + aggression * 28f)
        var targetDir: Vec3
        val altBase = world.airport.elevationY + 95f + (u.id % 3) * 32f

        if (u.hp < u.type.maxHp * 0.55f && u.flareTimer <= 0f) {
            u.flareTimer = 2.6f // Deploy decoy flare burst when damaged!
        }

        if (u.faction == Faction.ENEMY && playerAlive && dist < 1100f) {
            // Sweeping dogfight pursuit / wide turn radius!
            val toP = toPlayer.normalized()
            val flank = Vec3(-toP.z, 0f, toP.x) * (if (u.id % 2 == 0) 1f else -1f)
            val passWeight = if (dist < 190f) -0.45f else 0.72f
            val altErr = ((playerPos.y + 18f) - u.pos.y).coerceIn(-60f, 60f) * 0.015f
            targetDir = (toP * passWeight + flank * 0.65f + Vec3(0f, altErr, 0f)).normalized()
            u.afterburnerOn = dist > 320f || u.hp < u.type.maxHp * 0.6f

            if (dist < 420f && world.hasLineOfSight(u.pos, playerPos, 10)) {
                val nose = Vec3(-sin(u.yawRad), sin(u.pitchRad), -cos(u.yawRad)).normalized()
                if (nose.dot(toP) > 0.80f) {
                    u.state = AiState.ENGAGE
                    u.fireTimer -= dt
                    if (u.fireTimer <= 0f) {
                        val bSpd = 260f
                        val lead = playerPos + playerVel * (dist / bSpd * 0.35f)
                        val shotDir = (lead - u.pos).normalized()
                        ballistics.fireEnemyBullet(u.pos + shotDir * 6f, shotDir * bSpd, 6.0f, u.id)
                        u.fireTimer = 0.55f + (1f - aggression) * 0.45f
                    }
                } else {
                    u.state = AiState.LOCKING
                }
            } else {
                u.state = AiState.ALERT
            }
        } else {
            // Airport racetrack holding pattern around home runway!
            val apt = world.airport
            val ang = timeSec * 0.24f + u.id * 1.75f
            val rx = 380f + (u.id % 2) * 140f
            val rz = 560f + (u.id % 2) * 160f
            val wp = Vec3(apt.cx + cos(ang) * rx, altBase + sin(ang * 2f) * 18f, apt.cz + sin(ang) * rz)
            targetDir = (wp - u.pos).normalized()
            u.afterburnerOn = false
            u.state = AiState.PATROL
        }

        // Terrain & skyscraper clearance pull-up
        val groundAhead = world.supportHeightBelow(u.pos + targetDir * 95f, timeSec)
        if (u.pos.y < groundAhead + 42f) {
            targetDir = (targetDir + Vec3(0f, 0.9f, 0f)).normalized()
        }

        val desiredYaw = atan2(-targetDir.x, -targetDir.z)
        var dYaw = desiredYaw - u.yawRad
        while (dYaw > Math.PI) dYaw -= (Math.PI * 2.0).toFloat()
        while (dYaw < -Math.PI) dYaw += (Math.PI * 2.0).toFloat()
        val maxTurnRate = 0.92f // realistic ~53 deg/s combat jet turn rate
        val yawRate = (dYaw * 2.1f).coerceIn(-maxTurnRate, maxTurnRate)
        u.yawRad += yawRate * dt

        val targetPitch = kotlin.math.asin(targetDir.y.coerceIn(-0.48f, 0.52f))
        u.pitchRad += (targetPitch - u.pitchRad) * (dt * 3.5f).coerceIn(0f, 1f)

        val spd = cruiseSpd * (if (u.afterburnerOn) 1.32f else 1.0f)
        // Exact coordinated bank angle: tan(bank) = v * omega / g (negative roll = right wing down turning right!)
        val targetRoll = kotlin.math.atan((spd * yawRate) / 9.81f).coerceIn(-1.25f, 1.25f)
        u.rollRad += (targetRoll - u.rollRad) * (dt * 4.2f).coerceIn(0f, 1f)

        val fwd = Vec3(-sin(u.yawRad) * cos(u.pitchRad), sin(u.pitchRad), -cos(u.yawRad) * cos(u.pitchRad)).normalized()
        u.vel = u.vel.lerp(fwd * spd, (dt * 2.6f).coerceIn(0f, 1f))
        u.pos = u.pos + u.vel * dt
        val curFloor = world.supportHeightBelow(u.pos, timeSec) + 22f
        if (u.pos.y < curFloor) u.pos = Vec3(u.pos.x, curFloor, u.pos.z)
        if (u.vel.lengthXZ() < 1f && u.yawRad != prevYaw) u.vel = fwd * spd
    }

    private fun updateWingman(
        u: NpcUnit, dt: Float, timeSec: Float, playerPos: Vec3,
        world: BiomeWorld, ballistics: BallisticsSystem
    ) {
        val prevYaw = u.yawRad
        val offset = Vec3(
            if (u.id % 2 == 0) 24f else -24f,
            5f + sin(timeSec * 0.8f + u.id) * 2.0f,
            22f
        )
        val anchor = playerPos + offset
        val err = anchor - u.pos
        val desired = if (err.length() > 4f) err.normalized() * min(78f, err.length() * 2.2f) else Vec3.ZERO
        u.vel = u.vel.lerp(desired, (dt * 3f).coerceIn(0f, 1f))
        u.pos = u.pos + u.vel * dt
        val floorY = world.supportHeightBelow(u.pos, timeSec) + 8f
        if (u.pos.y < floorY) u.pos = Vec3(u.pos.x, floorY, u.pos.z)

        // Opportunistic cover fire against nearest enemy
        var target: NpcUnit? = null
        var bestD = 360f
        for (j in units.indices) {
            val e = units[j]
            if (e.faction == Faction.ENEMY && e.alive) {
                val d = (e.pos - u.pos).length()
                if (d < bestD && world.hasLineOfSight(u.pos, e.pos, 8)) {
                    bestD = d
                    target = e
                }
            }
        }
        if (target != null) {
            val targetAim = target.pos + Vec3(0f, target.type.hitCenterY, 0f)
            val dir = (targetAim - u.pos).normalized()
            u.yawRad = atan2(-dir.x, -dir.z)
            u.fireTimer -= dt
            if (u.fireTimer <= 0f) {
                ballistics.fireFriendlyBullet(u.pos + dir * 3f, dir * 280f + u.vel * 0.2f, 18f, u.id)
                u.fireTimer = 0.62f
            }
        } else if (u.vel.lengthXZ() > 1f) {
            u.yawRad = atan2(-u.vel.x, -u.vel.z)
        }
        var dYaw = u.yawRad - prevYaw
        while (dYaw > Math.PI) dYaw -= (Math.PI * 2.0).toFloat()
        while (dYaw < -Math.PI) dYaw += (Math.PI * 2.0).toFloat()
        val yawRate = (dYaw / dt.coerceAtLeast(0.001f)).coerceIn(-0.9f, 0.9f)
        val rollTarget = kotlin.math.atan((u.vel.length() * yawRate) / 9.81f).coerceIn(-0.9f, 0.9f)
        u.rollRad += (rollTarget - u.rollRad) * (dt * 4f).coerceIn(0f, 1f)
    }

    private fun min(a: Float, b: Float) = if (a < b) a else b
}
