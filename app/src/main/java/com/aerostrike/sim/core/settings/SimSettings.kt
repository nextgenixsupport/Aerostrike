package com.aerostrike.sim.core.settings

import kotlin.math.abs

enum class StickMode(val label: String, val summary: String) {
    MODE_2("Mode 2", "L: Throttle/Yaw · R: Pitch/Roll"),
    MODE_1("Mode 1", "L: Pitch/Yaw · R: Throttle/Roll"),
    MODE_3("Mode 3", "L: Pitch/Roll · R: Throttle/Yaw")
}

enum class InputScheme(val label: String) {
    VIRTUAL_STICKS("Virtual Sticks"),
    GYRO_HYBRID("Gyro + Throttle"),
    DUAL_GYRO("Full Tilt Gyro")
}

enum class FlightMode(val label: String, val code: String, val summary: String) {
    STABILIZE("Stabilize", "STAB", "Self-leveling ±30° with altitude hold"),
    SPORT("Sport", "SPRT", "Agile ±55° bank limits, crisp response"),
    ACRO("Acro / Rate", "ACRO", "Pure angular rate PID, no self-level")
}

enum class PlatformCategory(val label: String, val shortCode: String) {
    MULTIROTOR("Multirotor", "MR"),
    VTOL("VTOL Tilt-Rotor", "VTOL"),
    FIXED_WING("Fixed-Wing", "FW"),
    FIGHTER_JET("Fighter Jet", "JET"),
    NAVAL_USV("Naval Drone", "USV"),
    LAND_UGV("Land Drone", "UGV")
}

