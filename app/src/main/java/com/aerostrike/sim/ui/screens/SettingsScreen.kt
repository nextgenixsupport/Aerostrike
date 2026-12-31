package com.aerostrike.sim.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aerostrike.sim.core.settings.FlightMode
import com.aerostrike.sim.core.settings.GraphicsPreset
import com.aerostrike.sim.core.settings.HudDensity
import com.aerostrike.sim.core.settings.HudTheme
import com.aerostrike.sim.core.settings.InputScheme
import com.aerostrike.sim.core.settings.SimSettings
import com.aerostrike.sim.core.settings.StickMode
import com.aerostrike.sim.core.settings.UnitSystem
import com.aerostrike.sim.ui.theme.AeroPalette
import com.aerostrike.sim.ui.theme.AeroType
import com.aerostrike.sim.ui.theme.LocalHudColors
import kotlin.math.roundToInt

private enum class SettingsTab(val label: String) {
    FLIGHT("FLIGHT & CONTROLS"),
    GRAPHICS("GRAPHICS"),
    HUD("HUD & ACCESS"),
    AUDIO("AUDIO"),
    SIMULATION("SIMULATION"),
    SYSTEM("DATA & DIAG")
}

/**
 * Industry-standard 6-category Settings Console with instant live-apply,
 * explicit confirmation for destructive resets, and GL diagnostics.
 */
