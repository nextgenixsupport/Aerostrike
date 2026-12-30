package com.aerostrike.sim.core.world

import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.settings.BiomeType
import com.aerostrike.sim.core.settings.WeatherType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Axis-aligned obstacle box (buildings, mesas/towers, lighthouse, radar domes) used for
 * collision detection, CCIP bomb prediction, and AI line-of-sight occlusion.
 */
data class WorldBox(
    val id: Int,
    val cx: Float,
    val baseY: Float,
    val cz: Float,
    val halfX: Float,
    val height: Float,
    val halfZ: Float,
    val kind: PropKind,
    val colorR: Float = 0.55f,
    val colorG: Float = 0.58f,
    val colorB: Float = 0.62f,
    val hasHelipad: Boolean = false
) {
    val minX get() = cx - halfX
    val maxX get() = cx + halfX
    val minZ get() = cz - halfZ
    val maxZ get() = cz + halfZ
    val topY get() = baseY + height

    fun contains(p: Vec3, pad: Float = 0f): Boolean =
        p.x >= minX - pad && p.x <= maxX + pad &&
        p.z >= minZ - pad && p.z <= maxZ + pad &&
        p.y >= baseY - pad && p.y <= topY + pad
}

enum class PropKind {
    BUILDING_GLASS,
    BUILDING_CONCRETE,
    LIGHTHOUSE,
    RADAR_BUNKER,
    RADIO_TOWER,
    HANGAR_DEPOT,
    PINE_TREE,
    PALM_TREE,
    ROCK_BOULDER,
    HARBOR_PIER,
    OASIS_POOL,
    BRIDGE_SPAN
}

data class SceneryProp(
    val x: Float,
    val y: Float,
    val z: Float,
    val scale: Float,
    val rotY: Float,
    val kind: PropKind
)

data class WaypointRoute(val points: List<Vec3>)

/**
 * Deterministic procedural 4-biome world model shared by Physics, Ballistics/CCIP, AI, and GLES 3.0 renderer.
 */
class BiomeWorld(val biome: BiomeType, val seed: Int = 1337) {
    val halfSizeM: Float = 1200f
    val waterLevel: Float = 0f
    val hasWater: Boolean = (biome == BiomeType.COAST)

    val boxes: List<WorldBox>
    val props: List<SceneryProp>
    val spawnPos: Vec3
    val roadRoutes: List<WaypointRoute>
    val seaRoutes: List<WaypointRoute>
    val padPositions: List<Vec3>