enum class AirframeType(
    val displayName: String,
    val code: String,
    val category: PlatformCategory,
    val massKg: Float,
    val maxThrustN: Float,
    val maxSpeedMs: Float,
    val dragCoeff: Float,
    val armLengthM: Float,
    val rotorCount: Int,
    val maxAmmo: Int,
    val maxBombs: Int,
    val maxHealth: Float,
    val batteryCapacitySec: Float,
    val baseRotorHz: Float,
    val role: String
) {
    RECON_QUAD(
        displayName = "RQ-7 Kestrel",
        code = "QUAD",
        category = PlatformCategory.MULTIROTOR,
        massKg = 2.4f,
        maxThrustN = 56f,
        maxSpeedMs = 38f,
        dragCoeff = 0.24f,
        armLengthM = 0.34f,
        rotorCount = 4,
        maxAmmo = 240,
        maxBombs = 4,
        maxHealth = 100f,
        batteryCapacitySec = 360f,
        baseRotorHz = 92f,
        role = "Quadrotor scout · Hover & agile strike"
    ),
    STRIKE_HEX(
        displayName = "MQ-12 Talon",
        code = "HEXA",
        category = PlatformCategory.MULTIROTOR,
        massKg = 4.2f,
        maxThrustN = 96f,
        maxSpeedMs = 31f,
        dragCoeff = 0.34f,
        armLengthM = 0.44f,
        rotorCount = 6,
        maxAmmo = 420,
        maxBombs = 8,
        maxHealth = 150f,
        batteryCapacitySec = 420f,
        baseRotorHz = 68f,
        role = "Heavy hexacopter · Twin bomb bay"
    ),
    VTOL_OSPREY(
        displayName = "XV-14 Osprey",
        code = "VTOL",
        category = PlatformCategory.VTOL,
        massKg = 8.5f,
        maxThrustN = 185f,
        maxSpeedMs = 58f,
        dragCoeff = 0.14f,
        armLengthM = 0.65f,
        rotorCount = 2,
        maxAmmo = 320,
        maxBombs = 6,
        maxHealth = 140f,
        batteryCapacitySec = 480f,
        baseRotorHz = 56f,
        role = "Tilt-rotor · Hover to wing-borne cruise"
    ),
    FIXED_REAPER(
        displayName = "MQ-9X Reaper",
        code = "WING",
        category = PlatformCategory.FIXED_WING,
        massKg = 14.0f,
        maxThrustN = 115f,
        maxSpeedMs = 82f,
        dragCoeff = 0.06f,
        armLengthM = 0.90f,
        rotorCount = 1,
        maxAmmo = 480,
        maxBombs = 8,
        maxHealth = 125f,
        batteryCapacitySec = 600f,
        baseRotorHz = 118f,
        role = "Fixed-wing UCAV · High-speed lift & dive"
    ),
    JET_RAPTOR(
        displayName = "F-22X Raptor",
        code = "JET",
        category = PlatformCategory.FIGHTER_JET,
        massKg = 1950f,
        maxThrustN = 28500f,
        maxSpeedMs = 240f,
        dragCoeff = 0.024f,
        armLengthM = 5.4f,
        rotorCount = 0,
        maxAmmo = 640,
        maxBombs = 12,
        maxHealth = 220f,
        batteryCapacitySec = 960f,
        baseRotorHz = 180f,
        role = "Stealth fighter · Afterburner & Mach cone"
    ),
    JET_VIPER(
        displayName = "SU-37 Viper",
        code = "FGT",
        category = PlatformCategory.FIGHTER_JET,
        massKg = 1820f,
        maxThrustN = 27000f,
        maxSpeedMs = 228f,
        dragCoeff = 0.026f,
        armLengthM = 5.0f,
        rotorCount = 0,
        maxAmmo = 580,
        maxBombs = 12,
        maxHealth = 205f,
        batteryCapacitySec = 920f,
        baseRotorHz = 196f,
        role = "Air superiority · Thrust-vector dogfight"
    ),
    NAVAL_CORSAIR(
        displayName = "MSV-4 Corsair",
        code = "USV",
        category = PlatformCategory.NAVAL_USV,
        massKg = 420f,
        maxThrustN = 3200f,
        maxSpeedMs = 26f,
        dragCoeff = 2.8f,
        armLengthM = 1.4f,
        rotorCount = 2,
        maxAmmo = 500,
        maxBombs = 8,
        maxHealth = 220f,
        batteryCapacitySec = 720f,
        baseRotorHz = 44f,
        role = "Naval surface drone · Wave-buoyant hull"
    ),
    LAND_BADGER(
        displayName = "UGV-8 Badger",
        code = "APC",
        category = PlatformCategory.LAND_UGV,
        massKg = 680f,
        maxThrustN = 5200f,
        maxSpeedMs = 21f,
        dragCoeff = 3.5f,
        armLengthM = 1.1f,
        rotorCount = 0,
        maxAmmo = 600,
        maxBombs = 10,
        maxHealth = 280f,
        batteryCapacitySec = 820f,
        baseRotorHz = 36f,
        role = "8×8 armored APC · Rotating RWS turret"
    ),
    LAND_TITAN(
        displayName = "MBT-10 Titan",
        code = "TANK",
        category = PlatformCategory.LAND_UGV,
        massKg = 1250f,
        maxThrustN = 8800f,
        maxSpeedMs = 17f,
        dragCoeff = 4.2f,
        armLengthM = 1.4f,
        rotorCount = 0,
        maxAmmo = 420,
        maxBombs = 16,
        maxHealth = 420f,
        batteryCapacitySec = 900f,
        baseRotorHz = 28f,
        role = "Main battle tank · 360° cannon turret"
    ),
    LAND_VIPER(
        displayName = "JLTV-7 Viper",
        code = "4X4",
        category = PlatformCategory.LAND_UGV,
        massKg = 480f,
        maxThrustN = 5200f,
        maxSpeedMs = 31f,
        dragCoeff = 2.6f,
        armLengthM = 1.0f,
        rotorCount = 0,
        maxAmmo = 540,
        maxBombs = 6,
        maxHealth = 210f,
        batteryCapacitySec = 760f,
        baseRotorHz = 46f,
        role = "Tactical 4×4 · Fast steer & roof gun"
    ),
    LAND_BASTION(
        displayName = "MRAP-4 Bastion",
        code = "MRAP",
        category = PlatformCategory.LAND_UGV,
        massKg = 880f,
        maxThrustN = 6600f,
        maxSpeedMs = 24f,
        dragCoeff = 3.2f,
        armLengthM = 1.25f,
        rotorCount = 0,
        maxAmmo = 660,
        maxBombs = 10,
        maxHealth = 340f,
        batteryCapacitySec = 860f,
        baseRotorHz = 32f,
        role = "Armored tactical truck · Heavy shield"
    ),
    LAND_NOMAD(
        displayName = "ATV-2 Nomad",
        code = "BUGY",
        category = PlatformCategory.LAND_UGV,
        massKg = 310f,
        maxThrustN = 4500f,
        maxSpeedMs = 36f,
        dragCoeff = 2.0f,
        armLengthM = 0.9f,
        rotorCount = 0,
        maxAmmo = 360,
        maxBombs = 4,
        maxHealth = 165f,
        batteryCapacitySec = 700f,
        baseRotorHz = 58f,
        role = "Desert dune buggy · Agile off-road scout"
    )
}