@Composable
fun SettingsScreen(
    settings: SimSettings,
    glRendererString: String,
    fpsMeasured: Float,
    onUpdateSettings: (SimSettings) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Boolean,
    onClearProgress: () -> Unit,
    onBack: () -> Unit
) {
    var tab by remember { mutableStateOf(SettingsTab.FLIGHT) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmClearProgress by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    val hc = LocalHudColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AeroPalette.Surface0.copy(alpha = 0.96f))
            .displayCutoutPadding()
            .padding(20.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(AeroPalette.Surface2)
                        .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(6.dp))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = AeroPalette.OnSurfacePrimary)
                }
                Text("SYSTEM SETTINGS", style = AeroType.Headline, color = AeroPalette.OnSurfacePrimary)
            }
            if (statusMsg != null) {
                Text(statusMsg!!, style = AeroType.TelemetrySmall, color = AeroPalette.NominalGreen)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Left Category Rail (scrollable for compact landscape heights)
            Column(
                modifier = Modifier
                    .width(196.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(AeroPalette.Surface1)
                    .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(8.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (t in SettingsTab.entries) {
                    val sel = t == tab
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) AeroPalette.Surface3 else Color.Transparent)
                            .border(1.dp, if (sel) AeroPalette.PrimaryTeal else Color.Transparent, RoundedCornerShape(6.dp))
                            .clickable { tab = t; statusMsg = null }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = t.label,
                            style = AeroType.LabelCaps.copy(fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium),
                            color = if (sel) hc.primary else AeroPalette.OnSurfaceSecondary
                        )
                    }
                }
            }

            // Right Scrollable Controls Pane
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(AeroPalette.Surface1)
                    .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(8.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (tab) {
                    SettingsTab.FLIGHT -> {
                        SectionTitle("CONTROL LAYOUT")
                        SegmentedRow(
                            "Stick Mode",
                            StickMode.entries.map { it.label },
                            settings.stickMode.ordinal
                        ) { onUpdateSettings(settings.copy(stickMode = StickMode.entries[it])) }
                        SegmentedRow(
                            "Input Scheme",
                            InputScheme.entries.map { it.label },
                            settings.inputScheme.ordinal
                        ) { onUpdateSettings(settings.copy(inputScheme = InputScheme.entries[it])) }
                        SegmentedRow(
                            "Default Flight Mode",
                            FlightMode.entries.map { it.label },
                            settings.defaultFlightMode.ordinal
                        ) { onUpdateSettings(settings.copy(defaultFlightMode = FlightMode.entries[it])) }

                        SectionTitle("RESPONSE TUNING")
                        SliderRow("Stick Sensitivity", "${(settings.stickSensitivity * 100).roundToInt()}%", settings.stickSensitivity, 0.3f..1.5f) {
                            onUpdateSettings(settings.copy(stickSensitivity = it))
                        }
                        SliderRow("Expo Curve", "${(settings.stickExpo * 100).roundToInt()}%", settings.stickExpo, 0f..0.8f) {
                            onUpdateSettings(settings.copy(stickExpo = it))
                        }
                        SliderRow("Stick Deadzone", "${(settings.stickDeadzone * 100).roundToInt()}%", settings.stickDeadzone, 0f..0.25f) {
                            onUpdateSettings(settings.copy(stickDeadzone = it))
                        }
                        ToggleRow("Invert Pitch Axis", "Forward pulls nose up", settings.invertPitch) {
                            onUpdateSettings(settings.copy(invertPitch = it))
                        }
                        ToggleRow("Invert Yaw Axis", "Reverse rudder direction", settings.invertYaw) {
                            onUpdateSettings(settings.copy(invertYaw = it))
                        }
                        ToggleRow("Auto-Hover Altitude Hold", "Holds altitude when throttle centered", settings.autoHoverAssist) {
                            onUpdateSettings(settings.copy(autoHoverAssist = it))
                        }
                        ToggleRow("Gimbal Aim Assist & Lead", "Tracks targets in forward cone & leads rounds", settings.aimAssistEnabled) {
                            onUpdateSettings(settings.copy(aimAssistEnabled = it))
                        }
                        ToggleRow("Haptic Feedback", "Tactile pulses on ARM and impacts", settings.hapticFeedback) {
                            onUpdateSettings(settings.copy(hapticFeedback = it))
                        }
                    }

                    SettingsTab.GRAPHICS -> {
                        SectionTitle("QUALITY & PERFORMANCE")
                        SegmentedRow(
                            "Preset",
                            GraphicsPreset.entries.map { it.label },
                            settings.graphicsPreset.ordinal
                        ) { onUpdateSettings(settings.withGraphicsPreset(GraphicsPreset.entries[it])) }
                        SegmentedRow(
                            "Shadow Map Resolution",
                            listOf("Off", "1024 px", "2048 px"),
                            settings.shadowQuality
                        ) { onUpdateSettings(settings.copy(graphicsPreset = GraphicsPreset.CUSTOM, shadowQuality = it)) }
                        SliderRow("Render Scale", "${(settings.renderScale * 100).roundToInt()}%", settings.renderScale, 0.65f..1.0f) {
                            onUpdateSettings(settings.copy(graphicsPreset = GraphicsPreset.CUSTOM, renderScale = it))
                        }
                        SliderRow("Weather / VFX Density", "${(settings.particleDensity * 100).roundToInt()}%", settings.particleDensity, 0.3f..1.5f) {
                            onUpdateSettings(settings.copy(graphicsPreset = GraphicsPreset.CUSTOM, particleDensity = it))
                        }
                        SliderRow("View Distance", "${settings.viewDistanceM.roundToInt()} m", settings.viewDistanceM, 700f..3200f) {
                            onUpdateSettings(settings.copy(graphicsPreset = GraphicsPreset.CUSTOM, viewDistanceM = it))
                        }
                        ToggleRow("Dynamic Speed FOV", "Subtle FOV widen at high velocity", settings.dynamicFov) {
                            onUpdateSettings(settings.copy(dynamicFov = it))
                        }
                        ToggleRow("Show FPS Counter", "Compact frame-rate overlay during flight", settings.showFpsOverlay) {
                            onUpdateSettings(settings.copy(showFpsOverlay = it))
                        }
                    }

                    SettingsTab.HUD -> {
                        SectionTitle("MIL-STD-1472H SYMBOLOGY")
                        SegmentedRow(
                            "HUD Color Palette",
                            HudTheme.entries.map { it.code },
                            settings.hudTheme.ordinal
                        ) { onUpdateSettings(settings.copy(hudTheme = HudTheme.entries[it])) }
                        SegmentedRow(
                            "Telemetry Units",
                            UnitSystem.entries.map { it.label },
                            settings.unitSystem.ordinal
                        ) { onUpdateSettings(settings.copy(unitSystem = UnitSystem.entries[it])) }
                        SegmentedRow(
                            "HUD Density",
                            HudDensity.entries.map { it.label },
                            settings.hudDensity.ordinal
                        ) { onUpdateSettings(settings.copy(hudDensity = HudDensity.entries[it])) }
                        SliderRow("HUD Opacity", "${(settings.hudOpacity * 100).roundToInt()}%", settings.hudOpacity, 0.4f..1.0f) {
                            onUpdateSettings(settings.copy(hudOpacity = it))
                        }
                        SliderRow("HUD Text Scale", "${(settings.hudScale * 100).roundToInt()}%", settings.hudScale, 0.8f..1.25f) {
                            onUpdateSettings(settings.copy(hudScale = it))
                        }
                        ToggleRow("Color-Blind Dual Coding", "Shape + label redundancy on markers", settings.colorBlindSafe) {
                            onUpdateSettings(settings.copy(colorBlindSafe = it))
                        }
                        ToggleRow("Left-Handed Action Cluster", "Move Fire/Drop/ARM to left side", settings.leftHandActionFlip) {
                            onUpdateSettings(settings.copy(leftHandActionFlip = it))
                        }
                        ToggleRow("Suppress Warning Flash", "Steady red border instead of 3.5Hz pulse", settings.alertFlashSuppression) {
                            onUpdateSettings(settings.copy(alertFlashSuppression = it))
                        }
                    }

                    SettingsTab.AUDIO -> {
                        SectionTitle("PROCEDURAL AUDIO MIXER")
                        SliderRow("Master Volume", "${(settings.masterVolume * 100).roundToInt()}%", settings.masterVolume, 0f..1f) {
                            onUpdateSettings(settings.copy(masterVolume = it))
                        }
                        SliderRow("Rotor Harmonics", "${(settings.rotorVolume * 100).roundToInt()}%", settings.rotorVolume, 0f..1f) {
                            onUpdateSettings(settings.copy(rotorVolume = it))
                        }
                        SliderRow("Weapons & Explosions", "${(settings.combatVolume * 100).roundToInt()}%", settings.combatVolume, 0f..1f) {
                            onUpdateSettings(settings.copy(combatVolume = it))
                        }
                        SliderRow("Wind & Weather Bed", "${(settings.environmentVolume * 100).roundToInt()}%", settings.environmentVolume, 0f..1f) {
                            onUpdateSettings(settings.copy(environmentVolume = it))
                        }
                        SliderRow("Radar Lock & Alerts", "${(settings.alertsVolume * 100).roundToInt()}%", settings.alertsVolume, 0f..1f) {
                            onUpdateSettings(settings.copy(alertsVolume = it))
                        }
                        SliderRow("UI Feedback Clicks", "${(settings.uiVolume * 100).roundToInt()}%", settings.uiVolume, 0f..1f) {
                            onUpdateSettings(settings.copy(uiVolume = it))
                        }
                        SliderRow("Music Soundtrack", "${(settings.musicVolume * 100).roundToInt()}%", settings.musicVolume, 0f..1f) {
                            onUpdateSettings(settings.copy(musicVolume = it))
                        }
                        SliderRow("Radio Voice (AWACS)", "${(settings.voiceVolume * 100).roundToInt()}%", settings.voiceVolume, 0f..1f) {
                            onUpdateSettings(settings.copy(voiceVolume = it))
                        }
                    }

                    SettingsTab.SIMULATION -> {
                        SectionTitle("PHYSICS & REALISM")
                        ToggleRow("Dynamic Wind & Gusts", "Altitude shear, ridge lift & canyon turbulence", settings.windEnabled) {
                            onUpdateSettings(settings.copy(windEnabled = it))
                        }
                        ToggleRow("Battery Drain & Voltage Sag", "Thrust ceiling tapers below 20%", settings.batteryDrainEnabled) {
                            onUpdateSettings(settings.copy(batteryDrainEnabled = it))
                        }
                        ToggleRow("Crash & Combat Damage", "Hard impacts and enemy fire damage airframe", settings.crashDamageEnabled) {
                            onUpdateSettings(settings.copy(crashDamageEnabled = it))
                        }
                        ToggleRow("Ground Effect Lift", "Cheeseman-Bennett thrust gain near surface", settings.groundEffectEnabled) {
                            onUpdateSettings(settings.copy(groundEffectEnabled = it))
                        }
                        ToggleRow("Vortex Ring State", "Unsteady wobble on steep vertical drops", settings.vortexRingEnabled) {
                            onUpdateSettings(settings.copy(vortexRingEnabled = it))
                        }
                        SectionTitle("AI NPC BEHAVIOR")
                        SliderRow("Enemy AI Aggression", "${(settings.aiAggression * 100).roundToInt()}%", settings.aiAggression, 0.1f..1f) {
                            onUpdateSettings(settings.copy(aiAggression = it))
                        }
                        SliderRow("Open World NPC Density", "${(settings.enemyAiDensity * 100).roundToInt()}%", settings.enemyAiDensity, 0f..1f) {
                            onUpdateSettings(settings.copy(enemyAiDensity = it))
                        }
                        SegmentedRow(
                            "Friendly Wingman Count",
                            listOf("0", "1", "2", "3"),
                            settings.friendlyAiCount
                        ) { onUpdateSettings(settings.copy(friendlyAiCount = it)) }
                    }

                    SettingsTab.SYSTEM -> {
                        SectionTitle("HARDWARE DIAGNOSTICS")
                        DiagRow("Graphics Backend", "OpenGL ES 3.0 (GLSL 300 es)")
                        DiagRow("GPU Renderer", glRendererString)
                        DiagRow("Live Frame Rate", "${fpsMeasured.roundToInt()} FPS")
                        DiagRow("Physics Tick Rate", "120 Hz Fixed Accumulator")

                        SectionTitle("STORAGE & RESET")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    onExportJson()
                                    statusMsg = "Settings JSON copied to clipboard"
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AeroPalette.Surface3,
                                    contentColor = AeroPalette.OnSurfacePrimary
                                )
                            ) { Text("EXPORT JSON", style = AeroType.LabelCaps) }

                            Button(
                                onClick = {
                                    if (onImportJson()) statusMsg = "Settings imported from clipboard"
                                    else statusMsg = "Clipboard has no valid settings JSON"
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AeroPalette.Surface3,
                                    contentColor = AeroPalette.PrimaryTeal
                                )
                            ) { Text("IMPORT JSON", style = AeroType.LabelCaps) }

                            Button(
                                onClick = { confirmReset = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AeroPalette.CriticalFill,
                                    contentColor = Color.White
                                )
                            ) { Text("RESET", style = AeroType.LabelCaps) }

                            Button(
                                onClick = { confirmClearProgress = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AeroPalette.Surface2,
                                    contentColor = AeroPalette.CautionAmber
                                )
                            ) { Text("CLEAR STARS", style = AeroType.LabelCaps) }
                        }
                    }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = AeroPalette.Surface2,
            title = { Text("Factory Reset Settings?", color = AeroPalette.OnSurfacePrimary) },
            text = { Text("All controls, HUD preferences, audio levels, and graphics tuning will revert to defaults.", color = AeroPalette.OnSurfaceSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateSettings(SimSettings())
                    confirmReset = false
                    statusMsg = "Settings reset to factory defaults"
                }) { Text("RESET", color = AeroPalette.CriticalRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("CANCEL", color = AeroPalette.OnSurfaceSecondary) }
            }
        )
    }

    if (confirmClearProgress) {
        AlertDialog(
            onDismissRequest = { confirmClearProgress = false },
            containerColor = AeroPalette.Surface2,
            title = { Text("Clear Mission Stars?", color = AeroPalette.OnSurfacePrimary) },
            text = { Text("This removes all saved training and mission star ratings permanently.", color = AeroPalette.OnSurfaceSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    onClearProgress()
                    confirmClearProgress = false
                    statusMsg = "Saved progress cleared"
                }) { Text("CLEAR", color = AeroPalette.CriticalRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearProgress = false }) { Text("CANCEL", color = AeroPalette.OnSurfaceSecondary) }
            }
        )
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold),
        color = AeroPalette.PrimaryTeal,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun SegmentedRow(
    label: String,
    options: List<String>,
    selectedIdx: Int,
    onSelect: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = AeroType.Body, color = AeroPalette.OnSurfacePrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEachIndexed { idx, opt ->
                val sel = idx == selectedIdx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (sel) AeroPalette.PrimaryTeal else AeroPalette.Surface2)
                        .border(1.dp, if (sel) AeroPalette.PrimaryTeal else AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
                        .clickable { onSelect(idx) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = opt,
                        style = AeroType.LabelCaps.copy(fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium),
                        color = if (sel) AeroPalette.OnPrimaryDark else AeroPalette.OnSurfaceSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = AeroType.Body, color = AeroPalette.OnSurfacePrimary)
            Text(valueText, style = AeroType.Telemetry, color = AeroPalette.PrimaryTeal)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AeroPalette.PrimaryTeal,
                activeTrackColor = AeroPalette.PrimaryTeal,
                inactiveTrackColor = AeroPalette.Surface3
            )
        )
    }
}

@Composable
private fun ToggleRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(AeroPalette.Surface2)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = AeroType.Body, color = AeroPalette.OnSurfacePrimary)
            Text(subtitle, style = AeroType.TelemetrySmall, color = AeroPalette.OnSurfaceMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AeroPalette.OnPrimaryDark,
                checkedTrackColor = AeroPalette.PrimaryTeal,
                uncheckedThumbColor = AeroPalette.OnSurfaceMuted,
                uncheckedTrackColor = AeroPalette.Surface3
            )
        )
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(AeroPalette.Surface2)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = AeroType.Body, color = AeroPalette.OnSurfaceSecondary)
        Text(value, style = AeroType.TelemetrySmall, color = AeroPalette.OnSurfacePrimary)
    }
}