    init {
        val boxList = ArrayList<WorldBox>()
        val propList = ArrayList<SceneryProp>()
        val pads = ArrayList<Vec3>()
        val roads = ArrayList<WaypointRoute>()
        val sea = ArrayList<WaypointRoute>()
        var nextId = 1

        val rng = java.util.Random(seed.toLong() * 7919L + biome.ordinal * 31L)

        when (biome) {
            BiomeType.COAST -> {
                // Main island helipad & harbor pier
                val padX = -120f; val padZ = 140f
                val padY = max(2.2f, heightAt(padX, padZ))
                pads.add(Vec3(padX, padY, padZ))

                // Harbor quay dock
                boxList.add(WorldBox(nextId++, -120f, -2f, 200f, 38f, 4.2f, 12f, PropKind.HARBOR_PIER, 0.44f, 0.46f, 0.48f, true))
                // Lighthouse on eastern rocky headland
                val lhX = 240f; val lhZ = 40f
                val lhY = heightAt(lhX, lhZ)
                boxList.add(WorldBox(nextId++, lhX, lhY - 2f, lhZ, 6f, 42f, 6f, PropKind.LIGHTHOUSE, 0.90f, 0.91f, 0.92f))
                // Radar outpost bunker on north island
                val radX = -60f; val radZ = -320f
                val radY = max(4f, heightAt(radX, radZ))
                boxList.add(WorldBox(nextId++, radX, radY - 1f, radZ, 12f, 10f, 12f, PropKind.RADAR_BUNKER, 0.48f, 0.50f, 0.47f))
                boxList.add(WorldBox(nextId++, -260f, max(3f, heightAt(-260f, -210f)) - 1f, -210f, 16f, 9f, 10f, PropKind.HANGAR_DEPOT, 0.52f, 0.54f, 0.52f))

                // Coastal palms & boulders
                for (i in 0 until 210) {
                    val x = (rng.nextFloat() * 2f - 1f) * 900f
                    val z = (rng.nextFloat() * 2f - 1f) * 900f
                    val h = heightAt(x, z)
                    if (h > 2.6f && h < 34f && dist2(x, z, padX, padZ) > 36f) {
                        val kind = if (h < 14f) PropKind.PALM_TREE else PropKind.PINE_TREE
                        propList.add(SceneryProp(x, h, z, 0.85f + rng.nextFloat() * 0.65f, rng.nextFloat() * 6.28f, kind))
                    } else if (h > 0.6f && h < 8f && rng.nextFloat() < 0.25f) {
                        propList.add(SceneryProp(x, h - 0.4f, z, 1.4f + rng.nextFloat() * 2.2f, rng.nextFloat() * 6.28f, PropKind.ROCK_BOULDER))
                    }
                }

                // Sea patrol routes around the archipelago
                sea.add(WaypointRoute(listOf(
                    Vec3(80f, 0f, 320f), Vec3(380f, 0f, 260f), Vec3(460f, 0f, -120f),
                    Vec3(180f, 0f, -460f), Vec3(-220f, 0f, -480f), Vec3(-420f, 0f, -60f)
                )))
                sea.add(WaypointRoute(listOf(
                    Vec3(40f, 0f, 190f), Vec3(140f, 0f, 420f), Vec3(-320f, 0f, 440f),
                    Vec3(-480f, 0f, 160f), Vec3(-260f, 0f, 290f)
                )))
                roads.add(WaypointRoute(listOf(
                    Vec3(-160f, heightAt(-160f, 110f), 110f),
                    Vec3(-80f, heightAt(-80f, 80f), 80f),
                    Vec3(20f, heightAt(20f, 90f), 90f)
                )))
            }

            BiomeType.DESERT -> {
                val padX = 0f; val padZ = 240f
                pads.add(Vec3(padX, heightAt(padX, padZ), padZ))

                // Forward Operating Base compound + depot structures
                val fobZ = -180f
                val fy = heightAt(0f, fobZ)
                boxList.add(WorldBox(nextId++, -34f, fy - 1f, fobZ - 14f, 14f, 8f, 9f, PropKind.HANGAR_DEPOT, 0.72f, 0.62f, 0.46f))
                boxList.add(WorldBox(nextId++, 38f, fy - 1f, fobZ + 12f, 12f, 10f, 10f, PropKind.RADAR_BUNKER, 0.68f, 0.58f, 0.44f))
                boxList.add(WorldBox(nextId++, 0f, fy - 1f, fobZ - 48f, 3.2f, 34f, 3.2f, PropKind.RADIO_TOWER, 0.55f, 0.48f, 0.42f))
                // Outpost 2 further west
                val oy = heightAt(-340f, -60f)
                boxList.add(WorldBox(nextId++, -340f, oy - 1f, -60f, 14f, 8f, 10f, PropKind.HANGAR_DEPOT, 0.70f, 0.58f, 0.42f))
                boxList.add(WorldBox(nextId++, -305f, heightAt(-305f, -45f) - 1f, -45f, 10f, 11f, 10f, PropKind.RADAR_BUNKER, 0.64f, 0.54f, 0.40f))

                // Oasis palms & sandstone boulders
                val oasisX = 250f; val oasisZ = 40f
                for (i in 0 until 42) {
                    val a = rng.nextFloat() * 6.28f
                    val r = 16f + rng.nextFloat() * 34f
                    val px = oasisX + cos(a) * r
                    val pz = oasisZ + sin(a) * r
                    propList.add(SceneryProp(px, heightAt(px, pz), pz, 0.9f + rng.nextFloat() * 0.55f, rng.nextFloat() * 6.28f, PropKind.PALM_TREE))
                }
                for (i in 0 until 135) {
                    val x = (rng.nextFloat() * 2f - 1f) * 980f
                    val z = (rng.nextFloat() * 2f - 1f) * 980f
                    if (dist2(x, z, padX, padZ) > 38f) {
                        propList.add(SceneryProp(x, heightAt(x, z) - 0.8f, z, 1.8f + rng.nextFloat() * 4.0f, rng.nextFloat() * 6.28f, PropKind.ROCK_BOULDER))
                    }
                }

                // Convoy canyon highways
                roads.add(WaypointRoute(listOf(
                    Vec3(-520f, 0f, 180f), Vec3(-280f, 0f, 60f), Vec3(-60f, 0f, -120f),
                    Vec3(180f, 0f, -220f), Vec3(460f, 0f, -140f), Vec3(580f, 0f, 80f)
                ).map { Vec3(it.x, heightAt(it.x, it.z), it.z) }))
                roads.add(WaypointRoute(listOf(
                    Vec3(380f, 0f, 340f), Vec3(140f, 0f, 120f), Vec3(-40f, 0f, -40f),
                    Vec3(-320f, 0f, -260f), Vec3(-560f, 0f, -380f)
                ).map { Vec3(it.x, heightAt(it.x, it.z), it.z) }))
            }

            BiomeType.CITY -> {
                pads.add(Vec3(0f, 0f, 340f))

                // Procedural urban grid leaving crisp arterial avenues wide enough for low-altitude flying!
                val blockSpacing = 104f
                val gridRadius = 4
                for (gx in -gridRadius..gridRadius) {
                    for (gz in -gridRadius..gridRadius) {
                        // Central avenue corridor + spawn plaza kept clear
                        if (gx == 0 && gz >= 2) continue
                        if (gx == 0 && gz == 0) {
                            // Central plaza pad + iconic tower flanks skipped
                            pads.add(Vec3(0f, 0f, 0f))
                            continue
                        }
                        val cx = gx * blockSpacing
                        val cz = gz * blockSpacing
                        val distFromCenter = sqrt((gx * gx + gz * gz).toFloat())
                        val numSub = if (distFromCenter < 2.2f) 2 else 1
                        for (s in 0 until numSub) {
                            val offX = if (numSub == 2) (if (s == 0) -17f else 17f) else (rng.nextFloat() - 0.5f) * 14f
                            val offZ = if (numSub == 2) (if (s == 0) -12f else 12f) else (rng.nextFloat() - 0.5f) * 14f
                            val w = 13f + rng.nextFloat() * 10f
                            val d = 13f + rng.nextFloat() * 10f
                            val hBase = max(18f, 120f - distFromCenter * 20f)
                            val h = hBase * (0.55f + rng.nextFloat() * 0.72f)
                            val isGlass = rng.nextFloat() < 0.55f
                            val tint = 0.24f + rng.nextFloat() * 0.24f
                            val kind = if (isGlass) PropKind.BUILDING_GLASS else PropKind.BUILDING_CONCRETE
                            val cR = if (isGlass) tint * 0.78f else tint * 1.02f
                            val cG = if (isGlass) tint * 0.96f else tint * 0.98f
                            val cB = if (isGlass) tint * 1.18f else tint * 0.95f
                            val hasPad = h in 42f..95f && rng.nextFloat() < 0.16f
                            boxList.add(WorldBox(nextId++, cx + offX, 0f, cz + offZ, w, h, d, kind, cR, cG, cB, hasPad))
                        }
                    }
                }
                // Perimeter park trees along main avenues
                for (i in -4..4) {
                    if (i == 0) continue
                    val z = i * 52f
                    propList.add(SceneryProp(-46f, 0f, z, 0.9f, i * 1.1f, PropKind.PINE_TREE))
                    propList.add(SceneryProp(46f, 0f, z, 0.9f, i * 2.3f, PropKind.PINE_TREE))
                }
                // City avenue loops for NPC vehicles
                roads.add(WaypointRoute(listOf(
                    Vec3(-52f, 0f, 380f), Vec3(-52f, 0f, -380f),
                    Vec3(52f, 0f, -380f), Vec3(52f, 0f, 380f)
                )))
                roads.add(WaypointRoute(listOf(
                    Vec3(-380f, 0f, 52f), Vec3(380f, 0f, 52f),
                    Vec3(380f, 0f, -52f), Vec3(-380f, 0f, -52f)
                )))
                roads.add(WaypointRoute(listOf(
                    Vec3(-260f, 0f, -260f), Vec3(260f, 0f, -260f),
                    Vec3(260f, 0f, 260f), Vec3(-260f, 0f, 260f)
                )))
            }

            BiomeType.MOUNTAIN -> {
                val padX = -40f; val padZ = 220f
                val padY = heightAt(padX, padZ)
                pads.add(Vec3(padX, padY, padZ))

                // Summit radio relay compound
                val relX = 110f; val relZ = -210f
                val relY = heightAt(relX, relZ)
                boxList.add(WorldBox(nextId++, relX, relY - 3f, relZ, 11f, 9f, 11f, PropKind.RADAR_BUNKER, 0.44f, 0.46f, 0.50f))
                boxList.add(WorldBox(nextId++, relX + 22f, heightAt(relX + 22f, relZ - 14f) - 3f, relZ - 14f, 3f, 44f, 3f, PropKind.RADIO_TOWER, 0.72f, 0.24f, 0.20f))

                // West ridge fortification
                val fortX = -260f; val fortZ = -180f
                val fortY = heightAt(fortX, fortZ)
                boxList.add(WorldBox(nextId++, fortX, fortY - 3f, fortZ, 16f, 9f, 10f, PropKind.HANGAR_DEPOT, 0.42f, 0.44f, 0.45f))
                boxList.add(WorldBox(nextId++, fortX + 26f, heightAt(fortX + 26f, fortZ + 8f) - 3f, fortZ + 8f, 10f, 10f, 10f, PropKind.RADAR_BUNKER, 0.45f, 0.47f, 0.48f))

                // Dense alpine pine belt below snowline + scree boulders
                for (i in 0 until 290) {
                    val x = (rng.nextFloat() * 2f - 1f) * 980f
                    val z = (rng.nextFloat() * 2f - 1f) * 980f
                    val h = heightAt(x, z)
                    val slope = surfaceNormal(x, z).y
                    if (h > 10f && h < 74f && slope > 0.72f && dist2(x, z, padX, padZ) > 30f) {
                        propList.add(SceneryProp(x, h - 0.5f, z, 0.9f + rng.nextFloat() * 1.1f, rng.nextFloat() * 6.28f, PropKind.PINE_TREE))
                    } else if (h >= 74f && rng.nextFloat() < 0.18f) {
                        propList.add(SceneryProp(x, h - 0.8f, z, 1.5f + rng.nextFloat() * 3.0f, rng.nextFloat() * 6.28f, PropKind.ROCK_BOULDER))
                    }
                }

                // Mountain valley road
                roads.add(WaypointRoute(listOf(
                    Vec3(-320f, 0f, 260f), Vec3(-140f, 0f, 120f), Vec3(40f, 0f, 20f),
                    Vec3(180f, 0f, -80f), Vec3(360f, 0f, -190f)
                ).map { Vec3(it.x, heightAt(it.x, it.z), it.z) }))
            }
        }

        boxes = boxList
        props = propList
        padPositions = pads
        roadRoutes = roads
        seaRoutes = sea
        val p0 = pads.firstOrNull() ?: Vec3(0f, heightAt(0f, 220f), 220f)
        spawnPos = Vec3(p0.x, max(p0.y, waterLevel) + 18f, p0.z)
    }

