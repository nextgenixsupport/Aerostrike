package com.aerostrike.sim.core.combat

import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.settings.BombType
import com.aerostrike.sim.core.world.BiomeWorld

enum class Faction { PLAYER, ENEMY }

class Projectile {
    var active = false
    var faction = Faction.PLAYER
    var pos = Vec3.ZERO
    var prevPos = Vec3.ZERO
    var vel = Vec3.ZERO
    var life = 0f
    var damage = 18f
    var ownerId = -1
}

class BombEntity {
    var active = false
    var type = BombType.HE_PRECISION
    var pos = Vec3.ZERO
    var vel = Vec3.ZERO
    var life = 0f
    var isSubmunition = false
    var splitDone = false
}

data class ExplosionEvent(
    val pos: Vec3,
    val radius: Float,
    val damage: Float,
    val isWater: Boolean,
    val isSmoke: Boolean,
    val sourcePlayer: Boolean
)

data class ImpactEvent(
    val pos: Vec3,
    val isWater: Boolean,
    val isEntityHit: Boolean
)

data class CcipSolution(
    val valid: Boolean,
    val impactPos: Vec3,
    val timeToImpactSec: Float,
    val blastRadiusM: Float,
    val isWater: Boolean
)

/**
 * Pooled ballistics engine handling autocannon rounds, free-fall bombs, cluster submunitions,
 * and RK2 Constantly Computed Impact Point (CCIP) trajectory prediction.
 */
