package io.github.yeqk.exifeditor.data

import android.content.Context
import io.github.yeqk.exifeditor.ui.theme.AppPalette
import io.github.yeqk.exifeditor.ui.theme.ThemeMode

class ThemePreferences(context: Context) {
    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadThemeMode(): ThemeMode {
        val stored = preferences.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        return ThemeMode.entries.firstOrNull { it.name == stored } ?: ThemeMode.SYSTEM
    }

    fun saveThemeMode(themeMode: ThemeMode) {
        preferences.edit()
            .putString(KEY_THEME_MODE, themeMode.name)
            .apply()
    }

    fun loadAppPalette(): AppPalette {
        val stored = preferences.getString(KEY_APP_PALETTE, AppPalette.EARTH.name)
        return AppPalette.entries.firstOrNull { it.name == stored } ?: AppPalette.EARTH
    }

    fun saveAppPalette(appPalette: AppPalette) {
        preferences.edit()
            .putString(KEY_APP_PALETTE, appPalette.name)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "exif_editor_preferences"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_APP_PALETTE = "app_palette"
    }
}
