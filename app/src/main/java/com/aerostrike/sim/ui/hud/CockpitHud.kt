package com.aerostrike.sim.ui.hud

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aerostrike.sim.core.combat.Faction
import com.aerostrike.sim.core.engine.RenderSnapshot
import com.aerostrike.sim.core.math.Mat4
import com.aerostrike.sim.core.math.Vec3
import com.aerostrike.sim.core.physics.PilotInput
import com.aerostrike.sim.core.settings.HudDensity
import com.aerostrike.sim.core.settings.InputScheme
import com.aerostrike.sim.core.settings.PlatformCategory
import com.aerostrike.sim.core.settings.SimSettings
import com.aerostrike.sim.core.settings.StickMode
import com.aerostrike.sim.core.settings.UnitFormatter
import com.aerostrike.sim.ui.theme.AeroPalette
import com.aerostrike.sim.ui.theme.AeroType
import com.aerostrike.sim.ui.theme.HudColorSet
import com.aerostrike.sim.ui.theme.LocalHudColors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full-screen tactical cockpit HUD built around MIL-STD-1472H human-engineering specs:
 *  - Density-independent (dp-scaled) vector symbology for crisp readability on 720p–1440p phones
 *  - Dual-layer stroked symbology (dark casing behind crisp primary lines) over sky/snow
 *  - Zero-slop immediate virtual sticks + cancellation-safe momentary triggers
 *  - Locked-target gimbal lead pipper, enemy HP bars, next-gate markers & off-screen arrows
 *  - Separated SAFE/ARM gate with clear visual tap-prompt when player tries to fire while SAFE
 */
