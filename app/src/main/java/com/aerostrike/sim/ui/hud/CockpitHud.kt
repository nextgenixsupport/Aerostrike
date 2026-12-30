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
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.aerostrike.sim.core.settings.SimSettings
import com.aerostrike.sim.core.settings.StickMode
import com.aerostrike.sim.core.settings.UnitFormatter
import com.aerostrike.sim.core.settings.UnitSystem
import com.aerostrike.sim.ui.theme.AeroPalette
import com.aerostrike.sim.ui.theme.AeroType
import com.aerostrike.sim.ui.theme.HudColorSet
import com.aerostrike.sim.ui.theme.LocalHudColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full-screen tactical cockpit HUD built around MIL-STD-1472H human-engineering specs:
 *  - Dual-layer stroked symbology (dark casing behind crisp primary lines) for legibility over sky/snow
 *  - Tabular monospace readouts to eliminate horizontal jitter
 *  - Warning flash border ONLY (never flashing readable text!) with flash-suppression toggle
 *  - Redundant shape+color coding (hostile diamond, friendly circle, objective hexagon)
 *  - Ergonomic Mode 1/2/3 dual virtual sticks & separated SAFE/ARM weapon gate
 */
@Composable
fun CockpitHud(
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
    onQuickSandbox: (() -> Unit)? = null
) {
    val hc = LocalHudColors.current
    val haptic = LocalHapticFeedback.current

    var leftX by remember { mutableStateOf(0f) }
    var leftY by remember { mutableStateOf(0f) }
    var rightX by remember { mutableStateOf(0f) }
    var rightY by remember { mutableStateOf(0f) }
    var firing by remember { mutableStateOf(false) }
    var dropping by remember { mutableStateOf(false) }

    fun pushInput() {
        val (thr, yaw, pitch, roll) = when (settings.stickMode) {
            StickMode.MODE_2 -> listOf(0.5f - leftY * 0.5f, leftX, rightY, rightX)
            StickMode.MODE_1 -> listOf(0.5f - rightY * 0.5f, leftX, leftY, rightX)
            StickMode.MODE_3 -> listOf(0.5f - rightY * 0.5f, rightX, leftY, leftX)
        }
        val useGyro = settings.inputScheme != InputScheme.VIRTUAL_STICKS
        val finalPitch = if (useGyro) gyroPitch else pitch
        val finalRoll = if (useGyro) gyroRoll else roll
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
        // 1. Vector Symbology Layer (horizon, pitch ladder, compass, CCIP, target brackets, radar)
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
            // Left: Radar scope space + compact mission/mode chip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Spacer(modifier = Modifier.width(86.dp)) // Reserve room for drawn tactical radar scope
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
                            text = " SCORE ${snap.score}",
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

            // Center alert banner (below compass tape)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(34.dp))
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
                            .padding(horizontal = 12.dp, vertical = 4.dp)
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
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

        // 3. Telemetry Status Strip (Bottom Center — Battery, Health, Ammo, Bomb, Wind)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(hc.scrim)
                .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TelemetryCell("BAT", "${snap.batteryPct.roundToInt()}%", when {
                snap.batteryPct < 20f -> hc.hostile
                snap.batteryPct < 35f -> hc.caution
                else -> hc.nominal
            })
            TelemetryCell("HULL", "${snap.healthPct.roundToInt()}%", when {
                snap.healthPct < 35f -> hc.hostile
                snap.healthPct < 65f -> hc.caution
                else -> hc.nominal
            })
            TelemetryCell("GUN", if (snap.ammo >= 999) "INF" else "${snap.ammo}", if (snap.gunOverheated) hc.hostile else hc.secondary)
            TelemetryCell(snap.bombType.code, if (snap.bombs >= 99) "INF" else "${snap.bombs}", hc.objective)
            when (snap.airframe.category) {
                com.aerostrike.sim.core.settings.PlatformCategory.VTOL ->
                    TelemetryCell("TILT", "${snap.nacelleTiltDeg.roundToInt()}°", hc.primary)
                com.aerostrike.sim.core.settings.PlatformCategory.FIXED_WING ->
                    TelemetryCell("AOA", "${snap.aoaDeg.roundToInt()}°", if (snap.stalling) hc.hostile else hc.primary)
                com.aerostrike.sim.core.settings.PlatformCategory.NAVAL_USV,
                com.aerostrike.sim.core.settings.PlatformCategory.LAND_UGV ->
                    TelemetryCell("TUR", "${((-snap.turretYawOffsetRad * 57.3f).roundToInt())}°", hc.primary)
                else -> {}
            }
            if (settings.hudDensity != HudDensity.MINIMAL) {
                val wSpd = snap.windAtDrone.length()
                TelemetryCell("WND", UnitFormatter.formatSpeed(wSpd, settings.unitSystem).trim(), if (wSpd > 11f) hc.caution else hc.secondary)
            }
        }

        // 4. Lower Controls: Virtual Dual Sticks + Separated Weapon Action Cluster
        val flipped = settings.leftHandActionFlip
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            // Left control zone
            if (flipped) {
                WeaponActionCluster(
                    snap = snap,
                    hc = hc,
                    onToggleArm = {
                        if (settings.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleArm()
                    },
                    onCycleBomb = onCycleBomb,
                    onFireChanged = { firing = it; pushInput() },
                    onDropChanged = { dropping = it; pushInput() }
                )
            } else {
                VirtualJoystick(
                    label = if (settings.stickMode == StickMode.MODE_2) "THR / YAW" else if (settings.stickMode == StickMode.MODE_1) "PIT / YAW" else "PIT / ROL",
                    sizeDp = 128.dp,
                    accent = hc.primary,
                    scrim = hc.scrim,
                    onMove = { x, y -> leftX = x; leftY = y; pushInput() }
                )
            }

            // Right control zone (Right Stick + Action Cluster side-by-side ergonomically separated)
            if (flipped) {
                VirtualJoystick(
                    label = "STICK",
                    sizeDp = 128.dp,
                    accent = hc.primary,
                    scrim = hc.scrim,
                    onMove = { x, y -> rightX = x; rightY = y; pushInput() }
                )
            } else {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    WeaponActionCluster(
                        snap = snap,
                        hc = hc,
                        onToggleArm = {
                            if (settings.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleArm()
                        },
                        onCycleBomb = onCycleBomb,
                        onFireChanged = { firing = it; pushInput() },
                        onDropChanged = { dropping = it; pushInput() }
                    )
                    if (settings.inputScheme != InputScheme.DUAL_GYRO) {
                        VirtualJoystick(
                            label = if (settings.stickMode == StickMode.MODE_2) "PIT / ROL" else if (settings.stickMode == StickMode.MODE_1) "THR / ROL" else "THR / YAW",
                            sizeDp = 128.dp,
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
    onToggleArm: () -> Unit,
    onCycleBomb: () -> Unit,
    onFireChanged: (Boolean) -> Unit,
    onDropChanged: (Boolean) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Safety Gate row: ARM/SAFE + Bomb Selector
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .height(42.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(hc.scrim)
                    .border(1.dp, AeroPalette.OutlineStrong, RoundedCornerShape(6.dp))
                    .clickable(onClick = onCycleBomb)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(snap.bombType.code, style = AeroType.LabelCaps, color = hc.objective)
            }
            Box(
                modifier = Modifier
                    .height(42.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (snap.weaponsArmed) AeroPalette.CriticalFill else AeroPalette.Surface2)
                    .border(1.5.dp, if (snap.weaponsArmed) hc.hostile else hc.nominal, RoundedCornerShape(6.dp))
                    .clickable(onClick = onToggleArm)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (snap.weaponsArmed) "ARMED" else "SAFE",
                    style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold),
                    color = if (snap.weaponsArmed) Color.White else hc.nominal
                )
            }
        }

        // Tactile Momentary Triggers (well separated >= 12dp)
        val isSurface = snap.airframe.category == com.aerostrike.sim.core.settings.PlatformCategory.NAVAL_USV ||
            snap.airframe.category == com.aerostrike.sim.core.settings.PlatformCategory.LAND_UGV
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HoldTriggerButton(
                label = if (isSurface) "SHELL" else "DROP",
                sub = if (snap.bombs >= 99) "∞" else "${snap.bombs}",
                activeColor = hc.objective,
                enabled = snap.weaponsArmed && (snap.bombs > 0),
                sizeDp = 62.dp,
                onPressChanged = onDropChanged
            )
            HoldTriggerButton(
                label = "FIRE",
                sub = "${(snap.gunHeat * 100).roundToInt()}%",
                activeColor = hc.hostile,
                enabled = snap.weaponsArmed && !snap.gunOverheated && (snap.ammo > 0),
                sizeDp = 68.dp,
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
    sizeDp: Dp,
    onPressChanged: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val borderCol = if (!enabled) AeroPalette.OutlineHairline else activeColor
    val bgCol = when {
        !enabled -> AeroPalette.Surface0.copy(alpha = 0.45f)
        pressed -> activeColor.copy(alpha = 0.42f)
        else -> AeroPalette.HudScrim
    }
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(bgCol)
            .border(2.dp, borderCol, CircleShape)
            .pointerInput(enabled) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    if (enabled) {
                        pressed = true
                        onPressChanged(true)
                    }
                    do {
                        val ev = awaitPointerEvent()
                    } while (ev.changes.any { it.pressed })
                    pressed = false
                    onPressChanged(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold), color = if (enabled) AeroPalette.OnSurfacePrimary else AeroPalette.OnSurfaceMuted)
            Text(sub, style = AeroType.TelemetrySmall, color = if (enabled) activeColor else AeroPalette.OnSurfaceMuted)
        }
    }
}

