package com.couchpad.remote.ui.theme

import android.content.res.AssetManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Colour tokens generated from one seed hue (the design's teal is 190). */
@Immutable
data class Palette(
    val primary: Color, val onPrimary: Color,
    val primaryContainer: Color, val onPrimaryContainer: Color,
    val secondary: Color, val secondaryContainer: Color, val onSecondaryContainer: Color,
    val tertiary: Color, val tertiaryContainer: Color, val onTertiaryContainer: Color,
    val surface: Color, val sLowest: Color, val sLow: Color, val sMid: Color, val sHigh: Color, val sHighest: Color,
    val onSurface: Color, val onSurfaceVar: Color, val outline: Color, val outlineVar: Color,
    val error: Color, val onError: Color, val errorContainer: Color, val onErrorContainer: Color,
    val good: Color,
) {
    companion object {
        private fun hsl(h: Float, s: Float, l: Float) = Color.hsl(((h % 360f) + 360f) % 360f, s / 100f, l / 100f)

        fun light(h: Float) = Palette(
            primary = hsl(h, 55f, 32f), onPrimary = Color.White,
            primaryContainer = hsl(h, 75f, 88f), onPrimaryContainer = hsl(h, 70f, 13f),
            secondary = hsl(h, 18f, 36f), secondaryContainer = hsl(h, 28f, 88f), onSecondaryContainer = hsl(h, 25f, 17f),
            tertiary = hsl(h + 70, 35f, 40f), tertiaryContainer = hsl(h + 70, 70f, 90f), onTertiaryContainer = hsl(h + 70, 45f, 20f),
            surface = hsl(h, 30f, 98f), sLowest = Color.White, sLow = hsl(h, 22f, 95f), sMid = hsl(h, 18f, 92.5f),
            sHigh = hsl(h, 16f, 89.5f), sHighest = hsl(h, 14f, 86.5f),
            onSurface = hsl(h, 18f, 11f), onSurfaceVar = hsl(h, 10f, 32f),
            outline = hsl(h, 8f, 48f), outlineVar = hsl(h, 12f, 80f),
            error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
            good = Color(0xFF1E7A44),
        )

        fun dark(h: Float) = Palette(
            primary = hsl(h, 65f, 74f), onPrimary = hsl(h, 70f, 14f),
            primaryContainer = hsl(h, 45f, 26f), onPrimaryContainer = hsl(h, 75f, 90f),
            secondary = hsl(h, 25f, 75f), secondaryContainer = hsl(h, 14f, 25f), onSecondaryContainer = hsl(h, 25f, 88f),
            tertiary = hsl(h + 70, 50f, 78f), tertiaryContainer = hsl(h + 70, 30f, 28f), onTertiaryContainer = hsl(h + 70, 70f, 90f),
            surface = hsl(h, 12f, 8f), sLowest = hsl(h, 12f, 5f), sLow = hsl(h, 10f, 11f), sMid = hsl(h, 10f, 13f),
            sHigh = hsl(h, 9f, 17f), sHighest = hsl(h, 8f, 21f),
            onSurface = hsl(h, 18f, 90f), onSurfaceVar = hsl(h, 10f, 72f),
            outline = hsl(h, 6f, 56f), outlineVar = hsl(h, 8f, 28f),
            error = Color(0xFFF2B8B5), onError = Color(0xFF601410), errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
            good = Color(0xFF7DDC9F),
        )
    }

    fun toScheme(dark: Boolean): ColorScheme {
        val base = if (dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = primary, onPrimary = onPrimary,
            primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
            secondary = secondary, onSecondary = surface,
            secondaryContainer = secondaryContainer, onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary, onTertiary = surface,
            tertiaryContainer = tertiaryContainer, onTertiaryContainer = onTertiaryContainer,
            background = surface, onBackground = onSurface,
            surface = surface, onSurface = onSurface, surfaceVariant = sHigh, onSurfaceVariant = onSurfaceVar,
            surfaceContainerLowest = sLowest, surfaceContainerLow = sLow, surfaceContainer = sMid,
            surfaceContainerHigh = sHigh, surfaceContainerHighest = sHighest, surfaceBright = sHighest, surfaceDim = surface,
            outline = outline, outlineVariant = outlineVar,
            error = error, onError = onError, errorContainer = errorContainer, onErrorContainer = onErrorContainer,
            inverseSurface = onSurface, inverseOnSurface = surface, inversePrimary = primaryContainer,
            scrim = Color.Black,
        )
    }
}

/** The five seed colours offered in settings. */
val SeedHues = listOf(190f to "Teal", 262f to "Violet", 142f to "Green", 24f to "Orange", 338f to "Rose")

/** Extra tokens the Material scheme doesn't have (connected/good green). */
val LocalPalette = staticCompositionLocalOf { Palette.dark(190f) }

/**
 * Roboto Flex, loaded from assets (Compose applies variable-font weights to asset
 * fonts, not to res/font ones; HyperOS would otherwise substitute MiSans).
 */
object Fonts {
    private const val PATH = "fonts/roboto_flex.ttf"
    private lateinit var assets: AssetManager

    @OptIn(ExperimentalTextApi::class)
    private fun flex(weight: Int) = Font(
        PATH, assets,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
    )

    fun init(assetManager: AssetManager) {
        assets = assetManager
        Body = FontFamily(flex(400), flex(500), flex(600), flex(700), flex(800))
    }

    var Body: FontFamily = FontFamily.SansSerif; private set
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CouchpadTheme(hue: Float = 190f, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val palette = remember(hue, dark) { if (dark) Palette.dark(hue) else Palette.light(hue) }
    val scheme = remember(palette, dark) { palette.toScheme(dark) }
    val typography = remember { Typography(fontFamily = Fonts.Body) }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            typography = typography,
            content = content,
        )
    }
}
