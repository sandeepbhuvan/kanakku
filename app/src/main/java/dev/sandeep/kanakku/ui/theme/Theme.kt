package dev.sandeep.kanakku.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sandeep.kanakku.data.ThemeMode

/** Tokens from the Kanakku design system (Claude Design). */
@Immutable
data class KColors(
    val background: Color, val surface: Color, val surfaceSunk: Color, val outline: Color,
    val ink: Color, val inkMuted: Color,
    val mint: Color, val mintStrong: Color, val onMintStrong: Color,
    val lavender: Color, val lavenderStrong: Color,
    val peach: Color, val peachStrong: Color,
    val butter: Color, val butterStrong: Color,
    val positive: Color, val positiveContainer: Color,
    val negative: Color, val negativeContainer: Color,
    val dark: Boolean,
)

private val Light = KColors(
    background = Color(0xFFF5F8F6), surface = Color(0xFFFFFFFF), surfaceSunk = Color(0xFFEAF0EC), outline = Color(0xFFD3DCD6),
    ink = Color(0xFF1D2925), inkMuted = Color(0xFF56655E),
    mint = Color(0xFFCFE8DC), mintStrong = Color(0xFF2E6B57), onMintStrong = Color(0xFFFFFFFF),
    lavender = Color(0xFFE4DCF5), lavenderStrong = Color(0xFF5A4A95),
    peach = Color(0xFFFAD9CF), peachStrong = Color(0xFF9A4632),
    butter = Color(0xFFF6E7B5), butterStrong = Color(0xFF6E5310),
    positive = Color(0xFF23774A), positiveContainer = Color(0xFFD4EEDC),
    negative = Color(0xFFB23838), negativeContainer = Color(0xFFF8D9D9),
    dark = false,
)

private val Dark = KColors(
    background = Color(0xFF121614), surface = Color(0xFF1B201E), surfaceSunk = Color(0xFF242A27), outline = Color(0xFF34403A),
    ink = Color(0xFFE7EEEA), inkMuted = Color(0xFFA2B1A9),
    mint = Color(0xFF2A4A3E), mintStrong = Color(0xFF9FD8BF), onMintStrong = Color(0xFF0E2A20),
    lavender = Color(0xFF3A3356), lavenderStrong = Color(0xFFC9BCF0),
    peach = Color(0xFF4E3129), peachStrong = Color(0xFFF4B9A7),
    butter = Color(0xFF4A3F1C), butterStrong = Color(0xFFEDD58A),
    positive = Color(0xFF7FD3A0), positiveContainer = Color(0xFF1F3B2A),
    negative = Color(0xFFF2A3A3), negativeContainer = Color(0xFF4A2526),
    dark = true,
)

val LocalK = staticCompositionLocalOf { Light }
val K: KColors @Composable get() = LocalK.current

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(32.dp),
)

private val base = Typography()
private val typography = base.copy(
    titleLarge = base.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
    labelLarge = base.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
)

object Amount {
    val hero = TextStyle(fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val tile = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val row = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
}

@Composable
fun KanakkuTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val k = if (dark) Dark else Light
    val scheme = if (dark) darkColorScheme(
        primary = k.mintStrong, onPrimary = k.onMintStrong, primaryContainer = k.mint, onPrimaryContainer = k.ink,
        secondary = k.lavenderStrong, secondaryContainer = k.lavender, onSecondaryContainer = k.ink,
        tertiary = k.peachStrong, tertiaryContainer = k.peach, onTertiaryContainer = k.ink,
        background = k.background, onBackground = k.ink, surface = k.surface, onSurface = k.ink,
        surfaceVariant = k.surfaceSunk, onSurfaceVariant = k.inkMuted, surfaceContainer = k.surface,
        surfaceContainerLow = k.surface, surfaceContainerHigh = k.surfaceSunk, surfaceContainerHighest = k.surfaceSunk,
        surfaceContainerLowest = k.background, outline = k.outline, outlineVariant = k.outline,
        error = k.negative, errorContainer = k.negativeContainer, onErrorContainer = k.ink,
    ) else lightColorScheme(
        primary = k.mintStrong, onPrimary = k.onMintStrong, primaryContainer = k.mint, onPrimaryContainer = k.ink,
        secondary = k.lavenderStrong, secondaryContainer = k.lavender, onSecondaryContainer = k.ink,
        tertiary = k.peachStrong, tertiaryContainer = k.peach, onTertiaryContainer = k.ink,
        background = k.background, onBackground = k.ink, surface = k.surface, onSurface = k.ink,
        surfaceVariant = k.surfaceSunk, onSurfaceVariant = k.inkMuted, surfaceContainer = k.surface,
        surfaceContainerLow = k.surface, surfaceContainerHigh = k.surfaceSunk, surfaceContainerHighest = k.surfaceSunk,
        surfaceContainerLowest = k.background, outline = k.outline, outlineVariant = k.outline,
        error = k.negative, errorContainer = k.negativeContainer, onErrorContainer = k.ink,
    )
    CompositionLocalProvider(LocalK provides k) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes) {
            // Text that sets no colour follows the theme's ink, not Compose's default black.
            CompositionLocalProvider(LocalContentColor provides k.ink, content = content)
        }
    }
}
