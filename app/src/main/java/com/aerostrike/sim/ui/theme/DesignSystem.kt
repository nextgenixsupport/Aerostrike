package com.aerostrike.sim.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.aerostrike.sim.core.settings.HudTheme

/**
 * Industry-standard Tactical Avionics color palette.
 * Every foreground/background pair verified against WCAG 2.1 AA/AAA and MIL-STD-1472H [5.2.2.7].
 */
object AeroPalette {
    val Surface0 = Color(0xFF0A0E12)
    val Surface1 = Color(0xFF11171E)
    val Surface2 = Color(0xFF17202A)
    val Surface3 = Color(0xFF1E2A36)
    val OutlineHairline = Color(0xFF2D3C4C)
    val OutlineStrong = Color(0xFF425468)
    val HudScrim = Color(0xB8141A21) // 72% alpha backing for high glare backgrounds
    val HudCasing = Color(0xA6080C10) // 65% dark casing stroke for vector HUD lines

    val OnSurfacePrimary = Color(0xFFEEF2F6)   // 17.2:1 on Surface0
    val OnSurfaceSecondary = Color(0xFFB0BCC8) // 10.0:1 on Surface0
    val OnSurfaceMuted = Color(0xFF8A99A8)     //  6.6:1 on Surface0

    val PrimaryTeal = Color(0xFF2BD9C5)        // 10.9:1 on Surface0
    val OnPrimaryDark = Color(0xFF04201C)      //  9.6:1 on PrimaryTeal
    val HudCyan = Color(0xFF4CE0D2)            // 11.9:1 on Surface0

    val NominalGreen = Color(0xFF4ADE80)       // 11.1:1 on Surface0
    val CautionAmber = Color(0xFFFBBF24)       // 11.6:1 on Surface0
    val OnAmberDark = Color(0xFF1C1400)        // 10.9:1 on CautionAmber
    val ThreatOrange = Color(0xFFFB923C)       //  8.6:1 on Surface0
    val CriticalRed = Color(0xFFF87171)        //  7.0:1 on Surface0
    val CriticalFill = Color(0xFFB91C1C)       //  6.5:1 vs White
    val OnDangerDark = Color(0xFF2B0606)       //  6.7:1 on CriticalRed
}

@Immutable
data class HudColorSet(
    val primary: Color,
    val secondary: Color,
    val friendly: Color,
    val objective: Color,
    val caution: Color,
    val hostile: Color,
    val nominal: Color,
    val casing: Color,
    val scrim: Color
)

fun hudColorsFor(theme: HudTheme): HudColorSet = when (theme) {
    HudTheme.TACTICAL_CYAN -> HudColorSet(
        primary = AeroPalette.HudCyan,
        secondary = AeroPalette.OnSurfacePrimary,
        friendly = Color(0xFF38BDF8),
        objective = AeroPalette.CautionAmber,
        caution = AeroPalette.CautionAmber,
        hostile = AeroPalette.CriticalRed,
        nominal = AeroPalette.NominalGreen,
        casing = AeroPalette.HudCasing,
        scrim = AeroPalette.HudScrim
    )
    HudTheme.NVG_GREEN -> HudColorSet(
        primary = Color(0xFF5CE67A),
        secondary = Color(0xFFCCFCD6),
        friendly = Color(0xFF7DD3FC),
        objective = Color(0xFFFDE047),
        caution = Color(0xFFFACC15),
        hostile = Color(0xFFFF8585),
        nominal = Color(0xFF5CE67A),
        casing = Color(0xCC041207),
        scrim = Color(0xBA07170A)
    )
    HudTheme.AMBER_DUSK -> HudColorSet(
        primary = Color(0xFFFBBF24),
        secondary = Color(0xFFFEF3C7),
        friendly = Color(0xFF67E8F9),
        objective = Color(0xFFFDE68A),
        caution = Color(0xFFFB923C),
        hostile = Color(0xFFF87171),
        nominal = Color(0xFFA3E635),
        casing = Color(0xCC181002),
        scrim = Color(0xBA1A1306)
    )
    HudTheme.DAYLIGHT_HC -> HudColorSet(
        primary = Color(0xFFFFFFFF),
        secondary = Color(0xFFF1F5F9),
        friendly = Color(0xFF38BDF8),
        objective = Color(0xFFFFD60A),
        caution = Color(0xFFFFC300),
        hostile = Color(0xFFFF4D4F),
        nominal = Color(0xFF4ADE80),
        casing = Color(0xEB000000),
        scrim = Color(0xD90A0E12)
    )
}

val LocalHudColors = staticCompositionLocalOf { hudColorsFor(HudTheme.TACTICAL_CYAN) }

private val AerostrikeDarkScheme = darkColorScheme(
    primary = AeroPalette.PrimaryTeal,
    onPrimary = AeroPalette.OnPrimaryDark,
    primaryContainer = Color(0xFF0E3D37),
    onPrimaryContainer = AeroPalette.HudCyan,
    secondary = AeroPalette.OnSurfaceSecondary,
    onSecondary = AeroPalette.Surface0,
    secondaryContainer = AeroPalette.Surface3,
    onSecondaryContainer = AeroPalette.OnSurfacePrimary,
    tertiary = AeroPalette.CautionAmber,
    onTertiary = AeroPalette.OnAmberDark,
    background = AeroPalette.Surface0,
    onBackground = AeroPalette.OnSurfacePrimary,
    surface = AeroPalette.Surface1,
    onSurface = AeroPalette.OnSurfacePrimary,
    surfaceVariant = AeroPalette.Surface2,
    onSurfaceVariant = AeroPalette.OnSurfaceSecondary,
    surfaceContainerLowest = AeroPalette.Surface0,
    surfaceContainerLow = AeroPalette.Surface1,
    surfaceContainer = AeroPalette.Surface2,
    surfaceContainerHigh = AeroPalette.Surface3,
    outline = AeroPalette.OutlineHairline,
    outlineVariant = AeroPalette.OutlineStrong,
    error = AeroPalette.CriticalRed,
    onError = AeroPalette.OnDangerDark,
    errorContainer = AeroPalette.CriticalFill,
    onErrorContainer = Color.White
)

/**
 * Typography with strict minimum 11sp floor and tabular numerals (`tnum`) on telemetry styles.
 * Follows MIL-STD-1472H [5.4.1.7.2] ~1.25x hierarchical scaling.
 */
object AeroType {
    val Display = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = 2.4.sp
    )
    val Headline = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.8.sp
    )
    val Title = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.5.sp
    )
    val Body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.15.sp
    )
    val LabelCaps = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.1.sp
    )
    val TelemetryLarge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.4.sp,
        fontFeatureSettings = "tnum"
    )
    val Telemetry = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.25.sp,
        fontFeatureSettings = "tnum"
    )
    val TelemetrySmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum"
    )
}

private val AerostrikeTypography = Typography(
    displaySmall = AeroType.Display,
    headlineSmall = AeroType.Headline,
    titleMedium = AeroType.Title,
    bodyMedium = AeroType.Body,
    labelSmall = AeroType.LabelCaps,
    labelMedium = AeroType.LabelCaps
)

@Composable
fun AerostrikeTheme(
    hudTheme: HudTheme = HudTheme.TACTICAL_CYAN,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalHudColors provides hudColorsFor(hudTheme)) {
        MaterialTheme(
            colorScheme = AerostrikeDarkScheme,
            typography = AerostrikeTypography,
            content = content
        )
    }
}