    /**
     * Exact deterministic heightmap elevation (meters) at world (x, z).
     * Shared across physics, CCIP bomb drop prediction, AI navigation, and GLES mesh builder!
     */
    fun heightAt(x: Float, z: Float): Float {
        return when (biome) {
            BiomeType.COAST -> {
                // Main island + north outpost island + east lighthouse peninsula
                val dMain = sqrt((x + 80f) * (x + 80f) + (z - 120f) * (z - 120f)) / 270f
                val islandMain = (1.0f - dMain * dMain).coerceAtLeast(-0.5f) * 34f
                val dNorth = sqrt((x + 140f) * (x + 140f) + (z + 280f) * (z + 280f)) / 230f
                val islandNorth = (1.0f - dNorth * dNorth).coerceAtLeast(-0.5f) * 30f
                val dEast = sqrt((x - 240f) * (x - 240f) + (z - 40f) * (z - 40f)) / 130f
                val islandEast = (1.0f - dEast * dEast).coerceAtLeast(-0.5f) * 24f
                val base = max(islandMain, max(islandNorth, islandEast))
                val noise = fbm(x * 0.0042f, z * 0.0042f, 4) * 14f
                val raw = base + noise - 4.5f
                raw.coerceAtLeast(-16f)
            }
            BiomeType.DESERT -> {
                // Sweeping barchan dunes + flat-topped sandstone mesas
                val dune = sin(x * 0.009f + fbm(x * 0.002f, z * 0.002f, 2) * 3.8f) * 11f +
                    fbm(x * 0.003f, z * 0.003f, 3) * 18f
                val m1 = mesaPlateau(x, z, 280f, -240f, 115f, 44f)
                val m2 = mesaPlateau(x, z, -360f, 220f, 130f, 52f)
                val m3 = mesaPlateau(x, z, 40f, -440f, 95f, 36f)
                val oasisDip = -exp(-((x - 250f) * (x - 250f) + (z - 40f) * (z - 40f)) / 2600f) * 5.5f
                // Flatten FOB around (0, -180) and spawn around (0, 240)
                val flatFob = smoothstep(45f, 120f, sqrt(x * x + (z + 180f) * (z + 180f)))
                val flatPad = smoothstep(30f, 90f, sqrt(x * x + (z - 240f) * (z - 240f)))
                val terrain = max(dune * flatFob * flatPad + 6f, max(m1, max(m2, m3))) + oasisDip
                terrain.coerceAtLeast(0f)
            }
            BiomeType.CITY -> 0f
            BiomeType.MOUNTAIN -> {
                // Dramatic glacial valley running NE-SW flanked by alpine peaks
                val valleyDist = abs((x * 0.65f + z * 0.76f) * 0.0038f)
                val valleyWall = smoothstep(0.08f, 1.35f, valleyDist) * 118f
                val ridge = ridgeNoise(x * 0.0028f + 1.3f, z * 0.0028f - 0.7f, 4) * 96f
                val micro = fbm(x * 0.011f, z * 0.011f, 3) * 12f
                val padFlat = smoothstep(26f, 80f, sqrt((x + 40f) * (x + 40f) + (z - 220f) * (z - 220f)))
                val raw = (valleyWall + ridge * (0.35f + 0.65f * padFlat) + micro * padFlat)
                // Keep spawn pad nice and elevated on a flat shelf ~28m
                lerp(28f, raw.coerceAtLeast(8f), padFlat)
            }
        }
    }