class BallisticsSystem(
    maxProjectiles: Int = 180,
    maxBombs: Int = 36
) {
    val projectiles = Array(maxProjectiles) { Projectile() }
    val bombs = Array(maxBombs) { BombEntity() }

    private val gravity = 9.81f
    private var projCursor = 0
    private var bombCursor = 0

    var gunHeat = 0f
        private set
    var gunOverheated = false
        private set
    var fireCooldown = 0f
        private set
    var bombCooldown = 0f
        private set

    fun reset() {
        for (p in projectiles) p.active = false
        for (b in bombs) b.active = false
        gunHeat = 0f
        gunOverheated = false
        fireCooldown = 0f
        bombCooldown = 0f
    }

    fun updateTimers(dt: Float) {
        if (fireCooldown > 0f) fireCooldown -= dt
        if (bombCooldown > 0f) bombCooldown -= dt
        val coolRate = if (gunOverheated) 0.44f else 0.40f
        gunHeat = (gunHeat - coolRate * dt).coerceAtLeast(0f)
        if (gunOverheated && gunHeat <= 0.18f) {
            gunOverheated = false
        }
    }

    fun fireAutocannon(pos: Vec3, dir: Vec3, droneVel: Vec3): Boolean {
        if (fireCooldown > 0f || gunOverheated) return false
        val p = nextProjectile()
        p.active = true
        p.faction = Faction.PLAYER
        p.pos = pos
        p.prevPos = pos
        p.vel = dir.normalized() * 310f + droneVel * 0.45f
        p.life = 2.6f
        p.damage = 30f
        p.ownerId = -1

        fireCooldown = 0.075f
        gunHeat = (gunHeat + 0.036f).coerceAtMost(1f)
        if (gunHeat >= 1f) gunOverheated = true
        return true
    }

    fun fireEnemyBullet(pos: Vec3, vel: Vec3, damage: Float, ownerId: Int) {
        val p = nextProjectile()
        p.active = true
        p.faction = Faction.ENEMY
        p.pos = pos
        p.prevPos = pos
        p.vel = vel
        p.life = 3.2f
        p.damage = damage
        p.ownerId = ownerId
    }

    fun fireFriendlyBullet(pos: Vec3, vel: Vec3, damage: Float, ownerId: Int) {
        val p = nextProjectile()
        p.active = true
        p.faction = Faction.PLAYER
        p.pos = pos
        p.prevPos = pos
        p.vel = vel
        p.life = 2.6f
        p.damage = damage
        p.ownerId = ownerId
    }

    fun dropBomb(pos: Vec3, droneVel: Vec3, type: BombType): Boolean {
        if (bombCooldown > 0f) return false
        val b = nextBomb()
        b.active = true
        b.type = type
        b.pos = pos + Vec3(0f, -0.6f, 0f)
        b.vel = droneVel + Vec3(0f, -2.2f, 0f)
        b.life = 14f
        b.isSubmunition = false
        b.splitDone = false
        bombCooldown = 0.42f
        return true
    }

    fun launchMortar(pos: Vec3, launchVel: Vec3, type: BombType): Boolean {
        if (bombCooldown > 0f) return false
        val b = nextBomb()
        b.active = true
        b.type = type
        b.pos = pos + Vec3(0f, 1.8f, 0f)
        b.vel = launchVel
        b.life = 14f
        b.isSubmunition = false
        b.splitDone = false
        bombCooldown = 0.60f
        return true
    }

    /**
     * RK2-integrated CCIP impact prediction accounting for gravity, aerodynamic drag,
     * wind drift, terrain heightmap, and building roofs!
     */
    fun computeCcip(
        dropPos: Vec3,
        droneVel: Vec3,
        wind: Vec3,
        type: BombType,
        world: BiomeWorld,
        timeSec: Float,
        isMortar: Boolean = false
    ): CcipSolution {
        var x = dropPos.x
        var y = dropPos.y + if (isMortar) 1.8f else -0.6f
        var z = dropPos.z
        var vx = droneVel.x
        var vy = droneVel.y + if (isMortar) 0f else -2.2f
        var vz = droneVel.z

        val step = 0.08f
        val kDrag = type.dragCoeff
        var t = 0f
        var valid = false
        var hitPos = Vec3(x, y, z)
        var isWater = false

        val maxSteps = if (isMortar) 165 else 135
        for (i in 0 until maxSteps) { // up to 10.8-13.2 sec flight prediction
            val rvx1 = vx - wind.x; val rvy1 = vy - wind.y; val rvz1 = vz - wind.z
            val spd1 = kotlin.math.sqrt(rvx1 * rvx1 + rvy1 * rvy1 + rvz1 * rvz1)
            val ax1 = -kDrag * spd1 * rvx1
            val ay1 = -gravity - kDrag * spd1 * rvy1
            val az1 = -kDrag * spd1 * rvz1

            val midVx = vx + ax1 * step * 0.5f
            val midVy = vy + ay1 * step * 0.5f
            val midVz = vz + az1 * step * 0.5f
            val rvx2 = midVx - wind.x; val rvy2 = midVy - wind.y; val rvz2 = midVz - wind.z
            val spd2 = kotlin.math.sqrt(rvx2 * rvx2 + rvy2 * rvy2 + rvz2 * rvz2)
            val ax2 = -kDrag * spd2 * rvx2
            val ay2 = -gravity - kDrag * spd2 * rvy2
            val az2 = -kDrag * spd2 * rvz2

            val nx = x + midVx * step
            val ny = y + midVy * step
            val nz = z + midVz * step

            vx += ax2 * step
            vy += ay2 * step
            vz += az2 * step
            x = nx; y = ny; z = nz
            t += step

            val groundY = world.surfaceHeightAt(x, z, timeSec)
            var roofHit = false
            var roofY = groundY
            for (bi in world.boxes.indices) {
                val box = world.boxes[bi]
                if (x >= box.minX && x <= box.maxX && z >= box.minZ && z <= box.maxZ && y <= box.topY && y >= box.baseY) {
                    roofHit = true
                    roofY = box.topY
                    break
                }
            }
            if (!roofHit) {
                val sBoxes = world.chunkStreamer.activeBoxes
                for (bi in sBoxes.indices) {
                    val box = sBoxes[bi]
                    if (x >= box.minX && x <= box.maxX && z >= box.minZ && z <= box.maxZ && y <= box.topY && y >= box.baseY) {
                        roofHit = true
                        roofY = box.topY
                        break
                    }
                }
            }
            if (roofHit || y <= groundY) {
                valid = true
                hitPos = Vec3(x, if (roofHit) roofY else groundY, z)
                isWater = !roofHit && world.hasWater && world.heightAt(x, z) < world.waterLevel
                break
            }
        }
        return CcipSolution(valid, hitPos, t, type.blastRadiusM, isWater)
    }

    fun step(
        dt: Float,
        world: BiomeWorld,
        wind: Vec3,
        timeSec: Float,
        explosionsOut: MutableList<ExplosionEvent>,
        impactsOut: MutableList<ImpactEvent>
    ) {
        // Step bullets
        for (i in projectiles.indices) {
            val p = projectiles[i]
            if (!p.active) continue
            p.prevPos = p.pos
            p.life -= dt
            if (p.life <= 0f) {
                p.active = false
                continue
            }
            val drag = (p.vel - wind) * (-0.015f)
            p.vel = p.vel + (Vec3(0f, -gravity, 0f) + drag) * dt
            p.pos = p.pos + p.vel * dt

            val surfY = world.surfaceHeightAt(p.pos.x, p.pos.z, timeSec)
            if (p.pos.y <= surfY) {
                val water = world.hasWater && world.heightAt(p.pos.x, p.pos.z) < world.waterLevel
                impactsOut.add(ImpactEvent(Vec3(p.pos.x, surfY, p.pos.z), water, false))
                p.active = false
                continue
            }
            var bHit = false
            for (bi in world.boxes.indices) {
                if (world.boxes[bi].contains(p.pos, 0f)) {
                    impactsOut.add(ImpactEvent(p.pos, false, false))
                    p.active = false
                    bHit = true
                    break
                }
            }
            if (!bHit) {
                val sBoxes = world.chunkStreamer.activeBoxes
                for (bi in sBoxes.indices) {
                    if (sBoxes[bi].contains(p.pos, 0f)) {
                        impactsOut.add(ImpactEvent(p.pos, false, false))
                        p.active = false
                        break
                    }
                }
            }
        }

        // Step bombs
        for (i in bombs.indices) {
            val b = bombs[i]
            if (!b.active) continue
            b.life -= dt
            if (b.life <= 0f) {
                b.active = false
                continue
            }
            val rel = b.vel - wind
            val spd = rel.length()
            val accel = Vec3(0f, -gravity, 0f) - rel * (b.type.dragCoeff * spd)
            b.vel = b.vel + accel * dt
            b.pos = b.pos + b.vel * dt

            // Cluster bomb airburst split at ~26m AGL
            if (b.type == BombType.CLUSTER && !b.isSubmunition && !b.splitDone && b.vel.y < -8f) {
                val agl = b.pos.y - world.supportHeightBelow(b.pos, timeSec)
                if (agl < 26f) {
                    b.splitDone = true
                    b.active = false
                    for (s in 0 until 5) {
                        val a = s * (Math.PI.toFloat() * 2f / 5f)
                        val sub = nextBomb()
                        sub.active = true
                        sub.type = BombType.CLUSTER
                        sub.isSubmunition = true
                        sub.splitDone = true
                        sub.pos = b.pos
                        sub.vel = b.vel + Vec3(kotlin.math.cos(a) * 6.5f, 1.5f, kotlin.math.sin(a) * 6.5f)
                        sub.life = 5f
                    }
                    continue
                }
            }

            val surfY = world.surfaceHeightAt(b.pos.x, b.pos.z, timeSec)
            var hitBox = false
            for (bi in world.boxes.indices) {
                if (world.boxes[bi].contains(b.pos, 0.25f)) {
                    hitBox = true
                    break
                }
            }
            if (!hitBox) {
                val sBoxes = world.chunkStreamer.activeBoxes
                for (bi in sBoxes.indices) {
                    if (sBoxes[bi].contains(b.pos, 0.25f)) {
                        hitBox = true
                        break
                    }
                }
            }
            if (hitBox || b.pos.y <= surfY) {
                val water = !hitBox && world.hasWater && world.heightAt(b.pos.x, b.pos.z) < world.waterLevel
                val expPos = if (hitBox) b.pos else Vec3(b.pos.x, surfY, b.pos.z)
                val radius = if (b.isSubmunition) 11f else b.type.blastRadiusM
                val dmg = if (b.isSubmunition) 75f else b.type.damage
                explosionsOut.add(
                    ExplosionEvent(
                        pos = expPos,
                        radius = radius,
                        damage = dmg,
                        isWater = water,
                        isSmoke = b.type == BombType.SMOKE_MARKER,
                        sourcePlayer = true
                    )
                )
                b.active = false
            }
        }
    }

    /**
     * Closest-point swept test from segment (a -> b) to a vertical capsule/cylinder centered
     * at (cx, cy, cz) with half-height halfH and horizontal radius r.
     */
    fun segmentHitsTargetCylinder(
        a: Vec3,
        b: Vec3,
        centerX: Float,
        centerY: Float,
        centerZ: Float,
        halfH: Float,
        radius: Float
    ): Boolean {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val abz = b.z - a.z
        val abLenSq = abx * abx + aby * aby + abz * abz
        val t = if (abLenSq > 1e-6f) {
            (((centerX - a.x) * abx + (centerY - a.y) * aby + (centerZ - a.z) * abz) / abLenSq).coerceIn(0f, 1f)
        } else 0f
        val px = a.x + abx * t
        val py = a.y + aby * t
        val pz = a.z + abz * t
        val clampedY = py.coerceIn(centerY - halfH, centerY + halfH)
        val dx = px - centerX
        val dy = py - clampedY
        val dz = pz - centerZ
        return dx * dx + dy * dy + dz * dz <= radius * radius
    }

    private fun nextProjectile(): Projectile {
        val p = projectiles[projCursor]
        projCursor = (projCursor + 1) % projectiles.size
        return p
    }

    private fun nextBomb(): BombEntity {
        val b = bombs[bombCursor]
        bombCursor = (bombCursor + 1) % bombs.size
        return b
    }
}
