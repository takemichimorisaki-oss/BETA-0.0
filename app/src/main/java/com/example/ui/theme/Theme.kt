package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.model.AppColorPalette

private fun buildDarkPaletteScheme(palette: AppColorPalette): ColorScheme = when (palette) {
    AppColorPalette.CYBER_DOJO -> darkColorScheme(
        primary = DojoCyan,
        onPrimary = DojoMidnight,
        primaryContainer = DojoCyanContainer,
        onPrimaryContainer = DojoCyanSoft,
        secondary = SenseiGold,
        onSecondary = DojoMidnight,
        secondaryContainer = SenseiGoldContainer,
        onSecondaryContainer = Color(0xFFFEF3C7),
        tertiary = CrimsonBand,
        onTertiary = Color.White,
        tertiaryContainer = CrimsonContainer,
        onTertiaryContainer = Color(0xFFFFE4E6),
        background = DojoMidnight,
        onBackground = DarkInk,
        surface = DojoDeepNavy,
        onSurface = DarkInk,
        surfaceVariant = DojoSlateSurface,
        onSurfaceVariant = DarkMutedInk,
        surfaceContainerHigh = DojoElevatedSurface,
        outline = Color(0xFF334155),
        error = Color(0xFFFB7185),
        onError = DojoMidnight
    )

    AppColorPalette.BUSHIDO_CRIMSON -> darkColorScheme(
        primary = Color(0xFFF43F5E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF5C1023),
        onPrimaryContainer = Color(0xFFFFE4E6),
        secondary = Color(0xFFFBBF24),
        onSecondary = Color(0xFF1A1105),
        secondaryContainer = Color(0xFF473007),
        onSecondaryContainer = Color(0xFFFEF3C7),
        tertiary = Color(0xFF38BDF8),
        onTertiary = Color(0xFF09111F),
        tertiaryContainer = Color(0xFF0C3559),
        onTertiaryContainer = Color(0xFFE0F2FE),
        background = Color(0xFF120B0E),
        onBackground = DarkInk,
        surface = Color(0xFF1B1015),
        onSurface = DarkInk,
        surfaceVariant = Color(0xFF281820),
        onSurfaceVariant = Color(0xFFBDA6AE),
        surfaceContainerHigh = Color(0xFF341F29),
        outline = Color(0xFF4D2E3A),
        error = Color(0xFFFF6B81),
        onError = Color(0xFF120B0E)
    )

    AppColorPalette.JADE_SCHOLAR -> darkColorScheme(
        primary = Color(0xFF10B981),
        onPrimary = Color(0xFF041C13),
        primaryContainer = Color(0xFF064E3B),
        onPrimaryContainer = Color(0xFFD1FAE5),
        secondary = Color(0xFF38BDF8),
        onSecondary = Color(0xFF071A24),
        secondaryContainer = Color(0xFF0C3559),
        onSecondaryContainer = Color(0xFFE0F2FE),
        tertiary = Color(0xFFF59E0B),
        onTertiary = Color(0xFF1C1104),
        tertiaryContainer = Color(0xFF422A07),
        onTertiaryContainer = Color(0xFFFEF3C7),
        background = Color(0xFF071411),
        onBackground = DarkInk,
        surface = Color(0xFF0D201B),
        onSurface = DarkInk,
        surfaceVariant = Color(0xFF142E27),
        onSurfaceVariant = Color(0xFF9BC2B6),
        surfaceContainerHigh = Color(0xFF1B3B32),
        outline = Color(0xFF2A5247),
        error = Color(0xFFFB7185),
        onError = Color(0xFF071411)
    )

    AppColorPalette.SOLAR_AMBER -> darkColorScheme(
        primary = Color(0xFFF59E0B),
        onPrimary = Color(0xFF1F1203),
        primaryContainer = Color(0xFF4D2E05),
        onPrimaryContainer = Color(0xFFFEF3C7),
        secondary = Color(0xFFFB7185),
        onSecondary = Color(0xFF22090E),
        secondaryContainer = Color(0xFF4C0D1E),
        onSecondaryContainer = Color(0xFFFFE4E6),
        tertiary = Color(0xFF38BDF8),
        onTertiary = Color(0xFF071724),
        tertiaryContainer = Color(0xFF0C3559),
        onTertiaryContainer = Color(0xFFE0F2FE),
        background = Color(0xFF14110B),
        onBackground = DarkInk,
        surface = Color(0xFF1F1910),
        onSurface = DarkInk,
        surfaceVariant = Color(0xFF2B2316),
        onSurfaceVariant = Color(0xFFC4B69D),
        surfaceContainerHigh = Color(0xFF382E1E),
        outline = Color(0xFF4F412C),
        error = Color(0xFFFB7185),
        onError = Color(0xFF14110B)
    )

    AppColorPalette.SAKURA_INDIGO -> darkColorScheme(
        primary = Color(0xFFA855F7),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF3B1966),
        onPrimaryContainer = Color(0xFFF3E8FF),
        secondary = Color(0xFFF472B6),
        onSecondary = Color(0xFF260A18),
        secondaryContainer = Color(0xFF561838),
        onSecondaryContainer = Color(0xFFFCE7F3),
        tertiary = Color(0xFF38BDF8),
        onTertiary = Color(0xFF071724),
        tertiaryContainer = Color(0xFF0C3559),
        onTertiaryContainer = Color(0xFFE0F2FE),
        background = Color(0xFF100B1C),
        onBackground = DarkInk,
        surface = Color(0xFF19122B),
        onSurface = DarkInk,
        surfaceVariant = Color(0xFF241B3B),
        onSurfaceVariant = Color(0xFFB3A8CE),
        surfaceContainerHigh = Color(0xFF2F244C),
        outline = Color(0xFF45366B),
        error = Color(0xFFFB7185),
        onError = Color(0xFF100B1C)
    )
}