    /**
     * Exact ground or water surface height (for aircraft collision & bomb impact).
     */
    fun surfaceHeightAt(x: Float, z: Float, timeSec: Float = 0f): Float {
        val h = heightAt(x, z)
        return if (hasWater && h < waterLevel) waterLevel + waveHeightAt(x, z, timeSec) else h
    }

    /**
     * Shared 4-component Gerstner ocean wave height (mirrors GLSL water vertex shader!).
     */
    fun waveHeightAt(x: Float, z: Float, timeSec: Float): Float {
        if (!hasWater) return 0f
        var y = 0f
        y += 0.55f * sin(x * 0.045f + z * 0.020f + timeSec * 1.15f)
        y += 0.34f * sin(-x * 0.028f + z * 0.062f + timeSec * 1.55f)
        y += 0.19f * sin(x * 0.095f - z * 0.048f + timeSec * 2.10f)
        y += 0.10f * sin(x * 0.150f + z * 0.130f + timeSec * 2.65f)
        return y
    }

    fun surfaceNormal(x: Float, z: Float, eps: Float = 2.0f): Vec3 {
        val hL = heightAt(x - eps, z)
        val hR = heightAt(x + eps, z)
        val hD = heightAt(x, z - eps)
        val hU = heightAt(x, z + eps)
        return Vec3(hL - hR, 2f * eps, hD - hU).normalized()
    }