@Composable
fun CockpitHud(
    sortieId: Int,
    snap: RenderSnapshot,
    settings: SimSettings,
    vpMatrix: FloatArray,
    fpsMeasured: Float,
    gyroPitch: Float,
    gyroRoll: Float,
    onInputChanged: (PilotInput) -> Unit,
    onToggleArm: () -> Unit,
    onCycleFlightMode: () -> Unit,
    onCycleCamera: () -> Unit,
    onCycleOptics: () -> Unit,
    onCycleBomb: () -> Unit,
    onPause: () -> Unit,
    onQuickSandbox: (() -> Unit)? = null,
    onDeployFlares: (() -> Unit)? = null
) {
    val hc = LocalHudColors.current
    val haptic = LocalHapticFeedback.current

    var leftX by remember(sortieId) { mutableStateOf(0f) }
    var leftY by remember(sortieId) { mutableStateOf(0f) }
    var rightX by remember(sortieId) { mutableStateOf(0f) }
    var rightY by remember(sortieId) { mutableStateOf(0f) }
    var firing by remember(sortieId) { mutableStateOf(false) }
    var dropping by remember(sortieId) { mutableStateOf(false) }
    var armHintAtMs by remember(sortieId) { mutableLongStateOf(0L) }

    val latestSettings by rememberUpdatedState(settings)
    val latestGyroPitch by rememberUpdatedState(gyroPitch)
    val latestGyroRoll by rememberUpdatedState(gyroRoll)

    fun pushInput() {
        val (thr, yaw, pitch, roll) = when (latestSettings.stickMode) {
            StickMode.MODE_2 -> listOf(0.5f - leftY * 0.5f, leftX, rightY, rightX)
            StickMode.MODE_1 -> listOf(0.5f - rightY * 0.5f, leftX, leftY, rightX)
            StickMode.MODE_3 -> listOf(0.5f - rightY * 0.5f, rightX, leftY, leftX)
        }
        val useGyro = latestSettings.inputScheme != InputScheme.VIRTUAL_STICKS
        val finalPitch = if (useGyro) latestGyroPitch else pitch
        val finalRoll = if (useGyro) latestGyroRoll else roll
        onInputChanged(
            PilotInput(
                throttle = thr.coerceIn(0f, 1f),
                yaw = yaw.coerceIn(-1f, 1f),
                pitch = finalPitch.coerceIn(-1f, 1f),
                roll = finalRoll.coerceIn(-1f, 1f),
                fireGun = firing,
                dropBomb = dropping
            )
        )
    }

    LaunchedEffect(sortieId) {
        onInputChanged(PilotInput())
    }
    LaunchedEffect(gyroPitch, gyroRoll, settings.inputScheme) {
        if (settings.inputScheme != InputScheme.VIRTUAL_STICKS) {
            pushInput()
        }
    }

    val isSurface = snap.airframe.category == PlatformCategory.NAVAL_USV ||
        snap.airframe.category == PlatformCategory.LAND_UGV
    val leftStickLabel = if (isSurface) "TURRET" else when (settings.stickMode) {
        StickMode.MODE_2 -> "THR / YAW"
        StickMode.MODE_1 -> "PIT / YAW"
        StickMode.MODE_3 -> "PIT / ROL"
    }
    val rightStickLabel = if (isSurface) "DRIVE / STR" else when (settings.stickMode) {
        StickMode.MODE_2 -> "PIT / ROL"
        StickMode.MODE_1 -> "THR / ROL"
        StickMode.MODE_3 -> "THR / YAW"
    }

    val showArmHint = !snap.weaponsArmed && (System.currentTimeMillis() - armHintAtMs) < 1800L

    // 3.5 Hz border flash strictly for Warning alerts (respects flash-suppression setting)
    val infTrans = rememberInfiniteTransition(label = "alertFlash")
    val flashPhase by infTrans.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(285, easing = LinearEasing), RepeatMode.Reverse),
        label = "flash"
    )
    val showRedFrame = snap.alertSeverity == 2 && !settings.alertFlashSuppression && flashPhase > 0.45f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(settings.hudOpacity)
            .displayCutoutPadding()
    ) {
        // 1. Vector Symbology Layer (DPI-scaled horizon, compass, CCIP, target lock, gates, radar)
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawHudVectorLayer(snap, settings, vpMatrix, hc)
        }

        // Warning flashing border (never flashes readable characters)
        if (showRedFrame) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(3.dp, hc.hostile.copy(alpha = 0.85f))
            )
        }

        // 2. Top Avionics Bar (Mission pill left, Alert center, Utility icons right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            // Left: Reserve space for drawn tactical radar scope (~106dp) + mission chip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Spacer(modifier = Modifier.width(104.dp))
                HudPill(scrim = hc.scrim) {
                    Text(
                        text = snap.activeMissionCode,
                        style = AeroType.LabelCaps,
                        color = hc.primary
                    )
                    if (snap.objectivesTotal > 0) {
                        Text(
                            text = " ${snap.objectivesDone}/${snap.objectivesTotal}",
                            style = AeroType.TelemetrySmall,
                            color = hc.secondary
                        )
                    } else {
                        Text(
                            text = " ${snap.score}",
                            style = AeroType.TelemetrySmall,
                            color = hc.secondary
                        )
                    }
                }
                if (settings.showFpsOverlay) {
                    HudPill(scrim = hc.scrim) {
                        Text(
                            text = "${fpsMeasured.roundToInt()} FPS",
                            style = AeroType.TelemetrySmall,
                            color = if (fpsMeasured >= 50f) hc.nominal else hc.caution
                        )
                    }
                }
            }

            // Center alert banner (below scaled compass tape)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(48.dp))
                val banner = snap.alertBanner
                if (banner != null) {
                    val bColor = when (snap.alertSeverity) {
                        2 -> hc.hostile
                        1 -> hc.caution
                        else -> hc.primary
                    }
                    val prefix = when (snap.alertSeverity) {
                        2 -> "▲ "
                        1 -> "◆ "
                        else -> "● "
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(AeroPalette.Surface0.copy(alpha = 0.86f))
                            .border(1.5.dp, bColor, RoundedCornerShape(4.dp))
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = prefix + banner,
                            style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold),
                            color = bColor
                        )
                    }
                }
            }

            // Right utility bar (Camera, Optics, Flight Mode, Optional Sandbox, Pause)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                CompactActionChip(label = snap.flightMode.code, color = hc.primary, scrim = hc.scrim) {
                    onCycleFlightMode()
                }
                CompactIconChip(Icons.Default.CameraAlt, snap.cameraMode.code, hc.secondary, hc.scrim) {
                    onCycleCamera()
                }
                CompactIconChip(Icons.Default.Visibility, snap.opticsMode.code, hc.primary, hc.scrim) {
                    onCycleOptics()
                }
                if (onQuickSandbox != null) {
                    CompactIconChip(Icons.Default.Tune, "ENV", hc.objective, hc.scrim) {
                        onQuickSandbox()
                    }
                }
                CompactIconChip(Icons.Default.Pause, null, hc.secondary, hc.scrim) {
                    onPause()
                }
            }
        }

        // 3. Compact Telemetry Status Strip (Bottom Center, sized so sticks/triggers never overlap!)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(hc.scrim)
                .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(6.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TelemetryCell("BAT", "${snap.batteryPct.roundToInt()}%", when {
                snap.batteryPct < 20f -> hc.hostile
                snap.batteryPct < 35f -> hc.caution
                else -> hc.nominal
            })
            TelemetryCell("HP", "${snap.healthPct.roundToInt()}%", when {
                snap.healthPct < 35f -> hc.hostile
                snap.healthPct < 65f -> hc.caution
                else -> hc.nominal
            })
            TelemetryCell("GUN", if (snap.ammo >= 999) "∞" else "${snap.ammo}", if (snap.gunOverheated) hc.hostile else hc.secondary)
            TelemetryCell(snap.bombType.code, if (snap.bombs >= 99) "∞" else "${snap.bombs}", hc.objective)
            when (snap.airframe.category) {
                PlatformCategory.VTOL ->
                    TelemetryCell("TILT", "${snap.nacelleTiltDeg.roundToInt()}°", hc.primary)
                PlatformCategory.FIXED_WING ->
                    TelemetryCell("AOA", "${snap.aoaDeg.roundToInt()}°", if (snap.stalling) hc.hostile else hc.primary)
                PlatformCategory.FIGHTER_JET -> {
                    TelemetryCell("M", String.format(java.util.Locale.US, "%.2f", snap.machRatio), if (snap.afterburner) AeroPalette.CautionAmber else hc.primary)
                    TelemetryCell("G", String.format(java.util.Locale.US, "%.1f", snap.gLoad), if (snap.gLoad > 7.5f) hc.hostile else hc.secondary)
                    TelemetryCell("GR", if (snap.gearDeploy > 0.5f) "DN" else "UP", if (snap.gearDeploy > 0.5f) hc.caution else hc.nominal)
                }
                PlatformCategory.NAVAL_USV,
                PlatformCategory.LAND_UGV ->
                    TelemetryCell("TUR", "${((-snap.turretYawOffsetRad * 57.3f).roundToInt())}°", hc.primary)
                else -> {}
            }
            if (settings.hudDensity == HudDensity.FULL) {
                val wSpd = snap.windAtDrone.length()
                TelemetryCell("WND", UnitFormatter.formatSpeed(wSpd, settings.unitSystem).trim(), if (wSpd > 11f) hc.caution else hc.secondary)
            }
        }

        // 4. Lower Controls: Zero-slop Dual Sticks + Separated Weapon Action Cluster
        val flipped = settings.leftHandActionFlip
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            if (flipped) {
                WeaponActionCluster(
                    snap = snap,
                    hc = hc,
                    isSurface = isSurface,
                    highlightArm = showArmHint || (!snap.weaponsArmed && snap.objectivesTotal > 0 && snap.nextGateIndex < 0 && flashPhase > 0.4f),
                    showArmPrompt = showArmHint,
                    onToggleArm = {
                        if (settings.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleArm()
                    },
                    onCycleBomb = onCycleBomb,
                    onDeployFlares = onDeployFlares,
                    onBlockedSafeTap = { armHintAtMs = System.currentTimeMillis() },
                    onFireChanged = { firing = it; pushInput() },
                    onDropChanged = { dropping = it; pushInput() }
                )
            } else {
                VirtualJoystick(
                    resetKey = sortieId,
                    label = leftStickLabel,
                    sizeDp = 114.dp,
                    accent = hc.primary,
                    scrim = hc.scrim,
                    onMove = { x, y -> leftX = x; leftY = y; pushInput() }
                )
            }

            if (flipped) {
                VirtualJoystick(
                    resetKey = sortieId,
                    label = rightStickLabel,
                    sizeDp = 114.dp,
                    accent = hc.primary,
                    scrim = hc.scrim,
                    onMove = { x, y -> rightX = x; rightY = y; pushInput() }
                )
            } else {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WeaponActionCluster(
                        snap = snap,
                        hc = hc,
                        isSurface = isSurface,
                        highlightArm = showArmHint || (!snap.weaponsArmed && snap.objectivesTotal > 0 && snap.nextGateIndex < 0 && flashPhase > 0.4f),
                        showArmPrompt = showArmHint,
                        onToggleArm = {
                            if (settings.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleArm()
                        },
                        onCycleBomb = onCycleBomb,
                        onDeployFlares = onDeployFlares,
                        onBlockedSafeTap = { armHintAtMs = System.currentTimeMillis() },
                        onFireChanged = { firing = it; pushInput() },
                        onDropChanged = { dropping = it; pushInput() }
                    )
                    if (settings.inputScheme != InputScheme.DUAL_GYRO) {
                        VirtualJoystick(
                            resetKey = sortieId,
                            label = rightStickLabel,
                            sizeDp = 114.dp,
                            accent = hc.primary,
                            scrim = hc.scrim,
                            onMove = { x, y -> rightX = x; rightY = y; pushInput() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeaponActionCluster(
    snap: RenderSnapshot,
    hc: HudColorSet,
    isSurface: Boolean,
    highlightArm: Boolean,
    showArmPrompt: Boolean,
    onToggleArm: () -> Unit,
    onCycleBomb: () -> Unit,
    onDeployFlares: (() -> Unit)?,
    onBlockedSafeTap: () -> Unit,
    onFireChanged: (Boolean) -> Unit,
    onDropChanged: (Boolean) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showArmPrompt) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(AeroPalette.Surface0.copy(alpha = 0.90f))
                    .border(1.dp, hc.caution, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("TAP SAFE TO ARM", style = AeroType.TelemetrySmall, color = hc.caution)
            }
        }

        // Safety Gate row: Flares (Air), Bomb Selector + ARM/SAFE toggle
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!isSurface && onDeployFlares != null) {
                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (snap.flaresActive) AeroPalette.CautionAmber.copy(alpha = 0.35f) else hc.scrim)
                        .border(1.dp, if (snap.flaresActive || snap.threat.anyLocking) AeroPalette.CautionAmber else AeroPalette.OutlineStrong, RoundedCornerShape(6.dp))
                        .clickable(onClick = onDeployFlares)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (snap.flareCount >= 99) "FLR ∞" else "FLR ${snap.flareCount}",
                        style = AeroType.LabelCaps,
                        color = AeroPalette.CautionAmber
                    )
                }
            }
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(hc.scrim)
                    .border(1.dp, AeroPalette.OutlineStrong, RoundedCornerShape(6.dp))
                    .clickable(onClick = onCycleBomb)
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(snap.bombType.code, style = AeroType.LabelCaps, color = hc.objective)
            }
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        when {
                            snap.weaponsArmed -> AeroPalette.CriticalFill
                            highlightArm -> AeroPalette.CautionAmber.copy(alpha = 0.25f)
                            else -> AeroPalette.Surface2
                        }
                    )
                    .border(
                        width = if (highlightArm || snap.weaponsArmed) 2.dp else 1.5.dp,
                        color = when {
                            snap.weaponsArmed -> hc.hostile
                            highlightArm -> hc.caution
                            else -> hc.nominal
                        },
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable(onClick = onToggleArm)
                    .padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (snap.weaponsArmed) "ARMED" else "SAFE",
                    style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold),
                    color = when {
                        snap.weaponsArmed -> Color.White
                        highlightArm -> hc.caution
                        else -> hc.nominal
                    }
                )
            }
        }

        // Tactile Momentary Triggers (well separated, cancellation-safe!)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HoldTriggerButton(
                label = if (isSurface) "SHELL" else "DROP",
                sub = if (snap.bombs >= 99) "∞" else "${snap.bombs}",
                activeColor = hc.objective,
                enabled = snap.weaponsArmed && (snap.bombs > 0),
                isSafeBlocked = !snap.weaponsArmed,
                sizeDp = 58.dp,
                onBlockedSafeTap = onBlockedSafeTap,
                onPressChanged = onDropChanged
            )
            HoldTriggerButton(
                label = "FIRE",
                sub = if (snap.gunOverheated) "HOT" else "${(snap.gunHeat * 100).roundToInt()}%",
                activeColor = hc.hostile,
                enabled = snap.weaponsArmed && !snap.gunOverheated && (snap.ammo > 0),
                isSafeBlocked = !snap.weaponsArmed,
                sizeDp = 64.dp,
                onBlockedSafeTap = onBlockedSafeTap,
                onPressChanged = onFireChanged
            )
        }
    }
}

