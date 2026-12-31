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
    CONTROL_TOWER,
    WAREHOUSE,
    BARRACKS,
    CHECKPOINT,
    CONTAINER,
    PORT_CRANE,
    WIND_TURBINE,
    WATER_TOWER,
    SOLAR_PANEL,
    GAS_STATION,
    STREET_LAMP,
    BARRIER,
    PINE_TREE,
    PALM_TREE,
    ROCK_BOULDER,
    HARBOR_PIER,
    OASIS_POOL,
    BRIDGE_SPAN,
    AIRLINER,
    FIRE_TRUCK,
    SHUTTLE_BUS,
    FACTORY,
    REFINERY,
    STADIUM,
    BLDG_MID_OFF,
    BLDG_TOWNHOUSE
}

/**
 * Flattened N-S Airport Runway & Complex specification shared by terrain heightmap,
 * fighter jet takeoff/landing physics, chunk exclusions, and GLES runway/lighting renderer.
 */
data class AirportSpec(
    val cx: Float,
    val cz: Float,
    val lengthM: Float,
    val widthM: Float,
    val elevationY: Float,
    val taxiwayOffsetX: Float = -46f
) {
    val runwaySouthZ get() = cz + lengthM * 0.5f
    val runwayNorthZ get() = cz - lengthM * 0.5f
    val takeoffSpawnX get() = cx
    val takeoffSpawnZ get() = runwaySouthZ - 42f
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
 * Deterministic procedural 4-biome world model (7.2 km × 7.2 km base + dynamic chunk streaming!)
 * shared by Physics, Ballistics/CCIP, AI navigation, and GLES 3.0 renderer.
 */
class BiomeWorld(val biome: BiomeType, val seed: Int = 1337) {
    val halfSizeM: Float = 3600f
    val waterLevel: Float = 0f
    val hasWater: Boolean = (biome == BiomeType.COAST)

    val airport: AirportSpec = when (biome) {
        BiomeType.COAST -> AirportSpec(cx = -410f, cz = -40f, lengthM = 540f, widthM = 38f, elevationY = 3.2f, taxiwayOffsetX = -48f)
        BiomeType.DESERT -> AirportSpec(cx = 360f, cz = 180f, lengthM = 580f, widthM = 38f, elevationY = 6.0f, taxiwayOffsetX = 48f)
        BiomeType.CITY -> AirportSpec(cx = -820f, cz = 180f, lengthM = 580f, widthM = 38f, elevationY = 0.0f, taxiwayOffsetX = -50f)
        BiomeType.MOUNTAIN -> AirportSpec(cx = -320f, cz = 180f, lengthM = 540f, widthM = 38f, elevationY = 26.0f, taxiwayOffsetX = -48f)
    }

    val boxes: List<WorldBox>
    val props: List<SceneryProp>
    val spawnPos: Vec3
    val roadRoutes: List<WaypointRoute>
    val seaRoutes: List<WaypointRoute>
    val padPositions: List<Vec3>

    val chunkStreamer: WorldChunkStreamer

    init {
        val boxList = ArrayList<WorldBox>()
        val propList = ArrayList<SceneryProp>()
        val pads = ArrayList<Vec3>()
        val roads = ArrayList<WaypointRoute>()
        val sea = ArrayList<WaypointRoute>()
        var nextId = 1

        val rng = java.util.Random(seed.toLong() * 7919L + biome.ordinal * 31L)

        // Populate rich CC0 airport complex (Control Tower, Hangars, Parked Airliner, Fire Truck, Shuttle, Fuel, Barriers)
        run {
            val ay = airport.elevationY
            val side = if (airport.taxiwayOffsetX >= 0f) 1f else -1f
            val apronX = airport.cx + airport.taxiwayOffsetX + side * 38f
            val az = airport.cz
            boxList.add(WorldBox(nextId++, apronX + side * 32f, ay, az - 24f, 5.5f, 34f, 5.5f, PropKind.CONTROL_TOWER))
            boxList.add(WorldBox(nextId++, apronX + side * 34f, ay, az + 46f, 16f, 11.5f, 14f, PropKind.HANGAR_DEPOT))
            boxList.add(WorldBox(nextId++, apronX + side * 34f, ay, az - 98f, 16f, 11.5f, 14f, PropKind.HANGAR_DEPOT))
            boxList.add(WorldBox(nextId++, apronX + side * 32f, ay, az + 114f, 10.4f, 7.2f, 9f, PropKind.GAS_STATION))
            boxList.add(WorldBox(nextId++, apronX + side * 34f, ay, az - 154f, 13f, 11f, 9.5f, PropKind.WAREHOUSE))
            boxList.add(WorldBox(nextId++, apronX + side * 24f, ay, az + 168f, 13.5f, 12f, 7f, PropKind.BARRACKS))
            boxList.add(WorldBox(nextId++, apronX + side * 38f, ay, az - 208f, 4f, 22f, 4f, PropKind.WATER_TOWER))
            // Parked airliner, crash-tender fire truck & shuttle bus on apron facing taxiway
            propList.add(SceneryProp(apronX - side * 6f, ay, az - 42f, 1f, if (side < 0f) 1.57f else -1.57f, PropKind.AIRLINER))
            propList.add(SceneryProp(apronX - side * 8f, ay, az + 18f, 1f, if (side < 0f) 1.57f else -1.57f, PropKind.FIRE_TRUCK))
            propList.add(SceneryProp(apronX - side * 2f, ay, az + 76f, 1f, 0.08f, PropKind.SHUTTLE_BUS))
            for (ci in 0 until 4) {
                propList.add(SceneryProp(apronX + side * (22f - ci * 8f), ay, az - 180f, 1f, 0f, PropKind.CONTAINER))
            }
            for (bi in -2..2) {
                propList.add(SceneryProp(airport.cx + airport.taxiwayOffsetX + side * 18f, ay, az + 130f + bi * 4.5f, 1f, 1.57f, PropKind.BARRIER))
            }
        }

        when (biome) {
            BiomeType.COAST -> {
                val padX = -120f; val padZ = 140f
                val padY = max(2.2f, heightAt(padX, padZ))
                pads.add(Vec3(padX, padY, padZ))
                pads.add(Vec3(-60f, max(4f, heightAt(-60f, -340f)), -340f))

                // Harbor quay dock + authentic port complex!
                boxList.add(WorldBox(nextId++, -120f, -2f, 206f, 52f, 4.2f, 16f, PropKind.HARBOR_PIER, 0.44f, 0.46f, 0.48f, true))
                boxList.add(WorldBox(nextId++, -162f, 0.2f, 206f, 7f, 34f, 21f, PropKind.PORT_CRANE))
                boxList.add(WorldBox(nextId++, -82f, 0.2f, 206f, 7f, 34f, 21f, PropKind.PORT_CRANE))
                for (ci in 0 until 6) {
                    val cx = -150f + (ci % 3) * 10f
                    val cz = 186f - (ci / 3) * 6f
                    val cy = max(2.0f, heightAt(cx, cz))
                    propList.add(SceneryProp(cx, cy - 0.1f, cz, 1.0f, if (ci % 2 == 0) 0f else 1.57f, PropKind.CONTAINER))
                }
                // Airfield control tower, warehouses, barracks, checkpoint, gas station & water tower on main island
                val ctY = max(3f, heightAt(-178f, 118f))
                boxList.add(WorldBox(nextId++, -178f, ctY - 1f, 118f, 5.5f, 34f, 5.5f, PropKind.CONTROL_TOWER))
                boxList.add(WorldBox(nextId++, -220f, max(3f, heightAt(-220f, 92f)) - 1f, 92f, 13f, 11f, 9.5f, PropKind.WAREHOUSE))
                boxList.add(WorldBox(nextId++, -62f, max(3f, heightAt(-62f, 88f)) - 1f, 88f, 13.5f, 12f, 7f, PropKind.BARRACKS))
                boxList.add(WorldBox(nextId++, -34f, max(3f, heightAt(-34f, 132f)) - 1f, 132f, 7f, 8f, 7.5f, PropKind.CHECKPOINT))
                boxList.add(WorldBox(nextId++, -198f, max(3f, heightAt(-198f, 160f)) - 1f, 160f, 10f, 7f, 9f, PropKind.GAS_STATION))
                boxList.add(WorldBox(nextId++, -154f, max(3f, heightAt(-154f, 52f)) - 1f, 52f, 4f, 22f, 4f, PropKind.WATER_TOWER))

                // Lighthouse on eastern rocky headland + animated coastal wind farm!
                val lhX = 240f; val lhZ = 40f
                boxList.add(WorldBox(nextId++, lhX, heightAt(lhX, lhZ) - 2f, lhZ, 6f, 42f, 6f, PropKind.LIGHTHOUSE))
                val turbineSpots = listOf(
                    Vec3(260f, 0f, -20f), Vec3(300f, 0f, -65f), Vec3(210f, 0f, 110f),
                    Vec3(-580f, 0f, -420f), Vec3(-630f, 0f, -350f), Vec3(580f, 0f, -480f)
                )
                for (ts in turbineSpots) {
                    val ty = heightAt(ts.x, ts.z)
                    if (ty > 1.5f) propList.add(SceneryProp(ts.x, ty - 0.5f, ts.z, 1f, rng.nextFloat() * 0.4f, PropKind.WIND_TURBINE))
                }

                // North outpost island
                boxList.add(WorldBox(nextId++, -60f, max(4f, heightAt(-60f, -320f)) - 1f, -320f, 12f, 10f, 12f, PropKind.RADAR_BUNKER))
                boxList.add(WorldBox(nextId++, -260f, max(3f, heightAt(-260f, -210f)) - 1f, -210f, 16f, 9f, 10f, PropKind.HANGAR_DEPOT))
                boxList.add(WorldBox(nextId++, -140f, max(3f, heightAt(-140f, -280f)) - 1f, -280f, 13f, 11f, 9.5f, PropKind.WAREHOUSE))
                boxList.add(WorldBox(nextId++, -200f, max(3f, heightAt(-200f, -340f)) - 1f, -340f, 13.5f, 12f, 7f, PropKind.BARRACKS))
                // Far-west & far-east island bases in expanded 4 km ocean!
                boxList.add(WorldBox(nextId++, -680f, max(3f, heightAt(-680f, -260f)) - 1f, -260f, 14f, 10f, 10f, PropKind.HANGAR_DEPOT))
                boxList.add(WorldBox(nextId++, -645f, max(3f, heightAt(-645f, -295f)) - 1f, -295f, 5.5f, 34f, 5.5f, PropKind.CONTROL_TOWER))
                boxList.add(WorldBox(nextId++, 640f, max(3f, heightAt(640f, -520f)) - 1f, -520f, 12f, 10f, 12f, PropKind.RADAR_BUNKER))
                boxList.add(WorldBox(nextId++, 685f, max(3f, heightAt(685f, -490f)) - 1f, -490f, 13f, 11f, 9.5f, PropKind.WAREHOUSE))

                // Lush coastal palm groves, hilltop pines & shoreline boulders sampled across ALL 5 islands!
                val islands = arrayOf(
                    Triple(-80f, 120f, 290f), Triple(-140f, -280f, 240f),
                    Triple(240f, 40f, 145f), Triple(-660f, -300f, 240f), Triple(660f, -500f, 230f)
                )
                for ((ix, iz, ir) in islands) {
                    var placed = 0
                    var tries = 0
                    while (placed < 52 && tries < 220) {
                        tries++
                        val a = rng.nextFloat() * 6.283f
                        val r = sqrt(rng.nextFloat()) * ir
                        val x = ix + cos(a) * r
                        val z = iz + sin(a) * r
                        val h = heightAt(x, z)
                        if (dist2(x, z, padX, padZ) < 38f || dist2(x, z, -120f, 200f) < 48f) continue
                        if (h > 2.6f && h < 42f) {
                            val kind = if (h < 16f) PropKind.PALM_TREE else PropKind.PINE_TREE
                            propList.add(SceneryProp(x, h - 0.2f, z, 0.85f + rng.nextFloat() * 0.7f, rng.nextFloat() * 6.28f, kind))
                            placed++
                        } else if (h > 0.4f && h <= 2.6f && rng.nextFloat() < 0.45f) {
                            propList.add(SceneryProp(x, h - 0.4f, z, 1.4f + rng.nextFloat() * 2.4f, rng.nextFloat() * 6.28f, PropKind.ROCK_BOULDER))
                            placed++
                        }
                    }
                }
                for (bi in -3..3) {
                    val bx = -120f + bi * 3.4f; val bz = 172f
                    propList.add(SceneryProp(bx, max(2f, heightAt(bx, bz)) - 0.1f, bz, 1f, 0f, PropKind.BARRIER))
                }

                // Expanded sea patrol routes across 4 km archipelago
                sea.add(WaypointRoute(listOf(
                    Vec3(80f, 0f, 340f), Vec3(440f, 0f, 300f), Vec3(620f, 0f, -120f),
                    Vec3(320f, 0f, -720f), Vec3(-260f, 0f, -680f), Vec3(-460f, 0f, -80f)
                )))
                sea.add(WaypointRoute(listOf(
                    Vec3(40f, 0f, 220f), Vec3(220f, 0f, 680f), Vec3(-480f, 0f, 680f),
                    Vec3(-920f, 0f, 180f), Vec3(-340f, 0f, 340f)
                )))
                roads.add(WaypointRoute(listOf(
                    Vec3(-175f, heightAt(-175f, 110f), 110f),
                    Vec3(-80f, heightAt(-80f, 80f), 80f),
                    Vec3(20f, heightAt(20f, 95f), 95f)
                )))
            }

            BiomeType.DESERT -> {
                val padX = 0f; val padZ = 240f
                pads.add(Vec3(padX, heightAt(padX, padZ), padZ))
                pads.add(Vec3(0f, heightAt(0f, -180f), -180f))

                // Main FOB Airbase & Logistics Compound
                val fobZ = -180f
                val fy = heightAt(0f, fobZ)
                boxList.add(WorldBox(nextId++, -34f, fy - 1f, fobZ - 14f, 14f, 8f, 9f, PropKind.HANGAR_DEPOT))
                boxList.add(WorldBox(nextId++, 38f, fy - 1f, fobZ + 12f, 12f, 10f, 10f, PropKind.RADAR_BUNKER))
                boxList.add(WorldBox(nextId++, 0f, fy - 1f, fobZ - 48f, 3.2f, 34f, 3.2f, PropKind.RADIO_TOWER))
                boxList.add(WorldBox(nextId++, -58f, fy - 1f, fobZ + 22f, 5.5f, 34f, 5.5f, PropKind.CONTROL_TOWER))
                boxList.add(WorldBox(nextId++, 28f, fy - 1f, fobZ - 30f, 13f, 11f, 9.5f, PropKind.WAREHOUSE))
                boxList.add(WorldBox(nextId++, -36f, fy - 1f, fobZ + 38f, 13.5f, 12f, 7f, PropKind.BARRACKS))
                boxList.add(WorldBox(nextId++, 0f, fy - 1f, fobZ + 60f, 7f, 8f, 7.5f, PropKind.CHECKPOINT))
                boxList.add(WorldBox(nextId++, 72f, heightAt(72f, fobZ - 10f) - 1f, fobZ - 10f, 4f, 22f, 4f, PropKind.WATER_TOWER))
                // Highway gas station pitstop near spawn route
                boxList.add(WorldBox(nextId++, 64f, heightAt(64f, 165f) - 1f, 165f, 10f, 7f, 9f, PropKind.GAS_STATION))
                // Solar farm array + containers + jersey barriers
                for (si in 0 until 8) {
                    val sx = 92f + (si % 4) * 11f; val sz = fobZ + 20f + (si / 4) * 12f
                    propList.add(SceneryProp(sx, heightAt(sx, sz) - 0.1f, sz, 1f, 0.25f, PropKind.SOLAR_PANEL))
                }
                for (ci in 0 until 8) {
                    val cx = -58f + (ci % 4) * 7.5f; val cz = fobZ - 42f - (ci / 4) * 7f
                    propList.add(SceneryProp(cx, heightAt(cx, cz) - 0.1f, cz, 1f, if (ci % 2 == 0) 0f else 1.57f, PropKind.CONTAINER))
                }
                for (bi in -3..3) {
                    val bx = bi * 3.5f; val bz = fobZ + 72f
                    propList.add(SceneryProp(bx, heightAt(bx, bz) - 0.1f, bz, 1f, 0f, PropKind.BARRIER))
                }

                // Outpost 2 (West) & Outpost 3 (Far East industrial depot)
                val oy = heightAt(-340f, -60f)
                boxList.add(WorldBox(nextId++, -340f, oy - 1f, -60f, 14f, 8f, 10f, PropKind.HANGAR_DEPOT))
                boxList.add(WorldBox(nextId++, -305f, heightAt(-305f, -45f) - 1f, -45f, 10f, 11f, 10f, PropKind.RADAR_BUNKER))
                boxList.add(WorldBox(nextId++, -368f, heightAt(-368f, -84f) - 1f, -84f, 13f, 11f, 9.5f, PropKind.WAREHOUSE))
                boxList.add(WorldBox(nextId++, 580f, heightAt(580f, -460f) - 1f, -460f, 14f, 8f, 10f, PropKind.HANGAR_DEPOT))
                boxList.add(WorldBox(nextId++, 615f, heightAt(615f, -440f) - 1f, -440f, 13.5f, 12f, 7f, PropKind.BARRACKS))
                boxList.add(WorldBox(nextId++, 550f, heightAt(550f, -490f) - 1f, -490f, 4f, 22f, 4f, PropKind.WATER_TOWER))
                boxList.add(WorldBox(nextId++, -620f, heightAt(-620f, 380f) - 1f, 380f, 10f, 7f, 9f, PropKind.GAS_STATION))
                boxList.add(WorldBox(nextId++, -655f, heightAt(-655f, 360f) - 1f, 360f, 13f, 11f, 9.5f, PropKind.WAREHOUSE))

                // Oasis palms (2 oases!) & sandstone boulders across 4 km desert
                for ((ox, oz) in listOf(250f to 40f, -520f to -540f)) {
                    for (i in 0 until 45) {
                        val a = rng.nextFloat() * 6.28f; val r = 16f + rng.nextFloat() * 38f
                        val px = ox + cos(a) * r; val pz = oz + sin(a) * r
                        propList.add(SceneryProp(px, heightAt(px, pz), pz, 0.9f + rng.nextFloat() * 0.6f, rng.nextFloat() * 6.28f, PropKind.PALM_TREE))
                    }
                }
                for (i in 0 until 240) {
                    val x = (rng.nextFloat() * 2f - 1f) * 1650f
                    val z = (rng.nextFloat() * 2f - 1f) * 1650f
                    if (dist2(x, z, padX, padZ) > 40f && dist2(x, z, 0f, fobZ) > 75f) {
                        propList.add(SceneryProp(x, heightAt(x, z) - 0.8f, z, 1.8f + rng.nextFloat() * 4.2f, rng.nextFloat() * 6.28f, PropKind.ROCK_BOULDER))
                    }
                }

                // Expanded convoy canyon highways
                roads.add(WaypointRoute(listOf(
                    Vec3(-920f, 0f, 320f), Vec3(-520f, 0f, 180f), Vec3(-280f, 0f, 60f), Vec3(-60f, 0f, -120f),
                    Vec3(180f, 0f, -220f), Vec3(460f, 0f, -140f), Vec3(880f, 0f, 120f)
                ).map { Vec3(it.x, heightAt(it.x, it.z), it.z) }))
                roads.add(WaypointRoute(listOf(
                    Vec3(680f, 0f, 620f), Vec3(380f, 0f, 340f), Vec3(140f, 0f, 120f), Vec3(-40f, 0f, -40f),
                    Vec3(-320f, 0f, -260f), Vec3(-860f, 0f, -620f)
                ).map { Vec3(it.x, heightAt(it.x, it.z), it.z) }))
            }

            BiomeType.CITY -> {
                pads.add(Vec3(0f, 0f, 340f))
                pads.add(Vec3(0f, 0f, 0f))

                // HUGE 13×13 Urban Metro Grid (±624m core + industrial outer ring!)
                val blockSpacing = 104f
                val gridRadius = 6
                for (gx in -gridRadius..gridRadius) {
                    for (gz in -gridRadius..gridRadius) {
                        // Central spawn grand boulevard + central plaza kept clear (preserving TRN-02 canyon at x=+52m & LOS!)
                        if (gx == 0 && gz >= 1 && gz <= 4) continue
                        if (gx == 0 && gz == 0) continue
                        val cx = gx * blockSpacing
                        val cz = gz * blockSpacing
                        val distFromCenter = sqrt((gx * gx + gz * gz).toFloat())
                        // Outer ring features industrial warehouses, barracks & gas stations!
                        if (distFromCenter >= 5.6f) {
                            val roll = (abs(gx * 7 + gz * 13) % 4)
                            when (roll) {
                                0 -> boxList.add(WorldBox(nextId++, cx, 0f, cz, 13f, 11f, 9.5f, PropKind.WAREHOUSE))
                                1 -> boxList.add(WorldBox(nextId++, cx, 0f, cz, 10f, 7f, 9f, PropKind.GAS_STATION))
                                2 -> boxList.add(WorldBox(nextId++, cx, 0f, cz, 13.5f, 12f, 7f, PropKind.BARRACKS))
                                else -> boxList.add(WorldBox(nextId++, cx, 0f, cz, 14f, 18f + rng.nextFloat() * 14f, 14f, PropKind.BUILDING_CONCRETE, 0.42f, 0.44f, 0.48f))
                            }
                            continue
                        }
                        val numSub = if (distFromCenter < 2.6f) 2 else 1
                        for (s in 0 until numSub) {
                            val offX = if (numSub == 2) (if (s == 0) -17f else 17f) else (rng.nextFloat() - 0.5f) * 14f
                            val offZ = if (numSub == 2) (if (s == 0) -12f else 12f) else (rng.nextFloat() - 0.5f) * 14f
                            val w = 13f + rng.nextFloat() * 10f
                            val d = 13f + rng.nextFloat() * 10f
                            val hBase = max(20f, 138f - distFromCenter * 18f)
                            val h = hBase * (0.55f + rng.nextFloat() * 0.72f)
                            val isGlass = rng.nextFloat() < 0.60f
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
                // Central Plaza Landmark Tower, Helipad Control Tower & Water Towers
                boxList.add(WorldBox(nextId++, -28f, 0f, 340f, 5.5f, 34f, 5.5f, PropKind.CONTROL_TOWER))
                boxList.add(WorldBox(nextId++, 28f, 0f, 318f, 7f, 8f, 7.5f, PropKind.CHECKPOINT))
                for (ci in 0 until 6) {
                    propList.add(SceneryProp(-24f + ci * 7f, -0.1f, 368f, 1f, 0f, PropKind.BARRIER))
                }
                // Street lamps & park trees lining both N-S and E-W grand boulevards (avoiding TRN-02 center!)
                for (i in -6..6) {
                    if (i == 0) continue
                    val p = i * 52f
                    propList.add(SceneryProp(-42f, 0f, p, 0.95f, i * 1.1f, PropKind.PINE_TREE))
                    propList.add(SceneryProp(42f, 0f, p, 0.95f, i * 2.3f, PropKind.PINE_TREE))
                    propList.add(SceneryProp(p, 0f, -42f, 0.95f, i * 1.7f, PropKind.PINE_TREE))
                    propList.add(SceneryProp(p, 0f, 42f, 0.95f, i * 0.9f, PropKind.PINE_TREE))
                    propList.add(SceneryProp(-62f, 0f, p, 1f, 1.57f, PropKind.STREET_LAMP))
                    propList.add(SceneryProp(62f, 0f, p, 1f, 1.57f, PropKind.STREET_LAMP))
                    propList.add(SceneryProp(p, 0f, -62f, 1f, 0f, PropKind.STREET_LAMP))
                    propList.add(SceneryProp(p, 0f, 62f, 1f, 0f, PropKind.STREET_LAMP))
                }
                // Industrial shipping container yards in all 4 outer corners
                val yards = listOf(-740f to -500f, 700f to -500f, -720f to 500f, 680f to 500f)
                for ((yx, yz) in yards) {
                    for (k in 0 until 12) {
                        propList.add(SceneryProp(yx + (k % 4) * 8f, 0f, yz + (k / 4) * 7f, 1f, if (k % 2 == 0) 0f else 1.57f, PropKind.CONTAINER))
                    }
                }
                // Solar array plaza at central park corners
                for (si in 0 until 8) {
                    propList.add(SceneryProp(-34f + (si % 4) * 7f, 0f, -34f - (si / 4) * 8f, 0.95f, 0f, PropKind.SOLAR_PANEL))
                }
                // Expanded city avenue loops for NPC convoys
                roads.add(WaypointRoute(listOf(
                    Vec3(-52f, 0f, 540f), Vec3(-52f, 0f, -540f),
                    Vec3(52f, 0f, -540f), Vec3(52f, 0f, 540f)
                )))
                roads.add(WaypointRoute(listOf(
                    Vec3(-540f, 0f, 52f), Vec3(540f, 0f, 52f),
                    Vec3(540f, 0f, -52f), Vec3(-540f, 0f, -52f)
                )))
                roads.add(WaypointRoute(listOf(
                    Vec3(-364f, 0f, -364f), Vec3(364f, 0f, -364f),
                    Vec3(364f, 0f, 364f), Vec3(-364f, 0f, 364f)
                )))
            }

            BiomeType.MOUNTAIN -> {
                val padX = -40f; val padZ = 220f
                val padY = heightAt(padX, padZ)
                pads.add(Vec3(padX, padY, padZ))
                pads.add(Vec3(-260f, heightAt(-260f, -155f), -155f))

                // Valley Forward Airbase near spawn
                boxList.add(WorldBox(nextId++, -78f, heightAt(-78f, 200f) - 2f, 200f, 5.5f, 34f, 5.5f, PropKind.CONTROL_TOWER))
                boxList.add(WorldBox(nextId++, -12f, heightAt(-12f, 185f) - 2f, 185f, 7f, 8f, 7.5f, PropKind.CHECKPOINT))
                boxList.add(WorldBox(nextId++, -96f, heightAt(-96f, 240f) - 2f, 240f, 13.5f, 12f, 7f, PropKind.BARRACKS))

                // Summit radio relay compound
                val relX = 110f; val relZ = -210f
                val relY = heightAt(relX, relZ)
                boxList.add(WorldBox(nextId++, relX, relY - 3f, relZ, 11f, 9f, 11f, PropKind.RADAR_BUNKER))
                boxList.add(WorldBox(nextId++, relX + 22f, heightAt(relX + 22f, relZ - 14f) - 3f, relZ - 14f, 3f, 44f, 3f, PropKind.RADIO_TOWER))
                boxList.add(WorldBox(nextId++, relX - 24f, heightAt(relX - 24f, relZ + 12f) - 3f, relZ + 12f, 4f, 22f, 4f, PropKind.WATER_TOWER))
                for (si in 0 until 6) {
                    val sx = relX + 10f + (si % 3) * 10f; val sz = relZ + 24f + (si / 3) * 10f
                    propList.add(SceneryProp(sx, heightAt(sx, sz) - 0.3f, sz, 1f, 0.4f, PropKind.SOLAR_PANEL))
                }

                // West ridge citadel + containers
                val fortX = -260f; val fortZ = -180f
                val fortY = heightAt(fortX, fortZ)
                boxList.add(WorldBox(nextId++, fortX, fortY - 3f, fortZ, 16f, 9f, 10f, PropKind.HANGAR_DEPOT))
                boxList.add(WorldBox(nextId++, fortX + 26f, heightAt(fortX + 26f, fortZ + 8f) - 3f, fortZ + 8f, 10f, 10f, 10f, PropKind.RADAR_BUNKER))
                boxList.add(WorldBox(nextId++, fortX - 28f, heightAt(fortX - 28f, fortZ + 14f) - 3f, fortZ + 14f, 13f, 11f, 9.5f, PropKind.WAREHOUSE))
                for (ci in 0 until 6) {
                    val cx = fortX - 20f + (ci % 3) * 8f; val cz = fortZ - 26f - (ci / 3) * 6f
                    propList.add(SceneryProp(cx, heightAt(cx, cz) - 0.4f, cz, 1f, 0.2f, PropKind.CONTAINER))
                }

                // High-altitude alpine ridge wind turbines (6 animated spinning turbines!)
                for ((tx, tz) in listOf(
                    260f to 160f, 340f to 90f, 410f to 20f,
                    -420f to -300f, -490f to -240f, 620f to -540f
                )) {
                    val ty = heightAt(tx, tz)
                    propList.add(SceneryProp(tx, ty - 0.8f, tz, 1f, rng.nextFloat() * 0.6f, PropKind.WIND_TURBINE))
                }

                // Dense alpine pine belt & scree boulders across 4 km mountain range
                for (i in 0 until 540) {
                    val x = (rng.nextFloat() * 2f - 1f) * 1650f
                    val z = (rng.nextFloat() * 2f - 1f) * 1650f
                    val h = heightAt(x, z)
                    val slope = surfaceNormal(x, z).y
                    if (h > 10f && h < 82f && slope > 0.70f && dist2(x, z, padX, padZ) > 36f) {
                        propList.add(SceneryProp(x, h - 0.5f, z, 0.9f + rng.nextFloat() * 1.15f, rng.nextFloat() * 6.28f, PropKind.PINE_TREE))
                    } else if (h >= 82f && rng.nextFloat() < 0.22f) {
                        propList.add(SceneryProp(x, h - 0.8f, z, 1.5f + rng.nextFloat() * 3.2f, rng.nextFloat() * 6.28f, PropKind.ROCK_BOULDER))
                    }
                }

                // Expanded mountain valley highway
                roads.add(WaypointRoute(listOf(
                    Vec3(-640f, 0f, 480f), Vec3(-320f, 0f, 260f), Vec3(-140f, 0f, 120f), Vec3(40f, 0f, 20f),
                    Vec3(180f, 0f, -80f), Vec3(360f, 0f, -190f), Vec3(720f, 0f, -420f)
                ).map { Vec3(it.x, heightAt(it.x, it.z), it.z) }))
            }
        }

        // Iconic regional landmarks visible immediately on core maps
        when (biome) {
            BiomeType.CITY -> {
                boxList.add(WorldBox(nextId++, 760f, 0f, 240f, 36f, 19.9f, 34f, PropKind.STADIUM))
                boxList.add(WorldBox(nextId++, 780f, 0f, -240f, 19.7f, 40.2f, 17f, PropKind.REFINERY))
                boxList.add(WorldBox(nextId++, -780f, 0f, -380f, 22.2f, 21.7f, 14f, PropKind.FACTORY))
            }
            BiomeType.DESERT -> {
                val ry = heightAt(480f, -320f)
                boxList.add(WorldBox(nextId++, 480f, ry - 1f, -320f, 19.7f, 40.2f, 17f, PropKind.REFINERY))
                val fy2 = heightAt(-440f, 340f)
                boxList.add(WorldBox(nextId++, -440f, fy2 - 1f, 340f, 22.2f, 21.7f, 14f, PropKind.FACTORY))
            }
            BiomeType.COAST -> {
                boxList.add(WorldBox(nextId++, 620f, max(2f, heightAt(620f, -430f)) - 1f, -430f, 19.7f, 40.2f, 17f, PropKind.REFINERY))
                boxList.add(WorldBox(nextId++, -610f, max(2f, heightAt(-610f, -340f)) - 1f, -340f, 22.2f, 21.7f, 14f, PropKind.FACTORY))
            }
            BiomeType.MOUNTAIN -> {
                boxList.add(WorldBox(nextId++, -190f, heightAt(-190f, -260f) - 2f, -260f, 22.2f, 21.7f, 14f, PropKind.FACTORY))
            }
        }

        boxes = boxList
        props = propList
        padPositions = pads
        roadRoutes = roads
        seaRoutes = sea
        val p0 = pads.firstOrNull() ?: Vec3(0f, heightAt(0f, 220f), 220f)
        spawnPos = Vec3(p0.x, max(p0.y, waterLevel) + 18f, p0.z)
        chunkStreamer = WorldChunkStreamer(this, chunkSizeM = 160f, activeRadiusChunks = 5)
        chunkStreamer.update(spawnPos)
    }

    /**
     * Smoothly blends raw terrain height onto the flat Airport runway + taxiway + apron complex.
     */
    private fun applyAirportFlatten(x: Float, z: Float, rawY: Float): Float {
        val side = if (airport.taxiwayOffsetX >= 0f) 1f else -1f
        val minAx = min(airport.cx - airport.widthM * 0.5f - 28f, airport.cx + airport.taxiwayOffsetX + side * 124f)
        val maxAx = max(airport.cx + airport.widthM * 0.5f + 28f, airport.cx + airport.taxiwayOffsetX + side * 124f)
        val minAz = airport.cz - airport.lengthM * 0.5f - 48f
        val maxAz = airport.cz + airport.lengthM * 0.5f + 48f
        val dx = max(0f, max(minAx - x, x - maxAx))
        val dz = max(0f, max(minAz - z, z - maxAz))
        val dist = sqrt(dx * dx + dz * dz)
        if (dist >= 72f) return rawY
        val t = smoothstep(0f, 72f, dist)
        return lerp(airport.elevationY, rawY, t)
    }

    /**
     * Exact deterministic heightmap elevation (meters) at world (x, z).
     * Shared across physics, CCIP bomb drop prediction, AI navigation, and GLES mesh builder!
     */
    fun heightAt(x: Float, z: Float): Float {
        val raw = when (biome) {
            BiomeType.COAST -> {
                val dMain = sqrt((x + 80f) * (x + 80f) + (z - 120f) * (z - 120f)) / 310f
                val islandMain = (1.0f - dMain * dMain).coerceAtLeast(-0.5f) * 34f
                val dNorth = sqrt((x + 140f) * (x + 140f) + (z + 280f) * (z + 280f)) / 260f
                val islandNorth = (1.0f - dNorth * dNorth).coerceAtLeast(-0.5f) * 30f
                val dEast = sqrt((x - 240f) * (x - 240f) + (z - 40f) * (z - 40f)) / 150f
                val islandEast = (1.0f - dEast * dEast).coerceAtLeast(-0.5f) * 24f
                val dFarW = sqrt((x + 660f) * (x + 660f) + (z + 300f) * (z + 300f)) / 260f
                val islandFarW = (1.0f - dFarW * dFarW).coerceAtLeast(-0.5f) * 28f
                val dFarE = sqrt((x - 660f) * (x - 660f) + (z + 500f) * (z + 500f)) / 250f
                val islandFarE = (1.0f - dFarE * dFarE).coerceAtLeast(-0.5f) * 32f
                // Vast procedural outer archipelago islands beyond 850m for streamed coastal exploration!
                val rDist = sqrt(x * x + z * z)
                val outerMask = smoothstep(820f, 1180f, rDist)
                val outerIslandNoise = (fbm(x * 0.00145f + 3.1f, z * 0.00145f - 1.7f, 3) - 0.14f) * 62f * outerMask
                val base = max(max(max(islandMain, max(islandNorth, islandEast)), max(islandFarW, islandFarE)), outerIslandNoise)
                val noise = fbm(x * 0.0040f, z * 0.0040f, 4) * 14f
                (base + noise - 4.5f).coerceAtLeast(-16f)
            }
            BiomeType.DESERT -> {
                val dune = sin(x * 0.0085f + fbm(x * 0.002f, z * 0.002f, 2) * 3.8f) * 11f +
                    fbm(x * 0.0028f, z * 0.0028f, 3) * 18f
                val m1 = mesaPlateau(x, z, 280f, -240f, 115f, 44f)
                val m2 = mesaPlateau(x, z, -360f, 220f, 130f, 52f)
                val m3 = mesaPlateau(x, z, 40f, -440f, 95f, 36f)
                val m4 = mesaPlateau(x, z, 780f, -680f, 190f, 64f)
                val m5 = mesaPlateau(x, z, -820f, -480f, 210f, 58f)
                val oasis1 = -exp(-((x - 250f) * (x - 250f) + (z - 40f) * (z - 40f)) / 2600f) * 5.5f
                val oasis2 = -exp(-((x + 520f) * (x + 520f) + (z + 540f) * (z + 540f)) / 3200f) * 5.5f
                val flatFob = smoothstep(65f, 145f, sqrt(x * x + (z + 180f) * (z + 180f)))
                val flatPad = smoothstep(32f, 95f, sqrt(x * x + (z - 240f) * (z - 240f)))
                val mesas = max(max(m1, max(m2, m3)), max(m4, m5))
                val terrain = max(dune * flatFob * flatPad + 6f, mesas) + oasis1 + oasis2
                terrain.coerceAtLeast(0f)
            }
            BiomeType.CITY -> 0f
            BiomeType.MOUNTAIN -> {
                val valleyDist = abs((x * 0.65f + z * 0.76f) * 0.0034f)
                val valleyWall = smoothstep(0.08f, 1.45f, valleyDist) * 128f
                val ridge = ridgeNoise(x * 0.0026f + 1.3f, z * 0.0026f - 0.7f, 4) * 108f
                val micro = fbm(x * 0.011f, z * 0.011f, 3) * 12f
                val padFlat = smoothstep(32f, 95f, sqrt((x + 40f) * (x + 40f) + (z - 220f) * (z - 220f)))
                val rawMtn = valleyWall + ridge * (0.35f + 0.65f * padFlat) + micro * padFlat
                lerp(28f, rawMtn.coerceAtLeast(8f), padFlat)
            }
        }
        return if (biome == BiomeType.CITY) 0f else applyAirportFlatten(x, z, raw)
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
     * Check line-of-sight occlusion between two world points against terrain, core, and streamed boxes.
     */
    fun hasLineOfSight(a: Vec3, b: Vec3, steps: Int = 18): Boolean {
        val sBoxes = chunkStreamer.activeBoxes
        for (i in 1 until steps) {
            val t = i.toFloat() / steps
            val p = a.lerp(b, t)
            if (p.y < heightAt(p.x, p.z) + 1.2f) return false
            for (j in boxes.indices) {
                val box = boxes[j]
                if (box.height >= 6f && box.contains(p, -0.5f)) return false
            }
            for (j in sBoxes.indices) {
                val box = sBoxes[j]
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
            wy = -(wx * n.x + wz * n.z) * 0.65f
        } else if (biome == BiomeType.CITY && pos.y < 85f) {
            wx += sin(pos.z * 0.04f + timeSec * 1.4f) * baseSpeed * 0.28f
            wy = sin(pos.x * 0.05f + timeSec * 1.1f) * 0.9f
        }
        return Vec3(wx, wy, wz)
    }

    fun airDensityRatio(altitudeM: Float): Float = exp(-altitudeM.coerceAtLeast(0f) / 8500f)

    /**
     * Highest solid surface (terrain, water, core or streamed building rooftop) beneath (x, z).
     */
    fun supportHeightBelow(pos: Vec3, timeSec: Float): Float {
        var h = surfaceHeightAt(pos.x, pos.z, timeSec)
        for (i in boxes.indices) {
            val b = boxes[i]
            if (pos.x >= b.minX && pos.x <= b.maxX && pos.z >= b.minZ && pos.z <= b.maxZ) {
                if (pos.y >= b.topY - 2f) h = max(h, b.topY)
            }
        }
        val sBoxes = chunkStreamer.activeBoxes
        for (i in sBoxes.indices) {
            val b = sBoxes[i]
            if (pos.x >= b.minX && pos.x <= b.maxX && pos.z >= b.minZ && pos.z <= b.maxZ) {
                if (pos.y >= b.topY - 2f) h = max(h, b.topY)
            }
        }
        return h
    }

    /**
     * True if (x, z) lies inside the paved N-S Airport Runway surface (for ground roll friction & landing detection).
     */
    fun isOnRunway(x: Float, z: Float, padM: Float = 2f): Boolean =
        abs(x - airport.cx) <= airport.widthM * 0.5f + padM &&
        abs(z - airport.cz) <= airport.lengthM * 0.5f + padM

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
