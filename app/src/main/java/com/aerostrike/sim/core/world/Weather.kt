package com.aerostrike.sim.core.world

import com.aerostrike.sim.core.math.DEG_TO_RAD
import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.settings.BiomeType
import com.aerostrike.sim.core.settings.WeatherType
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Dynamic atmospheric lighting & sky state computed from time-of-day, biome, and weather.
 */
data class AtmosphereState(
    val sunDir: Vec3,
    val sunColor: Vec3,
    val sunIntensity: Float,
    val ambientColor: Vec3,
    val skyZenith: Vec3,
    val skyHorizon: Vec3,
    val fogColor: Vec3,
    val fogDensity: Float,
    val nightFactor: Float,      // 0 = bright day, 1 = full night (drives city emissive windows & nav lights)
    val cloudCoverage: Float,
    val precipIntensity: Float,  // 0..1 rain/snow/sand intensity
    val lightningFlash: Float    // 0..1 momentary flash
)

object AtmosphereSolver {
    fun compute(
        timeHour: Float,
        biome: BiomeType,
        weather: WeatherType,
        lightningFlash: Float = 0f
    ): AtmosphereState {
        // Solar elevation angle from hour of day (peak at 12:30)
        val solarAngle = ((timeHour - 6f) / 12f) * Math.PI.toFloat()
        val sunElev = sin(solarAngle)
        val sunHoriz = cos(solarAngle)
        val rawSun = Vec3(sunHoriz * 0.85f, sunElev.coerceAtLeast(-0.35f), -0.45f).normalized()
        val lightDir = if (sunElev > 0.04f) rawSun else Vec3(-rawSun.x, 0.45f, -rawSun.z).normalized()

        val dayFactor = ((sunElev + 0.10f) / 0.42f).coerceIn(0f, 1f)
        val sunsetBand = (1f - (kotlin.math.abs(sunElev - 0.08f) / 0.24f).coerceIn(0f, 1f))
        val nightFactor = (1f - dayFactor).pow(1.4f)

        // Base clear sky gradients (Rayleigh/Mie approximation)
        var zenith = lerpColor(Vec3(0.03f, 0.05f, 0.11f), Vec3(0.14f, 0.36f, 0.72f), dayFactor)
        var horizon = lerpColor(Vec3(0.06f, 0.09f, 0.17f), Vec3(0.58f, 0.75f, 0.90f), dayFactor)
        horizon = lerpColor(horizon, Vec3(0.95f, 0.50f, 0.25f), sunsetBand * 0.72f)
        zenith = lerpColor(zenith, Vec3(0.28f, 0.22f, 0.42f), sunsetBand * 0.45f)

        var sunCol = lerpColor(Vec3(0.35f, 0.48f, 0.78f), Vec3(1.0f, 0.96f, 0.88f), dayFactor)
        sunCol = lerpColor(sunCol, Vec3(1.0f, 0.58f, 0.30f), sunsetBand * 0.80f)
        var sunInt = (0.28f + dayFactor * 1.15f)
        var ambCol = lerpColor(Vec3(0.10f, 0.14f, 0.22f), Vec3(0.36f, 0.43f, 0.52f), dayFactor)

        // Biome atmospheric tint
        when (biome) {
            BiomeType.DESERT -> {
                horizon = lerpColor(horizon, Vec3(0.84f, 0.72f, 0.52f), 0.34f * dayFactor)
                ambCol = lerpColor(ambCol, Vec3(0.46f, 0.38f, 0.28f), 0.25f)
            }
            BiomeType.CITY -> {
                horizon = lerpColor(horizon, Vec3(0.46f, 0.52f, 0.60f), 0.26f)
            }
            BiomeType.MOUNTAIN -> {
                zenith = lerpColor(zenith, Vec3(0.10f, 0.28f, 0.66f), 0.22f * dayFactor)
                horizon = lerpColor(horizon, Vec3(0.70f, 0.80f, 0.92f), 0.22f * dayFactor)
            }
            BiomeType.COAST -> {
                horizon = lerpColor(horizon, Vec3(0.55f, 0.76f, 0.86f), 0.22f * dayFactor)
            }
        }

        // Weather modulation
        var cloudCov = 0.28f
        var precip = 0f
        var fogDens = 0.00048f

        when (weather) {
            WeatherType.CLEAR -> {
                cloudCov = 0.24f
                fogDens = 0.00042f
            }
            WeatherType.OVERCAST -> {
                val overcastTone = lerpColor(Vec3(0.08f, 0.10f, 0.13f), Vec3(0.55f, 0.60f, 0.66f), dayFactor)
                zenith = lerpColor(zenith, overcastTone * 0.8f, 0.72f)
                horizon = lerpColor(horizon, overcastTone, 0.78f)
                sunInt *= 0.45f
                ambCol = ambCol * 1.15f
                cloudCov = 0.86f
                fogDens = 0.00125f
            }
            WeatherType.RAIN -> {
                val rainTone = lerpColor(Vec3(0.06f, 0.08f, 0.12f), Vec3(0.42f, 0.48f, 0.56f), dayFactor)
                zenith = lerpColor(zenith, rainTone * 0.75f, 0.78f)
                horizon = lerpColor(horizon, rainTone, 0.82f)
                sunInt *= 0.35f
                cloudCov = 0.92f
                precip = 0.72f
                fogDens = 0.00138f
            }
            WeatherType.STORM -> {
                val stormTone = lerpColor(Vec3(0.04f, 0.06f, 0.09f), Vec3(0.24f, 0.30f, 0.37f), dayFactor)
                zenith = lerpColor(zenith, stormTone * 0.6f, 0.88f)
                horizon = lerpColor(horizon, stormTone, 0.85f)
                sunInt *= 0.25f
                ambCol = ambCol * 0.8f
                cloudCov = 0.98f
                precip = 1.0f
                fogDens = 0.00185f
            }
            WeatherType.SANDSTORM -> {
                val dustTone = lerpColor(Vec3(0.18f, 0.12f, 0.06f), Vec3(0.82f, 0.60f, 0.36f), dayFactor.coerceAtLeast(0.2f))
                zenith = lerpColor(zenith, dustTone * 0.82f, 0.85f)
                horizon = lerpColor(horizon, dustTone, 0.92f)
                sunCol = lerpColor(sunCol, Vec3(1.0f, 0.70f, 0.40f), 0.75f)
                sunInt *= 0.42f
                ambCol = lerpColor(ambCol, Vec3(0.55f, 0.38f, 0.22f), 0.65f)
                cloudCov = 0.75f
                precip = 0.92f
                fogDens = 0.00290f
            }
            WeatherType.SNOW -> {
                val snowTone = lerpColor(Vec3(0.14f, 0.18f, 0.24f), Vec3(0.76f, 0.82f, 0.90f), dayFactor.coerceAtLeast(0.15f))
                zenith = lerpColor(zenith, snowTone * 0.86f, 0.80f)
                horizon = lerpColor(horizon, snowTone, 0.88f)
                sunInt *= 0.40f
                ambCol = lerpColor(ambCol, Vec3(0.50f, 0.56f, 0.64f), 0.55f)
                cloudCov = 0.90f
                precip = 0.86f
                fogDens = 0.00215f
            }
        }

        // Apply lightning illumination boost
        if (lightningFlash > 0.01f) {
            val lCol = Vec3(0.82f, 0.90f, 1.0f)
            zenith = lerpColor(zenith, lCol, lightningFlash * 0.65f)
            horizon = lerpColor(horizon, lCol, lightningFlash * 0.45f)
            ambCol = ambCol + lCol * (lightningFlash * 1.1f)
            sunInt += lightningFlash * 1.5f
        }

        return AtmosphereState(
            sunDir = lightDir,
            sunColor = sunCol,
            sunIntensity = sunInt,
            ambientColor = ambCol,
            skyZenith = zenith,
            skyHorizon = horizon,
            fogColor = horizon,
            fogDensity = fogDens,
            nightFactor = nightFactor,
            cloudCoverage = cloudCov,
            precipIntensity = precip,
            lightningFlash = lightningFlash
        )
    }

    private fun lerpColor(a: Vec3, b: Vec3, t: Float): Vec3 = a.lerp(b, t.coerceIn(0f, 1f))
}