@Composable
private fun HoldTriggerButton(
    label: String,
    sub: String,
    activeColor: Color,
    enabled: Boolean,
    isSafeBlocked: Boolean,
    sizeDp: Dp,
    onBlockedSafeTap: () -> Unit,
    onPressChanged: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val latestEnabled by rememberUpdatedState(enabled)
    val latestSafeBlocked by rememberUpdatedState(isSafeBlocked)
    val latestOnBlocked by rememberUpdatedState(onBlockedSafeTap)
    val latestOnPress by rememberUpdatedState(onPressChanged)

    val borderCol = if (!enabled) AeroPalette.OutlineHairline else activeColor
    val bgCol = when {
        !enabled -> AeroPalette.Surface0.copy(alpha = 0.45f)
        pressed -> activeColor.copy(alpha = 0.44f)
        else -> AeroPalette.HudScrim
    }

    // Release firing automatically whenever button disables (e.g. gun overheat or SAFE toggled mid-hold)
    LaunchedEffect(enabled) {
        if (!enabled && pressed) {
            pressed = false
            latestOnPress(false)
        }
    }

    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(bgCol)
            .border(2.dp, borderCol, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    try {
                        awaitFirstDown(requireUnconsumed = false)
                        if (latestEnabled) {
                            pressed = true
                            latestOnPress(true)
                        } else if (latestSafeBlocked) {
                            latestOnBlocked()
                        }
                        do {
                            val ev = awaitPointerEvent()
                        } while (ev.changes.any { it.pressed })
                    } finally {
                        if (pressed) {
                            pressed = false
                            latestOnPress(false)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                label,
                style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold),
                color = if (enabled) AeroPalette.OnSurfacePrimary else AeroPalette.OnSurfaceMuted
            )
            Text(
                sub,
                style = AeroType.TelemetrySmall,
                color = if (enabled) activeColor else AeroPalette.OnSurfaceMuted
            )
        }
    }
}

