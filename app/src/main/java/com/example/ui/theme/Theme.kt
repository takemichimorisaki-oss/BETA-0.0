package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.model.AppColorPalette
import com.example.model.CountryTheme

@Immutable
data class SenseiSemanticColors(
    val success: Color = EmeraldMastery,
    val gold: Color = SenseiGold,
    val toriiAccent: Color = CrimsonBand,
    val sakuraAccent: Color = Color(0xFFF472B6),
    val lanternGlow: Color = SenseiGold,
    val isDark: Boolean = true
)

val LocalSenseiSemanticColors = staticCompositionLocalOf { SenseiSemanticColors() }
val LocalCountryTheme = staticCompositionLocalOf { CountryTheme.JAPAN }

private fun buildSemanticColors(palette: AppColorPalette): SenseiSemanticColors = when (palette) {
    AppColorPalette.SAKURA -> SenseiSemanticColors(
        success = Color(0xFF047857),
        gold = Color(0xFF9A3412),
        toriiAccent = Color(0xFFBE185D),
        sakuraAccent = Color(0xFFDB2777),
        lanternGlow = Color(0xFFB45309),
        isDark = false
    )
    AppColorPalette.EL_SALVADOR -> SenseiSemanticColors(
        success = Color(0xFF047857),
        gold = Color(0xFFB45309),
        toriiAccent = Color(0xFF0284C7),
        sakuraAccent = Color(0xFF38BDF8),
        lanternGlow = Color(0xFFF59E0B),
        isDark = false
    )
    AppColorPalette.MEXICO -> SenseiSemanticColors(
        success = Color(0xFF047857),
        gold = Color(0xFFB45309),
        toriiAccent = Color(0xFFDC2626),
        sakuraAccent = Color(0xFF10B981),
        lanternGlow = Color(0xFFF59E0B),
        isDark = false
    )
    AppColorPalette.COREA -> SenseiSemanticColors(
        success = Color(0xFF047857),
        gold = Color(0xFFB45309),
        toriiAccent = Color(0xFF1D4ED8),
        sakuraAccent = Color(0xFFB91C1C),
        lanternGlow = Color(0xFF3B82F6),
        isDark = false
    )
    AppColorPalette.CHINA -> SenseiSemanticColors(
        success = Color(0xFF34D399),
        gold = Color(0xFFFBBF24),
        toriiAccent = Color(0xFFDC2626),
        sakuraAccent = Color(0xFFEF4444),
        lanternGlow = Color(0xFFFBBF24),
        isDark = true
    )
    AppColorPalette.INDIGO -> SenseiSemanticColors(
        success = Color(0xFF047857),
        gold = Color(0xFF92400E),
        toriiAccent = Color(0xFFB91C1C),
        sakuraAccent = Color(0xFFBE185D),
        lanternGlow = Color(0xFFB45309),
        isDark = false
    )
    AppColorPalette.MATCHA -> SenseiSemanticColors(
        success = Color(0xFF15803D),
        gold = Color(0xFF9A3412),
        toriiAccent = Color(0xFFB91C1C),
        sakuraAccent = Color(0xFF0F766E),
        lanternGlow = Color(0xFFA16207),
        isDark = false
    )
    AppColorPalette.TORII -> SenseiSemanticColors(
        success = Color(0xFF34D399),
        gold = Color(0xFFFBBF24),
        toriiAccent = Color(0xFFEF4444),
        sakuraAccent = Color(0xFFFDA4AF),
        lanternGlow = Color(0xFFFBBF24),
        isDark = true
    )
    AppColorPalette.KYOTO_NIGHT -> SenseiSemanticColors(
        success = Color(0xFF34D399),
        gold = Color(0xFFFBBF24),
        toriiAccent = Color(0xFFF43F5E),
        sakuraAccent = Color(0xFFF472B6),
        lanternGlow = Color(0xFFFBBF24),
        isDark = true
    )
}

