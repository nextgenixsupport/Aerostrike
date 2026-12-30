package com.aerostrike.sim.core.physics

import com.aerostrike.sim.core.math.DEG_TO_RAD
import com.aerostrike.sim.core.math.Quat
import com.aerostrike.sim.core.math.RAD_TO_DEG
import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.math.clampAngleRad
import com.aerostrike.sim.core.math.normalizeHeadingDeg
import com.aerostrike.sim.core.settings.AirframeType
import com.aerostrike.sim.core.settings.FlightMode
import com.aerostrike.sim.core.settings.SimSettings
import com.aerostrike.sim.core.world.BiomeWorld
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Normalized pilot control inputs in [-1, 1] (throttle in [0, 1] or centered [-1, 1] climb rate).
 */
data class PilotInput(
    val throttle: Float = 0.5f, // 0..1 (0.5 = hover neutral in STABILIZE/SPORT alt-hold)
    val yaw: Float = 0f,        // -1 = left (CCW), +1 = right (CW)
    val pitch: Float = 0f,      // -1 = forward (nose down), +1 = back (nose up)
    val roll: Float = 0f,       // -1 = left bank, +1 = right bank
    val fireGun: Boolean = false,
    val dropBomb: Boolean = false,
    val altHoldButton: Boolean = false
)

data class DroneState(
    var pos: Vec3 = Vec3.ZERO,
    var vel: Vec3 = Vec3.ZERO,
    var rot: Quat = Quat.IDENTITY,
    var omega: Vec3 = Vec3.ZERO,           // Body-frame angular rate (rad/s)
    var rotorRpmNorm: FloatArray = FloatArray(4) { 0.5f }, // 0..1 per motor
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
    var gimbalPitchDeg: Float = -10f
)

/**
 * High-fidelity 6-DOF quaternion quadrotor physics engine with cascaded PID controller.
 * Runs at fixed dt = 1/120 s in pure Kotlin with zero Android dependencies.
 */