/**
 * Zero-slop virtual joystick using immediate pointer tracking (no drag slop delay!)
 * and automatic reset on restart/retry via resetKey.
 */
@Composable
private fun VirtualJoystick(
    resetKey: Int,
    label: String,
    sizeDp: Dp,
    accent: Color,
    scrim: Color,
    onMove: (Float, Float) -> Unit
) {
    var knobX by remember(resetKey) { mutableStateOf(0f) }
    var knobY by remember(resetKey) { mutableStateOf(0f) }
    val latestOnMove by rememberUpdatedState(onMove)

    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(scrim.copy(alpha = 0.56f))
            .border(1.5.dp, accent.copy(alpha = 0.45f), CircleShape)
            .pointerInput(resetKey) {
                val maxR = size.width * 0.40f
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        fun updateFrom(pos: Offset) {
                            var nx = pos.x - cx
                            var ny = pos.y - cy
                            val d = hypot(nx, ny)
                            if (d > maxR && d > 1e-4f) {
                                nx = nx / d * maxR
                                ny = ny / d * maxR
                            }
                            knobX = nx; knobY = ny
                            latestOnMove((nx / maxR).coerceIn(-1f, 1f), (ny / maxR).coerceIn(-1f, 1f))
                        }
                        updateFrom(down.position)
                        val pid = down.id
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ptr = ev.changes.firstOrNull { it.id == pid } ?: break
                            if (!ptr.pressed) break
                            ptr.consume()
                            updateFrom(ptr.position)
                        }
                    } finally {
                        knobX = 0f; knobY = 0f
                        latestOnMove(0f, 0f)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            drawLine(accent.copy(alpha = 0.25f), Offset(c.x - size.width * 0.36f, c.y), Offset(c.x + size.width * 0.36f, c.y), 1.5f)
            drawLine(accent.copy(alpha = 0.25f), Offset(c.x, c.y - size.height * 0.36f), Offset(c.x, c.y + size.height * 0.36f), 1.5f)
            val kc = Offset(c.x + knobX, c.y + knobY)
            drawCircle(AeroPalette.Surface0.copy(alpha = 0.78f), radius = size.width * 0.19f, center = kc)
            drawCircle(accent, radius = size.width * 0.19f, center = kc, style = Stroke(width = 3f))
            drawCircle(accent.copy(alpha = 0.85f), radius = 4f, center = kc)
        }
        Text(
            text = label,
            style = AeroType.TelemetrySmall.copy(fontSize = 10.sp),
            color = AeroPalette.OnSurfaceSecondary,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 7.dp)
        )
    }
}

@Composable
private fun HudPill(scrim: Color, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(scrim)
            .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        content()
    }
}

@Composable
private fun CompactActionChip(label: String, color: Color, scrim: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(scrim)
            .border(1.dp, color.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold), color = color)
    }
}

