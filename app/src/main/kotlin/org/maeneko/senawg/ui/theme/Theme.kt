package org.maeneko.senawg.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.core.settings.ThemeMode
import org.maeneko.senawg.core.settings.InterfaceMode
import org.maeneko.senawg.core.wallpaper.DimTone
import org.maeneko.senawg.core.wallpaper.Palette
import org.maeneko.senawg.core.wallpaper.WALLPAPER_DEFAULTS
import org.maeneko.senawg.core.wallpaper.WallpaperColors
import org.maeneko.senawg.core.wallpaper.WallpaperState
import org.maeneko.senawg.core.wallpaper.accentTokens
import org.maeneko.senawg.core.wallpaper.backdropTooDark

/** What the desktop's tokens.css has beyond Material's roles: the status chips, the danger text, the muted ink. */
@Immutable
class SenColors(
    val onSurfaceMuted: Color,
    val navText: Color,
    val outline: Color,
    val outlineVariant: Color,
    val surfaceBright: Color,
    val accentIcon: Color,
    val dangerText: Color,
    val dangerOutline: Color,
    val okBg: Color, val okFg: Color, val okDot: Color,
    val neutralBg: Color, val neutralFg: Color, val neutralDot: Color,
    val errorBg: Color, val errorFg: Color, val errorDot: Color,
    val scrim: Color,
)

private val LightSen = SenColors(
    onSurfaceMuted = Color(0xFF6C5C48), navText = Color(0xFF5A4A3A), outline = Color(0xFFD8CDBE), outlineVariant = Color(0xFFECE2D3),
    surfaceBright = Color(0xFFFDFAF6), accentIcon = Color(0xFFD9822B), dangerText = Color(0xFFAB4535), dangerOutline = Color(0xFFE6C4BC),
    okBg = Color(0xFFC0DD97), okFg = Color(0xFF2C4D0A), okDot = Color(0xFF639922),
    neutralBg = Color(0xFFE4DAC9), neutralFg = Color(0xFF6C5C48), neutralDot = Color(0xFFA99A85),
    errorBg = Color(0xFFFFDAD6), errorFg = Color(0xFF410002), errorDot = Color(0xFFBA1A1A),
    scrim = Color(0x6B3A2E22),
)

