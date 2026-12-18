package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val BoutiqueColorScheme = lightColorScheme(
    primary = DeepSage,
    onPrimary = Color.White,
    primaryContainer = SageContainer,
    onPrimaryContainer = OnSageContainer,
    secondary = Terracotta,
    onSecondary = Color.White,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = OnTerracottaContainer,
    tertiary = ChampagneGold,
    onTertiary = CharcoalText,
    background = SandBackground,
    onBackground = CharcoalText,
    surface = SandBackground,
    onSurface = CharcoalText,
    surfaceVariant = LinenSurface,
    onSurfaceVariant = MutedText,
    surfaceContainerLowest = PureWhiteSurface,
    surfaceContainerLow = Color(0xFFF6F3EE),
    surfaceContainer = LinenSurface,
    surfaceContainerHigh = Color(0xFFEDE8E1),
    outline = SoftBorder,
    outlineVariant = Color(0xFFEBE6DF),
    error = StockOutRed,
    onError = Color.White,
    errorContainer = StockOutContainer,
    onErrorContainer = StockOutRed
)

val BoutiqueShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun DarAlAnaqaTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = BoutiqueColorScheme,
            typography = BoutiqueTypography,
            shapes = BoutiqueShapes,
            content = content
        )
    }
}
