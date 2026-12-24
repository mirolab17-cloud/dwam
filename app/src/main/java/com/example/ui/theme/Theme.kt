package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val DawamLightColors = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldOnContainer,
    secondary = SlateSecondary,
    onSecondary = Color.White,
    secondaryContainer = SlateContainer,
    onSecondaryContainer = SlateOnContainer,
    tertiary = AmberTertiary,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    background = SurfaceLight,
    onBackground = OnSurfaceLight,
    surface = SurfaceCardLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    error = TrustRed,
    onError = Color.White,
    errorContainer = TrustRedBg,
    onErrorContainer = TrustRed
)

private val DawamDarkColors = darkColorScheme(
    primary = Color(0xFF9CC5AD),
    onPrimary = Color(0xFF183629),
    primaryContainer = Color(0xFF345B46),
    onPrimaryContainer = Color(0xFFE1ECE5),
    secondary = Color(0xFFB7C9BE),
    onSecondary = Color(0xFF26382D),
    secondaryContainer = Color(0xFF394D40),
    onSecondaryContainer = Color(0xFFE7EDE8),
    tertiary = Color(0xFFD9C49A),
    onTertiary = Color(0xFF3D301C),
    tertiaryContainer = Color(0xFF59482D),
    onTertiaryContainer = Color(0xFFF3EBDD),
    background = SurfaceDark,
    onBackground = OnSurfaceDark,
    surface = SurfaceCardDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    error = Color(0xFFE6A09A),
    onError = Color(0xFF541F1C),
    errorContainer = Color(0xFF6D302B),
    onErrorContainer = Color(0xFFF8E7E5)
)

val DawamShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun DawamTheme(
    // The agreed default is always the light Soft Premium identity.
    // Dark colors remain available for an explicit future user preference.
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DawamDarkColors else DawamLightColors

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DawamTypography,
            shapes = DawamShapes,
            content = content
        )
    }
}
