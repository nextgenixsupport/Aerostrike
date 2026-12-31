package com.aerostrike.sim.core.modes

import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.settings.BiomeType
import com.aerostrike.sim.core.settings.TimeOfDayPreset
import com.aerostrike.sim.core.settings.WeatherType

enum class PlayModeCategory(val label: String) {
    TRAINING("TRAINING"),
    MISSION("MISSIONS"),
    OPEN_WORLD("OPEN WORLD")
}

enum class ObjectiveKind {
    PASS_GATES,
    DESTROY_TARGETS,
    SURVIVE_TIME,
    FREE_ROAM
}

data class MissionSpec(
    val id: String,
    val category: PlayModeCategory,
    val code: String,
    val title: String,
    val biome: BiomeType,
    val weather: WeatherType,
    val timeOfDay: TimeOfDayPreset,
    val briefing: String,
    val objectiveKind: ObjectiveKind,
    val objectiveText: String,
    val parTimeSec: Float,
    val goldScore: Int,
    val enemyTurrets: Int = 0,
    val enemyRadars: Int = 0,
    val enemyTrucks: Int = 0,
    val enemyTanks: Int = 0,
    val enemyBoats: Int = 0,
    val enemyInterceptors: Int = 0,
    val enemyJets: Int = 0,
    val rangeTargets: Int = 0,
    val gateCount: Int = 0,
    val targetHoldSec: Float = 0f,
    val infiniteAmmo: Boolean = false
) {
    val requiresAirPlatform: Boolean
        get() = objectiveKind == ObjectiveKind.PASS_GATES
    val supportsNaval: Boolean
        get() = !requiresAirPlatform && biome == BiomeType.COAST
    val supportsLand: Boolean
        get() = !requiresAirPlatform && biome != BiomeType.COAST
}

data class FlightGate(
    val index: Int,
    val pos: Vec3,
    val yawRad: Float,
    val radiusM: Float = 11f,
    var passed: Boolean = false
)

data class DebriefResult(
    val specId: String,
    val title: String,
    val victory: Boolean,
    val stars: Int,
    val score: Int,
    val flightTimeSec: Float,
    val targetsDestroyed: Int,
    val gatesPassed: Int,
    val shotsFired: Int,
    val shotsHit: Int,
    val bombsDropped: Int,
    val damageTakenPct: Int,
    val maxSpeedMs: Float
)

object MissionCatalog {
    val trainingDrills: List<MissionSpec> = listOf(
        MissionSpec(
            id = "trn_hover",
            category = PlayModeCategory.TRAINING,
            code = "TRN-01",
            title = "Hover & Ground Effect",
            biome = BiomeType.COAST,
            weather = WeatherType.CLEAR,
            timeOfDay = TimeOfDayPreset.NOON,
            briefing = "Stabilize over the coastal apron. Pass through low-altitude calibration rings to feel Ground Effect thrust gain.",
            objectiveKind = ObjectiveKind.PASS_GATES,
            objectiveText = "Fly through 4 calibration gates",
            parTimeSec = 55f,
            goldScore = 800,
            gateCount = 4,
            infiniteAmmo = true
        ),
        MissionSpec(
            id = "trn_slalom",
            category = PlayModeCategory.TRAINING,
            code = "TRN-02",
            title = "Gate Slalom & Banking",
            biome = BiomeType.CITY,
            weather = WeatherType.CLEAR,
            timeOfDay = TimeOfDayPreset.GOLDEN,
            briefing = "Navigate an urban canyon corridor combining smooth yaw coordination with banked pitch turns.",
            objectiveKind = ObjectiveKind.PASS_GATES,
            objectiveText = "Clear all 7 slalom gates",
            parTimeSec = 65f,
            goldScore = 1200,
            gateCount = 7,
            infiniteAmmo = true
        ),
        MissionSpec(
            id = "trn_crosswind",
            category = PlayModeCategory.TRAINING,
            code = "TRN-03",
            title = "Crosswind Navigation",
            biome = BiomeType.MOUNTAIN,
            weather = WeatherType.SNOW,
            timeOfDay = TimeOfDayPreset.DAWN,
            briefing = "Alpine turbulence and thin air challenge altitude hold. Crab into crosswinds to stay centered through ridge gates.",
            objectiveKind = ObjectiveKind.PASS_GATES,
            objectiveText = "Clear 6 mountain ridge gates",
            parTimeSec = 75f,
            goldScore = 1300,
            gateCount = 6,
            infiniteAmmo = true
        ),
        MissionSpec(
            id = "trn_gunrange",
            category = PlayModeCategory.TRAINING,
            code = "TRN-04",
            title = "Autocannon Range",
            biome = BiomeType.DESERT,
            weather = WeatherType.CLEAR,
            timeOfDay = TimeOfDayPreset.NOON,
            briefing = "ARM weapons, manage barrel heat, and neutralize desert range markers with short disciplined bursts.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Destroy 5 range targets",
            parTimeSec = 70f,
            goldScore = 1100,
            rangeTargets = 5,
            infiniteAmmo = true
        ),
        MissionSpec(
            id = "trn_ccip",
            category = PlayModeCategory.TRAINING,
            code = "TRN-05",
            title = "CCIP Precision Bombing",
            biome = BiomeType.DESERT,
            weather = WeatherType.OVERCAST,
            timeOfDay = TimeOfDayPreset.GOLDEN,
            briefing = "Use the wind-compensated CCIP impact diamond and blast ring to drop HE ordnance onto static range pads.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Eliminate 4 armored targets",
            parTimeSec = 80f,
            goldScore = 1400,
            rangeTargets = 4,
            infiniteAmmo = true
        ),
        MissionSpec(
            id = "trn_evasion",
            category = PlayModeCategory.TRAINING,
            code = "TRN-06",
            title = "Threat Evasion Drill",
            biome = BiomeType.MOUNTAIN,
            weather = WeatherType.OVERCAST,
            timeOfDay = TimeOfDayPreset.DUSK,
            briefing = "Use terrain masking to break AA lock warnings, then flank and destroy the turret and scout drone.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Neutralize turret & interceptor",
            parTimeSec = 95f,
            goldScore = 1600,
            enemyTurrets = 1,
            enemyInterceptors = 1
        )
    )

