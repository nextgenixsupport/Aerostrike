package com.aerostrike.sim.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aerostrike.sim.core.modes.DebriefResult
import com.aerostrike.sim.core.settings.BiomeType
import com.aerostrike.sim.core.settings.WeatherType
import com.aerostrike.sim.ui.theme.AeroPalette
import com.aerostrike.sim.ui.theme.AeroType
import com.aerostrike.sim.ui.theme.LocalHudColors
import kotlin.math.roundToInt

@Composable
fun PauseOverlay(
    missionTitle: String,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onOpenSettings: () -> Unit,
    onExitToMenu: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AeroPalette.Surface0.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(340.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AeroPalette.Surface1)
                .border(1.dp, AeroPalette.OutlineStrong, RoundedCornerShape(8.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("FLIGHT PAUSED", style = AeroType.Headline, color = AeroPalette.OnSurfacePrimary)
            Text(missionTitle, style = AeroType.LabelCaps, color = AeroPalette.PrimaryTeal)
            Spacer(modifier = Modifier.height(6.dp))
            OverlayButton("RESUME", primary = true, onClick = onResume)
            OverlayButton("RESTART SORTIE", primary = false, onClick = onRestart)
            OverlayButton("SETTINGS", primary = false, onClick = onOpenSettings)
            OverlayButton("RETURN TO HANGAR", primary = false, danger = true, onClick = onExitToMenu)
        }
    }
}

/**
 * Live in-flight Open World Sandbox drawer allowing instant Biome, Weather, Time-of-Day,
 * God-Mode, Infinite Ordnance, and Repair/Respawn tweaks without leaving the world.
 */
@Composable
fun SandboxDrawer(
    currentBiome: BiomeType,
    currentWeather: WeatherType,
    timeHour: Float,
    godMode: Boolean,
    infAmmo: Boolean,
    onSelectBiome: (BiomeType) -> Unit,
    onSelectWeather: (WeatherType) -> Unit,
    onChangeTime: (Float) -> Unit,
    onToggleGod: (Boolean) -> Unit,
    onToggleInfAmmo: (Boolean) -> Unit,
    onRepairRearm: () -> Unit,
    onRespawnPad: () -> Unit,
    onClose: () -> Unit
) {
    val hc = LocalHudColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AeroPalette.Surface0.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(300.dp)
                .fillMaxHeight()
                .background(AeroPalette.Surface1)
                .border(1.dp, AeroPalette.OutlineHairline)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("SANDBOX CONTROLS", style = AeroType.Title.copy(fontWeight = FontWeight.Bold), color = hc.primary)
                Icon(Icons.Default.Close, contentDescription = "Close", tint = AeroPalette.OnSurfaceSecondary, modifier = Modifier.clickable(onClick = onClose))
            }

            Text("ENVIRONMENT", style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (b in BiomeType.entries) {
                    val sel = b == currentBiome
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (sel) AeroPalette.PrimaryTeal else AeroPalette.Surface2)
                            .clickable { onSelectBiome(b) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(b.code, style = AeroType.TelemetrySmall, color = if (sel) AeroPalette.OnPrimaryDark else AeroPalette.OnSurfaceSecondary)
                    }
                }
            }

            Text("WEATHER CONDITION", style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceMuted)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                WeatherType.entries.chunked(3).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (w in rowItems) {
                            val sel = w == currentWeather
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (sel) AeroPalette.CautionAmber else AeroPalette.Surface2)
                                    .clickable { onSelectWeather(w) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(w.code, style = AeroType.TelemetrySmall, color = if (sel) AeroPalette.OnAmberDark else AeroPalette.OnSurfaceSecondary)
                            }
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("TIME OF DAY", style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceMuted)
                Text(String.format(java.util.Locale.US, "%02d:00", timeHour.roundToInt() % 24), style = AeroType.TelemetrySmall, color = hc.primary)
            }
            Slider(
                value = timeHour,
                onValueChange = onChangeTime,
                valueRange = 0f..23.9f,
                colors = SliderDefaults.colors(
                    thumbColor = AeroPalette.PrimaryTeal,
                    activeTrackColor = AeroPalette.PrimaryTeal
                )
            )

            MiniToggle("Invulnerable (God Mode)", godMode, onToggleGod)
            MiniToggle("Infinite Ammo & Bombs", infAmmo, onToggleInfAmmo)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRepairRearm,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AeroPalette.Surface3, contentColor = AeroPalette.NominalGreen)
                ) { Text("REARM", style = AeroType.LabelCaps) }
                Button(
                    onClick = onRespawnPad,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AeroPalette.Surface3, contentColor = AeroPalette.OnSurfacePrimary)
                ) { Text("RESPAWN", style = AeroType.LabelCaps) }
            }
        }
    }
}

