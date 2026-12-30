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
}