private val DarkSen = SenColors(
    onSurfaceMuted = Color(0xFFB6A994), navText = Color(0xFFEDE2D4), outline = Color(0xFF4D4334), outlineVariant = Color(0xFF342C20),
    surfaceBright = Color(0xFF2B251D), accentIcon = Color(0xFFFFB76B), dangerText = Color(0xFFFFB4AB), dangerOutline = Color(0xFF6B3A34),
    okBg = Color(0xFF2D4413), okFg = Color(0xFFC8E3A0), okDot = Color(0xFF8FC24F),
    neutralBg = Color(0xFF34291C), neutralFg = Color(0xFFD0C0A4), neutralDot = Color(0xFFB0A085),
    errorBg = Color(0xFF5C1414), errorFg = Color(0xFFFFB4AB), errorDot = Color(0xFFFF5449),
    scrim = Color(0x8C000000),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF8B5000), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDCBE), onPrimaryContainer = Color(0xFF6B3A00),
    secondary = Color(0xFF5E3A10), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF6E1C9), onSecondaryContainer = Color(0xFF5E3A10),
    tertiary = Color(0xFF7A4A14), tertiaryContainer = Color(0xFFFFDCAD), onTertiaryContainer = Color(0xFF7A4A14),
    background = Color(0xFFFAF6F0), onBackground = Color(0xFF3A2E22),
    surface = Color(0xFFFAF6F0), onSurface = Color(0xFF3A2E22), onSurfaceVariant = Color(0xFF6C5C48),
    surfaceContainerLowest = Color(0xFFFDFAF6), surfaceContainerLow = Color(0xFFF5EEE5),
    surfaceContainer = Color(0xFFF0E8DD), surfaceContainerHigh = Color(0xFFECE2D3), surfaceContainerHighest = Color(0xFFE6DAC8),
    surfaceBright = Color(0xFFFDFAF6),
    outline = Color(0xFFD8CDBE), outlineVariant = Color(0xFFECE2D3),
    error = Color(0xFFBA1A1A), onError = Color(0xFFFFFFFF), errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    scrim = Color(0xFF3A2E22),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFF4A85C), onPrimary = Color(0xFF3A2410),
    primaryContainer = Color(0xFF5E3A10), onPrimaryContainer = Color(0xFFFFD9B0),
    secondary = Color(0xFFFFD9B0), onSecondary = Color(0xFF3A2410),
    secondaryContainer = Color(0xFF3F3324), onSecondaryContainer = Color(0xFFFFD9B0),
    tertiary = Color(0xFFFFDCAD), tertiaryContainer = Color(0xFF5A3D12), onTertiaryContainer = Color(0xFFFFDCAD),
    background = Color(0xFF1A1611), onBackground = Color(0xFFEDE2D4),
    surface = Color(0xFF1A1611), onSurface = Color(0xFFEDE2D4), onSurfaceVariant = Color(0xFFB6A994),
    surfaceContainerLowest = Color(0xFF14110D), surfaceContainerLow = Color(0xFF1F1A14),
    surfaceContainer = Color(0xFF251F18), surfaceContainerHigh = Color(0xFF302820), surfaceContainerHighest = Color(0xFF3A3127),
    surfaceBright = Color(0xFF2B251D),
    outline = Color(0xFF4D4334), outlineVariant = Color(0xFF342C20),
    error = Color(0xFFFFB4AB), onError = Color(0xFF5C1414), errorContainer = Color(0xFF5C1414), onErrorContainer = Color(0xFFFFB4AB),
    scrim = Color(0xFF000000),
)

private val LocalSenColors = staticCompositionLocalOf { LightSen }

/**
 * The navigator's ink and glass. The strip floats on the bare picture, so it takes the backdrop's own light — the
 * desktop's `fsw-bare` tokens — instead of the window's: a light theme over a dark picture keeps a dark glass and
 * cream ink, and a dark theme over a bright one keeps a pale glass and dark ink.
 */
@Immutable
data class NavSkin(val text: Color, val strong: Color, val glassBase: Color, val activeBase: Color, val bare: Boolean = false)

private val LightNav = NavSkin(LightSen.navText, LightScheme.onSurface, LightScheme.surfaceContainer, LightScheme.surfaceContainerHigh)
private val DarkNav = NavSkin(DarkSen.navText, DarkScheme.onSurface, DarkScheme.surfaceContainer, DarkScheme.surfaceContainerHigh)

/** [NavSkin] of the theme currently in force — the backdrop's, not the window's. */
val LocalNavSkin = staticCompositionLocalOf { LightNav }

/** Which of the two looks the icons are drawn in; the settings own it, the app supplies it. */
val LocalInterfaceMode = compositionLocalOf { InterfaceMode.MODERN }

/** The desktop's extra tokens, next to MaterialTheme.colorScheme. */
val MaterialTheme.sen: SenColors
    @Composable @ReadOnlyComposable get() = LocalSenColors.current

/** Two weights only, 400 and 500, never bold; sentence case. Scale 28 / 20 / 17 / 16 / 14 / 13 / 12, nothing below 12. */
private fun style(size: Int, weight: FontWeight = FontWeight.Normal, line: Float = 1.4f) =
    TextStyle(fontFamily = FontFamily.Default, fontSize = size.sp, lineHeight = (size * line).sp, fontWeight = weight)

private val SenTypography = Typography(
    headlineMedium = style(28, FontWeight.Medium, 1.2f),
    titleLarge = style(20, FontWeight.Medium, 1.3f),
    titleMedium = style(17, FontWeight.Medium, 1.3f),
    titleSmall = style(16, FontWeight.Medium, 1.3f),
    bodyLarge = style(16),
    bodyMedium = style(14),
    bodySmall = style(13),
    labelLarge = style(14, FontWeight.Medium, 1.2f),
    labelMedium = style(13),
    labelSmall = style(12),
)