@Composable
fun DebriefOverlay(
    result: DebriefResult,
    onRetry: () -> Unit,
    onExitToMenu: () -> Unit
) {
    val accuracy = if (result.shotsFired > 0) (result.shotsHit * 100f / result.shotsFired).roundToInt() else 0
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AeroPalette.Surface0.copy(alpha = 0.86f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AeroPalette.Surface1)
                .border(1.5.dp, if (result.victory) AeroPalette.NominalGreen else AeroPalette.CriticalRed, RoundedCornerShape(8.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (result.victory) "SORTIE COMPLETE" else "AIRFRAME LOST",
                style = AeroType.Headline,
                color = if (result.victory) AeroPalette.NominalGreen else AeroPalette.CriticalRed
            )
            Text(result.title.uppercase(), style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceSecondary)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { i ->
                    Icon(
                        Icons.Default.Star,
                        contentDescription = null,
                        tint = if (i < result.stars) AeroPalette.CautionAmber else AeroPalette.OutlineHairline,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            // Telemetry grid
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(AeroPalette.Surface2)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatLine("SCORE", "${result.score}")
                StatLine("FLIGHT TIME", String.format(java.util.Locale.US, "%.1f s", result.flightTimeSec))
                StatLine("TARGETS DESTROYED", "${result.targetsDestroyed}")
                StatLine("GATES CLEARED", "${result.gatesPassed}")
                StatLine("GUN ACCURACY", "$accuracy% (${result.shotsHit}/${result.shotsFired})")
                StatLine("BOMBS RELEASED", "${result.bombsDropped}")
                StatLine("MAX AIRSPEED", String.format(java.util.Locale.US, "%.1f m/s", result.maxSpeedMs))
                StatLine("DAMAGE TAKEN", "${result.damageTakenPct}%")
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onExitToMenu,
                    modifier = Modifier.weight(1f).height(46.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AeroPalette.Surface3, contentColor = AeroPalette.OnSurfacePrimary)
                ) { Text("HANGAR", style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold)) }
                Button(
                    onClick = onRetry,
                    modifier = Modifier.weight(1f).height(46.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AeroPalette.PrimaryTeal, contentColor = AeroPalette.OnPrimaryDark)
                ) { Text("RETRY", style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold)) }
            }
        }
    }
}

@Composable
private fun OverlayButton(label: String, primary: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    val bg = when {
        primary -> AeroPalette.PrimaryTeal
        danger -> AeroPalette.CriticalFill
        else -> AeroPalette.Surface2
    }
    val fg = when {
        primary -> AeroPalette.OnPrimaryDark
        danger -> Color.White
        else -> AeroPalette.OnSurfacePrimary
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, if (primary || danger) bg else AeroPalette.OutlineHairline, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold), color = fg)
    }
}

@Composable
private fun MiniToggle(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = AeroType.Body, color = AeroPalette.OnSurfacePrimary)
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(checkedThumbColor = AeroPalette.OnPrimaryDark, checkedTrackColor = AeroPalette.PrimaryTeal)
        )
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceMuted)
        Text(value, style = AeroType.Telemetry, color = AeroPalette.OnSurfacePrimary)
    }
}
