package com.aerostrike.sim.core.world

import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.settings.BiomeType
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Deterministic spatial chunk streamer generating dense procedural buildings, towns,
 * industrial parks, forests, wind farms, and rocks dynamically as the player moves
 * across the vast 7.2 km × 7.2 km theater.
 *
 * Thread-safety: rebuilds publish fresh immutable snapshot lists swapped atomically
 * via @Volatile references so the GLES renderer and fixed-step physics never race.
 */
class WorldChunkStreamer(
    private val world: BiomeWorld,
    val chunkSizeM: Float = 160f,
    @Volatile var activeRadiusChunks: Int = 4
) {
    private data class ChunkData(
        val key: Long,
        val cx: Int,
        val cz: Int,
        val boxes: List<WorldBox>,
        val props: List<SceneryProp>
    )

    private val loadedChunks = HashMap<Long, ChunkData>(128)
    private var lastPlayerCx = Int.MIN_VALUE
    private var lastPlayerCz = Int.MIN_VALUE

    @Volatile var activeBoxes: List<WorldBox> = emptyList()
        private set

    @Volatile var activeProps: List<SceneryProp> = emptyList()
        private set

    val loadedChunkCount: Int get() = loadedChunks.size

    fun setRadius(radiusChunks: Int) {
        val clamped = radiusChunks.coerceIn(2, 6)
        if (clamped != activeRadiusChunks) {
            activeRadiusChunks = clamped
            lastPlayerCx = Int.MIN_VALUE
            lastPlayerCz = Int.MIN_VALUE
        }
    }

    fun reset() {
        loadedChunks.clear()
        lastPlayerCx = Int.MIN_VALUE
        lastPlayerCz = Int.MIN_VALUE
        activeBoxes = emptyList()
        activeProps = emptyList()
    }

    /**
     * Streams chunks in when player enters a new chunk cell and unloads far chunks cleanly.
     * Returns true if active snapshot changed.
     */
    fun update(playerPos: Vec3): Boolean {
        val pcx = floor(playerPos.x / chunkSizeM).toInt()
        val pcz = floor(playerPos.z / chunkSizeM).toInt()
        if (pcx == lastPlayerCx && pcz == lastPlayerCz && loadedChunks.isNotEmpty()) {
            return false
        }
        lastPlayerCx = pcx
        lastPlayerCz = pcz

        val keepR = activeRadiusChunks + 1
        var changed = false

        // Unload chunks beyond hysteresis radius (prevents edge thrashing)
        val it = loadedChunks.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            val c = entry.value
            if (abs(c.cx - pcx) > keepR || abs(c.cz - pcz) > keepR) {
                it.remove()
                changed = true
            }
        }

        val maxChunk = floor((world.halfSizeM - 120f) / chunkSizeM).toInt()
        for (dz in -activeRadiusChunks..activeRadiusChunks) {
            for (dx in -activeRadiusChunks..activeRadiusChunks) {
                val cx = pcx + dx
                val cz = pcz + dz
                if (abs(cx) > maxChunk || abs(cz) > maxChunk) continue
                val key = chunkKey(cx, cz)
                if (!loadedChunks.containsKey(key)) {
                    loadedChunks[key] = generateChunk(cx, cz, key)
                    changed = true
                }
            }
        }

        if (changed) {
            val mergedBoxes = ArrayList<WorldBox>(loadedChunks.size * 3)
            val mergedProps = ArrayList<SceneryProp>(loadedChunks.size * 4)
            for (chunk in loadedChunks.values) {
                mergedBoxes.addAll(chunk.boxes)
                mergedProps.addAll(chunk.props)
            }
            activeBoxes = mergedBoxes
            activeProps = mergedProps
        }
        return changed
    }

    /**
     * Checks whether a candidate world (x, z) is cleanly clear of airports (including
     * approach/departure climb corridors), helipads, core city grid, and training gate lanes.
     */
    fun isExcluded(x: Float, z: Float, padM: Float = 0f): Boolean {
        val apt = world.airport
        val side = if (apt.taxiwayOffsetX >= 0f) 1f else -1f
        val minAx = minOf(apt.cx - apt.widthM * 0.5f, apt.cx + apt.taxiwayOffsetX + side * 124f) - 48f - padM
        val maxAx = maxOf(apt.cx + apt.widthM * 0.5f, apt.cx + apt.taxiwayOffsetX + side * 124f) + 48f + padM
        val dzApt = abs(z - apt.cz)
        if (x >= minAx && x <= maxAx && dzApt < apt.lengthM * 0.5f + 360f + padM) {
            return true
        }
        // Protect spawn/helipad aprons
        for (p in world.padPositions) {
            val dx = x - p.x; val dz = z - p.z
            if (dx * dx + dz * dz < (88f + padM) * (88f + padM)) return true
        }
        // Keep core handcrafted authored district untouched (City metro grid ±660m, others ±400m)
        if (world.biome == BiomeType.CITY) {
            if (abs(x) < 670f + padM && abs(z) < 670f + padM) return true
        } else {
            if (abs(x) < 360f + padM && abs(z) < 380f + padM) return true
        }
        // Keep TRN-01..06 forward flight lane clear north of primary spawn
        val sp = world.spawnPos
        if (abs(x - sp.x) < 95f + padM && z < sp.z + 40f && z > sp.z - 680f) return true
        return false
    }

    private fun generateChunk(cx: Int, cz: Int, key: Long): ChunkData {
        val boxes = ArrayList<WorldBox>(6)
        val props = ArrayList<SceneryProp>(8)
        val baseX = cx * chunkSizeM
        val baseZ = cz * chunkSizeM
        val centerX = baseX + chunkSizeM * 0.5f
        val centerZ = baseZ + chunkSizeM * 0.5f

        val hSeed = mixHash(cx, cz, world.seed)
        val rng = java.util.Random(hSeed)
        var localId = 100_000 + ((cx and 0x3FF) shl 14) + ((cz and 0x3FF) shl 4)

        when (world.biome) {
            BiomeType.CITY -> {
                if (isExcluded(centerX, centerZ, 30f)) return ChunkData(key, cx, cz, boxes, props)
                val distCenter = sqrt(centerX * centerX + centerZ * centerZ)
                val districtRoll = rng.nextFloat()
                when {
                    // Dense urban sub-downtown blocks
                    distCenter < 1450f && districtRoll < 0.48f -> {
                        val offsets = arrayOf(-38f to -34f, 38f to -34f, -38f to 34f, 38f to 34f)
                        for ((ox, oz) in offsets) {
                            val bx = centerX + ox + (rng.nextFloat() - 0.5f) * 8f
                            val bz = centerZ + oz + (rng.nextFloat() - 0.5f) * 8f
                            if (isExcluded(bx, bz, 18f)) continue
                            val styleRoll = rng.nextFloat()
                            val kind = when {
                                styleRoll < 0.30f -> PropKind.BUILDING_GLASS
                                styleRoll < 0.56f -> PropKind.BLDG_MID_OFF
                                styleRoll < 0.80f -> PropKind.BUILDING_CONCRETE
                                else -> PropKind.BLDG_TOWNHOUSE
                            }
                            val h = when (kind) {
                                PropKind.BLDG_TOWNHOUSE -> 11f + rng.nextFloat() * 8f
                                PropKind.BLDG_MID_OFF -> 24f + rng.nextFloat() * 22f
                                else -> max(22f, (96f - distCenter * 0.032f) * (0.55f + rng.nextFloat() * 0.65f))
                            }
                            val w = if (kind == PropKind.BLDG_TOWNHOUSE) 9f + rng.nextFloat() * 4f else 13f + rng.nextFloat() * 8f
                            val d = if (kind == PropKind.BLDG_TOWNHOUSE) 9f + rng.nextFloat() * 4f else 13f + rng.nextFloat() * 8f
                            val tint = 0.28f + rng.nextFloat() * 0.24f
                            boxes.add(WorldBox(localId++, bx, 0f, bz, w, h, d, kind, tint, tint * 1.02f, tint * 1.08f, h in 38f..78f && rng.nextFloat() < 0.10f))
                        }
                        props.add(SceneryProp(centerX, 0f, centerZ + 52f, 1f, 0f, PropKind.STREET_LAMP))
                        props.add(SceneryProp(centerX - 56f, 0f, centerZ, 0.9f, rng.nextFloat() * 6.28f, PropKind.PINE_TREE))
                    }
                    // Industrial park (refinery / factory / stadium landmarks)
                    districtRoll < 0.72f -> {
                        val roll = rng.nextInt(4)
                        val kind = when (roll) {
                            0 -> PropKind.FACTORY
                            1 -> PropKind.REFINERY
                            2 -> if (rng.nextFloat() < 0.25f) PropKind.STADIUM else PropKind.WAREHOUSE
                            else -> PropKind.WAREHOUSE
                        }
                        val (hx, hh, hz) = when (kind) {
                            PropKind.STADIUM -> Triple(34f, 19.9f, 32f)
                            PropKind.REFINERY -> Triple(19f, 40.2f, 17f)
                            PropKind.FACTORY -> Triple(22f, 21.7f, 14f)
                            else -> Triple(13f, 11f, 9.5f)
                        }
                        if (!isExcluded(centerX, centerZ, hx)) {
                            boxes.add(WorldBox(localId++, centerX, 0f, centerZ, hx, hh, hz, kind))
                            if (kind != PropKind.STADIUM) {
                                props.add(SceneryProp(centerX + 32f, 0f, centerZ + 22f, 1f, 0f, PropKind.CONTAINER))
                                props.add(SceneryProp(centerX + 41f, 0f, centerZ + 22f, 1f, 1.57f, PropKind.CONTAINER))
                                props.add(SceneryProp(centerX - 36f, 0f, centerZ + 28f, 1f, 0f, PropKind.STREET_LAMP))
                            }
                        }
                    }
                    // Suburban townhouse neighborhood & parks
                    else -> {
                        val slots = arrayOf(-42f to -36f, -10f to -36f, 28f to -36f, -42f to 28f, 28f to 28f)
                        for ((ox, oz) in slots) {
                            val bx = centerX + ox
                            val bz = centerZ + oz
                            if (isExcluded(bx, bz, 12f)) continue
                            val kind = if (rng.nextFloat() < 0.72f) PropKind.BLDG_TOWNHOUSE else PropKind.BLDG_MID_OFF
                            val h = if (kind == PropKind.BLDG_TOWNHOUSE) 9f + rng.nextFloat() * 7f else 18f + rng.nextFloat() * 14f
                            boxes.add(WorldBox(localId++, bx, 0f, bz, 10f + rng.nextFloat() * 4f, h, 10f + rng.nextFloat() * 4f, kind))
                        }
                        if (rng.nextFloat() < 0.25f) {
                            boxes.add(WorldBox(localId++, centerX + 42f, 0f, centerZ + 38f, 10f, 7f, 9f, PropKind.GAS_STATION))
                        }
                        for (t in 0 until 4) {
                            val tx = centerX + (rng.nextFloat() - 0.5f) * 120f
                            val tz = centerZ + (rng.nextFloat() - 0.5f) * 120f
                            if (!isExcluded(tx, tz, 6f)) props.add(SceneryProp(tx, 0f, tz, 0.9f + rng.nextFloat() * 0.45f, rng.nextFloat() * 6.28f, PropKind.PINE_TREE))
                        }
                    }
                }
            }

            BiomeType.COAST -> {
                // Only populate procedurally generated archipelago land above sea level!
                var anyLand = false
                for (si in 0 until 4) {
                    val tx = baseX + 25f + (si % 2) * 105f
                    val tz = baseZ + 25f + (si / 2) * 105f
                    if (world.heightAt(tx, tz) > 2.2f) { anyLand = true; break }
                }
                if (!anyLand) return ChunkData(key, cx, cz, boxes, props)

                val hMid = world.heightAt(centerX, centerZ)
                if (hMid > 3.0f && !isExcluded(centerX, centerZ, 26f)) {
                    val roll = rng.nextFloat()
                    when {
                        roll < 0.20f -> boxes.add(WorldBox(localId++, centerX, hMid - 1f, centerZ, 11f, 11f + rng.nextFloat() * 8f, 11f, PropKind.BLDG_TOWNHOUSE))
                        roll < 0.30f -> boxes.add(WorldBox(localId++, centerX, hMid - 1f, centerZ, 13f, 11f, 9.5f, PropKind.WAREHOUSE))
                        roll < 0.36f -> boxes.add(WorldBox(localId++, centerX, hMid - 1f, centerZ, 19f, 40.2f, 17f, PropKind.REFINERY))
                        roll < 0.44f -> boxes.add(WorldBox(localId++, centerX, hMid - 1f, centerZ, 10f, 7f, 9f, PropKind.GAS_STATION))
                        roll < 0.52f -> props.add(SceneryProp(centerX, hMid - 0.5f, centerZ, 1f, rng.nextFloat() * 0.5f, PropKind.WIND_TURBINE))
                        roll < 0.56f -> boxes.add(WorldBox(localId++, centerX, hMid - 1.5f, centerZ, 6f, 42f, 6f, PropKind.LIGHTHOUSE))
                    }
                }
                for (i in 0 until 7) {
                    val px = baseX + 12f + rng.nextFloat() * (chunkSizeM - 24f)
                    val pz = baseZ + 12f + rng.nextFloat() * (chunkSizeM - 24f)
                    if (isExcluded(px, pz, 10f)) continue
                    val h = world.heightAt(px, pz)
                    if (h > 2.4f) {
                        val kind = if (h < 15f) PropKind.PALM_TREE else PropKind.PINE_TREE
                        props.add(SceneryProp(px, h - 0.3f, pz, 0.85f + rng.nextFloat() * 0.7f, rng.nextFloat() * 6.28f, kind))
                    } else if (h > 0.3f && h <= 2.4f && rng.nextFloat() < 0.45f) {
                        props.add(SceneryProp(px, h - 0.4f, pz, 1.4f + rng.nextFloat() * 2.2f, rng.nextFloat() * 6.28f, PropKind.ROCK_BOULDER))
                    }
                }
            }

            BiomeType.DESERT -> {
                if (isExcluded(centerX, centerZ, 24f)) return ChunkData(key, cx, cz, boxes, props)
                val hMid = world.heightAt(centerX, centerZ)
                val slope = world.surfaceNormal(centerX, centerZ, 6f).y
                val roll = rng.nextFloat()
                if (slope > 0.88f) {
                    when {
                        roll < 0.14f -> {
                            boxes.add(WorldBox(localId++, centerX, hMid - 1f, centerZ, 19f, 40.2f, 17f, PropKind.REFINERY))
                            props.add(SceneryProp(centerX + 34f, world.heightAt(centerX + 34f, centerZ) - 0.2f, centerZ, 1f, 0f, PropKind.CONTAINER))
                        }
                        roll < 0.26f -> boxes.add(WorldBox(localId++, centerX, hMid - 1f, centerZ, 22f, 21.7f, 14f, PropKind.FACTORY))
                        roll < 0.38f -> {
                            boxes.add(WorldBox(localId++, centerX - 18f, hMid - 1f, centerZ, 11f, 10f + rng.nextFloat() * 6f, 10f, PropKind.BLDG_TOWNHOUSE))
                            boxes.add(WorldBox(localId++, centerX + 18f, world.heightAt(centerX + 18f, centerZ + 12f) - 1f, centerZ + 12f, 10f, 7f, 9f, PropKind.GAS_STATION))
                        }
                        roll < 0.50f -> {
                            boxes.add(WorldBox(localId++, centerX, hMid - 1f, centerZ, 14f, 8.5f, 10f, PropKind.HANGAR_DEPOT))
                            boxes.add(WorldBox(localId++, centerX + 30f, world.heightAt(centerX + 30f, centerZ) - 1f, centerZ, 13.5f, 12f, 7f, PropKind.BARRACKS))
                        }
                        roll < 0.62f -> {
                            for (si in 0 until 4) {
                                val sx = centerX - 18f + (si % 2) * 14f
                                val sz = centerZ - 12f + (si / 2) * 14f
                                props.add(SceneryProp(sx, world.heightAt(sx, sz) - 0.1f, sz, 1f, 0.25f, PropKind.SOLAR_PANEL))
                            }
                        }
                        roll < 0.68f -> boxes.add(WorldBox(localId++, centerX, hMid - 1f, centerZ, 4f, 22f, 4f, PropKind.WATER_TOWER))
                    }
                }
                for (i in 0 until 5) {
                    val px = baseX + 14f + rng.nextFloat() * (chunkSizeM - 28f)
                    val pz = baseZ + 14f + rng.nextFloat() * (chunkSizeM - 28f)
                    if (isExcluded(px, pz, 8f)) continue
                    val hy = world.heightAt(px, pz)
                    props.add(SceneryProp(px, hy - 0.7f, pz, 1.8f + rng.nextFloat() * 4.2f, rng.nextFloat() * 6.28f, PropKind.ROCK_BOULDER))
                }
            }

            BiomeType.MOUNTAIN -> {
                if (isExcluded(centerX, centerZ, 24f)) return ChunkData(key, cx, cz, boxes, props)
                val hMid = world.heightAt(centerX, centerZ)
                val slope = world.surfaceNormal(centerX, centerZ, 6f).y
                val roll = rng.nextFloat()
                if (slope > 0.80f && hMid < 72f) {
                    when {
                        roll < 0.18f -> boxes.add(WorldBox(localId++, centerX, hMid - 1.5f, centerZ, 11f, 10f + rng.nextFloat() * 6f, 10f, PropKind.BLDG_TOWNHOUSE))
                        roll < 0.28f -> boxes.add(WorldBox(localId++, centerX, hMid - 1.5f, centerZ, 13f, 11f, 9.5f, PropKind.WAREHOUSE))
                        roll < 0.36f -> boxes.add(WorldBox(localId++, centerX, hMid - 1.5f, centerZ, 10f, 7f, 9f, PropKind.GAS_STATION))
                        roll < 0.44f -> boxes.add(WorldBox(localId++, centerX, hMid - 2.0f, centerZ, 11f, 9f, 11f, PropKind.RADAR_BUNKER))
                    }
                } else if (hMid >= 72f && slope > 0.68f && roll < 0.26f) {
                    props.add(SceneryProp(centerX, hMid - 0.8f, centerZ, 1f, rng.nextFloat() * 0.6f, PropKind.WIND_TURBINE))
                } else if (hMid >= 90f && roll < 0.12f) {
                    boxes.add(WorldBox(localId++, centerX, hMid - 2.5f, centerZ, 3f, 44f, 3f, PropKind.RADIO_TOWER))
                }
                for (i in 0 until 8) {
                    val px = baseX + 12f + rng.nextFloat() * (chunkSizeM - 24f)
                    val pz = baseZ + 12f + rng.nextFloat() * (chunkSizeM - 24f)
                    if (isExcluded(px, pz, 8f)) continue
                    val hy = world.heightAt(px, pz)
                    val sl = world.surfaceNormal(px, pz, 4f).y
                    if (hy in 8f..82f && sl > 0.68f) {
                        props.add(SceneryProp(px, hy - 0.5f, pz, 0.9f + rng.nextFloat() * 1.15f, rng.nextFloat() * 6.28f, PropKind.PINE_TREE))
                    } else if (hy >= 82f && rng.nextFloat() < 0.55f) {
                        props.add(SceneryProp(px, hy - 0.8f, pz, 1.5f + rng.nextFloat() * 3.0f, rng.nextFloat() * 6.28f, PropKind.ROCK_BOULDER))
                    }
                }
            }
        }
        return ChunkData(key, cx, cz, boxes, props)
    }

    private fun chunkKey(cx: Int, cz: Int): Long = (cx.toLong() shl 32) xor (cz.toLong() and 0xFFFFFFFFL)

    private fun mixHash(cx: Int, cz: Int, seed: Int): Long {
        var h = cx.toLong() * 374761393L + cz.toLong() * 668265263L + seed.toLong() * 1442695041L
        h = (h xor (h ushr 13)) * 1274126177L
        return h xor (h ushr 16)
    }
}
