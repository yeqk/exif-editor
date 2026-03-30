package io.github.yeqk.exifeditor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.yeqk.exifeditor.data.AndroidFolderTreeScanner
import io.github.yeqk.exifeditor.data.AndroidMetadataReader
import io.github.yeqk.exifeditor.data.AndroidMetadataWriter
import io.github.yeqk.exifeditor.data.SyncPngTimelineToolOperation
import io.github.yeqk.exifeditor.data.SyncCaptureDateToolOperation
import io.github.yeqk.exifeditor.data.ThemePreferences
import io.github.yeqk.exifeditor.ui.EXIFEditorApp
import io.github.yeqk.exifeditor.ui.theme.AppPalette
import io.github.yeqk.exifeditor.ui.inspect.InspectEditViewModel
import io.github.yeqk.exifeditor.ui.theme.EXIFEditorTheme
import io.github.yeqk.exifeditor.ui.theme.ThemeMode
import io.github.yeqk.exifeditor.ui.tools.ToolsViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appContext = applicationContext
            val metadataReader = remember(appContext) { AndroidMetadataReader(appContext) }
            val metadataWriter = remember(appContext) { AndroidMetadataWriter(appContext) }
            val folderTreeScanner = remember(appContext) { AndroidFolderTreeScanner(appContext) }
            val themePreferences = remember(appContext) { ThemePreferences(appContext) }
            val syncCaptureDateTool = remember(appContext, metadataWriter) {
                SyncCaptureDateToolOperation(appContext, metadataWriter)
            }
            val syncPngTimelineTool = remember(appContext) {
                SyncPngTimelineToolOperation(appContext)
            }
            var themeMode by remember(appContext) {
                mutableStateOf(themePreferences.loadThemeMode())
            }
            var appPalette by remember(appContext) {
                mutableStateOf(themePreferences.loadAppPalette())
            }

            val inspectEditViewModel: InspectEditViewModel = viewModel(
                factory = simpleViewModelFactory {
                    InspectEditViewModel(metadataReader, metadataWriter)
                },
            )
            val toolsViewModel: ToolsViewModel = viewModel(
                factory = simpleViewModelFactory {
                    ToolsViewModel(folderTreeScanner, syncCaptureDateTool, syncPngTimelineTool)
                },
            )

            EXIFEditorTheme(
                themeMode = themeMode,
                appPalette = appPalette,
                dynamicColor = false,
            ) {
                EXIFEditorApp(
                    inspectEditViewModel = inspectEditViewModel,
                    toolsViewModel = toolsViewModel,
                    themeMode = themeMode,
                    appPalette = appPalette,
                    onThemeModeChange = { newThemeMode: ThemeMode ->
                        themeMode = newThemeMode
                        themePreferences.saveThemeMode(newThemeMode)
                    },
                    onAppPaletteChange = { newPalette: AppPalette ->
                        appPalette = newPalette
                        themePreferences.saveAppPalette(newPalette)
                    },
                )
            }
        }
    }
}

private fun <T : ViewModel> simpleViewModelFactory(create: () -> T): ViewModelProvider.Factory {
    return object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
    }
}