@Composable
private fun VirtualJoystick(
    label: String,
    sizeDp: Dp,
    accent: Color,
    scrim: Color,
    onMove: (Float, Float) -> Unit
) {
    var knobX by remember { mutableStateOf(0f) }
    var knobY by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(scrim.copy(alpha = 0.56f))
            .border(1.5.dp, accent.copy(alpha = 0.45f), CircleShape)
            .pointerInput(Unit) {
                val maxR = size.width * 0.40f
                detectDragGestures(
                    onDragEnd = {
                        knobX = 0f; knobY = 0f; onMove(0f, 0f)
                    },
                    onDragCancel = {
                        knobX = 0f; knobY = 0f; onMove(0f, 0f)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        var nx = knobX + dragAmount.x
                        var ny = knobY + dragAmount.y
                        val dist = hypot(nx, ny)
                        if (dist > maxR) {
                            nx = nx / dist * maxR
                            ny = ny / dist * maxR
                        }
                        knobX = nx; knobY = ny
                        onMove((nx / maxR).coerceIn(-1f, 1f), (ny / maxR).coerceIn(-1f, 1f))
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            // Crosshair guide lines
            drawLine(accent.copy(alpha = 0.25f), Offset(c.x - size.width * 0.36f, c.y), Offset(c.x + size.width * 0.36f, c.y), 1.5f)
            drawLine(accent.copy(alpha = 0.25f), Offset(c.x, c.y - size.height * 0.36f), Offset(c.x, c.y + size.height * 0.36f), 1.5f)
            // Thumb puck
            val kc = Offset(c.x + knobX, c.y + knobY)
            drawCircle(AeroPalette.Surface0.copy(alpha = 0.78f), radius = size.width * 0.19f, center = kc)
            drawCircle(accent, radius = size.width * 0.19f, center = kc, style = Stroke(width = 3f))
            drawCircle(accent.copy(alpha = 0.85f), radius = 4f, center = kc)
        }
        Text(
            text = label,
            style = AeroType.TelemetrySmall.copy(fontSize = 9.5.sp),
            color = AeroPalette.OnSurfaceSecondary,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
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
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        content()
    }
}

@Composable
private fun CompactActionChip(label: String, color: Color, scrim: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(scrim)
            .border(1.dp, color.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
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
            .height(36.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(scrim)
            .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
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
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label, style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceMuted)
        Text(value, style = AeroType.Telemetry, color = color)
    }
}

/**
 * Dual-layer stroked vector drawing helper for high glare sky/snow readability.
 */
private fun DrawScope.drawHudLine(start: Offset, end: Offset, color: Color, casing: Color, width: Float = 2.4f) {
    drawLine(casing, start, end, strokeWidth = width + 3.0f, cap = StrokeCap.Round)
    drawLine(color, start, end, strokeWidth = width, cap = StrokeCap.Round)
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

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hc.primary.toArgb()
        textSize = 26f * settings.hudScale
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val casingPaint = Paint(textPaint).apply {
        color = hc.casing.toArgb()
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }

    fun drawTextCased(txt: String, x: Float, y: Float, color: Color, sizePx: Float = 24f, align: Paint.Align = Paint.Align.CENTER) {
        textPaint.color = color.toArgb()
        textPaint.textSize = sizePx
        textPaint.textAlign = align
        casingPaint.textSize = sizePx
        casingPaint.textAlign = align
        drawContext.canvas.nativeCanvas.drawText(txt, x, y, casingPaint)
        drawContext.canvas.nativeCanvas.drawText(txt, x, y, textPaint)
    }

    // 1. Center Gun Boresight Crosshair + Hitmarker
    val arm = 16f
    val gap = 7f
    drawHudLine(Offset(cx - arm - gap, cy), Offset(cx - gap, cy), hc.primary, hc.casing, 2.2f)
    drawHudLine(Offset(cx + gap, cy), Offset(cx + arm + gap, cy), hc.primary, hc.casing, 2.2f)
    drawHudLine(Offset(cx, cy - gap - 10f), Offset(cx, cy - gap), hc.primary, hc.casing, 2.2f)
    drawCircle(hc.casing, 3.8f, Offset(cx, cy))
    drawCircle(hc.primary, 2.2f, Offset(cx, cy))

    if (snap.hitMarkerAlpha > 0.05f) {
        val hm = hc.objective.copy(alpha = snap.hitMarkerAlpha)
        val o1 = 10f; val o2 = 22f
        drawLine(hm, Offset(cx - o2, cy - o2), Offset(cx - o1, cy - o1), 4f)
        drawLine(hm, Offset(cx + o2, cy - o2), Offset(cx + o1, cy - o1), 4f)
        drawLine(hm, Offset(cx - o2, cy + o2), Offset(cx - o1, cy + o1), 4f)
        drawLine(hm, Offset(cx + o2, cy + o2), Offset(cx + o1, cy + o1), 4f)
    }

    // 2. Artificial Horizon & Pitch Ladder (standard & full HUD)
    if (settings.hudDensity != HudDensity.MINIMAL) {
        val rollRad = (-snap.rollDeg * PI / 180.0).toFloat()
        val pxPerDeg = h * 0.0082f
        val dirX = cos(rollRad); val dirY = sin(rollRad)
        val nX = -sin(rollRad); val nY = cos(rollRad)

        for (deg in listOf(-20, -10, 0, 10, 20)) {
            val offsetDist = (snap.pitchDeg - deg) * pxPerDeg
            val cPt = Offset(cx + nX * offsetDist, cy + nY * offsetDist)
            if (cPt.y < h * 0.16f || cPt.y > h * 0.80f) continue
            val halfLen = if (deg == 0) 92f else 48f
            val innerGap = if (deg == 0) 34f else 22f
            val col = if (deg == 0) hc.primary.copy(alpha = 0.85f) else hc.primary.copy(alpha = 0.55f)
            drawHudLine(
                Offset(cPt.x - dirX * halfLen, cPt.y - dirY * halfLen),
                Offset(cPt.x - dirX * innerGap, cPt.y - dirY * innerGap), col, hc.casing, if (deg == 0) 2.6f else 1.8f
            )
            drawHudLine(
                Offset(cPt.x + dirX * innerGap, cPt.y + dirY * innerGap),
                Offset(cPt.x + dirX * halfLen, cPt.y + dirY * halfLen), col, hc.casing, if (deg == 0) 2.6f else 1.8f
            )
            if (deg != 0) {
                drawTextCased("$deg", cPt.x + dirX * (halfLen + 18f), cPt.y + dirY * (halfLen + 18f) + 6f, col, 18f)
            }
        }
    }

    // 3. Top Heading Compass Tape
    val tapeW = 290f
    val tapeY = 44f
    drawRoundRect(hc.scrim, Offset(cx - tapeW * 0.5f, 12f), Size(tapeW, 38f))
    val hdg = snap.headingDeg
    val pxPerHdg = tapeW / 90f
    val startH = ((hdg - 45f) / 10f).toInt() * 10
    for (degMark in startH..(startH + 100) step 10) {
        val diff = ((degMark - hdg + 540f) % 360f) - 180f
        if (kotlin.math.abs(diff) > 44f) continue
        val tx = cx + diff * pxPerHdg
        val normDeg = ((degMark % 360) + 360) % 360
        drawLine(hc.primary.copy(alpha = 0.7f), Offset(tx, tapeY), Offset(tx, tapeY - (if (normDeg % 30 == 0) 11f else 6f)), 2f)
        if (normDeg % 30 == 0) {
            val lbl = when (normDeg) {
                0 -> "N"
                90 -> "E"
                180 -> "S"
                270 -> "W"
                else -> String.format(java.util.Locale.US, "%03d", normDeg)
            }
            drawTextCased(lbl, tx, tapeY - 14f, hc.secondary, 19f)
        }
    }
    drawTextCased(String.format(java.util.Locale.US, "%03d°", hdg.roundToInt() % 360), cx, 69f, hc.primary, 22f)
    // Center caret
    drawHudLine(Offset(cx, tapeY + 2f), Offset(cx, tapeY + 10f), hc.primary, hc.casing, 2.5f)

    // 4. Left Speed & Right Altitude AGL Readout Tapes
    val sideY = cy
    val spdText = UnitFormatter.formatSpeed(snap.speedMs, unit).trim()
    val altText = UnitFormatter.formatAlt(snap.aglM, unit).trim()
    drawRoundRect(hc.scrim, Offset(cx - 210f, sideY - 22f), Size(74f, 44f))
    drawTextCased(spdText, cx - 173f, sideY + 6f, hc.secondary, 26f)
    drawTextCased("SPD ${unit.speedUnit}", cx - 173f, sideY - 28f, hc.primary, 16f)

    drawRoundRect(hc.scrim, Offset(cx + 136f, sideY - 22f), Size(74f, 44f))
    drawTextCased(altText, cx + 173f, sideY + 6f, hc.secondary, 26f)
    drawTextCased("AGL ${unit.altUnit}", cx + 173f, sideY - 28f, hc.primary, 16f)

    // 5. Wind-Compensated CCIP Bomb Impact Reticle & Blast Ring Projection
    if (snap.ccip.valid && (snap.weaponsArmed || settings.hudDensity == HudDensity.FULL)) {
        val sp = Mat4.projectToScreen(vpMatrix, snap.ccip.impactPos)
        if (sp != null) {
            val ix = sp.first * w
            val iy = sp.second * h
            if (ix in 20f..(w - 20f) && iy in 20f..(h - 20f)) {
                val cCol = if (snap.weaponsArmed) hc.objective else hc.primary.copy(alpha = 0.55f)
                // Dashed fall line from center boresight to CCIP diamond
                drawLine(
                    color = cCol.copy(alpha = 0.65f),
                    start = Offset(cx, cy + 12f),
                    end = Offset(ix, iy),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                )
                // Outer blast preview ring
                drawCircle(hc.casing, 24f, Offset(ix, iy), style = Stroke(4.5f))
                drawCircle(cCol, 24f, Offset(ix, iy), style = Stroke(2.2f))
                // Inner pipper cross
                drawHudLine(Offset(ix - 9f, iy), Offset(ix + 9f, iy), cCol, hc.casing, 2f)
                drawHudLine(Offset(ix, iy - 9f), Offset(ix, iy + 9f), cCol, hc.casing, 2f)
                drawTextCased(String.format(java.util.Locale.US, "CCIP %.1fs", snap.ccip.timeToImpactSec), ix, iy + 40f, cCol, 17f)
            }
        }
    }

    // 6. Projected Target Lock Brackets (redundant shape + label for color-blind safety!)
    for (u in snap.units) {
        val sp = Mat4.projectToScreen(vpMatrix, u.pos + Vec3(0f, 2f, 0f)) ?: continue
        val ux = sp.first * w
        val uy = sp.second * h
        if (ux < 16f || ux > w - 16f || uy < 16f || uy > h - 16f) continue
        val dist = (u.pos - snap.dronePos).length()
        if (dist > 950f) continue
        val isEnemy = u.faction == Faction.ENEMY
        val col = if (isEnemy) (if (u.isLocking || u.isEngaging) hc.hostile else hc.objective) else hc.friendly
        val sz = (24f - dist * 0.015f).coerceIn(11f, 26f)
        if (isEnemy) {
            // Hostile Diamond shape
            val path = Path().apply {
                moveTo(ux, uy - sz)
                lineTo(ux + sz, uy)
                lineTo(ux, uy + sz)
                lineTo(ux - sz, uy)
                close()
            }
            drawPath(path, hc.casing, style = Stroke(4.5f))
            drawPath(path, col, style = Stroke(2.2f))
        } else {
            // Friendly Circle
            drawCircle(hc.casing, sz * 0.8f, Offset(ux, uy), style = Stroke(4.5f))
            drawCircle(col, sz * 0.8f, Offset(ux, uy), style = Stroke(2.2f))
        }
        drawTextCased("${if (isEnemy) "" else "FR "}${dist.roundToInt()}m", ux, uy - sz - 6f, col, 16f)
    }

    // 7. Compact Top-Left Tactical Radar Scope
    val rCx = 58f + 16f
    val rCy = 58f + 12f
    val rRad = 46f
    drawCircle(hc.scrim, rRad, Offset(rCx, rCy))
    drawCircle(hc.primary.copy(alpha = 0.55f), rRad, Offset(rCx, rCy), style = Stroke(2f))
    drawCircle(hc.primary.copy(alpha = 0.25f), rRad * 0.5f, Offset(rCx, rCy), style = Stroke(1.2f))
    // Forward wedge
    drawLine(hc.primary.copy(alpha = 0.35f), Offset(rCx, rCy), Offset(rCx - 22f, rCy - 36f), 1.4f)
    drawLine(hc.primary.copy(alpha = 0.35f), Offset(rCx, rCy), Offset(rCx + 22f, rCy - 36f), 1.4f)

    val yawRad = (snap.headingDeg * PI / 180.0).toFloat()
    val cosY = cos(yawRad); val sinY = sin(yawRad)
    val radarRange = 460f
    for (u in snap.units) {
        val dx = u.pos.x - snap.dronePos.x
        val dz = u.pos.z - snap.dronePos.z
        // Rotate into player heading-up frame
        val rx = (dx * cosY + dz * sinY) / radarRange * rRad
        val ry = (-dx * sinY + dz * cosY) / radarRange * rRad
        val distP = hypot(rx, ry)
        val scale = if (distP > rRad - 4f) (rRad - 4f) / distP else 1f
        val px = rCx + rx * scale
        val py = rCy + ry * scale
        val col = if (u.faction == Faction.ENEMY) (if (u.isLocking || u.isEngaging) hc.hostile else hc.objective) else hc.friendly
        if (u.faction == Faction.ENEMY) {
            drawRect(col, Offset(px - 3.5f, py - 3.5f), Size(7f, 7f))
        } else {
            drawCircle(col, 3.5f, Offset(px, py))
        }
    }
    // Ownship triangle marker
    val own = Path().apply {
        moveTo(rCx, rCy - 5f)
        lineTo(rCx + 4f, rCy + 4f)
        lineTo(rCx - 4f, rCy + 4f)
        close()
    }
    drawPath(own, hc.secondary)
}