private fun buildPaletteColorScheme(palette: AppColorPalette): ColorScheme = when (palette) {
    AppColorPalette.SAKURA -> lightColorScheme(
        primary = Color(0xFFBE185D),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFCE7F3),
        onPrimaryContainer = Color(0xFF500724),
        secondary = Color(0xFF9D174D),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFDF2F8),
        onSecondaryContainer = Color(0xFF4A0E29),
        tertiary = Color(0xFF0F766E),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFCCFBF1),
        onTertiaryContainer = Color(0xFF042F2E),
        background = Color(0xFFFFF8FA),
        onBackground = Color(0xFF281019),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF281019),
        surfaceVariant = Color(0xFFFCEEF3),
        onSurfaceVariant = Color(0xFF5B3745),
        surfaceContainerHigh = Color(0xFFF8DCE6),
        outline = Color(0xFFE5B8C8),
        error = Color(0xFFB91C1C),
        onError = Color.White
    )

    AppColorPalette.EL_SALVADOR -> lightColorScheme(
        primary = Color(0xFF0369A1),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE0F2FE),
        onPrimaryContainer = Color(0xFF082F49),
        secondary = Color(0xFF1E3A8A),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFDBEAFE),
        onSecondaryContainer = Color(0xFF172554),
        tertiary = Color(0xFF0284C7),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFF0F9FF),
        onTertiaryContainer = Color(0xFF0C4A6E),
        background = Color(0xFFF4FAFF),
        onBackground = Color(0xFF0B192C),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF0B192C),
        surfaceVariant = Color(0xFFE6F0FA),
        onSurfaceVariant = Color(0xFF1E3A5F),
        surfaceContainerHigh = Color(0xFFD5E6F7),
        outline = Color(0xFF93B4D7),
        error = Color(0xFFB91C1C),
        onError = Color.White
    )

    AppColorPalette.MEXICO -> lightColorScheme(
        primary = Color(0xFF047857),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFECFDF5),
        onPrimaryContainer = Color(0xFF052E16),
        secondary = Color(0xFFB91C1C),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFEE2E2),
        onSecondaryContainer = Color(0xFF450A0A),
        tertiary = Color(0xFFB45309),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFEF3C7),
        onTertiaryContainer = Color(0xFF451A03),
        background = Color(0xFFF4FBF7),
        onBackground = Color(0xFF072B1F),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF072B1F),
        surfaceVariant = Color(0xFFE0F5EA),
        onSurfaceVariant = Color(0xFF134E3A),
        surfaceContainerHigh = Color(0xFFCAEDD9),
        outline = Color(0xFF6EE7B7),
        error = Color(0xFFB91C1C),
        onError = Color.White
    )

    AppColorPalette.COREA -> lightColorScheme(
        primary = Color(0xFF1D4ED8),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDBEAFE),
        onPrimaryContainer = Color(0xFF172554),
        secondary = Color(0xFFB91C1C),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFEE2E2),
        onSecondaryContainer = Color(0xFF450A0A),
        tertiary = Color(0xFF2563EB),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFEFF6FF),
        onTertiaryContainer = Color(0xFF1E3A8A),
        background = Color(0xFFF8FAFC),
        onBackground = Color(0xFF0F172A),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFFEEF2F8),
        onSurfaceVariant = Color(0xFF334155),
        surfaceContainerHigh = Color(0xFFE2E8F0),
        outline = Color(0xFFCBD5E1),
        error = Color(0xFFB91C1C),
        onError = Color.White
    )

    AppColorPalette.CHINA -> darkColorScheme(
        primary = Color(0xFFEF4444),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF7F1D1D),
        onPrimaryContainer = Color(0xFFFEE2E2),
        secondary = Color(0xFFFBBF24),
        onSecondary = Color(0xFF1C1104),
        secondaryContainer = Color(0xFF78350F),
        onSecondaryContainer = Color(0xFFFEF3C7),
        tertiary = Color(0xFFF87171),
        onTertiary = Color(0xFF1F0909),
        tertiaryContainer = Color(0xFF991B1B),
        onTertiaryContainer = Color(0xFFFFE4E6),
        background = Color(0xFF181010),
        onBackground = Color(0xFFFEF2F2),
        surface = Color(0xFF241515),
        onSurface = Color(0xFFFEF2F2),
        surfaceVariant = Color(0xFF361D1D),
        onSurfaceVariant = Color(0xFFF3C6C6),
        surfaceContainerHigh = Color(0xFF472424),
        outline = Color(0xFF7D4343),
        error = Color(0xFFFF6B81),
        onError = Color(0xFF120B0E)
    )

    AppColorPalette.INDIGO -> lightColorScheme(
        primary = Color(0xFF1E3A8A),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDBEAFE),
        onPrimaryContainer = Color(0xFF172554),
        secondary = Color(0xFF92400E),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFEF3C7),
        onSecondaryContainer = Color(0xFF451A03),
        tertiary = Color(0xFF0369A1),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE0F2FE),
        onTertiaryContainer = Color(0xFF082F49),
        background = Color(0xFFFAF4E6),
        onBackground = Color(0xFF131C31),
        surface = Color(0xFFFFFDF7),
        onSurface = Color(0xFF131C31),
        surfaceVariant = Color(0xFFF1E7D0),
        onSurfaceVariant = Color(0xFF3D4963),
        surfaceContainerHigh = Color(0xFFE6D9BC),
        outline = Color(0xFFCBBBA0),
        error = Color(0xFFB91C1C),
        onError = Color.White
    )

    AppColorPalette.MATCHA -> lightColorScheme(
        primary = Color(0xFF1B5E3F),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD1FAE5),
        onPrimaryContainer = Color(0xFF064E3B),
        secondary = Color(0xFF3F6212),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFECFCCB),
        onSecondaryContainer = Color(0xFF1A2E05),
        tertiary = Color(0xFF0F766E),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFCCFBF1),
        onTertiaryContainer = Color(0xFF042F2E),
        background = Color(0xFFF1F7F2),
        onBackground = Color(0xFF102519),
        surface = Color(0xFFFCFDFB),
        onSurface = Color(0xFF102519),
        surfaceVariant = Color(0xFFDFEDE2),
        onSurfaceVariant = Color(0xFF33503F),
        surfaceContainerHigh = Color(0xFFCFE2D3),
        outline = Color(0xFFB0CBB6),
        error = Color(0xFFB91C1C),
        onError = Color.White
    )

    AppColorPalette.TORII -> darkColorScheme(
        primary = Color(0xFFEF4444),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF5F1119),
        onPrimaryContainer = Color(0xFFFFE4E6),
        secondary = Color(0xFFFBBF24),
        onSecondary = Color(0xFF1C1104),
        secondaryContainer = Color(0xFF473007),
        onSecondaryContainer = Color(0xFFFEF3C7),
        tertiary = Color(0xFFFDA4AF),
        onTertiary = Color(0xFF2B0910),
        tertiaryContainer = Color(0xFF4C0D1E),
        onTertiaryContainer = Color(0xFFFFE4E6),
        background = Color(0xFF0D090A),
        onBackground = Color(0xFFFDF4F5),
        surface = Color(0xFF171012),
        onSurface = Color(0xFFFDF4F5),
        surfaceVariant = Color(0xFF25171A),
        onSurfaceVariant = Color(0xFFD4B8BE),
        surfaceContainerHigh = Color(0xFF311E22),
        outline = Color(0xFF523239),
        error = Color(0xFFFF6B81),
        onError = Color(0xFF120B0E)
    )

    AppColorPalette.KYOTO_NIGHT -> darkColorScheme(
        primary = DojoCyan,
        onPrimary = DojoMidnight,
        primaryContainer = DojoCyanContainer,
        onPrimaryContainer = DojoCyanSoft,
        secondary = Color(0xFFFBBF24),
        onSecondary = DojoMidnight,
        secondaryContainer = SenseiGoldContainer,
        onSecondaryContainer = Color(0xFFFEF3C7),
        tertiary = Color(0xFFF472B6),
        onTertiary = Color(0xFF260A18),
        tertiaryContainer = Color(0xFF561838),
        onTertiaryContainer = Color(0xFFFCE7F3),
        background = DojoMidnight,
        onBackground = DarkInk,
        surface = DojoDeepNavy,
        onSurface = DarkInk,
        surfaceVariant = DojoSlateSurface,
        onSurfaceVariant = Color(0xFFADC0D8),
        surfaceContainerHigh = DojoElevatedSurface,
        outline = Color(0xFF334155),
        error = Color(0xFFFB7185),
        onError = DojoMidnight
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
    colorPalette: AppColorPalette = AppColorPalette.KYOTO_NIGHT,
    updateSystemBars: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = buildPaletteColorScheme(colorPalette)
    val semanticColors = buildSemanticColors(colorPalette)
    val view = LocalView.current
    if (updateSystemBars && !view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !colorPalette.isDarkPalette
            }
        }
    }

    CompositionLocalProvider(
        LocalSenseiSemanticColors provides semanticColors,
        LocalCountryTheme provides colorPalette.countryTheme
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SenseiTypography,
            shapes = SenseiShapes,
            content = content
        )
    }
}