/** pill 100, card 24, inner 16, logo 9 — the desktop's radii. */
private val SenShapes = Shapes(
    extraSmall = RoundedCornerShape(9.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun SenTheme(
    mode: ThemeMode,
    dynamicColor: Boolean,
    wallpaper: WallpaperState = WALLPAPER_DEFAULTS,
    palette: Palette? = null,
    interfaceMode: InterfaceMode = InterfaceMode.MODERN,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    // The theme can differ from the system's (the user picks light or dark in Настройки): the bars follow the theme.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as android.app.Activity).window
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        }
    }
    val base: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkScheme
        else -> LightScheme
    }
    // The wallpaper outranks both Material You and the brand: its picture's own seeds colour the accents, and the
    // surfaces take the fade so the picture shows through around the cards.
    val scheme: ColorScheme = if (wallpaper.hasImage) {
        val seeds = palette?.seeds
        val coloured = if (seeds != null) base.withAccents(accentTokens(seeds, dark)) else base
        coloured.withTranslucentSurfaces(wallpaper.fade)
    } else {
        base
    }
    CompositionLocalProvider(
        LocalSenColors provides if (dark) DarkSen else LightSen,
        // The bar lies on the picture itself, so its glass and ink follow the backdrop: the picture and the scrim
        // composed, tested against the midpoint (the desktop's backdropTooDark).
        LocalNavSkin provides (if (bareDark(wallpaper, palette, scheme, dark)) DarkNav else LightNav).copy(bare = wallpaper.hasImage && palette != null),
        LocalInterfaceMode provides interfaceMode,
    ) {
        MaterialTheme(colorScheme = scheme, typography = SenTypography, shapes = SenShapes, content = content)
    }
}

/** True when the composed backdrop (picture under the scrim) falls on the dark side of the midpoint. */
private fun bareDark(wallpaper: WallpaperState, palette: Palette?, scheme: ColorScheme, dark: Boolean): Boolean {
    if (!wallpaper.hasImage || palette == null) return dark
    val tone = when (wallpaper.tone) {
        DimTone.LIGHT -> Color(0xFFFDFAF6)
        DimTone.DARK -> Color(0xFF14110D)
        DimTone.AUTO -> scheme.surface.copy(alpha = 1f)
    }
    return backdropTooDark(palette.lum, wallpaper.dim, tone.luminance())
}

/** The accent roles from the picture's seeds, over whatever scheme (brand or Material You) was in force. */
private fun ColorScheme.withAccents(c: WallpaperColors): ColorScheme = copy(
    primary = Color(c.primary),
    onPrimary = Color(c.onPrimary),
    primaryContainer = Color(c.primaryContainer),
    onPrimaryContainer = Color(c.onPrimaryContainer),
    secondaryContainer = Color(c.secondaryContainer),
    onSecondaryContainer = Color(c.onSecondaryContainer),
    tertiaryContainer = Color(c.tertiaryContainer),
    onTertiaryContainer = Color(c.onTertiaryContainer),
)

/** The surface family at [fade] alpha, so the picture under the interface is seen around the cards. */
private fun ColorScheme.withTranslucentSurfaces(fade: Float): ColorScheme = copy(
    background = background.copy(alpha = fade),
    surface = surface.copy(alpha = fade),
    surfaceContainerLowest = surfaceContainerLowest.copy(alpha = fade),
    surfaceContainerLow = surfaceContainerLow.copy(alpha = fade),
    surfaceContainer = surfaceContainer.copy(alpha = fade),
    surfaceContainerHigh = surfaceContainerHigh.copy(alpha = fade),
    surfaceContainerHighest = surfaceContainerHighest.copy(alpha = fade),
    surfaceBright = surfaceBright.copy(alpha = fade),
)

val PillShape = RoundedCornerShape(100.dp)
