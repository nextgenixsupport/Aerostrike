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
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Garage
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sailing
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

private enum class FleetFilter(val label: String) {
    ALL("ALL"),
    AIR("AIR"),
    NAVAL("NAVAL"),
    LAND("LAND")
}

private fun matchesFilter(af: AirframeType, f: FleetFilter): Boolean = when (f) {
    FleetFilter.ALL -> true
    FleetFilter.AIR -> af.category == PlatformCategory.MULTIROTOR || af.category == PlatformCategory.VTOL || af.category == PlatformCategory.FIXED_WING || af.category == PlatformCategory.FIGHTER_JET
    FleetFilter.NAVAL -> af.category == PlatformCategory.NAVAL_USV
    FleetFilter.LAND -> af.category == PlatformCategory.LAND_UGV
}

private fun categoryIcon(cat: PlatformCategory): ImageVector = when (cat) {
    PlatformCategory.NAVAL_USV -> Icons.Default.Sailing
    PlatformCategory.LAND_UGV -> Icons.Default.DirectionsCar
    else -> Icons.Default.Flight
}

/**
 * Proper Tactical Home Screen (v4.0):
 *  - Clean top header bar with brand wordmark, star progression, live map/weather/time pills & Settings icon
 *  - Unobstructed full-bleed center 3D live vehicle & world showcase
 *  - Compact bottom-left active vehicle card with MIL-STD spec bars & Hangar quick-link
 *  - Right primary navigation rail (DEPLOY OPEN WORLD, MISSIONS, TRAINING, HANGAR, SETTINGS)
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
    onOpenHangar: () -> Unit,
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
                        Color.Transparent,
                        AeroPalette.Surface0.copy(alpha = 0.86f)
                    )
                )
            )
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        AeroPalette.Surface0.copy(alpha = 0.65f),
                        Color.Transparent,
                        AeroPalette.Surface0.copy(alpha = 0.55f)
                    )
                )
            )
            .displayCutoutPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        // TOP TACTICAL HEADER BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(AeroPalette.PrimaryTeal),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Flight,
                        contentDescription = null,
                        tint = AeroPalette.OnPrimaryDark,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("AEROSTRIKE", style = AeroType.Title.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp), color = AeroPalette.OnSurfacePrimary)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(AeroPalette.Surface2)
                                .border(1.dp, AeroPalette.OutlineStrong, RoundedCornerShape(3.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text("v7.0", style = AeroType.TelemetrySmall, color = hc.primary)
                        }
                    }
                    Text("MULTI-DOMAIN COMBAT SIMULATOR", style = AeroType.LabelCaps.copy(fontSize = 11.sp), color = AeroPalette.OnSurfaceMuted)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Star progression medal pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(AeroPalette.Surface1.copy(alpha = 0.86f))
                        .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(5.dp))
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Star, contentDescription = null, tint = AeroPalette.CautionAmber, modifier = Modifier.size(14.dp))
                    Text("$totalStars/$maxStars", style = AeroType.TelemetrySmall, color = AeroPalette.OnSurfacePrimary)
                }

                // Environment chips
                StatusChip(
                    label = "${selectedBiome.label.uppercase()} · 7.2KM",
                    color = hc.primary,
                    onClick = onOpenHangar
                )
                StatusChip(
                    label = "WX ${selectedWeather.code}",
                    color = AeroPalette.CautionAmber,
                    onClick = onCycleWeather
                )
                StatusChip(
                    label = selectedTime.label.uppercase(),
                    color = AeroPalette.OnSurfaceSecondary,
                    onClick = onCycleTime
                )

                // Quick settings icon button
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(AeroPalette.Surface1.copy(alpha = 0.86f))
                        .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(5.dp))
                        .clickable(onClick = onOpenSettings),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = AeroPalette.OnSurfacePrimary, modifier = Modifier.size(17.dp))
                }
            }
        }

        // BOTTOM-LEFT ACTIVE PLATFORM SHOWCASE CARD (keeps center 3D model unobstructed!)
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(268.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AeroPalette.Surface1.copy(alpha = 0.84f))
                .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(8.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(categoryIcon(selectedAirframe.category), contentDescription = null, tint = hc.primary, modifier = Modifier.size(15.dp))
                    Text(
                        "${selectedAirframe.category.shortCode} · ${selectedAirframe.code}",
                        style = AeroType.TelemetrySmall.copy(fontWeight = FontWeight.Bold),
                        color = hc.primary
                    )
                }
                Text(
                    "CHANGE →",
                    style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold),
                    color = AeroPalette.PrimaryTeal,
                    modifier = Modifier
                        .clickable(onClick = onOpenHangar)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            Text(
                selectedAirframe.displayName,
                style = AeroType.Headline,
                color = AeroPalette.OnSurfacePrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                selectedAirframe.role,
                style = AeroType.LabelCaps.copy(letterSpacing = 0.2.sp),
                color = AeroPalette.OnSurfaceSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(1.dp))
            SpecBar("SPD", (selectedAirframe.maxSpeedMs / 240f).coerceIn(0.10f, 1f), "${selectedAirframe.maxSpeedMs.toInt()} m/s", hc.primary)
            SpecBar("ARM", (selectedAirframe.maxHealth / 420f).coerceIn(0.12f, 1f), "${selectedAirframe.maxHealth.toInt()} HP", AeroPalette.NominalGreen)
            SpecBar("ORD", (selectedAirframe.maxBombs / 16f).coerceIn(0.15f, 1f), "${selectedAirframe.maxAmmo}R / ${selectedAirframe.maxBombs}P", AeroPalette.CautionAmber)

            // Quick biome strip right under specs
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                for (b in BiomeType.entries) {
                    val sel = b == selectedBiome
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (sel) AeroPalette.PrimaryTeal else AeroPalette.Surface2)
                            .border(1.dp, if (sel) AeroPalette.PrimaryTeal else AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
                            .clickable { onSelectBiome(b) }
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            b.code,
                            style = AeroType.TelemetrySmall.copy(fontWeight = FontWeight.Bold),
                            color = if (sel) AeroPalette.OnPrimaryDark else AeroPalette.OnSurfaceSecondary
                        )
                    }
                }
            }
        }

        // RIGHT PRIMARY NAVIGATION RAIL (fits comfortably on 360dp-tall phones!)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .width(236.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            MenuRailButton(
                title = "DEPLOY FREE ROAM",
                subtitle = "${selectedBiome.label} · 7.2km Streaming World",
                icon = Icons.Default.Explore,
                primary = true,
                onClick = onLaunchOpenWorld
            )
            MenuRailButton(
                title = "MISSIONS",
                subtitle = "8 Tactical Operations",
                icon = Icons.Default.MilitaryTech,
                primary = false,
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
                title = "HANGAR & MAPS",
                subtitle = "12 Jets, Drones, Ships & Armor",
                icon = Icons.Default.Garage,
                primary = false,
                onClick = onOpenHangar
            )
        }
    }
}

/**
 * Dedicated Live 3D Hangar & Map Selector Screen:
 *  - Leaves left/center viewport open to showcase the live rotating 3D vehicle & world
 *  - Right drawer offers AIR / NAVAL / LAND category filter tabs, scrollable 10-platform roster,
 *    full stat bars, 4×4 km biome cards, weather/time quick chips, and pinned DEPLOY button!
 */