class DronePhysics(
    var airframe: AirframeType = AirframeType.RECON_QUAD,
    var flightMode: FlightMode = FlightMode.STABILIZE
) {
    val state = DroneState()
    private val gravity = 9.81f
    private var altIntegral = 0f
    private var yawRateTarget = 0f
    private var pitchIntegral = 0f
    private var rollIntegral = 0f

    fun reset(spawnPos: Vec3, initialYawRad: Float = 0f) {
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
        state.gimbalPitchDeg = -12f
        altIntegral = 0f
        pitchIntegral = 0f
        rollIntegral = 0f
        updateDerivedMetrics(spawnPos.y - 18f)
    }

    fun applyRecoil(impulseWorld: Vec3) {
        if (!state.crashed) {
            state.vel = state.vel + (impulseWorld / airframe.massKg)
        }
    }

    fun applyDamage(amount: Float, crashEnabled: Boolean) {
        if (!crashEnabled || state.crashed) return
        state.health = (state.health - amount).coerceAtLeast(0f)
        if (state.health <= 0f) {
            state.crashed = true
        }
    }

    /**
     * Step physics forward by fixed dt (recommended: 1/120f).
     */
    fun step(
        dt: Float,
        rawInput: PilotInput,
        world: BiomeWorld,
        settings: SimSettings,
        timeSec: Float,
        weather: com.aerostrike.sim.core.settings.WeatherType
    ): Boolean {
        val supportY = world.supportHeightBelow(state.pos, timeSec)
        if (state.crashed) {
            // Ballistic tumble / settle on ground
            state.vel = state.vel + Vec3(0f, -gravity * dt, 0f)
            state.pos = state.pos + state.vel * dt
            if (state.pos.y <= supportY + 0.4f) {
                state.pos = Vec3(state.pos.x, supportY + 0.4f, state.pos.z)
                state.vel = Vec3(state.vel.x * 0.8f, 0f, state.vel.z * 0.8f)
                state.omega = state.omega * 0.85f
            } else {
                state.rot = state.rot.integrateBodyOmega(state.omega, dt)
            }
            state.rotorRpmNorm.fill(0f)
            updateDerivedMetrics(supportY)
            return false
        }

        // Apply deadzone, expo curve, sensitivity, and inversions
        val pitchCmd = shapeStick(rawInput.pitch, settings.stickDeadzone, settings.stickExpo) *
            (if (settings.invertPitch) -1f else 1f)
        val rollCmd = shapeStick(rawInput.roll, settings.stickDeadzone, settings.stickExpo)
        val yawCmd = shapeStick(rawInput.yaw, settings.stickDeadzone, settings.stickExpo) *
            (if (settings.invertYaw) -1f else 1f)
        val thrCentered = shapeStick((rawInput.throttle - 0.5f) * 2f, settings.stickDeadzone * 0.8f, settings.stickExpo * 0.5f)

        val euler = state.rot.toYawPitchRoll() // (yaw, pitch, roll)
        val currentYaw = euler.x
        val currentPitch = euler.y
        val currentRoll = euler.z

        // Desired thrust & angular moments from cascaded PID controller
        val mass = airframe.massKg
        val hoverThrust = mass * gravity
        val sens = settings.stickSensitivity
        val maxTiltRad = when (flightMode) {
            FlightMode.STABILIZE -> 36f * DEG_TO_RAD * sens.coerceIn(0.65f, 1.25f)
            FlightMode.SPORT -> 58f * DEG_TO_RAD * sens.coerceIn(0.75f, 1.25f)
            FlightMode.ACRO -> 3.14f
        }

        val batteryFactor = if (settings.batteryDrainEnabled && state.batteryPct < 20f) {
            0.78f + (state.batteryPct / 20f) * 0.22f
        } else 1f
        val densityRatio = world.airDensityRatio(state.pos.y)

        // Ground effect (Cheeseman-Bennett approximation using full tip-to-tip rotor air cushion)
        val aglRaw = max(0.05f, state.pos.y - supportY)
        val rotorCushionM = airframe.armLengthM * 4.4f
        val geBoost = if (settings.groundEffectEnabled && aglRaw < rotorCushionM * 2.5f) {
            val ratio = (rotorCushionM * 0.65f) / (2f * aglRaw + 0.45f)
            (1f + min(0.20f, ratio * ratio * 0.72f))
        } else 1f
        state.groundEffectActive = geBoost > 1.03f

        // Vortex Ring State on fast vertical descent with low forward speed
        val horizSpeed = state.vel.lengthXZ()
        state.vortexRingActive = settings.vortexRingEnabled &&
            state.vel.y < -4.8f && horizSpeed < 3.5f && aglRaw > 4f
        val vrsLoss = if (state.vortexRingActive) {
            0.84f + 0.08f * kotlin.math.sin(timeSec * 19f)
        } else 1f

        val cosTilt = max(0.35f, kotlin.math.cos(currentPitch) * kotlin.math.cos(currentRoll))

        // Vertical thrust command
        var cmdThrustN: Float
        if (flightMode == FlightMode.ACRO) {
            // Direct collective thrust feel (centered = hoverish)
            val norm = rawInput.throttle.coerceIn(0f, 1f)
            cmdThrustN = norm * airframe.maxThrustN * batteryFactor
        } else {
            val maxClimbMs = if (flightMode == FlightMode.SPORT) 18f else 11f
            val targetClimb = if (settings.autoHoverAssist && abs(thrCentered) < 0.02f) {
                val altErr = (state.targetAltitudeM - state.pos.y).coerceIn(-8f, 8f)
                altErr * 1.25f
            } else {
                state.targetAltitudeM = state.pos.y
                thrCentered * maxClimbMs
            }
            val climbErr = targetClimb - state.vel.y
            altIntegral = (altIntegral + climbErr * dt).coerceIn(-4f, 4f)
            val verticalAccel = climbErr * 4.2f + altIntegral * 0.7f
            cmdThrustN = (hoverThrust + mass * verticalAccel) / (cosTilt * densityRatio * geBoost)
        }
        cmdThrustN = cmdThrustN.coerceIn(0f, airframe.maxThrustN * batteryFactor)

        // Attitude / Rate PID (positive pitch = nose UP; negative roll = bank RIGHT)
        val kpAngle = if (flightMode == FlightMode.SPORT) 9.2f else 7.4f
        val kdRate = if (flightMode == FlightMode.SPORT) 1.55f else 1.85f
        val targetPitchRate: Float
        val targetRollRate: Float

        if (flightMode == FlightMode.ACRO) {
            val maxRate = 290f * DEG_TO_RAD * sens
            // Stick forward (pitchCmd < 0) -> nose down (negative pitch rate)
            targetPitchRate = pitchCmd * maxRate
            // Stick right (rollCmd > 0) -> right bank (negative roll rate around +Z)
            targetRollRate = -rollCmd * maxRate
        } else {
            val desiredPitch = pitchCmd * maxTiltRad
            val desiredRoll = -rollCmd * maxTiltRad
            val pErr = clampAngleRad(desiredPitch - currentPitch)
            val rErr = clampAngleRad(desiredRoll - currentRoll)
            pitchIntegral = (pitchIntegral + pErr * dt).coerceIn(-0.4f, 0.4f)
            rollIntegral = (rollIntegral + rErr * dt).coerceIn(-0.4f, 0.4f)
            targetPitchRate = pErr * kpAngle + pitchIntegral * 0.6f
            targetRollRate = rErr * kpAngle + rollIntegral * 0.6f
        }

        // Stick right (yawCmd > 0) -> turn CW from above -> negative yaw rate around +Y
        val maxYawRate = (if (flightMode == FlightMode.STABILIZE) 125f else 210f) * DEG_TO_RAD * sens
        yawRateTarget = -yawCmd * maxYawRate

        // First-order motor response & torque application
        val pitchTorque = (targetPitchRate - state.omega.x) * (1.8f + kdRate)
        val yawTorque = (yawRateTarget - state.omega.y) * 3.1f
        val rollTorque = (targetRollRate - state.omega.z) * (1.8f + kdRate)

        val inertiaScale = 0.085f * mass * airframe.armLengthM
        val alphaX = (pitchTorque * inertiaScale) / inertiaScale
        val alphaY = (yawTorque * inertiaScale) / (inertiaScale * 1.4f)
        val alphaZ = (rollTorque * inertiaScale) / inertiaScale

        var vrsWobbleX = 0f
        var vrsWobbleZ = 0f
        if (state.vortexRingActive) {
            vrsWobbleX = kotlin.math.sin(timeSec * 14f) * 2.2f
            vrsWobbleZ = kotlin.math.cos(timeSec * 11.3f) * 2.2f
        }

        state.omega = Vec3(
            (state.omega.x + (alphaX + vrsWobbleX) * dt).coerceIn(-7.5f, 7.5f),
            (state.omega.y + alphaY * dt).coerceIn(-6.5f, 6.5f),
            (state.omega.z + (alphaZ + vrsWobbleZ) * dt).coerceIn(-7.5f, 7.5f)
        )

        // Update quaternion orientation
        state.rot = state.rot.integrateBodyOmega(state.omega, dt)

        // Compute 4 individual motor RPM targets (X-frame mixer) for visual spin + audio synth
        val baseNorm = (cmdThrustN / airframe.maxThrustN).coerceIn(0.08f, 1.0f)
        val dP = (pitchTorque * 0.06f).coerceIn(-0.22f, 0.22f)
        val dR = (rollTorque * 0.06f).coerceIn(-0.22f, 0.22f)
        val dY = (yawTorque * 0.04f).coerceIn(-0.18f, 0.18f)
        val targets = floatArrayOf(
            baseNorm - dP - dR + dY, // Front-Left
            baseNorm - dP + dR - dY, // Front-Right
            baseNorm + dP - dR - dY, // Rear-Left
            baseNorm + dP + dR + dY  // Rear-Right
        )
        val lagAlpha = (dt / 0.045f).coerceIn(0f, 1f)
        var actualMean = 0f
        for (i in 0..3) {
            val t = targets[i].coerceIn(0.06f, 1f)
            state.rotorRpmNorm[i] += (t - state.rotorRpmNorm[i]) * lagAlpha
            actualMean += state.rotorRpmNorm[i]
        }
        actualMean *= 0.25f

        val actualThrustN = actualMean * airframe.maxThrustN * batteryFactor * densityRatio * geBoost * vrsLoss
        val thrustWorld = state.rot.rotate(Vec3.UP) * actualThrustN

        // Wind & quadratic aerodynamic drag
        val wind = world.windAt(state.pos, timeSec, weather, settings.windEnabled)
        state.windAtDrone = wind
        val relVel = state.vel - wind
        val relSpeed = relVel.length()
        val dragForce = relVel * (-airframe.dragCoeff * (0.45f + 0.09f * relSpeed) * densityRatio)

        // Mild speed governor to honor airframe envelope naturally
        val speedNow = state.vel.length()
        val overspeedDrag = if (speedNow > airframe.maxSpeedMs) {
            state.vel * (-(speedNow - airframe.maxSpeedMs) * 0.9f)
        } else Vec3.ZERO

        val accel = (thrustWorld + dragForce + overspeedDrag) / mass + Vec3(0f, -gravity, 0f)
        state.vel = state.vel + accel * dt
        state.pos = state.pos + state.vel * dt

        // World boundary soft containment (keeps player inside 2200m arena)
        val bound = world.halfSizeM - 100f
        if (state.pos.x < -bound) { state.pos = Vec3(-bound, state.pos.y, state.pos.z); state.vel = Vec3(max(0f, state.vel.x), state.vel.y, state.vel.z) }
        if (state.pos.x > bound)  { state.pos = Vec3(bound, state.pos.y, state.pos.z);  state.vel = Vec3(min(0f, state.vel.x), state.vel.y, state.vel.z) }
        if (state.pos.z < -bound) { state.pos = Vec3(state.pos.x, state.pos.y, -bound); state.vel = Vec3(state.vel.x, state.vel.y, max(0f, state.vel.z)) }
        if (state.pos.z > bound)  { state.pos = Vec3(state.pos.x, state.pos.y, bound);  state.vel = Vec3(state.vel.x, state.vel.y, min(0f, state.vel.z)) }
        // Max service ceiling
        if (state.pos.y > 420f) {
            state.pos = Vec3(state.pos.x, 420f, state.pos.z)
            state.vel = Vec3(state.vel.x, min(0f, state.vel.y), state.vel.z)
        }

        // Battery discharge proportional to mean rotor power
        if (settings.batteryDrainEnabled && state.batteryPct > 0f) {
            val drainRate = (100f / airframe.batteryCapacitySec) * (0.45f + actualMean * 1.15f)
            state.batteryPct = (state.batteryPct - drainRate * dt).coerceAtLeast(0f)
        }

        // Ground / water & building AABB collision check
        var collidedHard = false
        val newSupportY = world.supportHeightBelow(state.pos, timeSec)
        val clearance = 0.65f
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

        // Side collision against buildings & towers
        val droneRadius = airframe.armLengthM * 1.35f
        for (i in world.boxes.indices) {
            val b = world.boxes[i]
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

        // Smooth gimbal tilt tracking vertical velocity slightly
        val targetGimbal = (-10f - (state.vel.y * 0.8f)).coerceIn(-35f, 10f)
        state.gimbalPitchDeg += (targetGimbal - state.gimbalPitchDeg) * (dt * 4f)

        updateDerivedMetrics(newSupportY)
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
