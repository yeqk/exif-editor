package io.github.yeqk.exifeditor.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val EarthDarkColorScheme = darkColorScheme(
    primary = Copper80,
    secondary = Sand80,
    tertiary = Sage80,
)

private val EarthLightColorScheme = lightColorScheme(
    primary = Copper40,
    secondary = Sand40,
    tertiary = Sage40,
)

private val SlateDarkColorScheme = darkColorScheme(
    primary = SlateBlue80,
    secondary = Mist80,
    tertiary = Mint80,
)

private val SlateLightColorScheme = lightColorScheme(
    primary = SlateBlue40,
    secondary = Mist40,
    tertiary = Mint40,
)

private val OceanDarkColorScheme = darkColorScheme(
    primary = Ocean80,
    secondary = Foam80,
    tertiary = Coral80,
)

private val OceanLightColorScheme = lightColorScheme(
    primary = Ocean40,
    secondary = Foam40,
    tertiary = Coral40,
)

private val GraphiteDarkColorScheme = darkColorScheme(
    primary = Graphite80,
    secondary = Silver80,
    tertiary = BlueGrey80,
)

private val GraphiteLightColorScheme = lightColorScheme(
    primary = Graphite40,
    secondary = Silver40,
    tertiary = BlueGrey40,
)

@Composable
fun EXIFEditorTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    appPalette: AppPalette = AppPalette.EARTH,
    @Suppress("UNUSED_PARAMETER")
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = when (appPalette) {
        AppPalette.EARTH -> if (darkTheme) EarthDarkColorScheme else EarthLightColorScheme
        AppPalette.SLATE -> if (darkTheme) SlateDarkColorScheme else SlateLightColorScheme
        AppPalette.OCEAN -> if (darkTheme) OceanDarkColorScheme else OceanLightColorScheme
        AppPalette.GRAPHITE -> if (darkTheme) GraphiteDarkColorScheme else GraphiteLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
