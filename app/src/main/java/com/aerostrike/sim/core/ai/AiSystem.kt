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

enum class NpcType(val label: String, val maxHp: Float, val scoreValue: Int, val radiusM: Float, val isHot: Boolean) {
    AA_TURRET("AA TURRET", 90f, 350, 3.8f, true),
    RADAR_SITE("RADAR", 110f, 400, 5.2f, true),
    CONVOY_TRUCK("TRUCK", 65f, 250, 4.0f, true),
    PATROL_BOAT("PATROL BOAT", 120f, 450, 6.2f, true),
    INTERCEPT_DRONE("INTERCEPTOR", 48f, 300, 2.2f, true),
    WINGMAN("WINGMAN", 120f, 0, 2.2f, true),
    TARGET_BUOY("RANGE TGT", 35f, 150, 4.5f, true)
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
    var turretYawRad: Float = 0f,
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
        aggression: Float
    ): AiThreatStatus {
        var anyLock = false
        var anyEngage = false
        var nearestDist = Float.MAX_VALUE
        var nearestDir = 0f
        var lockId = -1

        for (i in units.indices) {
            val u = units[i]
            if (!u.alive) continue

            val toPlayer = playerPos - u.pos
            val dist = toPlayer.length()

            when (u.type) {
                NpcType.AA_TURRET -> updateTurret(u, dt, toPlayer, dist, playerPos, playerVel, playerAlive, world, ballistics, aggression, 380f)
                NpcType.RADAR_SITE -> {
                    u.turretYawRad += dt * 1.4f
                    if (playerAlive && dist < 440f && world.hasLineOfSight(u.pos + Vec3(0f, 8f, 0f), playerPos, 12)) {
                        u.state = AiState.ALERT
                    } else {
                        u.state = AiState.PATROL
                    }
                }
                NpcType.CONVOY_TRUCK -> updateTruck(u, dt, world)
                NpcType.PATROL_BOAT -> updateBoat(u, dt, timeSec, toPlayer, dist, playerPos, playerVel, playerAlive, world, ballistics, aggression)
                NpcType.INTERCEPT_DRONE -> updateInterceptor(u, dt, timeSec, toPlayer, dist, playerPos, playerVel, playerAlive, world, ballistics, aggression)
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

        // Smooth turret azimuth toward lead point
        val bulletSpeed = 195f
        val leadTime = (dist / bulletSpeed).coerceIn(0f, 1.8f)
        val leadPos = playerPos + playerVel * (leadTime * (0.45f + aggression * 0.45f))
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
                if (u.lockTimer >= 1.55f) {
                    u.state = AiState.ENGAGE
                    u.stateTimer = 2.6f
                    u.fireTimer = 0.05f
                }
            }
            AiState.ENGAGE -> {
                u.stateTimer -= dt
                u.fireTimer -= dt
                if (u.fireTimer <= 0f) {
                    val spread = 0.048f * (1.25f - aggression * 0.5f)
                    val jDir = (leadDir + Vec3(
                        ((u.id * 17 + (u.stateTimer * 99).toInt()) % 11 - 5) * spread * 0.2f,
                        ((u.id * 13 + (u.stateTimer * 71).toInt()) % 11 - 5) * spread * 0.2f,
                        ((u.id * 23 + (u.stateTimer * 53).toInt()) % 11 - 5) * spread * 0.2f
                    )).normalized()
                    ballistics.fireEnemyBullet(muzzleBase + jDir * 2.5f, jDir * bulletSpeed, 7.5f * (0.6f + aggression * 0.6f), u.id)
                    u.fireTimer = 0.22f + (1f - aggression) * 0.14f
                }
                if (u.stateTimer <= 0f) {
                    u.state = AiState.LOCKING
                    u.lockTimer = 0.45f
                }
            }
            else -> u.state = AiState.PATROL
        }
    }

    private fun updateTruck(u: NpcUnit, dt: Float, world: BiomeWorld) {
        if (u.state == AiState.EVADE) {
            u.stateTimer -= dt
            val next = u.pos + u.evadeDir * (14f * dt)
            val gy = world.heightAt(next.x, next.z)
            u.pos = Vec3(next.x, gy + 1.2f, next.z)
            u.yawRad = atan2(-u.evadeDir.x, -u.evadeDir.z)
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
            val spd = 11.5f
            u.vel = dir * spd
            val nx = u.pos.x + dir.x * spd * dt
            val nz = u.pos.z + dir.z * spd * dt
            u.pos = Vec3(nx, world.heightAt(nx, nz) + 1.2f, nz)
            u.yawRad = atan2(-dir.x, -dir.z)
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
                val spd = 9.2f
                u.vel = dir * spd
                val nx = u.pos.x + dir.x * spd * dt
                val nz = u.pos.z + dir.z * spd * dt
                val waveY = world.waveHeightAt(nx, nz, timeSec)
                u.pos = Vec3(nx, waveY + 0.9f, nz)
                u.yawRad = atan2(-dir.x, -dir.z)
                // Gentle pitch wave rocking
                val aheadY = world.waveHeightAt(nx + dir.x * 4f, nz + dir.z * 4f, timeSec)
                u.pitchRad = atan2(aheadY - waveY, 4f) * 0.6f
            }
        }
        // Deck gun defense against nearby player
        if (u.faction == Faction.ENEMY) {
            updateTurret(u, dt, toPlayer, dist, playerPos, playerVel, playerAlive, world, ballistics, aggression * 0.85f, 300f)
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
            desiredVel = (u.evadeDir + Vec3(0f, 0.35f, 0f)).normalized() * 26f
            if (u.stateTimer <= 0f) u.state = AiState.PATROL
        } else if (playerAlive && dist < 480f) {
            // Orbit-strafe pursuit steering
            val dir = toPlayer.normalized()
            val tangent = Vec3(-dir.z, 0f, dir.x) * (if (u.id % 2 == 0) 1f else -1f)
            val targetDist = 85f
            val radialWeight = ((dist - targetDist) / 70f).coerceIn(-1f, 1f)
            val altAdjust = ((playerPos.y + 8f) - u.pos.y).coerceIn(-12f, 12f) * 0.5f
            desiredVel = (dir * radialWeight + tangent * 0.85f + Vec3(0f, altAdjust * 0.08f, 0f)).normalized() *
                (17f + aggression * 8f)

            if (dist < 220f && world.hasLineOfSight(u.pos, playerPos, 10)) {
                u.state = AiState.ENGAGE
                u.fireTimer -= dt
                if (u.fireTimer <= 0f) {
                    val bulletSpd = 175f
                    val lead = playerPos + playerVel * (dist / bulletSpd * 0.6f)
                    val shotDir = (lead - u.pos).normalized()
                    ballistics.fireEnemyBullet(u.pos + shotDir * 2f, shotDir * bulletSpd, 5.5f, u.id)
                    u.fireTimer = 0.55f + (1f - aggression) * 0.45f
                }
            } else {
                u.state = AiState.ALERT
            }
        } else {
            // Patrol figure-8 around initial anchor
            val a = timeSec * 0.35f + u.id * 1.9f
            desiredVel = Vec3(cos(a) * 14f, sin(a * 1.4f) * 2.5f, sin(a) * 14f)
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

        u.vel = u.vel.lerp(desiredVel, (dt * 2.8f).coerceIn(0f, 1f))
        u.pos = u.pos + u.vel * dt
        val curFloor = world.supportHeightBelow(u.pos, timeSec) + 5f
        if (u.pos.y < curFloor) u.pos = Vec3(u.pos.x, curFloor, u.pos.z)
        if (u.vel.lengthXZ() > 1f) {
            u.yawRad = atan2(-u.vel.x, -u.vel.z)
        }
    }

    private fun updateWingman(
        u: NpcUnit, dt: Float, timeSec: Float, playerPos: Vec3,
        world: BiomeWorld, ballistics: BallisticsSystem
    ) {
        val offset = Vec3(
            if (u.id % 2 == 0) 20f else -20f,
            4f + sin(timeSec * 0.8f + u.id) * 1.8f,
            18f
        )
        val anchor = playerPos + offset
        val err = anchor - u.pos
        val desired = if (err.length() > 4f) err.normalized() * min(32f, err.length() * 1.8f) else Vec3.ZERO
        u.vel = u.vel.lerp(desired, (dt * 3f).coerceIn(0f, 1f))
        u.pos = u.pos + u.vel * dt
        val floorY = world.supportHeightBelow(u.pos, timeSec) + 6f
        if (u.pos.y < floorY) u.pos = Vec3(u.pos.x, floorY, u.pos.z)

        // Opportunistic cover fire against nearest enemy
        var target: NpcUnit? = null
        var bestD = 260f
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
            val dir = (target.pos - u.pos).normalized()
            u.yawRad = atan2(-dir.x, -dir.z)
            u.fireTimer -= dt
            if (u.fireTimer <= 0f) {
                ballistics.fireFriendlyBullet(u.pos + dir * 2f, dir * 240f + u.vel * 0.2f, 12f, u.id)
                u.fireTimer = 0.85f
            }
        } else if (u.vel.lengthXZ() > 1f) {
            u.yawRad = atan2(-u.vel.x, -u.vel.z)
        }
    }

    private fun min(a: Float, b: Float) = if (a < b) a else b
}