enum class GraphicsPreset(val label: String) {
    PERFORMANCE("Performance"),
    BALANCED("Balanced"),
    ULTRA("Ultra"),
    CUSTOM("Custom")
}

enum class HudTheme(val label: String, val code: String) {
    TACTICAL_CYAN("Tactical Cyan", "CYN"),
    NVG_GREEN("NVG Green", "NVG"),
    AMBER_DUSK("Amber Dusk", "AMB"),
    DAYLIGHT_HC("High-Contrast Day", "DAY")
}

enum class UnitSystem(val label: String, val speedUnit: String, val altUnit: String, val distUnit: String) {
    METRIC("Metric", "m/s", "m", "m"),
    IMPERIAL("Imperial", "kts", "ft", "ft")
}

enum class HudDensity(val label: String) {
    MINIMAL("Minimal"),
    STANDARD("Standard"),
    FULL("Full Avionics")
}

enum class BiomeType(val label: String, val code: String, val terrainElevationScale: Float, val airTempC: Int) {
    COAST("Coast", "CST", 65f, 22),
    DESERT("Desert", "DST", 58f, 39),
    CITY("City", "CTY", 14f, 25),
    MOUNTAIN("Mountain", "MTN", 165f, -4)
}

enum class WeatherType(val label: String, val code: String, val visibilityM: Float, val baseWindMs: Float) {
    CLEAR("Clear", "CLR", 2600f, 2.5f),
    OVERCAST("Overcast / Fog", "OVC", 950f, 5.5f),
    RAIN("Rain", "RAN", 1100f, 8.5f),
    STORM("Storm", "STM", 780f, 14.5f),
    SANDSTORM("Sandstorm", "SND", 480f, 16.0f),
    SNOW("Snow / Blizzard", "SNW", 620f, 11.5f)
}

enum class TimeOfDayPreset(val label: String, val hour: Float) {
    DAWN("Dawn", 6.2f),
    NOON("Noon", 12.5f),
    GOLDEN("Golden Hour", 17.3f),
    DUSK("Dusk", 19.2f),
    NIGHT("Night", 23.0f)
}

enum class CameraMode(val label: String, val code: String) {
    CHASE("Chase 3P", "3P"),
    FPV("FPV Nose", "FPV"),
    PAYLOAD("Bomb Cam", "OPT")
}

enum class OpticsMode(val label: String, val code: String) {
    NORMAL("Daylight", "EO"),
    FLIR_WHITE("FLIR White-Hot", "WH"),
    FLIR_BLACK("FLIR Black-Hot", "BH"),
    NVG("Night Vision", "NVG")
}

enum class BombType(val label: String, val code: String, val blastRadiusM: Float, val damage: Float, val dragCoeff: Float) {
    HE_PRECISION("HE Precision", "HE", 18f, 165f, 0.012f),
    CLUSTER("Cluster Pack", "CLU", 24f, 95f, 0.018f),
    SMOKE_MARKER("Smoke Marker", "SMK", 6f, 0f, 0.014f)
}