private fun buildLightPaletteScheme(palette: AppColorPalette): ColorScheme = when (palette) {
    AppColorPalette.CYBER_DOJO -> lightColorScheme(
        primary = DojoCyanDark,
        onPrimary = Color.White,
        primaryContainer = DojoCyanSoft,
        onPrimaryContainer = Color(0xFF082F49),
        secondary = SenseiGoldDark,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFEF3C7),
        onSecondaryContainer = Color(0xFF451A03),
        tertiary = CrimsonBandDark,
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFE4E6),
        onTertiaryContainer = Color(0xFF4C0519),
        background = LightCloudBackground,
        onBackground = LightInk,
        surface = LightCardSurface,
        onSurface = LightInk,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = LightMutedInk,
        surfaceContainerHigh = Color(0xFFDCE6F4),
        outline = Color(0xFFCBD5E1),
        error = Color(0xFFDC2626),
        onError = Color.White
    )

    AppColorPalette.BUSHIDO_CRIMSON -> lightColorScheme(
        primary = Color(0xFFBE123C),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFE4E6),
        onPrimaryContainer = Color(0xFF4C0519),
        secondary = Color(0xFFB45309),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFEF3C7),
        onSecondaryContainer = Color(0xFF451A03),
        tertiary = Color(0xFF0284C7),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE0F2FE),
        onTertiaryContainer = Color(0xFF082F49),
        background = Color(0xFFFDF7F8),
        onBackground = LightInk,
        surface = Color.White,
        onSurface = LightInk,
        surfaceVariant = Color(0xFFF6E6EA),
        onSurfaceVariant = Color(0xFF5D464D),
        surfaceContainerHigh = Color(0xFFEDD6DC),
        outline = Color(0xFFDFC1C8),
        error = Color(0xFFDC2626),
        onError = Color.White
    )

    AppColorPalette.JADE_SCHOLAR -> lightColorScheme(
        primary = Color(0xFF047857),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD1FAE5),
        onPrimaryContainer = Color(0xFF022C22),
        secondary = Color(0xFF0284C7),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE0F2FE),
        onSecondaryContainer = Color(0xFF082F49),
        tertiary = Color(0xFFB45309),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFEF3C7),
        onTertiaryContainer = Color(0xFF451A03),
        background = Color(0xFFF3FAF7),
        onBackground = LightInk,
        surface = Color.White,
        onSurface = LightInk,
        surfaceVariant = Color(0xFFE1F2EB),
        onSurfaceVariant = Color(0xFF3E5950),
        surfaceContainerHigh = Color(0xFFD0EAE0),
        outline = Color(0xFFBBD9CD),
        error = Color(0xFFDC2626),
        onError = Color.White
    )

    AppColorPalette.SOLAR_AMBER -> lightColorScheme(
        primary = Color(0xFFB45309),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFEF3C7),
        onPrimaryContainer = Color(0xFF451A03),
        secondary = Color(0xFFBE123C),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFFE4E6),
        onSecondaryContainer = Color(0xFF4C0519),
        tertiary = Color(0xFF0284C7),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE0F2FE),
        onTertiaryContainer = Color(0xFF082F49),
        background = Color(0xFFFDF9F1),
        onBackground = LightInk,
        surface = Color.White,
        onSurface = LightInk,
        surfaceVariant = Color(0xFFF5ECDB),
        onSurfaceVariant = Color(0xFF5C503C),
        surfaceContainerHigh = Color(0xFFEADDC4),
        outline = Color(0xFFDECBA9),
        error = Color(0xFFDC2626),
        onError = Color.White
    )

    AppColorPalette.SAKURA_INDIGO -> lightColorScheme(
        primary = Color(0xFF7E22CE),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFF3E8FF),
        onPrimaryContainer = Color(0xFF3B0764),
        secondary = Color(0xFFDB2777),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFCE7F3),
        onSecondaryContainer = Color(0xFF500724),
        tertiary = Color(0xFF0284C7),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE0F2FE),
        onTertiaryContainer = Color(0xFF082F49),
        background = Color(0xFFF8F5FE),
        onBackground = LightInk,
        surface = Color.White,
        onSurface = LightInk,
        surfaceVariant = Color(0xFFEDE5FA),
        onSurfaceVariant = Color(0xFF51446B),
        surfaceContainerHigh = Color(0xFFE0D4F5),
        outline = Color(0xFFD0C0EB),
        error = Color(0xFFDC2626),
        onError = Color.White
    )
}

val SenseiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SenseiPinguiTheme(
    colorPalette: AppColorPalette = AppColorPalette.CYBER_DOJO,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) {
        buildDarkPaletteScheme(colorPalette)
    } else {
        buildLightPaletteScheme(colorPalette)
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SenseiTypography,
        shapes = SenseiShapes,
        content = content
    )
}