    /**
     * Check line-of-sight occlusion between two world points against terrain and building boxes.
     */
    fun hasLineOfSight(a: Vec3, b: Vec3, steps: Int = 18): Boolean {
        for (i in 1 until steps) {
            val t = i.toFloat() / steps
            val p = a.lerp(b, t)
            if (p.y < heightAt(p.x, p.z) + 1.2f) return false
            for (j in boxes.indices) {
                val box = boxes[j]
                if (box.height >= 6f && box.contains(p, -0.5f)) return false
            }
        }
        return true
    }

    /**
     * Dynamic 3D Wind Field combining weather baseline, altitude shear, gust turbulence,
     * mountain ridge updrafts, and urban canyon gusts.
     */
    fun windAt(pos: Vec3, timeSec: Float, weather: WeatherType, enabled: Boolean): Vec3 {
        if (!enabled) return Vec3.ZERO
        val baseSpeed = weather.baseWindMs
        val dirAngle = 0.65f + 0.25f * sin(timeSec * 0.04f)
        val shear = 1f + (pos.y / 140f).coerceIn(0f, 0.85f)
        val gust = 1f + 0.42f * sin(timeSec * 0.72f + pos.x * 0.008f) * cos(timeSec * 0.51f + pos.z * 0.009f)
        var wx = cos(dirAngle) * baseSpeed * shear * gust
        var wz = sin(dirAngle) * baseSpeed * shear * gust
        var wy = 0f

        if (biome == BiomeType.MOUNTAIN) {
            val n = surfaceNormal(pos.x, pos.z, 6f)
            // Wind pushing against slope drives ridge updraft / lee downdraft
            wy = -(wx * n.x + wz * n.z) * 0.65f
        } else if (biome == BiomeType.CITY && pos.y < 85f) {
            // Urban canyon vortex turbulence between skyscrapers
            wx += sin(pos.z * 0.04f + timeSec * 1.4f) * baseSpeed * 0.28f
            wy = sin(pos.x * 0.05f + timeSec * 1.1f) * 0.9f
        }
        return Vec3(wx, wy, wz)
    }

