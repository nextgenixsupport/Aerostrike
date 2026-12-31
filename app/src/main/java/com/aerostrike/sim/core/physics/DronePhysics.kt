package com.aerostrike.sim.core.physics

import com.aerostrike.sim.core.math.DEG_TO_RAD
import com.aerostrike.sim.core.math.Quat
import com.aerostrike.sim.core.math.RAD_TO_DEG
import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.math.clampAngleRad
import com.aerostrike.sim.core.math.normalizeHeadingDeg
import com.aerostrike.sim.core.settings.AirframeType
import com.aerostrike.sim.core.settings.FlightMode
import com.aerostrike.sim.core.settings.PlatformCategory
import com.aerostrike.sim.core.settings.SimSettings
import com.aerostrike.sim.core.settings.WeatherType
import com.aerostrike.sim.core.world.BiomeWorld
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class PilotInput(
    val throttle: Float = 0.5f, // 0..1 (0.5 = hover neutral in STAB/SPRT; forward throttle in USV/UGV/FW)
    val yaw: Float = 0f,        // -1 = left, +1 = right
    val pitch: Float = 0f,      // -1 = forward / nose down, +1 = back / nose up
    val roll: Float = 0f,       // -1 = left bank / steer left, +1 = right bank / steer right
    val fireGun: Boolean = false,
    val dropBomb: Boolean = false,
    val altHoldButton: Boolean = false
)

data class DroneState(
    var pos: Vec3 = Vec3.ZERO,
    var vel: Vec3 = Vec3.ZERO,
    var rot: Quat = Quat.IDENTITY,
    var omega: Vec3 = Vec3.ZERO,
    var rotorRpmNorm: FloatArray = FloatArray(4) { 0.5f },
    var targetAltitudeM: Float = 20f,
    var aglM: Float = 18f,
    var headingDeg: Float = 0f,
    var pitchDeg: Float = 0f,
    var rollDeg: Float = 0f,
    var speedMs: Float = 0f,
    var climbRateMs: Float = 0f,
    var groundEffectActive: Boolean = false,
    var vortexRingActive: Boolean = false,
    var health: Float = 100f,
    var batteryPct: Float = 100f,
    var crashed: Boolean = false,
    var lastImpactSpeed: Float = 0f,
    var windAtDrone: Vec3 = Vec3.ZERO,
    var gimbalPitchDeg: Float = -10f,
    // Individual platform telemetry & animation states
    var nacelleTiltDeg: Float = 0f,    // VTOL: 0=vertical hover, 90=horizontal cruise
    var transitionAlpha: Float = 0f,   // VTOL: 0..1 lift-to-wing blend
    var aoaDeg: Float = 0f,            // Fixed-wing/VTOL angle of attack
    var stalling: Boolean = false,     // Fixed-wing stall warning
    var engineSpool: Float = 0.5f,     // 0..1 jet/prop/waterjet/drive load
    var turretYawOffsetRad: Float = 0f,// Land UGV / Naval USV weapon turret azimuth
    var steeringAngle: Float = 0f,     // USV rudder / UGV steering wheel angle
    var onSurface: Boolean = false,    // UGV ground contact / USV water contact
    var wheelSpinRad: Float = 0f,      // Integrated from signed forward road speed / wheel radius
    var rotorSpinRad: Float = 0f,      // Integrated from live engineSpool / rotor RPM
    var braking: Boolean = false,      // Illuminates rear brake lights
    var gunRecoil: Float = 0f,         // 0..1 weapon barrel recoil kick
    var gunPitchRad: Float = 0f,       // Turret gun barrel elevation angle
    var muzzleFlash: Float = 0f,       // 0..1 brief additive flash on barrel tip
    // Fighter jet aerodynamics, runway gear & control surface deflections
    var gLoad: Float = 1f,             // Normal load factor n = L / (m*g)
    var machRatio: Float = 0f,         // Airspeed / 340 m/s
    var afterburner: Boolean = false,  // Engaged >82% throttle
    var gearDeploy: Float = 0f,        // 0 = retracted, 1 = extended
    var airbrake: Boolean = false,
    var aileronDefl: Float = 0f,       // -1..+1
    var elevatorDefl: Float = 0f,      // -1..+1
    var rudderDefl: Float = 0f         // -1..+1
)

/**
 * Multi-platform physics solver supporting 6 distinct vehicle classes (12 platforms):
 *  1. MULTIROTOR (Quad/Heli): 6-DOF quaternion, cascaded PID, Ground Effect, VRS
 *  2. VTOL Tilt-Rotor: Continuous transition between rotor hover (alpha=0) and wing-borne lift (alpha=1)
 *  3. FIXED_WING: True dynamic-pressure lift/drag polar, stall curve, bank-to-turn coordination
 *  4. FIGHTER_JET (F-22X Raptor / SU-37 Viper): Runway roll, afterburner, wave drag, coordinated g*tan(phi)/V turn, Mach cone & retracting gear
 *  5. NAVAL_USV: 4-point Gerstner wave buoyancy, keel lateral drag, waterjet propulsion & heel
 *  6. LAND_UGV (APC, Tank, 4x4, MRAP, Buggy): 4-corner suspension, skid-steer vs Ackermann steering & wheel spin
 */