data class SimSettings(
    // Flight & Controls
    val stickMode: StickMode = StickMode.MODE_2,
    val inputScheme: InputScheme = InputScheme.VIRTUAL_STICKS,
    val defaultFlightMode: FlightMode = FlightMode.STABILIZE,
    val stickSensitivity: Float = 0.78f,
    val stickExpo: Float = 0.30f,
    val stickDeadzone: Float = 0.06f,
    val invertPitch: Boolean = false,
    val invertYaw: Boolean = false,
    val autoHoverAssist: Boolean = true,
    val aimAssistEnabled: Boolean = true,
    val hapticFeedback: Boolean = true,

    // Graphics & Performance
    val graphicsPreset: GraphicsPreset = GraphicsPreset.BALANCED,
    val targetFps: Int = 60,
    val shadowQuality: Int = 1, // 0=Off, 1=1024, 2=2048
    val renderScale: Float = 1.0f,
    val particleDensity: Float = 0.85f,
    val viewDistanceM: Float = 1850f,
    val dynamicFov: Boolean = true,
    val showFpsOverlay: Boolean = false,

    // HUD & Accessibility
    val hudTheme: HudTheme = HudTheme.TACTICAL_CYAN,
    val colorBlindSafe: Boolean = true,
    val hudOpacity: Float = 0.92f,
    val hudScale: Float = 1.0f,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val hudDensity: HudDensity = HudDensity.STANDARD,
    val leftHandActionFlip: Boolean = false,
    val alertFlashSuppression: Boolean = false,

    // Audio
    val masterVolume: Float = 0.85f,
    val rotorVolume: Float = 0.60f,
    val combatVolume: Float = 0.90f,
    val environmentVolume: Float = 0.65f,
    val alertsVolume: Float = 0.85f,
    val uiVolume: Float = 0.55f,
    val musicVolume: Float = 0.42f,
    val voiceVolume: Float = 0.90f,

    // Simulation & Realism
    val windEnabled: Boolean = true,
    val batteryDrainEnabled: Boolean = true,
    val crashDamageEnabled: Boolean = true,
    val groundEffectEnabled: Boolean = true,
    val vortexRingEnabled: Boolean = true,
    val aiAggression: Float = 0.65f,
    val friendlyAiCount: Int = 1,
    val enemyAiDensity: Float = 0.7f
) {
    fun clamped(): SimSettings = copy(
        stickSensitivity = stickSensitivity.coerceIn(0.25f, 1.5f),
        stickExpo = stickExpo.coerceIn(0f, 0.8f),
        stickDeadzone = stickDeadzone.coerceIn(0f, 0.25f),
        targetFps = targetFps.coerceIn(30, 120),
        shadowQuality = shadowQuality.coerceIn(0, 2),
        renderScale = renderScale.coerceIn(0.65f, 1.0f),
        particleDensity = particleDensity.coerceIn(0.25f, 1.5f),
        viewDistanceM = viewDistanceM.coerceIn(700f, 3200f),
        hudOpacity = hudOpacity.coerceIn(0.35f, 1.0f),
        hudScale = hudScale.coerceIn(0.8f, 1.25f),
        masterVolume = masterVolume.coerceIn(0f, 1f),
        rotorVolume = rotorVolume.coerceIn(0f, 1f),
        combatVolume = combatVolume.coerceIn(0f, 1f),
        environmentVolume = environmentVolume.coerceIn(0f, 1f),
        alertsVolume = alertsVolume.coerceIn(0f, 1f),
        uiVolume = uiVolume.coerceIn(0f, 1f),
        musicVolume = musicVolume.coerceIn(0f, 1f),
        voiceVolume = voiceVolume.coerceIn(0f, 1f),
        aiAggression = aiAggression.coerceIn(0.1f, 1.0f),
        friendlyAiCount = friendlyAiCount.coerceIn(0, 3),
        enemyAiDensity = enemyAiDensity.coerceIn(0f, 1.0f)
    )

    fun withGraphicsPreset(preset: GraphicsPreset): SimSettings = when (preset) {
        GraphicsPreset.PERFORMANCE -> copy(
            graphicsPreset = preset,
            targetFps = 60,
            shadowQuality = 0,
            renderScale = 0.8f,
            particleDensity = 0.45f,
            viewDistanceM = 1200f
        )
        GraphicsPreset.BALANCED -> copy(
            graphicsPreset = preset,
            targetFps = 60,
            shadowQuality = 1,
            renderScale = 1.0f,
            particleDensity = 0.85f,
            viewDistanceM = 1850f
        )
        GraphicsPreset.ULTRA -> copy(
            graphicsPreset = preset,
            targetFps = 60,
            shadowQuality = 2,
            renderScale = 1.0f,
            particleDensity = 1.3f,
            viewDistanceM = 2800f
        )
        GraphicsPreset.CUSTOM -> copy(graphicsPreset = preset)
    }

    /**
     * Pure Kotlin JSON serialization so sim-core remains dependency-free and unit-testable.
     */
    fun toJson(): String = buildString {
        append("{\n")
        val entries = listOf(
            "stickMode" to "\"${stickMode.name}\"",
            "inputScheme" to "\"${inputScheme.name}\"",
            "defaultFlightMode" to "\"${defaultFlightMode.name}\"",
            "stickSensitivity" to fmt(stickSensitivity),
            "stickExpo" to fmt(stickExpo),
            "stickDeadzone" to fmt(stickDeadzone),
            "invertPitch" to invertPitch.toString(),
            "invertYaw" to invertYaw.toString(),
            "autoHoverAssist" to autoHoverAssist.toString(),
            "aimAssistEnabled" to aimAssistEnabled.toString(),
            "hapticFeedback" to hapticFeedback.toString(),
            "graphicsPreset" to "\"${graphicsPreset.name}\"",
            "targetFps" to targetFps.toString(),
            "shadowQuality" to shadowQuality.toString(),
            "renderScale" to fmt(renderScale),
            "particleDensity" to fmt(particleDensity),
            "viewDistanceM" to fmt(viewDistanceM),
            "dynamicFov" to dynamicFov.toString(),
            "showFpsOverlay" to showFpsOverlay.toString(),
            "hudTheme" to "\"${hudTheme.name}\"",
            "colorBlindSafe" to colorBlindSafe.toString(),
            "hudOpacity" to fmt(hudOpacity),
            "hudScale" to fmt(hudScale),
            "unitSystem" to "\"${unitSystem.name}\"",
            "hudDensity" to "\"${hudDensity.name}\"",
            "leftHandActionFlip" to leftHandActionFlip.toString(),
            "alertFlashSuppression" to alertFlashSuppression.toString(),
            "masterVolume" to fmt(masterVolume),
            "rotorVolume" to fmt(rotorVolume),
            "combatVolume" to fmt(combatVolume),
            "environmentVolume" to fmt(environmentVolume),
            "alertsVolume" to fmt(alertsVolume),
            "uiVolume" to fmt(uiVolume),
            "musicVolume" to fmt(musicVolume),
            "voiceVolume" to fmt(voiceVolume),
            "windEnabled" to windEnabled.toString(),
            "batteryDrainEnabled" to batteryDrainEnabled.toString(),
            "crashDamageEnabled" to crashDamageEnabled.toString(),
            "groundEffectEnabled" to groundEffectEnabled.toString(),
            "vortexRingEnabled" to vortexRingEnabled.toString(),
            "aiAggression" to fmt(aiAggression),
            "friendlyAiCount" to friendlyAiCount.toString(),
            "enemyAiDensity" to fmt(enemyAiDensity)
        )
        entries.forEachIndexed { idx, (k, v) ->
            append("  \"").append(k).append("\": ").append(v)
            if (idx < entries.lastIndex) append(",")
            append("\n")
        }
        append("}")
    }

    companion object {
        private fun fmt(v: Float): String {
            val clean = if (abs(v) < 1e-6f) 0f else v
            return String.format(java.util.Locale.US, "%.4f", clean)
        }

        private val kvRegex = Regex("\"([a-zA-Z0-9_]+)\"\\s*:\\s*(\"[^\"]*\"|true|false|-?[0-9]+(?:\\.[0-9]+)?)")

        fun fromJson(json: String): SimSettings {
            val map = mutableMapOf<String, String>()
            for (m in kvRegex.findAll(json)) {
                val raw = m.groupValues[2].trim('"')
                map[m.groupValues[1]] = raw
            }
            val d = SimSettings()
            fun str(k: String): String? = map[k]
            fun flt(k: String, def: Float): Float = map[k]?.toFloatOrNull() ?: def
            fun int(k: String, def: Int): Int = map[k]?.toIntOrNull() ?: def
            fun bool(k: String, def: Boolean): Boolean = map[k]?.toBooleanStrictOrNull() ?: def
            fun <T : Enum<T>> enumVal(k: String, values: Array<T>, def: T): T =
                str(k)?.let { s -> values.firstOrNull { it.name == s } } ?: def

            return SimSettings(
                stickMode = enumVal("stickMode", StickMode.entries.toTypedArray(), d.stickMode),
                inputScheme = enumVal("inputScheme", InputScheme.entries.toTypedArray(), d.inputScheme),
                defaultFlightMode = enumVal("defaultFlightMode", FlightMode.entries.toTypedArray(), d.defaultFlightMode),
                stickSensitivity = flt("stickSensitivity", d.stickSensitivity),
                stickExpo = flt("stickExpo", d.stickExpo),
                stickDeadzone = flt("stickDeadzone", d.stickDeadzone),
                invertPitch = bool("invertPitch", d.invertPitch),
                invertYaw = bool("invertYaw", d.invertYaw),
                autoHoverAssist = bool("autoHoverAssist", d.autoHoverAssist),
                aimAssistEnabled = bool("aimAssistEnabled", d.aimAssistEnabled),
                hapticFeedback = bool("hapticFeedback", d.hapticFeedback),
                graphicsPreset = enumVal("graphicsPreset", GraphicsPreset.entries.toTypedArray(), d.graphicsPreset),
                targetFps = int("targetFps", d.targetFps),
                shadowQuality = int("shadowQuality", d.shadowQuality),
                renderScale = flt("renderScale", d.renderScale),
                particleDensity = flt("particleDensity", d.particleDensity),
                viewDistanceM = flt("viewDistanceM", d.viewDistanceM),
                dynamicFov = bool("dynamicFov", d.dynamicFov),
                showFpsOverlay = bool("showFpsOverlay", d.showFpsOverlay),
                hudTheme = enumVal("hudTheme", HudTheme.entries.toTypedArray(), d.hudTheme),
                colorBlindSafe = bool("colorBlindSafe", d.colorBlindSafe),
                hudOpacity = flt("hudOpacity", d.hudOpacity),
                hudScale = flt("hudScale", d.hudScale),
                unitSystem = enumVal("unitSystem", UnitSystem.entries.toTypedArray(), d.unitSystem),
                hudDensity = enumVal("hudDensity", HudDensity.entries.toTypedArray(), d.hudDensity),
                leftHandActionFlip = bool("leftHandActionFlip", d.leftHandActionFlip),
                alertFlashSuppression = bool("alertFlashSuppression", d.alertFlashSuppression),
                masterVolume = flt("masterVolume", d.masterVolume),
                rotorVolume = flt("rotorVolume", d.rotorVolume),
                combatVolume = flt("combatVolume", d.combatVolume),
                environmentVolume = flt("environmentVolume", d.environmentVolume),
                alertsVolume = flt("alertsVolume", d.alertsVolume),
                uiVolume = flt("uiVolume", d.uiVolume),
                musicVolume = flt("musicVolume", d.musicVolume),
                voiceVolume = flt("voiceVolume", d.voiceVolume),
                windEnabled = bool("windEnabled", d.windEnabled),
                batteryDrainEnabled = bool("batteryDrainEnabled", d.batteryDrainEnabled),
                crashDamageEnabled = bool("crashDamageEnabled", d.crashDamageEnabled),
                groundEffectEnabled = bool("groundEffectEnabled", d.groundEffectEnabled),
                vortexRingEnabled = bool("vortexRingEnabled", d.vortexRingEnabled),
                aiAggression = flt("aiAggression", d.aiAggression),
                friendlyAiCount = int("friendlyAiCount", d.friendlyAiCount),
                enemyAiDensity = flt("enemyAiDensity", d.enemyAiDensity)
            ).clamped()
        }
    }
}