@Composable
private fun CompactIconChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    code: String?,
    tint: Color,
    scrim: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(scrim)
            .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(icon, contentDescription = code, tint = tint, modifier = Modifier.size(16.dp))
        if (code != null) {
            Text(code, style = AeroType.TelemetrySmall, color = tint)
        }
    }
}

@Composable
private fun TelemetryCell(label: String, value: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(label, style = AeroType.LabelCaps.copy(fontSize = 10.sp), color = AeroPalette.OnSurfaceMuted)
        Text(value, style = AeroType.TelemetrySmall.copy(fontWeight = FontWeight.Bold), color = color)
    }
}

/**
 * Dual-layer stroked vector drawing helper for high glare sky/snow readability.
 */
private fun DrawScope.drawHudLine(start: Offset, end: Offset, color: Color, casing: Color, width: Float = 2.4f) {
    drawLine(casing, start, end, strokeWidth = width + 2.8f, cap = StrokeCap.Round)
    drawLine(color, start, end, strokeWidth = width, cap = StrokeCap.Round)
}

private fun DrawScope.drawEdgeChevron(
    cx: Float,
    cy: Float,
    w: Float,
    h: Float,
    headingDeg: Float,
    targetPos: Vec3,
    dronePos: Vec3,
    color: Color,
    casing: Color,
    dpUnit: Float,
    label: String,
    drawText: (String, Float, Float, Color, Float, Paint.Align) -> Unit
) {
    val bearingRad = atan2(targetPos.x - dronePos.x, -(targetPos.z - dronePos.z))
    val hdgRad = (headingDeg * PI / 180.0).toFloat()
    val rel = bearingRad - hdgRad
    val dirX = sin(rel)
    val dirY = -cos(rel)
    val margin = 58f * dpUnit
    val rx = w * 0.5f - margin
    val ry = h * 0.5f - margin
    val ax = cx + dirX * minOf(rx, ry * 1.6f)
    val ay = (cy + dirY * minOf(ry, rx * 0.85f)).coerceIn(66f * dpUnit, h - 86f * dpUnit)
    val px = ax.coerceIn(margin, w - margin)
    val ang = atan2(dirY, dirX)
    val tip = Offset(px + cos(ang) * 10f * dpUnit, ay + sin(ang) * 10f * dpUnit)
    val left = Offset(px + cos(ang + 2.4f) * 8f * dpUnit, ay + sin(ang + 2.4f) * 8f * dpUnit)
    val right = Offset(px + cos(ang - 2.4f) * 8f * dpUnit, ay + sin(ang - 2.4f) * 8f * dpUnit)
    val tri = Path().apply {
        moveTo(tip.x, tip.y); lineTo(left.x, left.y); lineTo(right.x, right.y); close()
    }
    drawPath(tri, casing, style = Stroke(3.5f * dpUnit))
    drawPath(tri, color)
    drawText(label, px, ay + 18f * dpUnit, color, 10.5f * dpUnit, Paint.Align.CENTER)
}