class DronePhysics(
    var airframe: AirframeType = AirframeType.RECON_QUAD,
    var flightMode: FlightMode = FlightMode.STABILIZE
) {
    val state = DroneState()
    private val gravity = 9.81f
    private var altIntegral = 0f
    private var pitchIntegral = 0f
    private var rollIntegral = 0f
    private var cruiseThrottle = 0.62f

    fun reset(spawnPos: Vec3, initialYawRad: Float = 0f, startAirborne: Boolean = false) {
        state.pos = spawnPos
        state.vel = Vec3.ZERO
        state.rot = Quat.fromYawPitchRoll(initialYawRad, 0f, 0f)
        state.omega = Vec3.ZERO
        state.rotorRpmNorm = FloatArray(4) { 0.56f }
        state.targetAltitudeM = spawnPos.y
        state.health = airframe.maxHealth
        state.batteryPct = 100f
        state.crashed = false
        state.lastImpactSpeed = 0f
        state.groundEffectActive = false
        state.vortexRingActive = false
        state.gimbalPitchDeg = -10f
        state.nacelleTiltDeg = 0f
        state.transitionAlpha = 0f
        state.aoaDeg = 0f
        state.stalling = false
        state.engineSpool = 0.5f
        state.turretYawOffsetRad = 0f
        state.steeringAngle = 0f
        state.onSurface = false
        state.wheelSpinRad = 0f
        state.rotorSpinRad = 0f
        state.braking = false
        state.gunRecoil = 0f
        state.gunPitchRad = 0f
        state.muzzleFlash = 0f
        state.gLoad = 1f
        state.machRatio = 0f
        state.afterburner = false
        state.gearDeploy = 0f
        state.airbrake = false
        state.aileronDefl = 0f
        state.elevatorDefl = 0f
        state.rudderDefl = 0f
        altIntegral = 0f
        pitchIntegral = 0f
        rollIntegral = 0f

        when (airframe.category) {
            PlatformCategory.FIXED_WING -> {
                val fwd = state.rot.rotate(Vec3.FORWARD)
                state.vel = fwd * 36f
                cruiseThrottle = 0.65f
                state.engineSpool = 0.65f
            }
            PlatformCategory.FIGHTER_JET -> {
                if (startAirborne) {
                    val fwd = state.rot.rotate(Vec3.FORWARD)
                    state.vel = fwd * 76f
                    cruiseThrottle = 0.68f
                    state.engineSpool = 0.68f
                    state.gearDeploy = 0f
                    state.onSurface = false
                } else {
                    // Ready on runway 36 threshold for real takeoff roll!
                    cruiseThrottle = 0.25f
                    state.engineSpool = 0.25f
                    state.gearDeploy = 1f
                    state.onSurface = true
                }
            }
            PlatformCategory.NAVAL_USV -> {
                state.pos = Vec3(spawnPos.x, 0.35f, spawnPos.z)
                state.onSurface = true
                state.engineSpool = 0.15f
            }
            PlatformCategory.LAND_UGV -> {
                state.pos = Vec3(spawnPos.x, spawnPos.y, spawnPos.z)
                state.onSurface = true
                state.engineSpool = 0.10f
            }
            else -> {}
        }
        updateDerivedMetrics(spawnPos.y)
    }

    fun applyRecoil(impulseWorld: Vec3) {
        if (!state.crashed) {
            state.vel = state.vel + (impulseWorld / airframe.massKg)
        }
    }

    fun applyDamage(amount: Float, crashEnabled: Boolean) {
        if (!crashEnabled || state.crashed) return
        state.health = (state.health - amount).coerceAtLeast(0f)
        if (state.health <= 0f) state.crashed = true
    }

    fun step(
        dt: Float,
        rawInput: PilotInput,
        world: BiomeWorld,
        settings: SimSettings,
        timeSec: Float,
        weather: WeatherType
    ): Boolean {
        val supportY = world.supportHeightBelow(state.pos, timeSec)
        if (state.crashed) {
            state.vel = state.vel + Vec3(0f, -gravity * dt, 0f)
            state.pos = state.pos + state.vel * dt
            if (state.pos.y <= supportY + 0.5f) {
                state.pos = Vec3(state.pos.x, supportY + 0.5f, state.pos.z)
                state.vel = Vec3(state.vel.x * 0.8f, 0f, state.vel.z * 0.8f)
                state.omega = state.omega * 0.85f
            } else {
                state.rot = state.rot.integrateBodyOmega(state.omega, dt)
            }
            state.rotorRpmNorm.fill(0f)
            state.engineSpool = 0f
            updateDerivedMetrics(supportY)
            return false
        }

        val wind = world.windAt(state.pos, timeSec, weather, settings.windEnabled)
        state.windAtDrone = wind

        val collidedHard = when (airframe.category) {
            PlatformCategory.MULTIROTOR -> stepMultirotor(dt, rawInput, world, settings, timeSec, wind, supportY)
            PlatformCategory.VTOL -> stepVtol(dt, rawInput, world, settings, timeSec, wind, supportY)
            PlatformCategory.FIXED_WING -> stepFixedWing(dt, rawInput, world, settings, timeSec, wind, supportY)
            PlatformCategory.FIGHTER_JET -> stepFighterJet(dt, rawInput, world, settings, timeSec, wind, supportY)
            PlatformCategory.NAVAL_USV -> stepNavalUsv(dt, rawInput, world, settings, timeSec, wind)
            PlatformCategory.LAND_UGV -> stepLandUgv(dt, rawInput, world, settings, timeSec, wind)
        }

        // World bounds containment
        val bound = world.halfSizeM - 120f
        if (state.pos.x < -bound) { state.pos = Vec3(-bound, state.pos.y, state.pos.z); state.vel = Vec3(max(0f, state.vel.x), state.vel.y, state.vel.z) }
        if (state.pos.x > bound)  { state.pos = Vec3(bound, state.pos.y, state.pos.z);  state.vel = Vec3(min(0f, state.vel.x), state.vel.y, state.vel.z) }
        if (state.pos.z < -bound) { state.pos = Vec3(state.pos.x, state.pos.y, -bound); state.vel = Vec3(state.vel.x, state.vel.y, max(0f, state.vel.z)) }
        if (state.pos.z > bound)  { state.pos = Vec3(state.pos.x, state.pos.y, bound);  state.vel = Vec3(state.vel.x, state.vel.y, min(0f, state.vel.z)) }
        val maxAlt = if (airframe.category == PlatformCategory.FIGHTER_JET) 850f else 420f
        if (airframe.category != PlatformCategory.NAVAL_USV && airframe.category != PlatformCategory.LAND_UGV && state.pos.y > maxAlt) {
            state.pos = Vec3(state.pos.x, maxAlt, state.pos.z)
            state.vel = Vec3(state.vel.x, min(0f, state.vel.y), state.vel.z)
        }

        // Live animation phase integration (stops cleanly when crashed, scales with spool!)
        state.rotorSpinRad = (state.rotorSpinRad + dt * (10f + state.engineSpool * 46f)) % 628.3185f
        if (state.gunRecoil > 0f) state.gunRecoil = (state.gunRecoil - dt * 5.8f).coerceAtLeast(0f)
        if (state.muzzleFlash > 0f) state.muzzleFlash = (state.muzzleFlash - dt * 18f).coerceAtLeast(0f)

        // Battery / Fuel discharge
        if (settings.batteryDrainEnabled && state.batteryPct > 0f) {
            val drain = (100f / airframe.batteryCapacitySec) * (0.4f + state.engineSpool * 1.15f)
            state.batteryPct = (state.batteryPct - drain * dt).coerceAtLeast(0f)
        }

        val finalSupport = world.supportHeightBelow(state.pos, timeSec)
        updateDerivedMetrics(finalSupport)
        return collidedHard
    }

    // -----------------------------------------------------------------------
    // 1. MULTIROTOR (Quadcopter / Hexacopter)
    // -----------------------------------------------------------------------
    private fun stepMultirotor(
        dt: Float, rawInput: PilotInput, world: BiomeWorld, settings: SimSettings,
        timeSec: Float, wind: Vec3, supportY: Float
    ): Boolean {
        val pitchCmd = shapeStick(rawInput.pitch, settings.stickDeadzone, settings.stickExpo) * (if (settings.invertPitch) -1f else 1f)
        val rollCmd = shapeStick(rawInput.roll, settings.stickDeadzone, settings.stickExpo)
        val yawCmd = shapeStick(rawInput.yaw, settings.stickDeadzone, settings.stickExpo) * (if (settings.invertYaw) -1f else 1f)
        val thrCentered = shapeStick((rawInput.throttle - 0.5f) * 2f, settings.stickDeadzone * 0.8f, settings.stickExpo * 0.5f)

        val euler = state.rot.toYawPitchRoll()
        val mass = airframe.massKg
        val hoverThrust = mass * gravity
        val sens = settings.stickSensitivity
        val maxTiltRad = when (flightMode) {
            FlightMode.STABILIZE -> 36f * DEG_TO_RAD * sens.coerceIn(0.65f, 1.25f)
            FlightMode.SPORT -> 58f * DEG_TO_RAD * sens.coerceIn(0.75f, 1.25f)
            FlightMode.ACRO -> 3.14f
        }
        val batteryFactor = if (settings.batteryDrainEnabled && state.batteryPct < 20f) 0.78f + (state.batteryPct / 20f) * 0.22f else 1f
        val densityRatio = world.airDensityRatio(state.pos.y)

        val aglRaw = max(0.05f, state.pos.y - supportY)
        val rotorCushionM = airframe.armLengthM * 4.4f
        val geBoost = if (settings.groundEffectEnabled && aglRaw < rotorCushionM * 2.5f) {
            val ratio = (rotorCushionM * 0.65f) / (2f * aglRaw + 0.45f)
            1f + min(0.20f, ratio * ratio * 0.72f)
        } else 1f
        state.groundEffectActive = geBoost > 1.03f

        state.vortexRingActive = settings.vortexRingEnabled && state.vel.y < -4.8f && state.vel.lengthXZ() < 3.5f && aglRaw > 4f
        val vrsLoss = if (state.vortexRingActive) 0.84f + 0.08f * sin(timeSec * 19f) else 1f
        state.stalling = false
        state.onSurface = aglRaw < 0.9f

        val cosTilt = max(0.35f, cos(euler.y) * cos(euler.z))
        var cmdThrustN = if (flightMode == FlightMode.ACRO) {
            rawInput.throttle.coerceIn(0f, 1f) * airframe.maxThrustN * batteryFactor
        } else {
            val maxClimbMs = if (flightMode == FlightMode.SPORT) 18f else 11f
            val targetClimb = if (settings.autoHoverAssist && abs(thrCentered) < 0.02f) {
                (state.targetAltitudeM - state.pos.y).coerceIn(-8f, 8f) * 1.25f
            } else {
                state.targetAltitudeM = state.pos.y
                thrCentered * maxClimbMs
            }
            val climbErr = targetClimb - state.vel.y
            altIntegral = (altIntegral + climbErr * dt).coerceIn(-4f, 4f)
            (hoverThrust + mass * (climbErr * 4.2f + altIntegral * 0.7f)) / (cosTilt * densityRatio * geBoost)
        }
        cmdThrustN = cmdThrustN.coerceIn(0f, airframe.maxThrustN * batteryFactor)

        val kpAngle = if (flightMode == FlightMode.SPORT) 9.2f else 7.4f
        val kdRate = if (flightMode == FlightMode.SPORT) 1.55f else 1.85f
        val targetPitchRate: Float
        val targetRollRate: Float
        if (flightMode == FlightMode.ACRO) {
            val maxRate = 290f * DEG_TO_RAD * sens
            targetPitchRate = pitchCmd * maxRate
            targetRollRate = -rollCmd * maxRate
        } else {
            val pErr = clampAngleRad(pitchCmd * maxTiltRad - euler.y)
            val rErr = clampAngleRad(-rollCmd * maxTiltRad - euler.z)
            pitchIntegral = (pitchIntegral + pErr * dt).coerceIn(-0.4f, 0.4f)
            rollIntegral = (rollIntegral + rErr * dt).coerceIn(-0.4f, 0.4f)
            targetPitchRate = pErr * kpAngle + pitchIntegral * 0.6f
            targetRollRate = rErr * kpAngle + rollIntegral * 0.6f
        }
        val maxYawRate = (if (flightMode == FlightMode.STABILIZE) 125f else 210f) * DEG_TO_RAD * sens
        val pitchTorque = (targetPitchRate - state.omega.x) * (1.8f + kdRate)
        val yawTorque = (-yawCmd * maxYawRate - state.omega.y) * 3.1f
        val rollTorque = (targetRollRate - state.omega.z) * (1.8f + kdRate)

        val wobX = if (state.vortexRingActive) sin(timeSec * 14f) * 2.2f else 0f
        val wobZ = if (state.vortexRingActive) cos(timeSec * 11.3f) * 2.2f else 0f
        state.omega = Vec3(
            (state.omega.x + (pitchTorque + wobX) * dt).coerceIn(-7.5f, 7.5f),
            (state.omega.y + (yawTorque / 1.4f) * dt).coerceIn(-6.5f, 6.5f),
            (state.omega.z + (rollTorque + wobZ) * dt).coerceIn(-7.5f, 7.5f)
        )
        state.rot = state.rot.integrateBodyOmega(state.omega, dt)

        val baseNorm = (cmdThrustN / airframe.maxThrustN).coerceIn(0.08f, 1.0f)
        val targets = floatArrayOf(
            baseNorm - pitchTorque * 0.06f - rollTorque * 0.06f + yawTorque * 0.04f,
            baseNorm - pitchTorque * 0.06f + rollTorque * 0.06f - yawTorque * 0.04f,
            baseNorm + pitchTorque * 0.06f - rollTorque * 0.06f - yawTorque * 0.04f,
            baseNorm + pitchTorque * 0.06f + rollTorque * 0.06f + yawTorque * 0.04f
        )
        val lagAlpha = (dt / 0.045f).coerceIn(0f, 1f)
        var mean = 0f
        for (i in 0..3) {
            state.rotorRpmNorm[i] += (targets[i].coerceIn(0.06f, 1f) - state.rotorRpmNorm[i]) * lagAlpha
            mean += state.rotorRpmNorm[i]
        }
        mean *= 0.25f
        state.engineSpool = mean

        val thrustWorld = state.rot.rotate(Vec3.UP) * (mean * airframe.maxThrustN * batteryFactor * densityRatio * geBoost * vrsLoss)
        val relVel = state.vel - wind
        val relSpd = relVel.length()
        val dragForce = relVel * (-airframe.dragCoeff * (0.45f + 0.09f * relSpd) * densityRatio)
        val spd = state.vel.length()
        val overDrag = if (spd > airframe.maxSpeedMs) state.vel * (-(spd - airframe.maxSpeedMs) * 0.9f) else Vec3.ZERO
        state.vel = state.vel + ((thrustWorld + dragForce + overDrag) / mass + Vec3(0f, -gravity, 0f)) * dt
        state.pos = state.pos + state.vel * dt
        state.gimbalPitchDeg += ((-10f - state.vel.y * 0.8f).coerceIn(-35f, 10f) - state.gimbalPitchDeg) * (dt * 4f)
        return resolveAirCollisions(world, settings, timeSec, 0.65f)
    }

    // -----------------------------------------------------------------------
    // 2. VTOL TILT-ROTOR (XV-14 Osprey-UAV)
    // -----------------------------------------------------------------------
    private fun stepVtol(
        dt: Float, rawInput: PilotInput, world: BiomeWorld, settings: SimSettings,
        timeSec: Float, wind: Vec3, supportY: Float
    ): Boolean {
        val pitchCmd = shapeStick(rawInput.pitch, settings.stickDeadzone, settings.stickExpo)
        val rollCmd = shapeStick(rawInput.roll, settings.stickDeadzone, settings.stickExpo)
        val yawCmd = shapeStick(rawInput.yaw, settings.stickDeadzone, settings.stickExpo)
        val thrCentered = shapeStick((rawInput.throttle - 0.5f) * 2f, settings.stickDeadzone * 0.8f, 0.2f)

        val relVel = state.vel - wind
        val fwdDir = state.rot.rotate(Vec3.FORWARD)
        val fwdAirspeed = max(0f, relVel.dot(fwdDir))

        // Continuous nacelle transition: 0 = hover vertical rotors, 1 = forward turboprop wing-borne flight
        val targetAlpha = ((fwdAirspeed - 9f) / 17f).coerceIn(0f, 1f)
        val pitchHint = if (pitchCmd < -0.35f) ((-pitchCmd - 0.35f) / 0.65f) * 0.72f else 0f
        val desiredAlpha = max(targetAlpha, pitchHint).coerceIn(0f, 1f)
        state.transitionAlpha += (desiredAlpha - state.transitionAlpha) * (dt * 1.9f)
        state.nacelleTiltDeg = state.transitionAlpha * 88f
        val a = state.transitionAlpha

        val euler = state.rot.toYawPitchRoll()
        val mass = airframe.massKg
        val density = world.airDensityRatio(state.pos.y)
        val maxTiltRad = (34f + a * 18f) * DEG_TO_RAD
        val desiredPitch = pitchCmd * (if (a > 0.5f) 24f * DEG_TO_RAD else maxTiltRad)
        val desiredRoll = -rollCmd * maxTiltRad
        val yawRate = (-yawCmd * 115f - rollCmd * a * 48f) * DEG_TO_RAD

        val omegaX = clampAngleRad(desiredPitch - euler.y) * 5.2f
        val omegaZ = clampAngleRad(desiredRoll - euler.z) * 5.8f
        state.omega = state.omega.lerp(Vec3(omegaX, yawRate, omegaZ), (dt * 6f).coerceIn(0f, 1f))
        state.rot = state.rot.integrateBodyOmega(state.omega, dt)

        // Wing lift grows smoothly with airspeed squared
        val wingArea = 1.65f
        val q = 0.5f * 1.225f * density * fwdAirspeed * fwdAirspeed
        val aoaRad = (euler.y - atan2(relVel.y, max(1f, fwdAirspeed))).coerceIn(-0.45f, 0.55f)
        state.aoaDeg = aoaRad * RAD_TO_DEG
        val cl = (0.32f + 3.8f * aoaRad).coerceIn(-0.4f, 1.45f)
        val wingLiftN = q * wingArea * cl * a

        // Rotors carry remaining weight + climb command
        val targetClimb = if (settings.autoHoverAssist && abs(thrCentered) < 0.02f) {
            (state.targetAltitudeM - state.pos.y).coerceIn(-10f, 10f) * 1.2f
        } else {
            state.targetAltitudeM = state.pos.y
            thrCentered * (13f + a * 7f)
        }
        val liftNeed = (mass * (gravity + (targetClimb - state.vel.y) * 3.8f) - wingLiftN).coerceAtLeast(0f)
        val rotorVertThrust = liftNeed.coerceIn(0f, airframe.maxThrustN * 1.05f)
        val rotorFwdThrust = (a * 110f * (0.45f + max(0f, -pitchCmd) * 0.85f) + (1f - a) * (-pitchCmd * 75f)).coerceIn(-25f, 140f)

        val totalForce = Vec3.UP * wingLiftN +
            state.rot.rotate(Vec3.UP) * (rotorVertThrust * (1f - a * 0.55f)) +
            state.rot.rotate(Vec3.FORWARD) * rotorFwdThrust +
            Vec3(0f, wingLiftN * 0f, 0f) +
            relVel * (-airframe.dragCoeff * (0.5f + 0.08f * relVel.length()) * density)

        val agl = max(0.05f, state.pos.y - supportY)
        state.groundEffectActive = a < 0.45f && agl < 4.5f
        state.stalling = false
        state.vortexRingActive = false

        val spdNeed = ((rotorVertThrust + abs(rotorFwdThrust)) / airframe.maxThrustN).coerceIn(0.15f, 1f)
        state.engineSpool += (spdNeed - state.engineSpool) * (dt * 4f)
        state.rotorRpmNorm.fill(state.engineSpool)

        state.vel = state.vel + (totalForce / mass + Vec3(0f, -gravity, 0f)) * dt
        val spd = state.vel.length()
        if (spd > airframe.maxSpeedMs) state.vel = state.vel * (airframe.maxSpeedMs / spd)
        state.pos = state.pos + state.vel * dt
        state.onSurface = agl < 0.9f
        return resolveAirCollisions(world, settings, timeSec, 0.85f)
    }

    // -----------------------------------------------------------------------
    // 3. FIXED-WING STRIKE UAV (MQ-9X Reaper)
    // -----------------------------------------------------------------------
    private fun stepFixedWing(
        dt: Float, rawInput: PilotInput, world: BiomeWorld, settings: SimSettings,
        timeSec: Float, wind: Vec3, supportY: Float
    ): Boolean {
        val pitchCmd = shapeStick(rawInput.pitch, settings.stickDeadzone, settings.stickExpo) * (if (settings.invertPitch) -1f else 1f)
        val rollCmd = shapeStick(rawInput.roll, settings.stickDeadzone, settings.stickExpo)
        val yawCmd = shapeStick(rawInput.yaw, settings.stickDeadzone, settings.stickExpo)

        // Throttle lever adjusts cruise thrust smoothly
        if (abs(rawInput.throttle - 0.5f) > 0.08f) {
            cruiseThrottle = (cruiseThrottle + (rawInput.throttle - 0.5f) * 1.4f * dt).coerceIn(0.18f, 1.0f)
        }
        state.engineSpool += (cruiseThrottle - state.engineSpool) * (dt * 2.5f)
        state.rotorRpmNorm.fill(state.engineSpool)

        val euler = state.rot.toYawPitchRoll()
        val maxBank = 62f * DEG_TO_RAD
        // Elevator pitch + coordinated aileron bank-to-turn
        val pitchRate = pitchCmd * 68f * DEG_TO_RAD * settings.stickSensitivity
        val targetRoll = -rollCmd * maxBank
        val rollRate = clampAngleRad(targetRoll - euler.z) * 4.5f
        val bankTurnYaw = sin(euler.z) * 1.45f // bank right (-z roll) -> turn right (-y yaw)
        val rudderYaw = -yawCmd * 42f * DEG_TO_RAD

        state.omega = state.omega.lerp(Vec3(pitchRate, bankTurnYaw + rudderYaw, rollRate), (dt * 5.2f).coerceIn(0f, 1f))
        state.rot = state.rot.integrateBodyOmega(state.omega, dt)

        val density = world.airDensityRatio(state.pos.y)
        val relVel = state.vel - wind
        val airspeed = max(1f, relVel.length())
        val fwd = state.rot.rotate(Vec3.FORWARD)
        val up = state.rot.rotate(Vec3.UP)
        val right = state.rot.rotate(Vec3.RIGHT)

        val fwdAir = max(1f, relVel.dot(fwd))
        val aoaRad = atan2(-relVel.dot(up), fwdAir).coerceIn(-0.45f, 0.58f)
        state.aoaDeg = aoaRad * RAD_TO_DEG

        // Realistic stall polar (CL peaks at 16 deg, drops post-stall!)
        val stallRad = 16f * DEG_TO_RAD
        state.stalling = airspeed < 21f || abs(aoaRad) > stallRad
        val cl = if (abs(aoaRad) <= stallRad) {
            0.34f + 4.4f * aoaRad
        } else {
            val s = if (aoaRad > 0) 1f else -1f
            s * (0.95f - (abs(aoaRad) - stallRad) * 1.5f).coerceAtLeast(0.28f)
        }
        val wingArea = 1.95f
        val q = 0.5f * 1.225f * density * airspeed * airspeed
        val liftForceN = q * wingArea * cl
        val cd = 0.032f + (cl * cl) / (PI.toFloat() * 0.82f * 9.5f) + (if (state.stalling) 0.14f else 0f)
        val dragForceN = q * wingArea * cd

        val liftDir = (up - relVel.normalized() * up.dot(relVel.normalized())).normalized()
        val thrustN = state.engineSpool * airframe.maxThrustN * density

        // Subtle side-slip centering so aircraft tracks smoothly
        val sideSlip = relVel.dot(right)
        val sideForce = right * (-sideSlip * airframe.massKg * 1.8f)

        val totalAccel = (fwd * thrustN + liftDir * liftForceN - relVel.normalized() * dragForceN + sideForce) / airframe.massKg +
            Vec3(0f, -gravity, 0f)

        // Gentle stall nose-drop recovery torque
        if (state.stalling && airspeed < 19f) {
            state.rot = state.rot.integrateBodyOmega(Vec3(-0.35f, 0f, 0f), dt)
        }

        state.vel = state.vel + totalAccel * dt
        // Gentle cruise speed envelope
        val vNow = state.vel.length()
        if (vNow > airframe.maxSpeedMs) state.vel = state.vel * (airframe.maxSpeedMs / vNow)
        state.pos = state.pos + state.vel * dt
        state.groundEffectActive = false
        state.vortexRingActive = false
        state.onSurface = (state.pos.y - supportY) < 1.0f
        return resolveAirCollisions(world, settings, timeSec, 0.9f)
    }

    // -----------------------------------------------------------------------
    // 3b. FIGHTER JET (F-22X Raptor / SU-37 Viper) — True Aero + Runway Ops
    // -----------------------------------------------------------------------
    private fun stepFighterJet(
        dt: Float, rawInput: PilotInput, world: BiomeWorld, settings: SimSettings,
        timeSec: Float, wind: Vec3, supportY: Float
    ): Boolean {
        val pitchCmd = shapeStick(rawInput.pitch, settings.stickDeadzone, settings.stickExpo) * (if (settings.invertPitch) -1f else 1f)
        val rollCmd = shapeStick(rawInput.roll, settings.stickDeadzone, settings.stickExpo)
        val yawCmd = shapeStick(rawInput.yaw, settings.stickDeadzone, settings.stickExpo)

        // Smooth control-surface deflection visual targets
        val surfSm = (dt * 12f).coerceIn(0f, 1f)
        state.aileronDefl += (rollCmd - state.aileronDefl) * surfSm
        state.elevatorDefl += (pitchCmd - state.elevatorDefl) * surfSm
        state.rudderDefl += (yawCmd - state.rudderDefl) * surfSm

        // Throttle lever (throttle stick >0.55 pushes up, <0.45 pulls back to idle/brake; or direct high thrust >0.82 = AB)
        if (abs(rawInput.throttle - 0.5f) > 0.06f) {
            cruiseThrottle = (cruiseThrottle + (rawInput.throttle - 0.5f) * 1.65f * dt).coerceIn(0.0f, 1.0f)
        }
        state.engineSpool += (cruiseThrottle - state.engineSpool) * (dt * 2.4f)
        state.rotorRpmNorm.fill(state.engineSpool)
        state.afterburner = state.engineSpool > 0.82f
        state.airbrake = state.engineSpool < 0.16f && state.speedMs > 28f

        val density = world.airDensityRatio(state.pos.y)
        val relVel = state.vel - wind
        val airspeed = max(0.1f, relVel.length())
        state.machRatio = airspeed / 340f
        val mass = airframe.massKg
        val wingArea = 10.5f // tuned for realistic Vr ≈ 50 m/s rotation on 540-580m runway
        val gearClearance = 2.35f
        val aglGear = state.pos.y - supportY
        val grounded = aglGear <= gearClearance + 0.45f && state.vel.y <= 3.5f

        val fwd = state.rot.rotate(Vec3.FORWARD)
        val up = state.rot.rotate(Vec3.UP)
        val right = state.rot.rotate(Vec3.RIGHT)
        val euler = state.rot.toYawPitchRoll()
        val fwdSpeed = state.vel.dot(fwd)

        // Thrust (1.65x with afterburner lit!)
        val abMult = if (state.afterburner) 1.65f else 1.0f
        val thrustN = state.engineSpool * airframe.maxThrustN * abMult * density

        if (grounded) {
            // RUNWAY GROUND ROLL: nosewheel steering, rolling friction, wheel braking, Vr rotation!
            state.onSurface = true
            state.stalling = false
            state.braking = state.engineSpool < 0.22f && fwdSpeed > 2f
            state.gearDeploy += (1f - state.gearDeploy) * (dt * 3f).coerceIn(0f, 1f)

            val onPaved = world.isOnRunway(state.pos.x, state.pos.z)
            val rollMu = (if (onPaved) 0.022f else 0.075f) + (if (state.braking) 0.34f else 0f)
            val q = 0.5f * 1.225f * density * airspeed * airspeed
            val aoaDegGnd = (euler.y * RAD_TO_DEG).coerceIn(-4f, 14f)
            state.aoaDeg = aoaDegGnd
            val clGnd = 0.26f + 0.072f * aoaDegGnd
            val liftN = q * wingArea * clGnd
            state.gLoad = (liftN / (mass * gravity)).coerceIn(0f, 2f)

            // Nosewheel steer + rudder authority
            val steerFactor = (abs(fwdSpeed) / 14f).coerceIn(0f, 1f)
            val yawRate = -(rollCmd * 0.72f + yawCmd * 0.55f) * steerFactor
            val targetPitch = if (airspeed > 40f) (pitchCmd * 15f * DEG_TO_RAD).coerceIn(-0.04f, 0.24f) else 0f
            val nextYaw = euler.x + yawRate * dt
            val nextPitch = euler.y + (targetPitch - euler.y) * (dt * 4.5f).coerceIn(0f, 1f)
            val nextRoll = euler.z + (0f - euler.z) * (dt * 6f).coerceIn(0f, 1f)
            state.rot = Quat.fromYawPitchRoll(nextYaw, nextPitch, nextRoll)

            val dragN = q * wingArea * (0.028f + (if (state.airbrake) 0.12f else 0f)) + rollMu * max(0f, mass * gravity - liftN)
            val gFwd = Vec3(-sin(nextYaw), 0f, -cos(nextYaw))
            val ax = (thrustN - dragN) / mass
            val newSpd = (fwdSpeed + ax * dt).coerceIn(0f, airframe.maxSpeedMs)
            val liftExcessAccel = ((liftN - mass * gravity) / mass).coerceAtLeast(0f)
            val shouldLiftoff = liftN >= mass * gravity * 0.96f && (nextPitch > 0.055f || airspeed > 58f)

            val vy = if (shouldLiftoff) max(1.8f, liftExcessAccel * 0.45f + sin(nextPitch) * newSpd * 0.55f) else 0f
            state.vel = gFwd * newSpd + Vec3(0f, vy, 0f)
            state.pos = Vec3(state.pos.x + state.vel.x * dt, max(supportY + gearClearance, state.pos.y + vy * dt), state.pos.z + state.vel.z * dt)
            state.wheelSpinRad = (state.wheelSpinRad + newSpd * dt / 0.48f) % 628.3185f
            if (shouldLiftoff) state.onSurface = false
            return resolveAirCollisions(world, settings, timeSec, 1.4f)
        }

        // AIRBORNE FIGHTER AERO: exact L=q·S·CL(α), wave drag, coordinated ω = g·tan(φ)/V turn!
        state.onSurface = false
        state.braking = false
        val targetGear = if (aglGear < 12f && airspeed < 95f) 1f else 0f
        state.gearDeploy += (targetGear - state.gearDeploy) * (dt * 1.4f).coerceIn(0f, 1f)

        val maxBank = 82f * DEG_TO_RAD
        val pitchAuthority = if (airframe == AirframeType.JET_VIPER) 118f else 102f // SU-37 thrust vectoring agility
        val pitchRate = pitchCmd * pitchAuthority * DEG_TO_RAD * settings.stickSensitivity
        val rollRate = if (flightMode == FlightMode.ACRO) {
            -rollCmd * 210f * DEG_TO_RAD * settings.stickSensitivity
        } else {
            val targetBank = -rollCmd * maxBank
            clampAngleRad(targetBank - euler.z) * 5.2f
        }
        val clampedBank = euler.z.coerceIn(-1.24f, 1.24f)
        val bankTurnYaw = (gravity * tan(clampedBank)) / max(32f, airspeed)
        val rudderYaw = -yawCmd * 46f * DEG_TO_RAD

        state.omega = state.omega.lerp(Vec3(pitchRate, bankTurnYaw + rudderYaw, rollRate), (dt * 6.5f).coerceIn(0f, 1f))
        state.rot = state.rot.integrateBodyOmega(state.omega, dt)

        val fwdAir = max(1f, relVel.dot(fwd))
        val aoaRad = atan2(-relVel.dot(up), fwdAir).coerceIn(-0.48f, 0.62f)
        state.aoaDeg = aoaRad * RAD_TO_DEG

        val stallRad = if (airframe == AirframeType.JET_VIPER) 24f * DEG_TO_RAD else 20f * DEG_TO_RAD
        state.stalling = airspeed < 34f || abs(aoaRad) > stallRad
        val cl = if (abs(aoaRad) <= stallRad) {
            0.28f + 4.8f * aoaRad
        } else {
            val s = if (aoaRad > 0) 1f else -1f
            s * (1.28f - (abs(aoaRad) - stallRad) * 1.4f).coerceAtLeast(0.32f)
        }
        val q = 0.5f * 1.225f * density * airspeed * airspeed
        val liftForceN = q * wingArea * cl
        val waveCd = if (state.machRatio > 0.60f) (state.machRatio - 0.60f) * (state.machRatio - 0.60f) * 2.4f else 0f
        val cd = 0.024f + (cl * cl) / (PI.toFloat() * 0.80f * 4.2f) + waveCd +
            (if (state.airbrake) 0.12f else 0f) + (if (state.gearDeploy > 0.3f) 0.018f else 0f) + (if (state.stalling) 0.16f else 0f)
        val dragForceN = q * wingArea * cd

        state.gLoad = ((liftForceN / (mass * gravity)) + abs(state.omega.y * airspeed) / (gravity * 3.5f)).coerceIn(-3.5f, 9.5f)
        val liftDir = (up - relVel.normalized() * up.dot(relVel.normalized())).normalized()
        val sideSlip = relVel.dot(right)
        val sideForce = right * (-sideSlip * mass * 2.2f)

        val totalAccel = (fwd * thrustN + liftDir * liftForceN - relVel.normalized() * dragForceN + sideForce) / mass +
            Vec3(0f, -gravity, 0f)

        if (state.stalling && airspeed < 32f) {
            state.rot = state.rot.integrateBodyOmega(Vec3(-0.42f, 0f, 0f), dt)
        }
        state.vel = state.vel + totalAccel * dt
        val vNow = state.vel.length()
        if (vNow > airframe.maxSpeedMs) state.vel = state.vel * (airframe.maxSpeedMs / vNow)
        state.pos = state.pos + state.vel * dt
        state.groundEffectActive = aglGear < 11f
        state.vortexRingActive = false

        // Safe soft runway touchdown gear check instead of crashing when landing gently!
        if (world.isOnRunway(state.pos.x, state.pos.z) && state.pos.y <= supportY + gearClearance && -state.vel.y < 9.5f && abs(euler.z) < 0.35f) {
            state.pos = Vec3(state.pos.x, supportY + gearClearance, state.pos.z)
            state.vel = Vec3(state.vel.x, 0f, state.vel.z)
            state.onSurface = true
            state.gearDeploy = 1f
            return false
        }
        return resolveAirCollisions(world, settings, timeSec, if (state.gearDeploy > 0.6f) gearClearance else 1.4f)
    }

    // -----------------------------------------------------------------------
    // 4. NAVAL SURFACE DRONE USV (MSV-4 Corsair) — 4-point Gerstner buoyancy
    // -----------------------------------------------------------------------
    private fun stepNavalUsv(
        dt: Float, rawInput: PilotInput, world: BiomeWorld, settings: SimSettings,
        timeSec: Float, wind: Vec3
    ): Boolean {
        val fwdCmd = -shapeStick(rawInput.pitch, settings.stickDeadzone, settings.stickExpo * 0.6f)
        val steerCmd = shapeStick(rawInput.roll, settings.stickDeadzone, settings.stickExpo * 0.6f)
        val turretCmd = shapeStick(rawInput.yaw, settings.stickDeadzone, 0.2f)

        state.turretYawOffsetRad = clampAngleRad(state.turretYawOffsetRad - turretCmd * 1.9f * dt)
        state.steeringAngle = steerCmd
        state.engineSpool += (max(0.12f, abs(fwdCmd)) - state.engineSpool) * (dt * 3f)
        state.rotorRpmNorm.fill(state.engineSpool)

        val euler = state.rot.toYawPitchRoll()
        val fwd = state.rot.rotate(Vec3.FORWARD)
        val right = state.rot.rotate(Vec3.RIGHT)
        val fwdSpeed = state.vel.dot(fwd)

        // Turning rudder torque scales with hull water flow
        val turnRate = -steerCmd * (0.45f + abs(fwdSpeed) * 0.045f).coerceAtMost(1.35f) * (if (fwdSpeed < -0.5f) -1f else 1f)
        val nextYaw = euler.x + turnRate * dt

        // 4-point Gerstner wave sampling (Bow, Stern, Port, Starboard) for real hull rocking!
        val bowP = state.pos + Vec3(-sin(nextYaw) * 2.8f, 0f, -cos(nextYaw) * 2.8f)
        val sternP = state.pos + Vec3(sin(nextYaw) * 2.8f, 0f, cos(nextYaw) * 2.8f)
        val portP = state.pos + Vec3(-cos(nextYaw) * 1.3f, 0f, sin(nextYaw) * 1.3f)
        val stbdP = state.pos + Vec3(cos(nextYaw) * 1.3f, 0f, -sin(nextYaw) * 1.3f)

        val wBow = if (world.hasWater) world.waveHeightAt(bowP.x, bowP.z, timeSec) else world.heightAt(bowP.x, bowP.z)
        val wStern = if (world.hasWater) world.waveHeightAt(sternP.x, sternP.z, timeSec) else world.heightAt(sternP.x, sternP.z)
        val wPort = if (world.hasWater) world.waveHeightAt(portP.x, portP.z, timeSec) else world.heightAt(portP.x, portP.z)
        val wStbd = if (world.hasWater) world.waveHeightAt(stbdP.x, stbdP.z, timeSec) else world.heightAt(stbdP.x, stbdP.z)

        val avgWaveY = (wBow + wStern + wPort + wStbd) * 0.25f + 0.35f
        val wavePitch = atan2(wBow - wStern, 5.6f) * 0.85f + (fwdCmd * 0.045f) // bow rise under throttle!
        val waveRoll = atan2(wPort - wStbd, 2.6f) * 0.85f - steerCmd * (fwdSpeed / 26f) * 0.14f // heel on turns!
        val sm = (dt * 7.5f).coerceIn(0f, 1f)
        val pSmooth = euler.y + (wavePitch - euler.y) * sm
        val rSmooth = euler.z + (waveRoll - euler.z) * sm
        state.rot = Quat.fromYawPitchRoll(nextYaw, pSmooth, rSmooth)

        // Vertical spring-damper buoyancy
        val buoyAccel = (avgWaveY - state.pos.y) * 26f - state.vel.y * 5.2f

        // Hydrodynamic waterjet thrust + strong lateral keel grip
        val thrustN = fwdCmd * airframe.maxThrustN
        val latSpeed = state.vel.dot(right)
        val fwdDrag = fwdSpeed * abs(fwdSpeed) * 4.6f + fwdSpeed * 28f
        val latDrag = latSpeed * 980f
        val accelXZ = (fwd * (thrustN - fwdDrag) - right * latDrag + wind * 18f) / airframe.massKg

        state.vel = Vec3(state.vel.x + accelXZ.x * dt, state.vel.y + buoyAccel * dt, state.vel.z + accelXZ.z * dt)
        val hSpd = state.vel.lengthXZ()
        if (hSpd > airframe.maxSpeedMs) {
            val s = airframe.maxSpeedMs / hSpd
            state.vel = Vec3(state.vel.x * s, state.vel.y, state.vel.z * s)
        }
        val nextPos = state.pos + state.vel * dt

        // Keep hull off shallow beaches/islands cleanly
        var hitShore = false
        if (world.hasWater && world.heightAt(nextPos.x, nextPos.z) > -0.35f) {
            state.vel = Vec3(-state.vel.x * 0.35f, 0f, -state.vel.z * 0.35f)
            hitShore = true
        } else {
            state.pos = nextPos
        }
        state.onSurface = true
        state.stalling = false
        state.groundEffectActive = false
        state.vortexRingActive = false
        return hitShore
    }

    // -----------------------------------------------------------------------
    // 5. LAND-BASED VEHICLES (APC, MBT Tank, JLTV 4x4, MRAP, Dune Buggy)
    // -----------------------------------------------------------------------
    private fun stepLandUgv(
        dt: Float, rawInput: PilotInput, world: BiomeWorld, settings: SimSettings,
        timeSec: Float, wind: Vec3
    ): Boolean {
        val driveCmd = -shapeStick(rawInput.pitch, settings.stickDeadzone, settings.stickExpo * 0.4f)
        val steerCmd = shapeStick(rawInput.roll, settings.stickDeadzone, settings.stickExpo * 0.4f)
        val turretCmd = shapeStick(rawInput.yaw, settings.stickDeadzone, 0.15f)

        val isSkidSteer = (airframe == AirframeType.LAND_TITAN || airframe == AirframeType.LAND_BADGER)
        val wheelRadius = when (airframe) {
            AirframeType.LAND_TITAN -> 0.48f
            AirframeType.LAND_BASTION -> 0.62f
            AirframeType.LAND_NOMAD -> 0.42f
            else -> 0.46f
        }
        val halfTrackX = when (airframe) {
            AirframeType.LAND_TITAN -> 1.55f
            AirframeType.LAND_BASTION -> 1.52f
            AirframeType.LAND_NOMAD -> 1.24f
            else -> 1.20f
        }
        val halfBaseZ = when (airframe) {
            AirframeType.LAND_TITAN -> 2.10f
            AirframeType.LAND_BASTION -> 1.75f
            AirframeType.LAND_NOMAD -> 1.42f
            else -> 1.65f
        }
        val collRad = when (airframe) {
            AirframeType.LAND_TITAN -> 2.5f
            AirframeType.LAND_BASTION -> 2.2f
            AirframeType.LAND_NOMAD -> 1.6f
            else -> 1.9f
        }

        // Independent weapon turret slew on top of chassis
        val turretSlew = if (airframe == AirframeType.LAND_TITAN) 1.35f else 2.25f
        state.turretYawOffsetRad = clampAngleRad(state.turretYawOffsetRad - turretCmd * turretSlew * dt)
        state.steeringAngle += (steerCmd - state.steeringAngle) * (dt * 11f).coerceIn(0f, 1f)
        state.engineSpool += (max(0.10f, abs(driveCmd) * 0.85f + abs(steerCmd) * 0.3f) - state.engineSpool) * (dt * 4f)
        state.rotorRpmNorm.fill(state.engineSpool)

        val euler = state.rot.toYawPitchRoll()
        val prevFwd = Vec3(-sin(euler.x), 0f, -cos(euler.x))
        val prevFwdSpeed = state.vel.dot(prevFwd)

        // Skid-steer (Tank/APC pivot in place) vs Ackermann wheeled steering (4x4/MRAP/Buggy)
        val yawRate = if (isSkidSteer) {
            val baseTurn = if (airframe == AirframeType.LAND_TITAN) 1.15f else 1.48f
            -state.steeringAngle * baseTurn * settings.stickSensitivity
        } else {
            val maxTurn = if (airframe == AirframeType.LAND_NOMAD) 1.95f else if (airframe == AirframeType.LAND_VIPER) 1.65f else 1.28f
            val dirSign = if (prevFwdSpeed < -0.5f) -1f else 1f
            val speedFactor = (abs(prevFwdSpeed) / 7.5f).coerceIn(0.22f, 1.0f)
            -state.steeringAngle * maxTurn * speedFactor * dirSign * settings.stickSensitivity
        }
        val nextYaw = euler.x + yawRate * dt

        // 4-corner terrain heightmap suspension contact (FL/FR/RL/RR)
        val fl = world.heightAt(state.pos.x - sin(nextYaw) * halfBaseZ - cos(nextYaw) * halfTrackX, state.pos.z - cos(nextYaw) * halfBaseZ + sin(nextYaw) * halfTrackX)
        val fr = world.heightAt(state.pos.x - sin(nextYaw) * halfBaseZ + cos(nextYaw) * halfTrackX, state.pos.z - cos(nextYaw) * halfBaseZ - sin(nextYaw) * halfTrackX)
        val rl = world.heightAt(state.pos.x + sin(nextYaw) * halfBaseZ - cos(nextYaw) * halfTrackX, state.pos.z + cos(nextYaw) * halfBaseZ + sin(nextYaw) * halfTrackX)
        val rr = world.heightAt(state.pos.x + sin(nextYaw) * halfBaseZ + cos(nextYaw) * halfTrackX, state.pos.z + cos(nextYaw) * halfBaseZ - sin(nextYaw) * halfTrackX)

        val avgY = (fl + fr + rl + rr) * 0.25f + 0.12f
        val terrPitch = atan2((fl + fr) * 0.5f - (rl + rr) * 0.5f, halfBaseZ * 2f).coerceIn(-0.55f, 0.55f)
        val terrRoll = atan2((fl + rl) * 0.5f - (fr + rr) * 0.5f, halfTrackX * 2f).coerceIn(-0.45f, 0.45f)

        val fwd = Vec3(-sin(nextYaw), 0f, -cos(nextYaw))
        val right = Vec3(cos(nextYaw), 0f, -sin(nextYaw))
        val fwdSpeed = state.vel.dot(fwd)
        val latSpeed = state.vel.dot(right)

        state.braking = (driveCmd * fwdSpeed < -0.5f) || (driveCmd < -0.1f && abs(fwdSpeed) < 2.0f)
        val accelSquat = (driveCmd * 0.038f).coerceIn(-0.045f, 0.045f)
        val turnRoll = if (!isSkidSteer) -state.steeringAngle * (fwdSpeed / airframe.maxSpeedMs).coerceIn(-1f, 1f) * 0.075f else 0f
        val sm = (dt * 10f).coerceIn(0f, 1f)
        state.rot = Quat.fromYawPitchRoll(
            nextYaw,
            euler.y + ((terrPitch + accelSquat) - euler.y) * sm,
            euler.z + ((terrRoll + turnRoll) - euler.z) * sm
        )

        val thrustN = driveCmd * airframe.maxThrustN
        val rollDrag = fwdSpeed * (if (airframe == AirframeType.LAND_TITAN) 260f else 155f) + fwdSpeed * abs(fwdSpeed) * airframe.dragCoeff * 1.45f
        val latGripCoeff = if (airframe == AirframeType.LAND_NOMAD) 1250f else if (isSkidSteer) 2600f else 1950f
        val latGrip = latSpeed * latGripCoeff
        val accelXZ = (fwd * (thrustN - rollDrag) - right * latGrip) / airframe.massKg
        val nextVelX = state.vel.x + accelXZ.x * dt
        val nextVelZ = state.vel.z + accelXZ.z * dt

        val nextPos = Vec3(state.pos.x + nextVelX * dt, avgY, state.pos.z + nextVelZ * dt)
        var hit = false
        // Avoid deep water in Coast
        if (world.hasWater && world.heightAt(nextPos.x, nextPos.z) < 0.2f) {
            state.vel = Vec3(-nextVelX * 0.2f, 0f, -nextVelZ * 0.2f)
            hit = true
        } else {
            var blocked = false
            for (b in world.boxes) {
                if (nextPos.y < b.topY - 0.5f && nextPos.x > b.minX - collRad && nextPos.x < b.maxX + collRad &&
                    nextPos.z > b.minZ - collRad && nextPos.z < b.maxZ + collRad) {
                    blocked = true; hit = true; break
                }
            }
            if (!blocked) {
                val sBoxes = world.chunkStreamer.activeBoxes
                for (i in sBoxes.indices) {
                    val b = sBoxes[i]
                    if (nextPos.y < b.topY - 0.5f && nextPos.x > b.minX - collRad && nextPos.x < b.maxX + collRad &&
                        nextPos.z > b.minZ - collRad && nextPos.z < b.maxZ + collRad) {
                        blocked = true; hit = true; break
                    }
                }
            }
            if (blocked) {
                state.vel = Vec3(-nextVelX * 0.3f, 0f, -nextVelZ * 0.3f)
            } else {
                state.pos = nextPos
                state.vel = Vec3(nextVelX, 0f, nextVelZ)
                // Integrate exact signed wheel rotation from actual road distance!
                state.wheelSpinRad = (state.wheelSpinRad + (fwdSpeed * dt) / wheelRadius) % 628.3185f
            }
        }
        val hSpd = state.vel.lengthXZ()
        if (hSpd > airframe.maxSpeedMs) {
            val s = airframe.maxSpeedMs / hSpd
            state.vel = Vec3(state.vel.x * s, 0f, state.vel.z * s)
        }
        state.onSurface = true
        state.stalling = false
        state.groundEffectActive = false
        state.vortexRingActive = false
        return hit
    }

    private fun resolveAirCollisions(world: BiomeWorld, settings: SimSettings, timeSec: Float, clearance: Float): Boolean {
        var collidedHard = false
        val newSupportY = world.supportHeightBelow(state.pos, timeSec)
        if (state.pos.y < newSupportY + clearance) {
            val impact = -state.vel.y
            state.pos = Vec3(state.pos.x, newSupportY + clearance, state.pos.z)
            if (world.hasWater && world.heightAt(state.pos.x, state.pos.z) < world.waterLevel - 0.5f) {
                if (impact > 4.5f && settings.crashDamageEnabled) {
                    applyDamage(impact * 8f, true)
                    collidedHard = true
                }
                state.vel = Vec3(state.vel.x * 0.4f, max(2f, impact * 0.25f), state.vel.z * 0.4f)
            } else {
                if (impact > 7.5f) {
                    state.lastImpactSpeed = impact
                    applyDamage((impact - 6f) * 9.5f, settings.crashDamageEnabled)
                    collidedHard = true
                }
                state.vel = Vec3(state.vel.x * 0.65f, max(0f, -state.vel.y * 0.15f), state.vel.z * 0.65f)
            }
            if (state.targetAltitudeM < newSupportY + 2f) {
                state.targetAltitudeM = newSupportY + clearance
            }
        }

        val droneRadius = airframe.armLengthM * 1.45f
        fun checkBoxList(list: List<com.aerostrike.sim.core.world.WorldBox>) {
            for (i in list.indices) {
                val b = list[i]
                if (state.pos.y < b.topY - 0.6f && state.pos.y > b.baseY - 0.5f &&
                    state.pos.x > b.minX - droneRadius && state.pos.x < b.maxX + droneRadius &&
                    state.pos.z > b.minZ - droneRadius && state.pos.z < b.maxZ + droneRadius
                ) {
                    val dxL = abs(state.pos.x - (b.minX - droneRadius))
                    val dxR = abs((b.maxX + droneRadius) - state.pos.x)
                    val dzN = abs(state.pos.z - (b.minZ - droneRadius))
                    val dzS = abs((b.maxZ + droneRadius) - state.pos.z)
                    val minPen = min(min(dxL, dxR), min(dzN, dzS))
                    val impactSpeed = state.vel.lengthXZ()
                    when (minPen) {
                        dxL -> { state.pos = Vec3(b.minX - droneRadius, state.pos.y, state.pos.z); state.vel = Vec3(-abs(state.vel.x) * 0.45f, state.vel.y, state.vel.z) }
                        dxR -> { state.pos = Vec3(b.maxX + droneRadius, state.pos.y, state.pos.z); state.vel = Vec3(abs(state.vel.x) * 0.45f, state.vel.y, state.vel.z) }
                        dzN -> { state.pos = Vec3(state.pos.x, state.pos.y, b.minZ - droneRadius); state.vel = Vec3(state.vel.x, state.vel.y, -abs(state.vel.z) * 0.45f) }
                        else -> { state.pos = Vec3(state.pos.x, state.pos.y, b.maxZ + droneRadius); state.vel = Vec3(state.vel.x, state.vel.y, abs(state.vel.z) * 0.45f) }
                    }
                    if (impactSpeed > 6.5f) {
                        state.lastImpactSpeed = impactSpeed
                        applyDamage((impactSpeed - 4f) * 6.5f, settings.crashDamageEnabled)
                        collidedHard = true
                    }
                }
            }
        }
        checkBoxList(world.boxes)
        checkBoxList(world.chunkStreamer.activeBoxes)
        return collidedHard
    }

    private fun updateDerivedMetrics(supportY: Float) {
        val e = state.rot.toYawPitchRoll()
        state.headingDeg = normalizeHeadingDeg(-e.x * RAD_TO_DEG)
        state.pitchDeg = e.y * RAD_TO_DEG
        state.rollDeg = e.z * RAD_TO_DEG
        state.speedMs = state.vel.length()
        state.climbRateMs = state.vel.y
        state.aglM = max(0f, state.pos.y - supportY)
    }

    private fun shapeStick(v: Float, deadzone: Float, expo: Float): Float {
        val clamped = v.coerceIn(-1f, 1f)
        val a = abs(clamped)
        if (a <= deadzone) return 0f
        val norm = (a - deadzone) / (1f - deadzone)
        val curved = norm * (1f - expo) + norm * norm * norm * expo
        return if (clamped < 0f) -curved else curved
    }
}