    val missions: List<MissionSpec> = listOf(
        MissionSpec(
            id = "mis_harbor_watch",
            category = PlayModeCategory.MISSION,
            code = "OP-01",
            title = "Harbor Watch",
            biome = BiomeType.COAST,
            weather = WeatherType.CLEAR,
            timeOfDay = TimeOfDayPreset.GOLDEN,
            briefing = "Hostile patrol craft threaten the lighthouse shipping lane. Strike boats and disable the northern radar outpost.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Destroy 2 boats, 1 radar & 1 AA",
            parTimeSec = 140f,
            goldScore = 2200,
            enemyTurrets = 1,
            enemyRadars = 1,
            enemyBoats = 2
        ),
        MissionSpec(
            id = "mis_storm_surge",
            category = PlayModeCategory.MISSION,
            code = "OP-02",
            title = "Storm Surge",
            biome = BiomeType.COAST,
            weather = WeatherType.STORM,
            timeOfDay = TimeOfDayPreset.DUSK,
            briefing = "Heavy coastal squall reduces visibility. Track surface wakes with FLIR optics and eliminate enemy naval patrols.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Sink 3 boats & clear 2 AA",
            parTimeSec = 185f,
            goldScore = 2900,
            enemyTurrets = 2,
            enemyBoats = 3,
            enemyInterceptors = 1
        ),
        MissionSpec(
            id = "mis_red_dune",
            category = PlayModeCategory.MISSION,
            code = "OP-03",
            title = "Red Dune Convoy",
            biome = BiomeType.DESERT,
            weather = WeatherType.CLEAR,
            timeOfDay = TimeOfDayPreset.NOON,
            briefing = "Intercept an armored supply convoy crossing the canyon highway before it reaches the western depot.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Destroy 3 convoy trucks, 1 tank & 1 AA",
            parTimeSec = 145f,
            goldScore = 2400,
            enemyTurrets = 1,
            enemyTrucks = 3,
            enemyTanks = 1
        ),
        MissionSpec(
            id = "mis_mesa_overlord",
            category = PlayModeCategory.MISSION,
            code = "OP-04",
            title = "Mesa Overlord",
            biome = BiomeType.DESERT,
            weather = WeatherType.SANDSTORM,
            timeOfDay = TimeOfDayPreset.GOLDEN,
            briefing = "Visibility collapsing in dust storm. Switch to FLIR Thermal to spot hot radar generators and suppress the armored SAM ring.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Eliminate 2 radars, 2 AA, 1 tank & 2 drones",
            parTimeSec = 185f,
            goldScore = 3200,
            enemyTurrets = 2,
            enemyRadars = 2,
            enemyTanks = 1,
            enemyInterceptors = 2
        ),
        MissionSpec(
            id = "mis_blackout",
            category = PlayModeCategory.MISSION,
            code = "OP-05",
            title = "Blackout Protocol",
            biome = BiomeType.CITY,
            weather = WeatherType.CLEAR,
            timeOfDay = TimeOfDayPreset.NIGHT,
            briefing = "Night insertion over the skyline. Engage Night Vision (NVG) to eliminate rooftop relay dishes and AA batteries.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Clear 2 radars & 2 rooftop AA",
            parTimeSec = 160f,
            goldScore = 2600,
            enemyTurrets = 2,
            enemyRadars = 2,
            enemyInterceptors = 1
        ),
        MissionSpec(
            id = "mis_glass_canyon",
            category = PlayModeCategory.MISSION,
            code = "OP-06",
            title = "Glass Canyon",
            biome = BiomeType.CITY,
            weather = WeatherType.RAIN,
            timeOfDay = TimeOfDayPreset.DUSK,
            briefing = "Urban rainstorm with crosswind gusts between towers. Clear hostile interceptor drones, armored tanks, and ground transports.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Destroy 3 interceptors, 1 tank & 2 trucks",
            parTimeSec = 175f,
            goldScore = 2900,
            enemyTrucks = 2,
            enemyTanks = 1,
            enemyInterceptors = 3,
            enemyTurrets = 1,
            enemyJets = 1
        ),
        MissionSpec(
            id = "mis_summit_relay",
            category = PlayModeCategory.MISSION,
            code = "OP-07",
            title = "Summit Relay",
            biome = BiomeType.MOUNTAIN,
            weather = WeatherType.SNOW,
            timeOfDay = TimeOfDayPreset.DAWN,
            briefing = "Thin air at alpine altitude reduces rotor margin. Knock out the fortified peak radar complex and escort drones.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Destroy 2 radars, 2 AA & 2 drones",
            parTimeSec = 190f,
            goldScore = 3100,
            enemyTurrets = 2,
            enemyRadars = 2,
            enemyInterceptors = 2
        ),
        MissionSpec(
            id = "mis_ridge_citadel",
            category = PlayModeCategory.MISSION,
            code = "OP-08",
            title = "Ridge Citadel",
            biome = BiomeType.MOUNTAIN,
            weather = WeatherType.STORM,
            timeOfDay = TimeOfDayPreset.NIGHT,
            briefing = "Final alpine operation. Fight lightning squalls, air defense, and enemy fighter CAP to shatter the western ridge citadel.",
            objectiveKind = ObjectiveKind.DESTROY_TARGETS,
            objectiveText = "Purge 3 AA, 2 radars, 2 tanks, 3 drones & 2 jets",
            parTimeSec = 265f,
            goldScore = 4900,
            enemyTurrets = 3,
            enemyRadars = 2,
            enemyTrucks = 2,
            enemyTanks = 2,
            enemyInterceptors = 3,
            enemyJets = 2
        )
    )

