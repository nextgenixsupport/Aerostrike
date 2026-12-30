package com.aerostrike.sim.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aerostrike.sim.core.modes.MissionCatalog
import com.aerostrike.sim.core.modes.MissionSpec
import com.aerostrike.sim.core.modes.PlayModeCategory
import com.aerostrike.sim.core.settings.AirframeType
import com.aerostrike.sim.core.settings.BiomeType
import com.aerostrike.sim.core.settings.PlatformCategory
import com.aerostrike.sim.core.settings.TimeOfDayPreset
import com.aerostrike.sim.core.settings.WeatherType
import com.aerostrike.sim.ui.theme.AeroPalette
import com.aerostrike.sim.ui.theme.AeroType
import com.aerostrike.sim.ui.theme.LocalHudColors

/**
 * Full-bleed Live 3D Hangar Title Screen.
 * Keeps <= 4 primary actions on the right rail over a clean translucent gradient scrim
 * so the live orbiting 3D drone and biome breathe cleanly across the screen.
 */
@Composable
fun MainMenuScreen(
    selectedBiome: BiomeType,
    selectedAirframe: AirframeType,
    selectedWeather: WeatherType,
    selectedTime: TimeOfDayPreset,
    totalStars: Int,
    maxStars: Int,
    onSelectBiome: (BiomeType) -> Unit,
    onSelectAirframe: (AirframeType) -> Unit,
    onCycleWeather: () -> Unit,
    onCycleTime: () -> Unit,
    onOpenMissions: () -> Unit,
    onOpenTraining: () -> Unit,
    onLaunchOpenWorld: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val hc = LocalHudColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        AeroPalette.Surface0.copy(alpha = 0.72f),
                        Color.Transparent,
                        AeroPalette.Surface0.copy(alpha = 0.88f)
                    )
                )
            )
            .displayCutoutPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        // Bottom-left Brand Identity + Live Hangar Readout Chips
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(340.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(AeroPalette.PrimaryTeal)
                )
                Text(
                    "TACTICAL UAV SIMULATOR  ·  ★ $totalStars/$maxStars",
                    style = AeroType.LabelCaps,
                    color = hc.primary
                )
            }
            Text(
                text = "AEROSTRIKE",
                style = AeroType.Display,
                color = AeroPalette.OnSurfacePrimary
            )
            Text(
                text = "${selectedAirframe.displayName}  ·  ${selectedAirframe.role}",
                style = AeroType.Body,
                color = AeroPalette.OnSurfaceSecondary
            )

            // Quick Biome preview switcher
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (b in BiomeType.entries) {
                    val sel = b == selectedBiome
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (sel) AeroPalette.PrimaryTeal else AeroPalette.Surface1.copy(alpha = 0.86f))
                            .border(1.dp, if (sel) AeroPalette.PrimaryTeal else AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
                            .clickable { onSelectBiome(b) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = b.code,
                            style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold),
                            color = if (sel) AeroPalette.OnPrimaryDark else AeroPalette.OnSurfaceSecondary
                        )
                    }
                }
            }

            // Quick Platform selector (Quad, Hex, VTOL, Fixed-Wing, Naval USV, Land UGV)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (af in AirframeType.entries) {
                    val sel = af == selectedAirframe
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (sel) AeroPalette.Surface3 else AeroPalette.Surface1.copy(alpha = 0.82f))
                            .border(1.dp, if (sel) hc.primary else AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
                            .clickable { onSelectAirframe(af) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = af.code,
                            style = AeroType.TelemetrySmall,
                            color = if (sel) hc.primary else AeroPalette.OnSurfaceSecondary
                        )
                    }
                }
            }
        }

        // Top-left interactive environment chips (Biome + Weather + Time)
        Row(
            modifier = Modifier.align(Alignment.TopStart),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(AeroPalette.Surface1.copy(alpha = 0.82f))
                    .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
                    .clickable(onClick = onCycleWeather)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "${selectedBiome.label.uppercase()} · WX: ${selectedWeather.code}",
                    style = AeroType.TelemetrySmall,
                    color = AeroPalette.CautionAmber
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(AeroPalette.Surface1.copy(alpha = 0.82f))
                    .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
                    .clickable(onClick = onCycleTime)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "TOD: ${selectedTime.label.uppercase()}",
                    style = AeroType.TelemetrySmall,
                    color = AeroPalette.OnSurfaceSecondary
                )
            }
        }

        // Right Primary Rail (4 clear industry-standard entries)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(244.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            MenuRailButton(
                title = "MISSIONS",
                subtitle = "8 Tactical Operations",
                icon = Icons.Default.MilitaryTech,
                primary = true,
                onClick = onOpenMissions
            )
            MenuRailButton(
                title = "TRAINING",
                subtitle = "6 Flight & Combat Drills",
                icon = Icons.Default.School,
                primary = false,
                onClick = onOpenTraining
            )
            MenuRailButton(
                title = "OPEN WORLD",
                subtitle = "Live Weather Sandbox",
                icon = Icons.Default.Explore,
                primary = false,
                onClick = onLaunchOpenWorld
            )
            MenuRailButton(
                title = "SETTINGS",
                subtitle = "Controls · Graphics · Audio",
                icon = Icons.Default.Settings,
                primary = false,
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun MenuRailButton(
    title: String,
    subtitle: String,
    icon: ImageVector,
    primary: Boolean,
    onClick: () -> Unit
) {
    val bg = if (primary) AeroPalette.PrimaryTeal else AeroPalette.Surface1.copy(alpha = 0.90f)
    val fg = if (primary) AeroPalette.OnPrimaryDark else AeroPalette.OnSurfacePrimary
    val sub = if (primary) AeroPalette.OnPrimaryDark.copy(alpha = 0.78f) else AeroPalette.OnSurfaceSecondary
    val border = if (primary) AeroPalette.PrimaryTeal else AeroPalette.OutlineStrong

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = title, tint = fg, modifier = Modifier.size(22.dp))
        Column {
            Text(title, style = AeroType.Title.copy(fontWeight = FontWeight.Bold), color = fg)
            Text(subtitle, style = AeroType.LabelCaps.copy(letterSpacing = 0.4.sp), color = sub)
        }
    }
}

