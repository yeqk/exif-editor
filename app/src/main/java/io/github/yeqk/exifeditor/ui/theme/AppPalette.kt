package io.github.yeqk.exifeditor.ui.theme

import androidx.compose.ui.graphics.Color

enum class AppPalette(
    val label: String,
    val swatches: List<Color>,
) {
    EARTH(
        label = "Earth",
        swatches = listOf(Copper40, Sand40, Sage40),
    ),
    SLATE(
        label = "Slate",
        swatches = listOf(SlateBlue40, Mist40, Mint40),
    ),
    OCEAN(
        label = "Ocean",
        swatches = listOf(Ocean40, Foam40, Coral40),
    ),
    GRAPHITE(
        label = "Graphite",
        swatches = listOf(Graphite40, Silver40, BlueGrey40),
    ),
}