@Composable
fun HangarScreen(
    selectedBiome: BiomeType,
    selectedAirframe: AirframeType,
    selectedWeather: WeatherType,
    selectedTime: TimeOfDayPreset,
    onSelectBiome: (BiomeType) -> Unit,
    onSelectAirframe: (AirframeType) -> Unit,
    onCycleWeather: () -> Unit,
    onCycleTime: () -> Unit,
    onDeploy: () -> Unit,
    onBack: () -> Unit
) {
    val hc = LocalHudColors.current
    var filter by remember { mutableStateOf(FleetFilter.ALL) }
    val filtered = remember(filter) { AirframeType.entries.filter { matchesFilter(it, filter) } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, AeroPalette.Surface0.copy(alpha = 0.25f), AeroPalette.Surface0.copy(alpha = 0.90f))
                )
            )
            .displayCutoutPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Top-left back button + vehicle title over live 3D scene
        Column(
            modifier = Modifier.align(Alignment.TopStart),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(AeroPalette.Surface1.copy(alpha = 0.88f))
                        .border(1.dp, AeroPalette.OutlineStrong, RoundedCornerShape(6.dp))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = AeroPalette.OnSurfacePrimary)
                }
                Column {
                    Text("HANGAR & FLEET", style = AeroType.Headline, color = AeroPalette.OnSurfacePrimary)
                    Text("${selectedAirframe.displayName}  ·  ${selectedBiome.label.uppercase()} 7.2×7.2 KM", style = AeroType.TelemetrySmall, color = hc.primary)
                }
            }
        }

        // Bottom-left compact vehicle stat overlay
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(230.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AeroPalette.Surface1.copy(alpha = 0.84f))
                .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(8.dp))
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(selectedAirframe.displayName, style = AeroType.Title.copy(fontWeight = FontWeight.Bold), color = AeroPalette.OnSurfacePrimary)
            Text(selectedAirframe.role, style = AeroType.LabelCaps.copy(letterSpacing = 0.2.sp), color = AeroPalette.OnSurfaceSecondary)
            Spacer(modifier = Modifier.height(1.dp))
            SpecBar("SPD", (selectedAirframe.maxSpeedMs / 240f).coerceIn(0.10f, 1f), "${selectedAirframe.maxSpeedMs.toInt()} m/s", hc.primary)
            SpecBar("ARM", (selectedAirframe.maxHealth / 420f).coerceIn(0.12f, 1f), "${selectedAirframe.maxHealth.toInt()} HP", AeroPalette.NominalGreen)
            SpecBar("AMO", (selectedAirframe.maxAmmo / 660f).coerceIn(0.15f, 1f), "${selectedAirframe.maxAmmo} rds", AeroPalette.CautionAmber)
            SpecBar("ORD", (selectedAirframe.maxBombs / 16f).coerceIn(0.15f, 1f), "${selectedAirframe.maxBombs} shells", AeroPalette.ThreatOrange)
        }

        // Right Selection Panel (scrollable body + pinned DEPLOY button!)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(340.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(8.dp))
                .background(AeroPalette.Surface1.copy(alpha = 0.94f))
                .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(8.dp))
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("PLATFORM CLASS", style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (f in FleetFilter.entries) {
                        val sel = filter == f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (sel) AeroPalette.PrimaryTeal else AeroPalette.Surface2)
                                .border(1.dp, if (sel) AeroPalette.PrimaryTeal else AeroPalette.OutlineHairline, RoundedCornerShape(4.dp))
                                .clickable { filter = f }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(f.label, style = AeroType.LabelCaps.copy(fontWeight = FontWeight.Bold), color = if (sel) AeroPalette.OnPrimaryDark else AeroPalette.OnSurfaceSecondary)
                        }
                    }
                }

                // 2-column vehicle roster cards
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    filtered.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (af in pair) {
                                val sel = af == selectedAirframe
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (sel) AeroPalette.Surface3 else AeroPalette.Surface2)
                                        .border(1.dp, if (sel) AeroPalette.PrimaryTeal else AeroPalette.OutlineHairline, RoundedCornerShape(6.dp))
                                        .clickable { onSelectAirframe(af) }
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(categoryIcon(af.category), contentDescription = null, tint = if (sel) hc.primary else AeroPalette.OnSurfaceMuted, modifier = Modifier.size(13.dp))
                                        Text(af.code, style = AeroType.TelemetrySmall.copy(fontWeight = FontWeight.Bold), color = if (sel) hc.primary else AeroPalette.OnSurfaceMuted)
                                    }
                                    Text(af.displayName, style = AeroType.Body.copy(fontWeight = FontWeight.Bold), color = AeroPalette.OnSurfacePrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${af.maxSpeedMs.toInt()} m/s · ${af.maxHealth.toInt()} HP", style = AeroType.TelemetrySmall, color = AeroPalette.OnSurfaceMuted)
                                }
                            }
                            if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }

                Text("OPERATION MAP (7.2 × 7.2 KM + STREAM)", style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (b in BiomeType.entries) {
                        val sel = b == selectedBiome
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (sel) AeroPalette.Surface3 else AeroPalette.Surface2)
                                .border(1.dp, if (sel) AeroPalette.PrimaryTeal else AeroPalette.OutlineHairline, RoundedCornerShape(5.dp))
                                .clickable { onSelectBiome(b) }
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(b.code, style = AeroType.TelemetrySmall.copy(fontWeight = FontWeight.Bold), color = if (sel) hc.primary else AeroPalette.OnSurfacePrimary)
                            Text("${b.airTempC}°C", style = AeroType.LabelCaps.copy(fontSize = 11.sp), color = AeroPalette.OnSurfaceMuted)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(5.dp))
                            .background(AeroPalette.Surface2)
                            .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(5.dp))
                            .clickable(onClick = onCycleWeather)
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Default.WbSunny, contentDescription = null, tint = AeroPalette.CautionAmber, modifier = Modifier.size(14.dp))
                        Text("WX: ${selectedWeather.label}", style = AeroType.TelemetrySmall, color = AeroPalette.CautionAmber, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(5.dp))
                            .background(AeroPalette.Surface2)
                            .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(5.dp))
                            .clickable(onClick = onCycleTime)
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("TIME: ${selectedTime.label.uppercase()}", style = AeroType.TelemetrySmall, color = AeroPalette.OnSurfaceSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onDeploy,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AeroPalette.PrimaryTeal, contentColor = AeroPalette.OnPrimaryDark)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("DEPLOY ${selectedAirframe.code} TO ${selectedBiome.code}", style = AeroType.Title.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
}