    fun airDensityRatio(altitudeM: Float): Float = exp(-altitudeM.coerceAtLeast(0f) / 8500f)

    /**
     * Highest solid surface (terrain, water, or building rooftop) beneath (x, z).
     */
    fun supportHeightBelow(pos: Vec3, timeSec: Float): Float {
        var h = surfaceHeightAt(pos.x, pos.z, timeSec)
        for (i in boxes.indices) {
            val b = boxes[i]
            if (pos.x >= b.minX && pos.x <= b.maxX && pos.z >= b.minZ && pos.z <= b.maxZ) {
                if (pos.y >= b.topY - 2f) {
                    h = max(h, b.topY)
                }
            }
        }
        return h
    }

    private fun mesaPlateau(x: Float, z: Float, cx: Float, cz: Float, rad: Float, height: Float): Float {
        val d = sqrt((x - cx) * (x - cx) + (z - cz) * (z - cz))
        val edge = 1f - smoothstep(rad * 0.55f, rad, d + fbm(x * 0.015f, z * 0.015f, 2) * 18f)
        return edge * height
    }

    private fun ridgeNoise(x: Float, z: Float, octaves: Int): Float {
        var amp = 0.5f
        var freq = 1f
        var sum = 0f
        var norm = 0f
        for (i in 0 until octaves) {
            val n = 1f - abs(valueNoise(x * freq, z * freq) * 2f - 1f)
            sum += n * n * amp
            norm += amp
            freq *= 2.05f
            amp *= 0.48f
        }
        return sum / norm
    }

    private fun fbm(x: Float, z: Float, octaves: Int): Float {
        var amp = 0.5f
        var freq = 1f
        var sum = 0f
        var norm = 0f
        for (i in 0 until octaves) {
            sum += (valueNoise(x * freq, z * freq) * 2f - 1f) * amp
            norm += amp
            freq *= 2.0f
            amp *= 0.5f
        }
        return sum / norm
    }

    private fun valueNoise(x: Float, z: Float): Float {
        val xi = floor(x).toInt()
        val zi = floor(z).toInt()
        val xf = x - xi
        val zf = z - zi
        val u = xf * xf * (3f - 2f * xf)
        val v = zf * zf * (3f - 2f * zf)
        val a = hash(xi, zi)
        val b = hash(xi + 1, zi)
        val c = hash(xi, zi + 1)
        val d = hash(xi + 1, zi + 1)
        return lerp(lerp(a, b, u), lerp(c, d, u), v)
    }

    private fun hash(x: Int, z: Int): Float {
        var n = x * 374761393 + z * 668265263 + seed * 1442695041
        n = (n xor (n shr 13)) * 1274126177
        return ((n xor (n shr 16)) and 0x7FFFFFFF).toFloat() / 2147483647f
    }

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun dist2(x1: Float, z1: Float, x2: Float, z2: Float): Float =
        sqrt((x1 - x2) * (x1 - x2) + (z1 - z2) * (z1 - z2))
}