    fun openWorldSpec(
        biome: BiomeType,
        weather: WeatherType,
        timeOfDay: TimeOfDayPreset
    ): MissionSpec = MissionSpec(
        id = "open_world_${biome.name.lowercase()}",
        category = PlayModeCategory.OPEN_WORLD,
        code = "FREE",
        title = "Open World · ${biome.label}",
        biome = biome,
        weather = weather,
        timeOfDay = timeOfDay,
        briefing = "Vast 7.2 km × 7.2 km chunk-streamed sandbox with airport runway, fighter jets, naval craft, and armored land vehicles.",
        objectiveKind = ObjectiveKind.FREE_ROAM,
        objectiveText = "Free exploration & combat sandbox",
        parTimeSec = 0f,
        goldScore = 0,
        enemyTurrets = 2,
        enemyRadars = 1,
        enemyTrucks = if (biome == BiomeType.COAST) 1 else 2,
        enemyTanks = if (biome == BiomeType.COAST) 0 else 1,
        enemyBoats = if (biome == BiomeType.COAST) 2 else 0,
        enemyInterceptors = 2,
        enemyJets = 2,
        infiniteAmmo = true
    )

    fun findById(id: String): MissionSpec? =
        (trainingDrills + missions).firstOrNull { it.id == id }
}