/**
 * Unit conversion helpers keeping display strings consistent across HUD & Debrief.
 */
object UnitFormatter {
    fun formatSpeed(ms: Float, unit: UnitSystem): String = when (unit) {
        UnitSystem.METRIC -> String.format(java.util.Locale.US, "%4.1f", ms)
        UnitSystem.IMPERIAL -> String.format(java.util.Locale.US, "%4.1f", ms * 1.94384f)
    }

    fun formatAlt(meters: Float, unit: UnitSystem): String = when (unit) {
        UnitSystem.METRIC -> String.format(java.util.Locale.US, "%4.0f", meters)
        UnitSystem.IMPERIAL -> String.format(java.util.Locale.US, "%4.0f", meters * 3.28084f)
    }

    fun formatDist(meters: Float, unit: UnitSystem): String = when (unit) {
        UnitSystem.METRIC -> if (meters >= 1000f) String.format(java.util.Locale.US, "%.2f km", meters / 1000f)
        else String.format(java.util.Locale.US, "%.0f m", meters)
        UnitSystem.IMPERIAL -> {
            val ft = meters * 3.28084f
            if (ft >= 5280f) String.format(java.util.Locale.US, "%.2f mi", ft / 5280f)
            else String.format(java.util.Locale.US, "%.0f ft", ft)
        }
    }
}