private fun DrawScope.drawHudVectorLayer(
    snap: RenderSnapshot,
    settings: SimSettings,
    vpMatrix: FloatArray,
    hc: HudColorSet
) {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f
    val cy = h * 0.5f
    val unit = settings.unitSystem
    // Proper density scaling (dp -> px) so HUD is readable on 720p, 1080p, and 1440p phones!
    val d = density.coerceIn(1.0f, 4.0f)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hc.primary.toArgb()
        textSize = 12f * d * settings.hudScale
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val casingPaint = Paint(textPaint).apply {
        color = hc.casing.toArgb()
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * d
    }

    fun drawTextCased(txt: String, x: Float, y: Float, color: Color, sizeDp: Float = 11f, align: Paint.Align = Paint.Align.CENTER) {
        val px = sizeDp * d * settings.hudScale
        textPaint.color = color.toArgb()
        textPaint.textSize = px
        textPaint.textAlign = align
        casingPaint.textSize = px
        casingPaint.textAlign = align
        drawContext.canvas.nativeCanvas.drawText(txt, x, y, casingPaint)
        drawContext.canvas.nativeCanvas.drawText(txt, x, y, textPaint)
    }

    // 1. Center Boresight Crosshair + Hitmarker
    val arm = 9f * d
    val gap = 4.5f * d
    drawHudLine(Offset(cx - arm - gap, cy), Offset(cx - gap, cy), hc.primary, hc.casing, 1.4f * d)
    drawHudLine(Offset(cx + gap, cy), Offset(cx + arm + gap, cy), hc.primary, hc.casing, 1.4f * d)
    drawHudLine(Offset(cx, cy - gap - 6f * d), Offset(cx, cy - gap), hc.primary, hc.casing, 1.4f * d)
    drawCircle(hc.casing, 2.5f * d, Offset(cx, cy))
    drawCircle(hc.primary, 1.4f * d, Offset(cx, cy))

    if (snap.hitMarkerAlpha > 0.05f) {
        val hm = hc.objective.copy(alpha = snap.hitMarkerAlpha)
        val o1 = 6f * d; val o2 = 13f * d
        drawLine(hm, Offset(cx - o2, cy - o2), Offset(cx - o1, cy - o1), 2.5f * d)
        drawLine(hm, Offset(cx + o2, cy - o2), Offset(cx + o1, cy - o1), 2.5f * d)
        drawLine(hm, Offset(cx - o2, cy + o2), Offset(cx - o1, cy + o1), 2.5f * d)
        drawLine(hm, Offset(cx + o2, cy + o2), Offset(cx + o1, cy + o1), 2.5f * d)
    }

    // 2. Artificial Horizon & Pitch Ladder (standard & full HUD)
    if (settings.hudDensity != HudDensity.MINIMAL) {
        val rollRad = (-snap.rollDeg * PI / 180.0).toFloat()
        val pxPerDeg = h * 0.0085f
        val dirX = cos(rollRad); val dirY = sin(rollRad)
        val nX = -sin(rollRad); val nY = cos(rollRad)

        for (deg in listOf(-20, -10, 0, 10, 20)) {
            val offsetDist = (snap.pitchDeg - deg) * pxPerDeg
            val cPt = Offset(cx + nX * offsetDist, cy + nY * offsetDist)
            if (cPt.y < h * 0.22f || cPt.y > h * 0.78f) continue
            val halfLen = (if (deg == 0) 56f else 30f) * d
            val innerGap = (if (deg == 0) 20f else 13f) * d
            val col = if (deg == 0) hc.primary.copy(alpha = 0.85f) else hc.primary.copy(alpha = 0.50f)
            drawHudLine(
                Offset(cPt.x - dirX * halfLen, cPt.y - dirY * halfLen),
                Offset(cPt.x - dirX * innerGap, cPt.y - dirY * innerGap), col, hc.casing, (if (deg == 0) 1.6f else 1.1f) * d
            )
            drawHudLine(
                Offset(cPt.x + dirX * innerGap, cPt.y + dirY * innerGap),
                Offset(cPt.x + dirX * halfLen, cPt.y + dirY * halfLen), col, hc.casing, (if (deg == 0) 1.6f else 1.1f) * d
            )
            if (deg != 0) {
                drawTextCased("$deg", cPt.x + dirX * (halfLen + 11f * d), cPt.y + dirY * (halfLen + 11f * d) + 3.5f * d, col, 9.5f)
            }
        }
    }

    // 3. Top Heading Compass Tape (dp-scaled)
    val tapeW = 190f * d
    val tapeH = 26f * d
    val tapeTop = 7f * d
    val tapeY = tapeTop + tapeH - 3f * d
    drawRoundRect(hc.scrim, Offset(cx - tapeW * 0.5f, tapeTop), Size(tapeW, tapeH))
    val hdg = snap.headingDeg
    val pxPerHdg = tapeW / 90f
    val startH = ((hdg - 45f) / 10f).toInt() * 10
    for (degMark in startH..(startH + 100) step 10) {
        val diff = ((degMark - hdg + 540f) % 360f) - 180f
        if (kotlin.math.abs(diff) > 43f) continue
        val tx = cx + diff * pxPerHdg
        val normDeg = ((degMark % 360) + 360) % 360
        drawLine(hc.primary.copy(alpha = 0.7f), Offset(tx, tapeY), Offset(tx, tapeY - (if (normDeg % 30 == 0) 6f else 3.5f) * d), 1.3f * d)
        if (normDeg % 30 == 0) {
            val lbl = when (normDeg) {
                0 -> "N"; 90 -> "E"; 180 -> "S"; 270 -> "W"
                else -> String.format(java.util.Locale.US, "%03d", normDeg)
            }
            drawTextCased(lbl, tx, tapeY - 8f * d, hc.secondary, 10f)
        }
    }
    drawTextCased(String.format(java.util.Locale.US, "%03d°", hdg.roundToInt() % 360), cx, tapeTop + tapeH + 12f * d, hc.primary, 11.5f)
    drawHudLine(Offset(cx, tapeY + 1f * d), Offset(cx, tapeY + 4f * d), hc.primary, hc.casing, 1.4f * d)

    // 4. Left Speed & Right Altitude AGL Readout Tapes (dp-scaled, clear of pitch ladder)
    val tapeOffset = 104f * d
    val boxW = 54f * d
    val boxH = 26f * d
    val spdText = UnitFormatter.formatSpeed(snap.speedMs, unit).trim()
    val altText = UnitFormatter.formatAlt(snap.aglM, unit).trim()
    drawRoundRect(hc.scrim, Offset(cx - tapeOffset - boxW, cy - boxH * 0.5f), Size(boxW, boxH))
    drawTextCased(spdText, cx - tapeOffset - boxW * 0.5f, cy + 4f * d, hc.secondary, 13f)
    drawTextCased("SPD ${unit.speedUnit}", cx - tapeOffset - boxW * 0.5f, cy - boxH * 0.5f - 4f * d, hc.primary, 9.5f)

    drawRoundRect(hc.scrim, Offset(cx + tapeOffset, cy - boxH * 0.5f), Size(boxW, boxH))
    drawTextCased(altText, cx + tapeOffset + boxW * 0.5f, cy + 4f * d, hc.secondary, 13f)
    drawTextCased("AGL ${unit.altUnit}", cx + tapeOffset + boxW * 0.5f, cy - boxH * 0.5f - 4f * d, hc.primary, 9.5f)

    // 5. Wind-Compensated CCIP Bomb/Mortar Impact Reticle & World-Scaled Blast Ring
    if (snap.ccip.valid && (snap.weaponsArmed || settings.hudDensity == HudDensity.FULL)) {
        val sp = Mat4.projectToScreen(vpMatrix, snap.ccip.impactPos)
        if (sp != null) {
            val ix = sp.first * w
            val iy = sp.second * h
            if (ix in 16f..(w - 16f) && iy in 16f..(h - 16f)) {
                val cCol = if (snap.weaponsArmed) hc.objective else hc.primary.copy(alpha = 0.55f)
                val edgeWorld = snap.ccip.impactPos + Vec3(snap.ccip.blastRadiusM, 0f, 0f)
                val edgeSp = Mat4.projectToScreen(vpMatrix, edgeWorld)
                val blastPx = if (edgeSp != null) (hypot((edgeSp.first - sp.first) * w, (edgeSp.second - sp.second) * h)).coerceIn(12f * d, 56f * d) else 18f * d
                drawLine(
                    color = cCol.copy(alpha = 0.60f),
                    start = Offset(cx, cy + 8f * d),
                    end = Offset(ix, iy),
                    strokeWidth = 1.2f * d,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * d, 5f * d))
                )
                drawCircle(hc.casing, blastPx, Offset(ix, iy), style = Stroke(2.8f * d))
                drawCircle(cCol, blastPx, Offset(ix, iy), style = Stroke(1.4f * d))
                drawHudLine(Offset(ix - 6f * d, iy), Offset(ix + 6f * d, iy), cCol, hc.casing, 1.3f * d)
                drawHudLine(Offset(ix, iy - 6f * d), Offset(ix, iy + 6f * d), cCol, hc.casing, 1.3f * d)
                drawTextCased(String.format(java.util.Locale.US, "CCIP %.1fs", snap.ccip.timeToImpactSec), ix, iy + blastPx + 11f * d, cCol, 9.5f)
            }
        }
    }

    // 6. Next Flight Gate Waypoint Marker & Off-Screen Guidance Arrow
    val nextGate = if (snap.nextGateIndex >= 0) snap.gates.firstOrNull { it.index == snap.nextGateIndex } else null
    if (nextGate != null) {
        val gDist = (nextGate.pos - snap.dronePos).length()
        val gSp = Mat4.projectToScreen(vpMatrix, nextGate.pos)
        if (gSp != null && gSp.first in 0.04f..0.96f && gSp.second in 0.06f..0.92f) {
            val gx = gSp.first * w
            val gy = gSp.second * h
            val r = 13f * d
            val path = Path().apply {
                moveTo(gx, gy - r); lineTo(gx + r, gy); lineTo(gx, gy + r); lineTo(gx - r, gy); close()
            }
            drawPath(path, hc.casing, style = Stroke(2.8f * d))
            drawPath(path, hc.nominal, style = Stroke(1.6f * d))
            drawTextCased("GATE ${nextGate.index + 1} · ${gDist.roundToInt()}m", gx, gy - r - 4f * d, hc.nominal, 10f)
        } else {
            drawEdgeChevron(cx, cy, w, h, snap.headingDeg, nextGate.pos, snap.dronePos, hc.nominal, hc.casing, d, "G${nextGate.index + 1} ${gDist.roundToInt()}m", ::drawTextCased)
        }
    }

    // 7. Projected Target Lock Brackets, Enemy HP Bars & Off-Screen Objective Arrow
    var nearestEnemyDist = Float.MAX_VALUE
    var nearestEnemyPos: Vec3? = null
    for (u in snap.units) {
        val dist = (u.pos - snap.dronePos).length()
        val isEnemy = u.faction == Faction.ENEMY
        if (isEnemy && dist < nearestEnemyDist) {
            nearestEnemyDist = dist
            nearestEnemyPos = u.pos
        }
        val sp = Mat4.projectToScreen(vpMatrix, u.pos + Vec3(0f, u.type.hitCenterY, 0f)) ?: continue
        val ux = sp.first * w
        val uy = sp.second * h
        if (ux < 12f * d || ux > w - 12f * d || uy < 16f * d || uy > h - 16f * d) continue
        if (dist > 1050f) continue

        val isLocked = u.id == snap.lockedTargetId
        val col = when {
            !isEnemy -> hc.friendly
            isLocked || u.isLocking || u.isEngaging -> hc.hostile
            else -> hc.objective
        }
        val sz = (14f - dist * 0.009f).coerceIn(7f, 15f) * d
        if (isEnemy) {
            val path = Path().apply {
                moveTo(ux, uy - sz); lineTo(ux + sz, uy); lineTo(ux, uy + sz); lineTo(ux - sz, uy); close()
            }
            drawPath(path, hc.casing, style = Stroke(2.6f * d))
            drawPath(path, col, style = Stroke((if (isLocked) 2.1f else 1.4f) * d))
            if (isLocked) {
                // Corner lock ticks
                val cSz = sz + 4f * d
                drawHudLine(Offset(ux - cSz, uy - cSz), Offset(ux - cSz + 5f * d, uy - cSz), col, hc.casing, 1.4f * d)
                drawHudLine(Offset(ux + cSz, uy - cSz), Offset(ux + cSz - 5f * d, uy - cSz), col, hc.casing, 1.4f * d)
                drawHudLine(Offset(ux - cSz, uy + cSz), Offset(ux - cSz + 5f * d, uy + cSz), col, hc.casing, 1.4f * d)
                drawHudLine(Offset(ux + cSz, uy + cSz), Offset(ux + cSz - 5f * d, uy + cSz), col, hc.casing, 1.4f * d)
            }
            // Enemy Health Bar on locked or damaged targets
            if (isLocked || u.hpRatio < 0.99f) {
                val barW = 28f * d
                val barH = 3.5f * d
                val bx = ux - barW * 0.5f
                val by = uy + sz + 4f * d
                drawRect(hc.scrim, Offset(bx - 1f, by - 1f), Size(barW + 2f, barH + 2f))
                drawRect(col, Offset(bx, by), Size(barW * u.hpRatio, barH))
            }
            val labelTxt = if (isLocked) "${u.type.label} ${dist.roundToInt()}m" else "${dist.roundToInt()}m"
            drawTextCased(labelTxt, ux, uy - sz - 4f * d, col, 9.5f)
        } else {
            drawCircle(hc.casing, sz * 0.8f, Offset(ux, uy), style = Stroke(2.6f * d))
            drawCircle(col, sz * 0.8f, Offset(ux, uy), style = Stroke(1.3f * d))
            drawTextCased("FR ${dist.roundToInt()}m", ux, uy - sz - 4f * d, col, 9.5f)
        }
    }

    // Gimbal Lead Pipper for locked enemy target (shows exact auto-aim gun solution!)
    val leadWorld = snap.lockedLeadPos
    if (leadWorld != null && snap.lockedTargetId >= 0) {
        val lp = Mat4.projectToScreen(vpMatrix, leadWorld)
        if (lp != null && lp.first in 0.04f..0.96f && lp.second in 0.04f..0.96f) {
            val lx = lp.first * w
            val ly = lp.second * h
            drawLine(hc.hostile.copy(alpha = 0.55f), Offset(cx, cy), Offset(lx, ly), 1.0f * d)
            drawCircle(hc.casing, 6.5f * d, Offset(lx, ly), style = Stroke(2.4f * d))
            drawCircle(hc.hostile, 6.5f * d, Offset(lx, ly), style = Stroke(1.3f * d))
            drawCircle(hc.hostile, 1.8f * d, Offset(lx, ly))
        }
    } else if (nextGate == null && nearestEnemyPos != null) {
        val nSp = Mat4.projectToScreen(vpMatrix, nearestEnemyPos)
        if (nSp == null || nSp.first !in 0.05f..0.95f || nSp.second !in 0.06f..0.92f) {
            drawEdgeChevron(cx, cy, w, h, snap.headingDeg, nearestEnemyPos, snap.dronePos, hc.objective, hc.casing, d, "TGT ${nearestEnemyDist.roundToInt()}m", ::drawTextCased)
        }
    }

    // 8. Top-Left Tactical Radar Scope (dp-scaled to ~88dp diameter!)
    val rRad = 42f * d
    val rCx = rRad + 12f * d
    val rCy = rRad + 8f * d
    drawCircle(hc.scrim, rRad, Offset(rCx, rCy))
    drawCircle(hc.primary.copy(alpha = 0.55f), rRad, Offset(rCx, rCy), style = Stroke(1.2f * d))
    drawCircle(hc.primary.copy(alpha = 0.25f), rRad * 0.5f, Offset(rCx, rCy), style = Stroke(0.8f * d))
    drawLine(hc.primary.copy(alpha = 0.35f), Offset(rCx, rCy), Offset(rCx - rRad * 0.48f, rCy - rRad * 0.78f), 0.9f * d)
    drawLine(hc.primary.copy(alpha = 0.35f), Offset(rCx, rCy), Offset(rCx + rRad * 0.48f, rCy - rRad * 0.78f), 0.9f * d)

    val yawRad = (snap.headingDeg * PI / 180.0).toFloat()
    val cosY = cos(yawRad); val sinY = sin(yawRad)
    val radarRange = 500f

    // Draw unpassed flight gates on radar (green diamonds!)
    for (g in snap.gates) {
        if (g.passed) continue
        val dx = g.pos.x - snap.dronePos.x
        val dz = g.pos.z - snap.dronePos.z
        val rx = (dx * cosY + dz * sinY) / radarRange * rRad
        val ry = (-dx * sinY + dz * cosY) / radarRange * rRad
        val distP = hypot(rx, ry)
        val sc = if (distP > rRad - 4f * d) (rRad - 4f * d) / distP else 1f
        val px = rCx + rx * sc
        val py = rCy + ry * sc
        val gCol = if (g.index == snap.nextGateIndex) hc.nominal else hc.nominal.copy(alpha = 0.45f)
        val gsz = (if (g.index == snap.nextGateIndex) 4.5f else 2.8f) * d
        val gp = Path().apply {
            moveTo(px, py - gsz); lineTo(px + gsz, py); lineTo(px, py + gsz); lineTo(px - gsz, py); close()
        }
        drawPath(gp, gCol)
    }

    for (u in snap.units) {
        val dx = u.pos.x - snap.dronePos.x
        val dz = u.pos.z - snap.dronePos.z
        val rx = (dx * cosY + dz * sinY) / radarRange * rRad
        val ry = (-dx * sinY + dz * cosY) / radarRange * rRad
        val distP = hypot(rx, ry)
        val sc = if (distP > rRad - 4f * d) (rRad - 4f * d) / distP else 1f
        val px = rCx + rx * sc
        val py = rCy + ry * sc
        val col = if (u.faction == Faction.ENEMY) (if (u.id == snap.lockedTargetId || u.isLocking || u.isEngaging) hc.hostile else hc.objective) else hc.friendly
        if (u.faction == Faction.ENEMY) {
            val s = 2.6f * d
            drawRect(col, Offset(px - s, py - s), Size(s * 2f, s * 2f))
        } else {
            drawCircle(col, 2.5f * d, Offset(px, py))
        }
    }
    // Ownship triangle marker
    val own = Path().apply {
        moveTo(rCx, rCy - 4f * d); lineTo(rCx + 3.2f * d, rCy + 3.2f * d); lineTo(rCx - 3.2f * d, rCy + 3.2f * d); close()
    }
    drawPath(own, hc.secondary)
}