/**
 * Split-pane Mission / Training Briefing Screen with Loadout selector, platform compatibility
 * checks, scrollable briefing body, and ALWAYS-visible pinned LAUNCH SORTIE action!
 */
@Composable
fun BriefingScreen(
    category: PlayModeCategory,
    selectedMission: MissionSpec,
    selectedAirframe: AirframeType,
    starsLookup: (String) -> Int,
    onSelectMission: (MissionSpec) -> Unit,
    onSelectAirframe: (AirframeType) -> Unit,
    onLaunch: (MissionSpec) -> Unit,
    onBack: () -> Unit
) {
    val itemsList = if (category == PlayModeCategory.TRAINING) MissionCatalog.trainingDrills else MissionCatalog.missions
    val hc = LocalHudColors.current

    val isSurfaceSelected = selectedAirframe.category == PlatformCategory.NAVAL_USV ||
        selectedAirframe.category == PlatformCategory.LAND_UGV
    val incompatibleGate = selectedMission.requiresAirPlatform && isSurfaceSelected
    val navalBiomeRedirect = selectedAirframe.category == PlatformCategory.NAVAL_USV && selectedMission.biome != BiomeType.COAST

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AeroPalette.Surface0.copy(alpha = 0.96f))
            .displayCutoutPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(AeroPalette.Surface2)
                    .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(6.dp))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = AeroPalette.OnSurfacePrimary)
            }
            Text(
                text = if (category == PlayModeCategory.TRAINING) "TRAINING ACADEMY" else "TACTICAL OPERATIONS",
                style = AeroType.Headline,
                color = AeroPalette.OnSurfacePrimary
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Left list
            LazyColumn(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                items(itemsList) { spec ->
                    val sel = spec.id == selectedMission.id
                    val stars = starsLookup(spec.id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) AeroPalette.Surface3 else AeroPalette.Surface1)
                            .border(1.dp, if (sel) AeroPalette.PrimaryTeal else AeroPalette.OutlineHairline, RoundedCornerShape(6.dp))
                            .clickable { onSelectMission(spec) }
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${spec.code} · ${spec.biome.code} · ${spec.weather.code}" + if (spec.requiresAirPlatform) " · AIR" else "",
                                style = AeroType.TelemetrySmall,
                                color = if (sel) hc.primary else AeroPalette.OnSurfaceMuted
                            )
                            Text(spec.title, style = AeroType.Title, color = AeroPalette.OnSurfacePrimary)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            repeat(3) { i ->
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = if (i < stars) AeroPalette.CautionAmber else AeroPalette.OutlineHairline,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Right Briefing Card (scrollable body + pinned LAUNCH SORTIE button!)
            Column(
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(AeroPalette.Surface1)
                    .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(8.dp))
                    .padding(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BriefingTag(selectedMission.code, hc.primary)
                        BriefingTag(selectedMission.biome.label.uppercase(), AeroPalette.OnSurfaceSecondary)
                        BriefingTag(selectedMission.weather.label.uppercase(), AeroPalette.CautionAmber)
                        BriefingTag(selectedMission.timeOfDay.label.uppercase(), AeroPalette.OnSurfaceSecondary)
                        if (selectedMission.requiresAirPlatform) {
                            BriefingTag("AIRCRAFT ONLY", hc.nominal)
                        }
                    }
                    Text(selectedMission.title, style = AeroType.Headline, color = AeroPalette.OnSurfacePrimary)
                    Text(selectedMission.briefing, style = AeroType.Body, color = AeroPalette.OnSurfaceSecondary)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(AeroPalette.Surface2)
                            .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(6.dp))
                            .padding(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("PRIMARY OBJECTIVE", style = AeroType.LabelCaps, color = hc.primary)
                            Text(selectedMission.objectiveText, style = AeroType.Title, color = AeroPalette.OnSurfacePrimary)
                            Text(
                                "PAR ${selectedMission.parTimeSec.toInt()}s  ·  GOLD ${selectedMission.goldScore}",
                                style = AeroType.TelemetrySmall,
                                color = AeroPalette.OnSurfaceMuted
                            )
                        }
                    }

                    if (incompatibleGate) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(AeroPalette.CriticalFill.copy(alpha = 0.25f))
                                .border(1.dp, AeroPalette.CriticalRed, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Aerial gate drill requires a flying platform.",
                                style = AeroType.TelemetrySmall,
                                color = AeroPalette.CriticalRed,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "USE QUAD",
                                style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold),
                                color = AeroPalette.PrimaryTeal,
                                modifier = Modifier
                                    .clickable { onSelectAirframe(AirframeType.RECON_QUAD) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else if (navalBiomeRedirect) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(AeroPalette.CautionAmber.copy(alpha = 0.14f))
                                .border(1.dp, AeroPalette.CautionAmber, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "USV deploys on Coast water map automatically.",
                                style = AeroType.TelemetrySmall,
                                color = AeroPalette.CautionAmber,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "USE QUAD",
                                style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold),
                                color = AeroPalette.PrimaryTeal,
                                modifier = Modifier
                                    .clickable { onSelectAirframe(AirframeType.RECON_QUAD) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    // Platform selector (all 5 classes)
                    Text("SELECT PLATFORM", style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceMuted)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (af in AirframeType.entries) {
                            val sel = af == selectedAirframe
                            val blocked = selectedMission.requiresAirPlatform &&
                                (af.category == PlatformCategory.NAVAL_USV || af.category == PlatformCategory.LAND_UGV)
                            Column(
                                modifier = Modifier
                                    .width(120.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) AeroPalette.Surface3 else AeroPalette.Surface2)
                                    .border(
                                        1.dp,
                                        when {
                                            sel && blocked -> AeroPalette.CriticalRed
                                            sel -> AeroPalette.PrimaryTeal
                                            else -> AeroPalette.OutlineHairline
                                        },
                                        RoundedCornerShape(6.dp)
                                    )
                                    .clickable { onSelectAirframe(af) }
                                    .padding(8.dp)
                            ) {
                                Text(
                                    af.code + if (blocked) " (N/A)" else "",
                                    style = AeroType.LabelCaps,
                                    color = if (blocked) AeroPalette.OnSurfaceMuted else if (sel) hc.primary else AeroPalette.OnSurfaceMuted
                                )
                                Text(
                                    af.displayName,
                                    style = AeroType.Body.copy(fontWeight = FontWeight.Bold),
                                    color = if (blocked) AeroPalette.OnSurfaceMuted else if (sel) hc.primary else AeroPalette.OnSurfacePrimary
                                )
                                Text(
                                    "${af.maxSpeedMs.toInt()} m/s · ${af.maxBombs}P",
                                    style = AeroType.TelemetrySmall,
                                    color = AeroPalette.OnSurfaceMuted
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = {
                        if (incompatibleGate) {
                            onSelectAirframe(AirframeType.RECON_QUAD)
                            onLaunch(selectedMission)
                        } else {
                            onLaunch(selectedMission)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AeroPalette.PrimaryTeal,
                        contentColor = AeroPalette.OnPrimaryDark
                    )
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (incompatibleGate) "LAUNCH WITH RQ-7 QUAD" else "LAUNCH SORTIE",
                        style = AeroType.Title.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}

@Composable
private fun BriefingTag(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(AeroPalette.Surface2)
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(label, style = AeroType.TelemetrySmall, color = color)
    }
}