@Composable
private fun StatusChip(label: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(AeroPalette.Surface1.copy(alpha = 0.86f))
            .border(1.dp, AeroPalette.OutlineHairline, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(label, style = AeroType.TelemetrySmall, color = color)
    }
}

@Composable
private fun SpecBar(label: String, fraction: Float, valueText: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, style = AeroType.TelemetrySmall, color = AeroPalette.OnSurfaceMuted, modifier = Modifier.width(30.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(AeroPalette.Surface3)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction.coerceIn(0.05f, 1f))
                    .clip(RoundedCornerShape(3.dp))
                    .background(color)
            )
        }
        Text(valueText, style = AeroType.TelemetrySmall, color = AeroPalette.OnSurfacePrimary, modifier = Modifier.width(64.dp))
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
    val bg = if (primary) AeroPalette.PrimaryTeal else AeroPalette.Surface1.copy(alpha = 0.88f)
    val fg = if (primary) AeroPalette.OnPrimaryDark else AeroPalette.OnSurfacePrimary
    val sub = if (primary) AeroPalette.OnPrimaryDark.copy(alpha = 0.80f) else AeroPalette.OnSurfaceSecondary
    val border = if (primary) AeroPalette.PrimaryTeal else AeroPalette.OutlineStrong

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = title, tint = fg, modifier = Modifier.size(20.dp))
        Column {
            Text(title, style = AeroType.Title.copy(fontWeight = FontWeight.Bold), color = fg, maxLines = 1)
            Text(subtitle, style = AeroType.LabelCaps.copy(letterSpacing = 0.3.sp), color = sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        BriefingTag("${selectedMission.biome.label.uppercase()} · 7.2KM", AeroPalette.OnSurfaceSecondary)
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

                    // Platform selector (10 platforms across 5 classes!)
                    Text("SELECT PLATFORM (10 UNITS)", style = AeroType.LabelCaps, color = AeroPalette.OnSurfaceMuted)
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
                                    .width(124.dp)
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
                                    color = if (blocked) AeroPalette.OnSurfaceMuted else if (sel) hc.primary else AeroPalette.OnSurfacePrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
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
