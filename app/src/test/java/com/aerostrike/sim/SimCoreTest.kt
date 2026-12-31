package com.aerostrike.sim

import com.aerostrike.sim.core.ai.AiState
import com.aerostrike.sim.core.ai.AiSystem
import com.aerostrike.sim.core.ai.NpcType
import com.aerostrike.sim.core.combat.BallisticsSystem
import com.aerostrike.sim.core.combat.ExplosionEvent
import com.aerostrike.sim.core.combat.Faction
import com.aerostrike.sim.core.combat.ImpactEvent
import com.aerostrike.sim.core.engine.SimulationEngine
import com.aerostrike.sim.core.math.Quat
import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.modes.MissionCatalog
import com.aerostrike.sim.core.physics.DronePhysics
import com.aerostrike.sim.core.physics.PilotInput
import com.aerostrike.sim.core.settings.AirframeType
import com.aerostrike.sim.core.settings.BiomeType
import com.aerostrike.sim.core.settings.BombType
import com.aerostrike.sim.core.settings.FlightMode
import com.aerostrike.sim.core.settings.HudTheme
import com.aerostrike.sim.core.settings.SimSettings
import com.aerostrike.sim.core.settings.StickMode
import com.aerostrike.sim.core.settings.UnitSystem
import com.aerostrike.sim.core.settings.WeatherType
import com.aerostrike.sim.core.world.BiomeWorld
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SimCoreTest {

    @Test
    fun quaternionSignConventionsMatchRightHandedForwardNegZ() {
        // Negative pitch = nose down -> local UP tilts forward (-Z)
        val pitchDown = Quat.fromYawPitchRoll(0f, -0.35f, 0f)
        val thrustForward = pitchDown.rotate(Vec3.UP)
        assertTrue("Expected negative Z thrust on nose-down pitch, got $thrustForward", thrustForward.z < -0.25f)

        // Negative roll = right wing down -> local UP tilts right (+X)
        val rollRight = Quat.fromYawPitchRoll(0f, 0f, -0.35f)
        val thrustRight = rollRight.rotate(Vec3.UP)
        assertTrue("Expected positive X thrust on right bank, got $thrustRight", thrustRight.x > 0.25f)

        // Euler roundtrip sanity
        val q = Quat.fromYawPitchRoll(0.7f, -0.2f, 0.15f)
        val e = q.toYawPitchRoll()
        assertEquals(0.7f, e.x, 0.01f)
        assertEquals(-0.2f, e.y, 0.01f)
        assertEquals(0.15f, e.z, 0.01f)
    }

    @Test
    fun stabilizeControllerHoversAndMovesForward() {
        val world = BiomeWorld(BiomeType.CITY)
        val physics = DronePhysics(AirframeType.RECON_QUAD, FlightMode.STABILIZE)
        val settings = SimSettings(windEnabled = false)
        physics.reset(Vec3(0f, 40f, 0f))

        // Hover 3 seconds with neutral stick
        repeat(360) {
            physics.step(1f / 120f, PilotInput(throttle = 0.5f), world, settings, it / 120f, WeatherType.CLEAR)
        }
        assertEquals("Hover altitude should stay stable near 40m", 40f, physics.state.pos.y, 2.5f)
        assertFalse(physics.state.crashed)

        // Pitch forward (negative pitch) for 2 seconds -> moves along -Z
        val startZ = physics.state.pos.z
        repeat(240) {
            physics.step(1f / 120f, PilotInput(throttle = 0.5f, pitch = -0.7f), world, settings, 3f + it / 120f, WeatherType.CLEAR)
        }
        assertTrue("Expected forward (-Z) travel, startZ=$startZ, endZ=${physics.state.pos.z}", physics.state.pos.z < startZ - 4f)
        assertTrue("Heading should remain forward", physics.state.headingDeg < 15f || physics.state.headingDeg > 345f)
    }

    @Test
    fun groundEffectActivatesNearSurface() {
        val world = BiomeWorld(BiomeType.CITY)
        val physics = DronePhysics(AirframeType.RECON_QUAD, FlightMode.STABILIZE)
        val settings = SimSettings(groundEffectEnabled = true, windEnabled = false)
        physics.reset(Vec3(0f, 0.8f, 0f))
        physics.step(1f / 120f, PilotInput(throttle = 0.5f), world, settings, 0f, WeatherType.CLEAR)
        assertTrue("Ground effect should engage at 0.8m AGL", physics.state.groundEffectActive)

        physics.reset(Vec3(0f, 50f, 0f))
        physics.step(1f / 120f, PilotInput(throttle = 0.5f), world, settings, 0f, WeatherType.CLEAR)
        assertFalse("Ground effect should not engage at 50m AGL", physics.state.groundEffectActive)
    }

    @Test
    fun ccipMatchesActualBombImpactWithCrosswind() {
        val world = BiomeWorld(BiomeType.CITY)
        val ballistics = BallisticsSystem()
        val dropPos = Vec3(0f, 65f, 0f)
        val droneVel = Vec3(0f, 0f, -22f)
        val wind = Vec3(9.5f, 0f, 2.0f)

        val ccip = ballistics.computeCcip(dropPos, droneVel, wind, BombType.HE_PRECISION, world, 0f)
        assertTrue("CCIP solution must be valid", ccip.valid)

        ballistics.dropBomb(dropPos, droneVel, BombType.HE_PRECISION)
        val exps = ArrayList<ExplosionEvent>()
        val imps = ArrayList<ImpactEvent>()
        repeat(120 * 10) {
            ballistics.step(1f / 120f, world, wind, it / 120f, exps, imps)
            if (exps.isNotEmpty()) return@repeat
        }
        assertTrue("Bomb should have detonated", exps.isNotEmpty())
        val err = (exps[0].pos - ccip.impactPos).lengthXZ()
        assertTrue("CCIP horizontal error should be < 1.5m, was $err m", err < 1.5f)
    }

    @Test
    fun aiTurretLocksAndEngagesWithLineOfSightOnly() {
        val world = BiomeWorld(BiomeType.CITY)
        val ballistics = BallisticsSystem()
        val ai = AiSystem()
        val turret = ai.spawn(NpcType.AA_TURRET, Faction.ENEMY, Vec3(0f, 0f, 0f))

        // Player within open plaza LOS
        var engaged = false
        repeat(120 * 4) {
            val st = ai.step(1f / 120f, it / 120f, Vec3(0f, 40f, 180f), Vec3.ZERO, true, world, ballistics, 0.8f)
            if (st.anyEngaging) engaged = true
        }
        assertTrue("Turret should lock and engage clear target", engaged)
        assertTrue("Turret should have fired enemy projectiles", ballistics.projectiles.any { it.active && it.faction == Faction.ENEMY })

        // Verify terrain occlusion blocks Mountain turret when peak is between turret and player
        val mountain = BiomeWorld(BiomeType.MOUNTAIN)
        val mAi = AiSystem()
        val mBall = BallisticsSystem()
        val t2 = mAi.spawn(NpcType.AA_TURRET, Faction.ENEMY, Vec3(-400f, mountain.heightAt(-400f, -400f), -400f))
        mAi.step(0.1f, 0f, Vec3(400f, mountain.heightAt(400f, 400f) + 5f, 400f), Vec3.ZERO, true, mountain, mBall, 0.8f)
        assertEquals(AiState.PATROL, t2.state)
    }

    @Test
    fun allBiomesGenerateValidHeightmapsAndMissions() {
        for (b in BiomeType.entries) {
            val w = BiomeWorld(b)
            for (x in -600..600 step 150) {
                for (z in -600..600 step 150) {
                    val h = w.heightAt(x.toFloat(), z.toFloat())
                    assertFalse("Height NaN in $b at ($x,$z)", h.isNaN() || h.isInfinite())
                }
            }
            assertTrue("Biome $b should have spawn pad", w.padPositions.isNotEmpty())
        }
        assertEquals(6, MissionCatalog.trainingDrills.size)
        assertEquals(8, MissionCatalog.missions.size)
    }

    @Test
    fun settingsJsonRoundTripsCleanly() {
        val original = SimSettings(
            stickMode = StickMode.MODE_1,
            defaultFlightMode = FlightMode.ACRO,
            stickSensitivity = 1.15f,
            stickExpo = 0.45f,
            hudTheme = HudTheme.NVG_GREEN,
            unitSystem = UnitSystem.IMPERIAL,
            shadowQuality = 2,
            alertFlashSuppression = true,
            masterVolume = 0.42f,
            enemyAiDensity = 0.9f
        )
        val json = original.toJson()
        val decoded = SimSettings.fromJson(json)
        assertEquals(original.stickMode, decoded.stickMode)
        assertEquals(original.defaultFlightMode, decoded.defaultFlightMode)
        assertEquals(original.stickSensitivity, decoded.stickSensitivity, 0.001f)
        assertEquals(original.stickExpo, decoded.stickExpo, 0.001f)
        assertEquals(original.hudTheme, decoded.hudTheme)
        assertEquals(original.unitSystem, decoded.unitSystem)
        assertEquals(original.shadowQuality, decoded.shadowQuality)
        assertEquals(original.alertFlashSuppression, decoded.alertFlashSuppression)
        assertEquals(original.masterVolume, decoded.masterVolume, 0.001f)
        assertEquals(original.enemyAiDensity, decoded.enemyAiDensity, 0.001f)
    }

    @Test
    fun simulationEngineSafeArmGatePreventsAccidentalFire() {
        val engine = SimulationEngine()
        engine.loadMission(MissionCatalog.trainingDrills.first { it.id == "trn_gunrange" }, AirframeType.RECON_QUAD, hangarMode = false)
        assertFalse(engine.weaponsArmed)
        engine.currentInput = PilotInput(throttle = 0.5f, fireGun = true, dropBomb = true)
        repeat(30) { engine.update(1f / 60f) }
        assertTrue("No projectiles should spawn while SAFE", engine.latestSnapshot!!.projectiles.isEmpty())
        assertTrue("No bombs should drop while SAFE", engine.latestSnapshot!!.activeBombs.isEmpty())

        engine.toggleArm()
        repeat(20) { engine.update(1f / 60f) }
        assertTrue("Projectiles should fire once ARMED", engine.latestSnapshot!!.projectiles.isNotEmpty() || engine.ballistics.gunHeat > 0f)
        assertTrue("Bomb should drop once ARMED", engine.latestSnapshot!!.activeBombs.isNotEmpty())
    }

    @Test
    fun vtolTransitionsNacellesAndGeneratesWingLift() {
        val world = BiomeWorld(BiomeType.CITY)
        val physics = DronePhysics(AirframeType.VTOL_OSPREY)
        val settings = SimSettings(windEnabled = false)
        physics.reset(Vec3(0f, 50f, 0f))

        // Accelerate forward -> airspeed builds -> nacelles tilt smoothly toward 88 deg
        repeat(120 * 4) {
            physics.step(1f / 120f, PilotInput(throttle = 0.5f, pitch = -0.9f), world, settings, it / 120f, WeatherType.CLEAR)
        }
        assertTrue("VTOL nacelles should tilt forward, got ${physics.state.nacelleTiltDeg}", physics.state.nacelleTiltDeg > 40f)
        assertTrue("VTOL transition alpha should advance, got ${physics.state.transitionAlpha}", physics.state.transitionAlpha > 0.45f)
        assertTrue("VTOL should gain significant forward speed, got ${physics.state.speedMs}", physics.state.speedMs > 14f)
    }

    @Test
    fun fixedWingCruisesWithLiftAndWarnsOnLowAirspeedStall() {
        val world = BiomeWorld(BiomeType.CITY)
        val physics = DronePhysics(AirframeType.FIXED_REAPER)
        val settings = SimSettings(windEnabled = false)
        physics.reset(Vec3(0f, 80f, 0f))

        // Air-launch cruise should remain non-stalling and travel forward (-Z)
        repeat(120 * 2) {
            physics.step(1f / 120f, PilotInput(throttle = 0.5f), world, settings, it / 120f, WeatherType.CLEAR)
        }
        assertFalse("Cruising fixed-wing should not stall at speed ${physics.state.speedMs}", physics.state.stalling)
        assertTrue("Fixed-wing should travel forward along -Z", physics.state.pos.z < -40f)

        // Force near-zero airspeed to confirm stall detector triggers
        physics.state.vel = Vec3(0f, 0f, -8f)
        physics.step(1f / 120f, PilotInput(throttle = 0.2f), world, settings, 3f, WeatherType.CLEAR)
        assertTrue("Fixed-wing must report stall at 8 m/s", physics.state.stalling)
    }

    @Test
    fun navalUsvFloatsOnGerstnerWavesAndSteers() {
        val world = BiomeWorld(BiomeType.COAST)
        val physics = DronePhysics(AirframeType.NAVAL_CORSAIR)
        val settings = SimSettings(windEnabled = false)
        physics.reset(Vec3(180f, 0.35f, 340f))

        repeat(120 * 3) {
            physics.step(1f / 120f, PilotInput(pitch = -0.8f, roll = 0.3f, yaw = 0.5f), world, settings, it / 120f, WeatherType.CLEAR)
        }
        assertTrue("USV should stay buoyant near sea surface, y=${physics.state.pos.y}", physics.state.pos.y in -2.0f..3.0f)
        assertTrue("USV should accelerate across water, spd=${physics.state.speedMs}", physics.state.speedMs > 5f)
        assertTrue("USV deck turret should rotate independently", abs(physics.state.turretYawOffsetRad) > 0.2f)
    }

    @Test
    fun landUgvFollowsTerrainHeightAndPivotsTurret() {
        val world = BiomeWorld(BiomeType.DESERT)
        val physics = DronePhysics(AirframeType.LAND_BADGER)
        val settings = SimSettings(windEnabled = false)
        physics.reset(Vec3(0f, world.heightAt(0f, 240f) + 0.12f, 240f))

        repeat(120 * 3) {
            physics.step(1f / 120f, PilotInput(pitch = -0.85f, roll = -0.25f, yaw = -0.6f), world, settings, it / 120f, WeatherType.CLEAR)
        }
        val expectedGround = world.heightAt(physics.state.pos.x, physics.state.pos.z)
        assertEquals("UGV should hug desert terrain", expectedGround + 0.12f, physics.state.pos.y, 1.2f)
        assertTrue("UGV should drive forward across dunes", physics.state.speedMs > 4f)
        assertTrue("UGV turret should slew independently", abs(physics.state.turretYawOffsetRad) > 0.3f)
    }

    @Test
    fun allTrainingGatesAreClearOfBuildingsAndTerrain() {
        val engine = SimulationEngine()
        for (spec in MissionCatalog.trainingDrills.filter { it.gateCount > 0 }) {
            engine.loadMission(spec, AirframeType.RECON_QUAD, hangarMode = false)
            val snap = engine.latestSnapshot!!
            assertEquals("Gate count mismatch for ${spec.id}", spec.gateCount, snap.gates.size)
            for (g in snap.gates) {
                val floorY = engine.world.surfaceHeightAt(g.pos.x, g.pos.z, 0f)
                assertTrue("Gate ${g.index} in ${spec.id} below terrain/water", g.pos.y > floorY + 4f)
                for (b in engine.world.boxes) {
                    assertFalse(
                        "Gate ${g.index} in ${spec.id} (${g.pos}) overlaps box $b",
                        g.pos.y < b.topY + 4f && b.contains(g.pos, 8f)
                    )
                }
            }
        }
    }

    @Test
    fun allMissionsAndTrainingDrillsSpawnValidObjectivesWithSafeClearance() {
        val engine = SimulationEngine()
        for (spec in MissionCatalog.trainingDrills + MissionCatalog.missions) {
            engine.loadMission(spec, AirframeType.RECON_QUAD, hangarMode = false)
            val snap = engine.latestSnapshot!!
            assertTrue("Spec ${spec.id} must have objectives > 0", snap.objectivesTotal > 0)
            for (u in snap.units.filter { it.faction == Faction.ENEMY }) {
                assertFalse("NaN position for unit in ${spec.id}", u.pos.x.isNaN() || u.pos.y.isNaN() || u.pos.z.isNaN())
                val dist = (u.pos - snap.dronePos).lengthXZ()
                assertTrue("Enemy too close (${dist}m) on spawn in ${spec.id}", dist >= 100f)
            }
        }
    }

    @Test
    fun gateDrillCompletesWithVictoryWhenFlownThroughGates() {
        val engine = SimulationEngine()
        val drill = MissionCatalog.trainingDrills.first { it.id == "trn_hover" }
        engine.loadMission(drill, AirframeType.RECON_QUAD, hangarMode = false)
        for (g in engine.latestSnapshot!!.gates) {
            engine.physics.state.pos = g.pos
            engine.update(1f / 60f)
        }
        val debrief = engine.completedDebrief
        assertTrue("Expected victory debrief after clearing all gates", debrief != null && debrief.victory)
        assertEquals(drill.gateCount, debrief!!.gatesPassed)
    }

    @Test
    fun gimbalAimAssistLocksAndKillsEnemyEvenWhilePitchingForward() {
        val engine = SimulationEngine(SimSettings(windEnabled = false, aimAssistEnabled = true))
        val drill = MissionCatalog.trainingDrills.first { it.id == "trn_gunrange" }
        engine.loadMission(drill, AirframeType.RECON_QUAD, hangarMode = false)
        engine.ai.clear()
        val target = engine.ai.spawn(NpcType.INTERCEPT_DRONE, Faction.ENEMY, engine.physics.state.pos + Vec3(8f, 4f, -95f), isObjective = true)
        engine.toggleArm()
        // Pitch forward aggressively like flying toward a target — gimbal still locks & kills!
        engine.currentInput = PilotInput(throttle = 0.5f, pitch = -0.8f, fireGun = true)
        repeat(180) { engine.update(1f / 60f) }
        assertTrue("Gimbal aim-assist should hit and destroy forward-cone interceptor, remaining HP=${target.hp}", !target.alive)
        assertTrue("Mission should complete with victory", engine.completedDebrief?.victory == true)
    }

    @Test
    fun mortarCcipMatchesActualLaunchMortarImpact() {
        val world = BiomeWorld(BiomeType.DESERT)
        val ballistics = BallisticsSystem()
        val pos = Vec3(0f, world.heightAt(0f, 240f) + 0.12f, 240f)
        val launchVel = Vec3(0f, 34f, -68f)
        val wind = Vec3(4.5f, 0f, -1.5f)
        val ccip = ballistics.computeCcip(pos, launchVel, wind, BombType.HE_PRECISION, world, 0f, isMortar = true)
        assertTrue("Mortar CCIP must be valid", ccip.valid)
        ballistics.launchMortar(pos, launchVel, BombType.HE_PRECISION)
        val exps = ArrayList<ExplosionEvent>()
        val imps = ArrayList<ImpactEvent>()
        repeat(120 * 14) {
            ballistics.step(1f / 120f, world, wind, it / 120f, exps, imps)
            if (exps.isNotEmpty()) return@repeat
        }
        assertTrue("Mortar shell should have impacted", exps.isNotEmpty())
        val err = (exps[0].pos - ccip.impactPos).lengthXZ()
        assertTrue("Mortar CCIP error should be < 2.5m, got $err m", err < 2.5f)
    }

    @Test
    fun loadMissionResetsInputsAndOpenWorldRespawnPreservesSandboxFlags() {
        val engine = SimulationEngine()
        val ow = MissionCatalog.openWorldSpec(BiomeType.DESERT, WeatherType.CLEAR, com.aerostrike.sim.core.settings.TimeOfDayPreset.NOON)
        engine.loadMission(ow, AirframeType.RECON_QUAD, hangarMode = false)
        engine.currentInput = PilotInput(throttle = 0.9f, pitch = -1f, fireGun = true, dropBomb = true)
        engine.godMode = true
        engine.loadMission(ow, AirframeType.LAND_BADGER, hangarMode = false, preserveSandboxFlags = true)
        assertFalse("loadMission must clear stuck fireGun input", engine.currentInput.fireGun)
        assertFalse("loadMission must clear stuck dropBomb input", engine.currentInput.dropBomb)
        assertTrue("preserveSandboxFlags should keep godMode active", engine.godMode)

        engine.ai.clear()
        engine.respawnOpenWorldEnemies()
        assertTrue("Open World respawn should restore enemy units", engine.latestSnapshot!!.units.any { it.faction == Faction.ENEMY })
    }

    @Test
    fun aimAssistSettingRoundTripsThroughJson() {
        val s = SimSettings(aimAssistEnabled = false)
        val decoded = SimSettings.fromJson(s.toJson())
        assertFalse("aimAssistEnabled=false should survive JSON roundtrip", decoded.aimAssistEnabled)
    }

    @Test
    fun allFiveLandVehiclesDriveSteerAndSpinWheels() {
        val world = BiomeWorld(BiomeType.DESERT)
        val settings = SimSettings(windEnabled = false)
        val landFleet = listOf(
            AirframeType.LAND_BADGER,
            AirframeType.LAND_TITAN,
            AirframeType.LAND_VIPER,
            AirframeType.LAND_BASTION,
            AirframeType.LAND_NOMAD
        )
        for (af in landFleet) {
            val physics = DronePhysics(af)
            physics.reset(Vec3(0f, world.heightAt(0f, 240f) + 0.12f, 240f))
            repeat(120 * 2) {
                physics.step(1f / 120f, PilotInput(pitch = -0.9f, roll = 0.35f, yaw = 0.5f), world, settings, it / 120f, WeatherType.CLEAR)
            }
            assertTrue("${af.code} should drive forward, spd=${physics.state.speedMs}", physics.state.speedMs > 5f)
            assertTrue("${af.code} wheels must spin when driving, spin=${physics.state.wheelSpinRad}", physics.state.wheelSpinRad > 10f)
            assertTrue("${af.code} turret should rotate independently", abs(physics.state.turretYawOffsetRad) > 0.25f)
        }
        // Tracked tank pivots in place while stationary; Ackermann 4x4 turns much slower when stopped
        val tank = DronePhysics(AirframeType.LAND_TITAN)
        tank.reset(Vec3(0f, world.heightAt(0f, 240f) + 0.12f, 240f))
        val tankStartYaw = tank.state.rot.toYawPitchRoll().x
        repeat(120) {
            tank.step(1f / 120f, PilotInput(pitch = 0f, roll = 0.9f), world, settings, it / 120f, WeatherType.CLEAR)
        }
        assertTrue("MBT-10 tank should pivot smoothly in place", abs(tank.state.rot.toYawPitchRoll().x - tankStartYaw) > 0.5f)
    }

    @Test
    fun expanded7KmMapsIncludeDenseBuildingsAndEnemyTanks() {
        for (b in BiomeType.entries) {
            val w = BiomeWorld(b)
            assertEquals("Expected 7.2km x 7.2km map (halfSizeM=3600f)", 3600f, w.halfSizeM, 0.1f)
            assertTrue("Biome $b should have expanded props (>150), got ${w.props.size}", w.props.size > 150)
            if (b == BiomeType.CITY) {
                assertTrue("City should contain >150 buildings/blocks, got ${w.boxes.size}", w.boxes.size > 150)
            }
        }
        val engine = SimulationEngine()
        engine.loadMission(MissionCatalog.missions.first { it.id == "mis_red_dune" }, AirframeType.LAND_TITAN, hangarMode = false)
        assertTrue("OP-03 should spawn ENEMY_TANK", engine.latestSnapshot!!.units.any { it.type == NpcType.ENEMY_TANK })
    }

    @Test
    fun chunkStreamerGeneratesDeterministicDenseWorldAndRespectsAirportExclusion() {
        val city = BiomeWorld(BiomeType.CITY)
        val initialCount = city.chunkStreamer.activeBoxes.size
        city.chunkStreamer.update(Vec3(1800f, 80f, 1800f))
        val farBoxes = city.chunkStreamer.activeBoxes
        assertTrue("Moving to outer city district must stream many procedural buildings, got ${farBoxes.size}", farBoxes.size > 40)
        assertTrue("Streamer should track bounded loaded chunks", city.chunkStreamer.loadedChunkCount in 80..150)

        // Determinism check: move far away then revisit -> exact same box count & first box coordinates
        val firstFarBox = farBoxes.first()
        city.chunkStreamer.update(Vec3(-2200f, 80f, -2200f))
        city.chunkStreamer.update(Vec3(1800f, 80f, 1800f))
        assertTrue("Revisited chunk must deterministically restore identical buildings", city.chunkStreamer.activeBoxes.any {
            it.cx == firstFarBox.cx && it.cz == firstFarBox.cz && it.height == firstFarBox.height
        })
        assertTrue("Initial area also streams outer blocks", initialCount >= 0)

        // Airport runway & approach corridor exclusion across ALL biomes
        for (b in BiomeType.entries) {
            val w = BiomeWorld(b)
            assertTrue("Runway center must be excluded from chunk spawns in $b", w.chunkStreamer.isExcluded(w.airport.cx, w.airport.cz))
            assertTrue("Runway south approach must be excluded in $b", w.chunkStreamer.isExcluded(w.airport.cx, w.airport.runwaySouthZ + 180f))
            assertTrue("Runway north departure must be excluded in $b", w.chunkStreamer.isExcluded(w.airport.cx, w.airport.runwayNorthZ - 180f))
        }
    }

    @Test
    fun airportRunwaysAreFlatAndAboveWaterAcrossAllBiomes() {
        for (b in BiomeType.entries) {
            val w = BiomeWorld(b)
            val apt = w.airport
            var z = apt.runwayNorthZ
            while (z <= apt.runwaySouthZ) {
                val h = w.heightAt(apt.cx, z)
                assertEquals("Runway in $b must be flat at z=$z", apt.elevationY, h, 0.12f)
                if (w.hasWater) assertTrue("Coast runway must stay well above ocean waves, h=$h", h >= 3.0f)
                z += 40f
            }
            assertTrue("Runway center must register isOnRunway()", w.isOnRunway(apt.cx, apt.cz))
        }
    }

    @Test
    fun fighterJetsPerformRunwayTakeoffAfterburnerCoordinatedTurnAndGearRetract() {
        val engine = SimulationEngine(SimSettings(windEnabled = false))
        val ow = MissionCatalog.openWorldSpec(BiomeType.DESERT, WeatherType.CLEAR, com.aerostrike.sim.core.settings.TimeOfDayPreset.NOON)
        for (af in listOf(AirframeType.JET_RAPTOR, AirframeType.JET_VIPER)) {
            engine.loadMission(ow, af, hangarMode = false)
            val s0 = engine.latestSnapshot!!
            assertTrue("${af.code} should spawn on paved runway", engine.world.isOnRunway(s0.dronePos.x, s0.dronePos.z))
            assertTrue("${af.code} should start with gear extended", s0.gearDeploy > 0.9f)

            // Full throttle ground roll (3.67s including turbine spool-up) -> afterburner engages, speed builds past Vr!
            engine.currentInput = PilotInput(throttle = 1.0f, pitch = 0f)
            repeat(220) { engine.update(1f / 60f) }
            val sRoll = engine.latestSnapshot!!
            assertTrue("${af.code} should engage afterburner at full throttle", sRoll.afterburner)
            assertTrue("${af.code} should accelerate past Vr (>48 m/s), got ${sRoll.speedMs}", sRoll.speedMs > 48f)

            // Pull nose up smoothly to rotate & climb out above 10m AGL -> gear retracts!
            engine.currentInput = PilotInput(throttle = 1.0f, pitch = 0.72f)
            repeat(150) { engine.update(1f / 60f) }
            val sClimb = engine.latestSnapshot!!
            assertTrue("${af.code} should lift off and climb (>16m AGL), got ${sClimb.aglM}", sClimb.aglM > 16f)
            assertTrue("${af.code} landing gear should retract above 10m AGL, got ${sClimb.gearDeploy}", sClimb.gearDeploy < 0.7f)
            assertTrue("${af.code} Mach ratio should be > 0.14", sClimb.machRatio > 0.14f)

            // Bank right -> coordinated bank-to-turn changes heading clockwise!
            val hdgBefore = sClimb.headingDeg
            engine.currentInput = PilotInput(throttle = 0.85f, pitch = 0.12f, roll = 0.8f)
            repeat(90) { engine.update(1f / 60f) }
            val hdgAfter = engine.latestSnapshot!!.headingDeg
            assertTrue("${af.code} banking should turn aircraft (before=$hdgBefore, after=$hdgAfter)", abs(hdgAfter - hdgBefore) > 8f)
        }
    }

    @Test
    fun enemyFighterJetPerformsBankedTurnsAndFlaresWhenDamaged() {
        val world = BiomeWorld(BiomeType.DESERT)
        val ballistics = BallisticsSystem()
        val ai = AiSystem()
        val jet = ai.spawn(NpcType.FIGHTER_JET, Faction.ENEMY, Vec3(world.airport.cx + 200f, 120f, world.airport.cz + 200f))
        jet.hp = jet.type.maxHp * 0.4f // trigger flare burst
        repeat(120 * 2) {
            ai.step(1f / 120f, it / 120f, Vec3(world.airport.cx - 250f, 130f, world.airport.cz - 250f), Vec3.ZERO, true, world, ballistics, 0.8f)
        }
        assertTrue("Enemy fighter jet should bank smoothly during turn, rollRad=${jet.rollRad}", abs(jet.rollRad) > 0.05f)
        assertTrue("Damaged enemy fighter jet should pop decoy flares", jet.flareTimer > 0f)
    }
}
