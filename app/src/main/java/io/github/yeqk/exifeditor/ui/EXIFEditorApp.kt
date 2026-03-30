package io.github.yeqk.exifeditor.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import io.github.yeqk.exifeditor.domain.model.AppTab
import io.github.yeqk.exifeditor.domain.model.EditableMetadataDraft
import io.github.yeqk.exifeditor.domain.model.ExifDateTimeFormatter
import io.github.yeqk.exifeditor.domain.model.FolderSelection
import io.github.yeqk.exifeditor.domain.model.MediaKind
import io.github.yeqk.exifeditor.domain.model.MediaTarget
import io.github.yeqk.exifeditor.domain.model.MetadataEntry
import io.github.yeqk.exifeditor.domain.model.MetadataGroup
import io.github.yeqk.exifeditor.domain.model.MetadataReadResult
import io.github.yeqk.exifeditor.domain.model.ToolCatalog
import io.github.yeqk.exifeditor.domain.model.ToolPreviewRow
import io.github.yeqk.exifeditor.domain.model.ToolPreviewStatus
import io.github.yeqk.exifeditor.domain.model.ToolRunPhase
import io.github.yeqk.exifeditor.domain.model.ToolRunProgress
import io.github.yeqk.exifeditor.domain.model.ToolRunSummary
import io.github.yeqk.exifeditor.ui.inspect.InspectEditUiState
import io.github.yeqk.exifeditor.ui.inspect.InspectEditViewModel
import io.github.yeqk.exifeditor.ui.theme.AppPalette
import io.github.yeqk.exifeditor.ui.theme.ThemeMode
import io.github.yeqk.exifeditor.ui.tools.DateSyncToolUiState
import io.github.yeqk.exifeditor.ui.tools.ToolsViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.io.File
import java.util.Locale

private val screenContentPadding = PaddingValues(
    start = 16.dp,
    top = 16.dp,
    end = 16.dp,
    bottom = 120.dp,
)
private val bottomBarShape = CircleShape
private val snackbarBottomOffset = 104.dp

private enum class PreviewResultsFilter(val label: String) {
    ALL("All"),
    WILL_CHANGE("Will change"),
    NO_CHANGE("Will not change"),
    UNSUPPORTED("Unsupported"),
}

private enum class FileBrowserMode {
    FILE,
    DIRECTORY,
}

private data class FolderToolContent(
    val title: String,
    val description: String,
    val runModeDescription: String,
    val currentValueLabel: String,
    val proposedValueLabel: String,
    val confirmationMessage: (DateSyncToolUiState) -> String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EXIFEditorApp(
    inspectEditViewModel: InspectEditViewModel,
    toolsViewModel: ToolsViewModel,
    themeMode: ThemeMode,
    appPalette: AppPalette,
    onThemeModeChange: (ThemeMode) -> Unit,
    onAppPaletteChange: (AppPalette) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by rememberSaveable { mutableStateOf(AppTab.INSPECT) }
    var showOverflow by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showCustomizationDialog by remember { mutableStateOf(false) }
    var hasDirectFileAccess by remember { mutableStateOf(hasManageAllFilesAccess()) }
    var fileBrowserMode by remember { mutableStateOf<FileBrowserMode?>(null) }

    val inspectState = inspectEditViewModel.uiState
    val selectedTool = toolsViewModel.selectedTool
    val activeToolState = toolsViewModel.activeToolState

    val manageAllFilesAccessLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        hasDirectFileAccess = hasManageAllFilesAccess()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasDirectFileAccess = hasManageAllFilesAccess()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(inspectEditViewModel.message) {
        inspectEditViewModel.message?.let {
            snackbarHostState.showSnackbar(it)
            inspectEditViewModel.dismissMessage()
        }
    }

    LaunchedEffect(toolsViewModel.message) {
        toolsViewModel.message?.let {
            snackbarHostState.showSnackbar(it)
            toolsViewModel.dismissMessage()
        }
    }

    val title = when {
        currentTab == AppTab.TOOLS && selectedTool != null -> selectedTool.title
        else -> currentTab.title
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceContainerLowest,
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ),
            ),
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = snackbarBottomOffset),
                )
            },
            topBar = {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        if (currentTab == AppTab.TOOLS && selectedTool != null) {
                            IconButton(onClick = { toolsViewModel.closeTool() }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        Box {
                            IconButton(onClick = { showOverflow = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(
                                expanded = showOverflow,
                                onDismissRequest = { showOverflow = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Customization") },
                                    leadingIcon = { Icon(Icons.Outlined.Palette, contentDescription = null) },
                                    onClick = {
                                        showOverflow = false
                                        showCustomizationDialog = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("About") },
                                    leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                                    onClick = {
                                        showOverflow = false
                                        showAboutDialog = true
                                    },
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    ),
                )
            },
        ) { innerPadding ->
            when (currentTab) {
                AppTab.INSPECT -> InspectEditScreen(
                    modifier = Modifier.padding(innerPadding),
                    uiState = inspectState,
                    onOpenDocument = {
                        if (hasDirectFileAccess) {
                            fileBrowserMode = FileBrowserMode.FILE
                        } else {
                            manageAllFilesAccessLauncher.launch(createManageAllFilesAccessIntent(context))
                        }
                    },
                    onEnterEditMode = inspectEditViewModel::enterEditMode,
                    onExitEditMode = inspectEditViewModel::requestExitEditMode,
                    onResetDraft = inspectEditViewModel::resetDraft,
                    onSaveChanges = inspectEditViewModel::saveChanges,
                    onDiscardConfirmed = inspectEditViewModel::confirmDiscardAction,
                    onDiscardDismissed = inspectEditViewModel::dismissDiscardDialog,
                    onDraftChanged = inspectEditViewModel::updateDraft,
                )

                AppTab.TOOLS -> ToolsScreen(
                    modifier = Modifier.padding(innerPadding),
                    toolsViewModel = toolsViewModel,
                    hasDirectFileAccess = hasDirectFileAccess,
                    onChooseFolder = {
                        if (hasDirectFileAccess) {
                            fileBrowserMode = FileBrowserMode.DIRECTORY
                        } else {
                            manageAllFilesAccessLauncher.launch(createManageAllFilesAccessIntent(context))
                        }
                    },
                    onRequestDirectFileAccess = {
                        manageAllFilesAccessLauncher.launch(createManageAllFilesAccessIntent(context))
                    },
                )
            }
        }

        FloatingBottomBar(
            currentTab = currentTab,
            onSelectTab = { currentTab = it },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    fileBrowserMode?.let { mode ->
        FileSystemPickerDialog(
            mode = mode,
            initialDirectory = when (mode) {
                FileBrowserMode.FILE -> defaultFileBrowserDirectory()
                FileBrowserMode.DIRECTORY -> activeToolState.folderSelection
                    ?.uri
                    ?.path
                    ?.let(::File)
                    ?.takeIf { it.exists() && it.isDirectory }
                    ?: defaultFileBrowserDirectory()
            },
            onDismiss = { fileBrowserMode = null },
            onFileSelected = { file ->
                fileBrowserMode = null
                inspectEditViewModel.openTarget(Uri.fromFile(file))
            },
            onDirectorySelected = { directory ->
                fileBrowserMode = null
                toolsViewModel.setFolder(
                    uri = Uri.fromFile(directory),
                    label = buildFolderLabel(directory),
                )
            },
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close")
                }
            },
            title = { Text("About EXIF Editor") },
            text = {
                Text(
                    "EXIF Editor is a local-first metadata viewer and editor for images and videos. " +
                        "This version supports image EXIF editing, video inspection, and a folder tool " +
                        "for previewing and applying capture-date fixes.",
                )
            },
        )
    }

    if (showCustomizationDialog) {
        AlertDialog(
            onDismissRequest = { showCustomizationDialog = false },
            confirmButton = {
                TextButton(onClick = { showCustomizationDialog = false }) {
                    Text("Done")
                }
            },
            title = { Text("Customization") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Theme mode",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    ThemeMode.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onThemeModeChange(option)
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(
                                selected = themeMode == option,
                                onClick = { onThemeModeChange(option) },
                            )
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = "Color palette",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    AppPalette.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onAppPaletteChange(option)
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(
                                selected = appPalette == option,
                                onClick = { onAppPaletteChange(option) },
                            )
                            PaletteSwatchRow(swatches = option.swatches)
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun PaletteSwatchRow(
    swatches: List<Color>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        swatches.forEach { swatch ->
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(swatch)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun FloatingBottomBar(
    currentTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.9f),
            shape = bottomBarShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 6.dp,
            shadowElevation = 10.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BottomBarOption(
                    modifier = Modifier.weight(1f),
                    selected = currentTab == AppTab.INSPECT,
                    onClick = { onSelectTab(AppTab.INSPECT) },
                    icon = Icons.Outlined.Image,
                    label = AppTab.INSPECT.label,
                )
                BottomBarOption(
                    modifier = Modifier.weight(1f),
                    selected = currentTab == AppTab.TOOLS,
                    onClick = { onSelectTab(AppTab.TOOLS) },
                    icon = Icons.Outlined.Build,
                    label = AppTab.TOOLS.label,
                )
            }
        }
    }
}

@Composable
private fun BottomBarOption(
    selected: Boolean,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    ) {
    Surface(
        modifier = modifier
            .clip(bottomBarShape)
            .clickable(onClick = onClick),
        shape = bottomBarShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f)
        },
        tonalElevation = if (selected) 2.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(if (selected) 24.dp else 22.dp),
                tint = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun InspectEditScreen(
    modifier: Modifier = Modifier,
    uiState: InspectEditUiState,
    onOpenDocument: () -> Unit,
    onEnterEditMode: () -> Unit,
    onExitEditMode: () -> Unit,
    onResetDraft: () -> Unit,
    onSaveChanges: () -> Unit,
    onDiscardConfirmed: () -> Unit,
    onDiscardDismissed: () -> Unit,
    onDraftChanged: ((EditableMetadataDraft) -> EditableMetadataDraft) -> Unit,
) {
    when (uiState) {
        InspectEditUiState.Empty -> EmptyInspectScreen(modifier, onOpenDocument)
        InspectEditUiState.Loading -> LoadingScreen(modifier)
        is InspectEditUiState.Error -> ErrorScreen(
            modifier = modifier,
            title = "Unable to read file",
            message = uiState.message,
            actionLabel = "Open another file",
            onAction = onOpenDocument,
        )

        is InspectEditUiState.Loaded -> {
            if (uiState.showDiscardDialog) {
                AlertDialog(
                    onDismissRequest = onDiscardDismissed,
                    confirmButton = {
                        Button(onClick = onDiscardConfirmed) {
                            Text("Discard edits")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = onDiscardDismissed) {
                            Text("Keep editing")
                        }
                    },
                    title = { Text("Discard unsaved changes?") },
                    text = {
                        Text(uiState.discardDialogMessage)
                    },
                )
            }
            if (uiState.isEditMode && uiState.result.draft != null) {
                EditMetadataDialog(
                    target = uiState.result.target,
                    draft = uiState.draft,
                    isEditable = uiState.result.isEditable,
                    canSave = uiState.canSave,
                    isSaving = uiState.isSaving,
                    onClose = onExitEditMode,
                    onResetDraft = onResetDraft,
                    onSaveChanges = onSaveChanges,
                    onDraftChanged = onDraftChanged,
                )
            }
            LoadedInspectScreen(
                modifier = modifier,
                state = uiState,
                onOpenDocument = onOpenDocument,
                onEnterEditMode = onEnterEditMode,
            )
        }
    }
}

@Composable
private fun EmptyInspectScreen(
    modifier: Modifier,
    onOpenDocument: () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Image,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
                Text(
                    text = "Inspect one file at a time",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Open an image or video to inspect metadata. Writable images can be switched into edit mode when you want to update supported EXIF fields.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onOpenDocument) {
                    Text("Open image or video")
                }
            }
        }
    }
}

@Composable
private fun LoadedInspectScreen(
    modifier: Modifier,
    state: InspectEditUiState.Loaded,
    onOpenDocument: () -> Unit,
    onEnterEditMode: () -> Unit,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = screenContentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            PreviewHeaderCard(
                result = state.result,
                onOpenDocument = onOpenDocument,
                onEnterEditMode = onEnterEditMode,
            )
        }
        state.result.supportMessage?.let { supportMessage ->
            item { MessageCard(message = supportMessage) }
        }
        MetadataGroup.entries.forEach { group ->
            val entries = state.result.sections[group].orEmpty()
            if (entries.isNotEmpty()) {
                item {
                    MetadataSectionCard(title = group.title, entries = entries)
                }
            }
        }
    }
}

@Composable
private fun PreviewHeaderCard(
    result: MetadataReadResult,
    onOpenDocument: () -> Unit,
    onEnterEditMode: () -> Unit,
) {
    var showImagePreview by remember(result.target.uri) { mutableStateOf(false) }

    ElevatedCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = result.target.displayName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (result.target.mediaKind == MediaKind.IMAGE) {
                    AsyncImage(
                        model = result.target.uri,
                        contentDescription = "Preview ${result.target.displayName}",
                        modifier = Modifier
                            .size(88.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { showImagePreview = true },
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Surface(
                        modifier = Modifier.size(88.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("VIDEO", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = result.target.mimeType ?: mediaKindLabel(result.target.mediaKind),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = buildPreviewFileFacts(result),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (result.isEditable) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenDocument,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "Open another",
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = onEnterEditMode,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "Edit metadata",
                            maxLines = 1,
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onOpenDocument,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Open another file",
                        maxLines = 1,
                    )
                }
            }
        }
    }

    if (showImagePreview && result.target.mediaKind == MediaKind.IMAGE) {
        ImagePreviewDialog(
            imageUri = result.target.uri,
            title = result.target.displayName,
            onDismiss = { showImagePreview = false },
        )
    }
}

@Composable
private fun ImagePreviewDialog(
    imageUri: Uri,
    title: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black.copy(alpha = 0.92f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
            ) {
                AsyncImage(
                    model = imageUri,
                    contentDescription = "Large preview of $title",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 44.dp),
                    contentScale = ContentScale.Fit,
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    Text("Close", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun MetadataSectionCard(
    title: String,
    entries: List<MetadataEntry>,
) {
    ElevatedCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.75f),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    entries.forEachIndexed { index, entry ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                            )
                        }
                        MetadataDetailRow(
                            label = entry.label,
                            value = entry.value,
                            valueEmphasis = entry.isEditable,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditMetadataDialog(
    target: MediaTarget,
    draft: EditableMetadataDraft,
    isEditable: Boolean,
    canSave: Boolean,
    isSaving: Boolean,
    onClose: () -> Unit,
    onResetDraft: () -> Unit,
    onSaveChanges: () -> Unit,
    onDraftChanged: ((EditableMetadataDraft) -> EditableMetadataDraft) -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text("Edit metadata") },
                        navigationIcon = {
                            IconButton(onClick = onClose) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "Close editor",
                                )
                            }
                        },
                        actions = {
                            TextButton(
                                onClick = onSaveChanges,
                                enabled = canSave,
                            ) {
                                if (isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Text("Save")
                                }
                            }
                        },
                    )
                },
            ) { innerPadding ->
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        EditableMetadataCard(
                            target = target,
                            draft = draft,
                            isEditable = isEditable,
                            isSaving = isSaving,
                            onResetDraft = onResetDraft,
                            onDraftChanged = onDraftChanged,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditableMetadataCard(
    target: MediaTarget,
    draft: EditableMetadataDraft,
    isEditable: Boolean,
    isSaving: Boolean,
    onResetDraft: () -> Unit,
    onDraftChanged: ((EditableMetadataDraft) -> EditableMetadataDraft) -> Unit,
) {
    ElevatedCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (target.mediaKind) {
                MediaKind.VIDEO -> VideoEditableMetadataFields(
                    draft = draft,
                    isEditable = isEditable,
                    isSaving = isSaving,
                    onDraftChanged = onDraftChanged,
                )

                else -> ImageEditableMetadataFields(
                    target = target,
                    draft = draft,
                    isEditable = isEditable,
                    isSaving = isSaving,
                    onDraftChanged = onDraftChanged,
                )
            }
            if (!draft.isValid()) {
                Text(
                    text = "One or more date fields are invalid.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(
                    onClick = onResetDraft,
                    enabled = isEditable && !isSaving,
                ) {
                    Text("Reset")
                }
            }
        }
    }
}

@Composable
private fun ImageEditableMetadataFields(
    target: MediaTarget,
    draft: EditableMetadataDraft,
    isEditable: Boolean,
    isSaving: Boolean,
    onDraftChanged: ((EditableMetadataDraft) -> EditableMetadataDraft) -> Unit,
) {
    var linkDigitizedToOriginal by rememberSaveable { mutableStateOf(true) }

    Text(
        text = "Capture time",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    ExifDateTimeField(
        label = "Original capture time",
        value = draft.dateTimeOriginal,
        enabled = isEditable && !isSaving,
        onValueChanged = { value ->
            onDraftChanged {
                it.copy(
                    dateTimeOriginal = value,
                    dateTimeDigitized = if (linkDigitizedToOriginal) value else it.dateTimeDigitized,
                )
            }
        },
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Match digitized time with capture time",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = linkDigitizedToOriginal,
            onCheckedChange = { checked ->
                linkDigitizedToOriginal = checked
                if (checked) {
                    onDraftChanged { it.copy(dateTimeDigitized = it.dateTimeOriginal) }
                }
            },
            enabled = isEditable && !isSaving,
        )
    }
    if (!linkDigitizedToOriginal) {
        ExifDateTimeField(
            label = "Digitized time",
            value = draft.dateTimeDigitized,
            enabled = isEditable && !isSaving,
            onValueChanged = { value -> onDraftChanged { it.copy(dateTimeDigitized = value) } },
        )
    }
    if (isPngImageTarget(target)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        Text(
            text = "PNG timeline fields",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Use the same yyyy:MM:dd HH:mm:ss format. XMP fields will be converted automatically when saved.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ExifDateTimeField(
            label = "XMP exif:DateTimeOriginal",
            value = draft.pngXmpDateTimeOriginal,
            enabled = isEditable && !isSaving,
            onValueChanged = { value -> onDraftChanged { it.copy(pngXmpDateTimeOriginal = value) } },
        )
        ExifDateTimeField(
            label = "XMP xmp:CreateDate",
            value = draft.pngXmpCreateDate,
            enabled = isEditable && !isSaving,
            onValueChanged = { value -> onDraftChanged { it.copy(pngXmpCreateDate = value) } },
        )
        ExifDateTimeField(
            label = "PNG text Creation Time",
            value = draft.pngTextCreationTime,
            enabled = isEditable && !isSaving,
            onValueChanged = { value -> onDraftChanged { it.copy(pngTextCreationTime = value) } },
        )
    }
}

@Composable
private fun VideoEditableMetadataFields(
    draft: EditableMetadataDraft,
    isEditable: Boolean,
    isSaving: Boolean,
    onDraftChanged: ((EditableMetadataDraft) -> EditableMetadataDraft) -> Unit,
) {
    var matchModificationTime by rememberSaveable { mutableStateOf(true) }

    Text(
        text = "Embedded video time",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    ExifDateTimeField(
        label = "Embedded creation time",
        value = draft.videoCreationTime,
        enabled = isEditable && !isSaving,
        onValueChanged = { value ->
            onDraftChanged {
                it.copy(
                    videoCreationTime = value,
                    videoModificationTime = if (matchModificationTime) value else it.videoModificationTime,
                )
            }
        },
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Match modification time with creation time",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = matchModificationTime,
            onCheckedChange = { checked ->
                matchModificationTime = checked
                if (checked) {
                    onDraftChanged { it.copy(videoModificationTime = it.videoCreationTime) }
                }
            },
            enabled = isEditable && !isSaving,
        )
    }
    if (!matchModificationTime) {
        ExifDateTimeField(
            label = "Embedded modification time",
            value = draft.videoModificationTime,
            enabled = isEditable && !isSaving,
            onValueChanged = { value -> onDraftChanged { it.copy(videoModificationTime = value) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExifDateTimeField(
    label: String,
    value: String,
    enabled: Boolean,
    onValueChanged: (String) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    val parsedDateTime = remember(value) { ExifDateTimeFormatter.parseOrNull(value) }
    val displayFormatter = remember {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.75f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = parsedDateTime?.format(displayFormatter) ?: "Not set",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { showPicker = true },
                    enabled = enabled,
                ) {
                    Text(if (parsedDateTime == null) "Pick date & time" else "Change")
                }
                if (parsedDateTime != null) {
                    OutlinedButton(
                        onClick = { onValueChanged("") },
                        enabled = enabled,
                    ) {
                        Text("Clear")
                    }
                }
            }
        }
    }

    if (showPicker) {
        ExifDateTimePickerDialog(
            label = label,
            initialValue = parsedDateTime,
            onDismiss = { showPicker = false },
            onConfirm = { selected ->
                onValueChanged(ExifDateTimeFormatter.format(selected))
                showPicker = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExifDateTimePickerDialog(
    label: String,
    initialValue: LocalDateTime?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDateTime) -> Unit,
) {
    val initialDate = initialValue?.toLocalDate() ?: LocalDate.now()
    val initialTime = initialValue?.toLocalTime() ?: LocalTime.of(12, 0)
    var secondsText by rememberSaveable {
        mutableStateOf(initialTime.second.toString().padStart(2, '0'))
    }
    val seconds = secondsText.toIntOrNull()?.takeIf { it in 0..59 }
    val zoneId = remember { ZoneId.systemDefault() }
    val initialSelectedMillis = remember(initialDate, zoneId) {
        initialDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialSelectedMillis)
    val timePickerState = rememberTimePickerState(
        initialHour = initialTime.hour,
        initialMinute = initialTime.minute,
        is24Hour = true,
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = seconds != null,
                onClick = {
                    val selectedMillis = datePickerState.selectedDateMillis ?: initialSelectedMillis
                    val selectedDate = Instant.ofEpochMilli(selectedMillis)
                        .atZone(zoneId)
                        .toLocalDate()
                    onConfirm(
                        LocalDateTime.of(
                            selectedDate,
                            LocalTime.of(timePickerState.hour, timePickerState.minute, seconds ?: 0),
                        ),
                    )
                },
            ) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    ) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            item {
                DatePicker(state = datePickerState)
            }
            item {
                ElevatedCard(
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Time",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TimeInput(state = timePickerState)
                        OutlinedTextField(
                            value = secondsText,
                            onValueChange = { newValue ->
                                if (newValue.length <= 2 && newValue.all { it.isDigit() }) {
                                    secondsText = newValue
                                }
                            },
                            label = { Text("Seconds") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            isError = seconds == null,
                            supportingText = if (seconds == null) {
                                { Text("Enter 00 to 59") }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataTextField(
    label: String,
    value: String,
    enabled: Boolean,
    onValueChanged: (String) -> Unit,
    singleLine: Boolean = true,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChanged,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label) },
        singleLine = singleLine,
        minLines = minLines,
    )
}

@Composable
private fun MessageCard(message: String) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        ),
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(18.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun ErrorScreen(
    modifier: Modifier,
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        ElevatedCard {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun LoadingScreen(modifier: Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun StatusChip(label: String) {
    AssistChip(
        onClick = {},
        enabled = false,
        label = { Text(label) },
    )
}

@Composable
private fun StatRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatCell(leftLabel, leftValue, Modifier.weight(1f))
        StatCell(rightLabel, rightValue, Modifier.weight(1f))
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun ToolsScreen(
    modifier: Modifier = Modifier,
    toolsViewModel: ToolsViewModel,
    hasDirectFileAccess: Boolean,
    onChooseFolder: () -> Unit,
    onRequestDirectFileAccess: () -> Unit,
) {
    val selectedToolId = toolsViewModel.selectedTool?.id
    val activeState = toolsViewModel.activeToolState
    val toolContent = remember(selectedToolId) { folderToolContent(selectedToolId) }

    if (activeState.showApplyConfirmation) {
        AlertDialog(
            onDismissRequest = toolsViewModel::dismissApplyDialog,
            confirmButton = {
                Button(onClick = toolsViewModel::confirmApply) {
                    Text("Apply changes")
                }
            },
            dismissButton = {
                TextButton(onClick = toolsViewModel::dismissApplyDialog) {
                    Text("Cancel")
                }
            },
            title = { Text("Apply metadata changes?") },
            text = {
                Text(toolContent.confirmationMessage(activeState))
            },
        )
    }

    if (
        selectedToolId == ToolCatalog.syncCaptureDate.id ||
        selectedToolId == ToolCatalog.syncPngTimelineFields.id
    ) {
        FolderToolScreen(
            modifier = modifier,
            title = toolContent.title,
            description = toolContent.description,
            runModeDescription = toolContent.runModeDescription,
            currentValueLabel = toolContent.currentValueLabel,
            proposedValueLabel = toolContent.proposedValueLabel,
            state = activeState,
            hasDirectFileAccess = hasDirectFileAccess,
            onChooseFolder = onChooseFolder,
            onRequestDirectFileAccess = onRequestDirectFileAccess,
            onRecursiveChanged = toolsViewModel::setRecursive,
            onPreserveLastModifiedChanged = toolsViewModel::setPreserveLastModified,
            onRunDryRun = toolsViewModel::runDryRun,
            onApplyRequested = toolsViewModel::requestApply,
        )
    } else {
        ToolsHubScreen(
            modifier = modifier,
            onOpenTool = toolsViewModel::openTool,
        )
    }
}

@Composable
private fun ToolsHubScreen(
    modifier: Modifier,
    onOpenTool: (String) -> Unit,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = screenContentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(ToolCatalog.all, key = { it.id }) { tool ->
            ElevatedCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Build,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = tool.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = tool.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Button(onClick = { onOpenTool(tool.id) }) {
                        Text("Open tool")
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderToolScreen(
    modifier: Modifier,
    title: String,
    description: String,
    runModeDescription: String,
    currentValueLabel: String,
    proposedValueLabel: String,
    state: DateSyncToolUiState,
    hasDirectFileAccess: Boolean,
    onChooseFolder: () -> Unit,
    onRequestDirectFileAccess: () -> Unit,
    onRecursiveChanged: (Boolean) -> Unit,
    onPreserveLastModifiedChanged: (Boolean) -> Unit,
    onRunDryRun: () -> Unit,
    onApplyRequested: () -> Unit,
) {
    val resultsKey = state.previewSignature ?: "no-preview"
    var showResultsDialog by rememberSaveable(resultsKey) { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = screenContentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ElevatedCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            FolderSelectionCard(
                folderSelection = state.folderSelection,
                hasDirectFileAccess = hasDirectFileAccess,
                onChooseFolder = onChooseFolder,
                onRequestDirectFileAccess = onRequestDirectFileAccess,
                recursive = state.config.recursive,
                onRecursiveChanged = onRecursiveChanged,
            )
        }
        item {
            RunModeCard(
                description = runModeDescription,
                preserveLastModified = state.config.preserveLastModified,
                hasFreshPreview = state.hasFreshPreview,
                canApply = state.canApply,
                isRunning = state.isRunning,
                progress = state.progress,
                onPreserveLastModifiedChanged = onPreserveLastModifiedChanged,
                onRunDryRun = onRunDryRun,
                onApplyRequested = onApplyRequested,
            )
        }
        state.summary?.let { summary ->
            item { SummaryCard(summary) }
        }
        if (state.rows.isNotEmpty()) {
            item {
                ResultsToggleCard(
                    resultCount = state.rows.size,
                    enabled = !state.isRunning,
                    onOpenResults = { showResultsDialog = true },
                )
            }
        }
    }

    if (showResultsDialog) {
        PreviewResultsDialog(
            rows = state.rows,
            currentValueLabel = currentValueLabel,
            proposedValueLabel = proposedValueLabel,
            onDismiss = { showResultsDialog = false },
        )
    }
}

@Composable
private fun FolderSelectionCard(
    folderSelection: FolderSelection?,
    hasDirectFileAccess: Boolean,
    onChooseFolder: () -> Unit,
    onRequestDirectFileAccess: () -> Unit,
    recursive: Boolean,
    onRecursiveChanged: (Boolean) -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Folder selection",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = folderSelection?.label ?: "No folder selected yet.",
                style = MaterialTheme.typography.bodyLarge,
            )
            if (!hasDirectFileAccess) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Direct file access is required",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            text = "This internal build scans real filesystem folders. Grant all-files access before choosing a folder.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        OutlinedButton(onClick = onRequestDirectFileAccess) {
                            Text("Grant all-files access")
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Switch(
                    checked = recursive,
                    onCheckedChange = onRecursiveChanged,
                    enabled = hasDirectFileAccess,
                )
                Column {
                    Text("Recursive scan")
                    Text(
                        text = "Include nested folders when scanning.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Button(
                onClick = onChooseFolder,
                enabled = hasDirectFileAccess,
            ) {
                Text("Browse folders")
            }
        }
    }
}

@Composable
private fun RunModeCard(
    description: String,
    preserveLastModified: Boolean,
    hasFreshPreview: Boolean,
    canApply: Boolean,
    isRunning: Boolean,
    progress: ToolRunProgress?,
    onPreserveLastModifiedChanged: (Boolean) -> Unit,
    onRunDryRun: () -> Unit,
    onApplyRequested: () -> Unit,
) {
    val isApplying = progress?.phase == ToolRunPhase.APPLYING
    val showApplyButton = canApply || isApplying

    ElevatedCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Run mode",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Switch(
                    checked = preserveLastModified,
                    onCheckedChange = onPreserveLastModifiedChanged,
                    enabled = !isRunning,
                )
                Column {
                    Text("Keep original modified time")
                    Text(
                        text = "After writing metadata, try to restore the file's previous modified timestamp.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            progress?.let { activeProgress ->
                ProgressCard(progress = activeProgress)
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onRunDryRun,
                    enabled = !isRunning,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isRunning && !isApplying) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Text("Previewing...")
                        }
                    } else {
                        Text("Preview changes")
                    }
                }
                if (showApplyButton) {
                    OutlinedButton(
                        onClick = onApplyRequested,
                        enabled = canApply && !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isApplying) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Text("Applying...")
                            }
                        } else {
                            Text("Apply changes")
                        }
                    }
                }
            }
            if (hasFreshPreview && !canApply) {
                Text(
                    text = "No pending changes from the latest preview.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProgressCard(progress: ToolRunProgress) {
    val progressValue = remember(progress) { progress.fractionOrNull() }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = progress.label(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            if (progressValue != null) {
                LinearProgressIndicator(
                    progress = { progressValue },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun SummaryCard(summary: ToolRunSummary) {
    ElevatedCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Results summary",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            StatRow("Scanned", summary.scannedCount.toString(), "Eligible", summary.eligibleCount.toString())
            StatRow("Will change", summary.willChangeCount.toString(), "No change", summary.noChangeCount.toString())
            StatRow("Unsupported", summary.unsupportedCount.toString(), "Errors", summary.errorCount.toString())
        }
    }
}

@Composable
private fun ResultsToggleCard(
    resultCount: Int,
    enabled: Boolean,
    onOpenResults: () -> Unit,
) {
    ElevatedCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Detailed results",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedButton(
                onClick = onOpenResults,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("View $resultCount result(s)")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewResultsDialog(
    rows: List<ToolPreviewRow>,
    currentValueLabel: String,
    proposedValueLabel: String,
    onDismiss: () -> Unit,
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeFilter by rememberSaveable { mutableStateOf(PreviewResultsFilter.ALL) }
    var previewImageTarget by remember { mutableStateOf<MediaTarget?>(null) }
    val filteredRows by remember(rows, searchQuery, activeFilter) {
        derivedStateOf {
            rows.filter { row ->
                row.matchesPreviewFilter(activeFilter) &&
                    row.target.displayName.contains(searchQuery.trim(), ignoreCase = true)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text("Preview results") },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "Close results",
                                )
                            }
                        },
                    )
                },
            ) { innerPadding ->
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 16.dp,
                        end = 16.dp,
                        bottom = 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        PreviewResultsControls(
                            searchQuery = searchQuery,
                            onSearchQueryChange = { searchQuery = it },
                            activeFilter = activeFilter,
                            onFilterSelected = { activeFilter = it },
                            visibleCount = filteredRows.size,
                            totalCount = rows.size,
                        )
                    }
                    if (filteredRows.isEmpty()) {
                        item {
                            ElevatedCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "No matching images",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "Try a different search or filter to see more preview results.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredRows, key = { it.target.uri.toString() }) { row ->
                            PreviewRowCard(
                                row = row,
                                currentValueLabel = currentValueLabel,
                                proposedValueLabel = proposedValueLabel,
                                onPreviewImage = { previewImageTarget = row.target },
                            )
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(72.dp))
                    }
                }
            }
        }
    }

    previewImageTarget?.let { target ->
        if (target.mediaKind == MediaKind.IMAGE) {
            ImagePreviewDialog(
                imageUri = target.uri,
                title = target.displayName,
                onDismiss = { previewImageTarget = null },
            )
        }
    }
}

@Composable
private fun PreviewResultsControls(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    activeFilter: PreviewResultsFilter,
    onFilterSelected: (PreviewResultsFilter) -> Unit,
    visibleCount: Int,
    totalCount: Int,
) {
    ElevatedCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search by image name") },
                singleLine = true,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PreviewResultsFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { onFilterSelected(filter) },
                        label = { Text(filter.label) },
                    )
                }
            }
            Text(
                text = "$visibleCount of $totalCount result(s)",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PreviewRowCard(
    row: ToolPreviewRow,
    currentValueLabel: String,
    proposedValueLabel: String,
    onPreviewImage: () -> Unit,
) {
    ElevatedCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = row.target.displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(
                    enabled = row.target.mediaKind == MediaKind.IMAGE,
                    onClick = onPreviewImage,
                ),
            )
            PreviewValueLine(currentValueLabel, row.currentValue ?: "Unavailable")
            PreviewValueLine("Last modified", row.lastModifiedValue ?: "Unavailable")
            PreviewValueLine(
                proposedValueLabel,
                row.proposedValue ?: if (row.status == ToolPreviewStatus.NO_CHANGE) {
                    "Will not be modified"
                } else {
                    "Unavailable"
                },
            )
            if (row.comparisonValues.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Text(
                    text = "Compared values",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                row.comparisonValues.forEach { (label, value) ->
                    PreviewValueLine(label, value)
                }
            }
            row.previewSupportMessage()?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (row.status == ToolPreviewStatus.ERROR) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun PreviewValueLine(label: String, value: String) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun ToolPreviewRow.matchesPreviewFilter(filter: PreviewResultsFilter): Boolean {
    return when (filter) {
        PreviewResultsFilter.ALL -> true
        PreviewResultsFilter.WILL_CHANGE -> status == ToolPreviewStatus.WILL_CHANGE
        PreviewResultsFilter.NO_CHANGE -> status == ToolPreviewStatus.NO_CHANGE
        PreviewResultsFilter.UNSUPPORTED -> status == ToolPreviewStatus.UNSUPPORTED
    }
}

private fun ToolPreviewRow.previewSupportMessage(): String? {
    val text = message?.trim().orEmpty()
    if (text.isBlank()) return null
    return when {
        status == ToolPreviewStatus.ERROR -> text
        status == ToolPreviewStatus.UNSUPPORTED && target.mediaKind != MediaKind.IMAGE -> text
        text.contains("could not be preserved", ignoreCase = true) -> text
        text.contains("could not be restored", ignoreCase = true) -> text
        else -> null
    }
}

@Composable
private fun MetadataDetailRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueEmphasis: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (valueEmphasis) {
                MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
            } else {
                MaterialTheme.typography.bodyLarge
            },
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun MetadataInspectorRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueEmphasis: Boolean = false,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(0.34f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.Start,
        )
        Text(
            text = value,
            modifier = Modifier.weight(0.66f),
            style = if (valueEmphasis) {
                MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
            } else {
                MaterialTheme.typography.bodyLarge
            },
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileSystemPickerDialog(
    mode: FileBrowserMode,
    initialDirectory: File,
    onDismiss: () -> Unit,
    onFileSelected: (File) -> Unit,
    onDirectorySelected: (File) -> Unit,
) {
    var currentPath by rememberSaveable { mutableStateOf(initialDirectory.absolutePath) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val currentDirectory = remember(currentPath) {
        File(currentPath).takeIf { it.exists() && it.isDirectory } ?: defaultFileBrowserDirectory()
    }
    val directories = remember(currentDirectory) {
        currentDirectory.listFiles()
            ?.filter { it.isDirectory && it.canRead() }
            ?.sortedBy { it.name.lowercase(Locale.getDefault()) }
            .orEmpty()
    }
    val files = remember(currentDirectory, mode) {
        if (mode != FileBrowserMode.FILE) {
            emptyList()
        } else {
            currentDirectory.listFiles()
                ?.filter { it.isFile && supportsMediaPreview(it) }
                ?.sortedBy { it.name.lowercase(Locale.getDefault()) }
                .orEmpty()
        }
    }
    val normalizedSearchQuery = searchQuery.trim()
    val filteredDirectories = remember(directories, normalizedSearchQuery) {
        if (normalizedSearchQuery.isBlank()) {
            directories
        } else {
            directories.filter { it.name.contains(normalizedSearchQuery, ignoreCase = true) }
        }
    }
    val filteredFiles = remember(files, normalizedSearchQuery) {
        if (normalizedSearchQuery.isBlank()) {
            files
        } else {
            files.filter { it.name.contains(normalizedSearchQuery, ignoreCase = true) }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                if (mode == FileBrowserMode.FILE) {
                                    "Open image or video"
                                } else {
                                    "Choose folder"
                                },
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close browser")
                            }
                        },
                        actions = {
                            if (mode == FileBrowserMode.DIRECTORY) {
                                TextButton(onClick = { onDirectorySelected(currentDirectory) }) {
                                    Text("Select")
                                }
                            }
                        },
                    )
                },
            ) { innerPadding ->
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Current location",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = currentDirectory.absolutePath,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                currentDirectory.parentFile
                                    ?.takeIf { it.exists() && it.canRead() }
                                    ?.let { parent ->
                                        OutlinedButton(onClick = { currentPath = parent.absolutePath }) {
                                            Text("Go to parent folder")
                                        }
                                    }
                            }
                        }
                    }
                    if (mode == FileBrowserMode.FILE) {
                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("Search by file name") },
                                        singleLine = true,
                                    )
                                    Text(
                                        text = "${filteredFiles.size} file(s)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    if (filteredDirectories.isEmpty() && filteredFiles.isEmpty()) {
                        item {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Nothing to show here",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = if (mode == FileBrowserMode.FILE && normalizedSearchQuery.isNotBlank()) {
                                            "No image or video files match your search."
                                        } else if (mode == FileBrowserMode.FILE) {
                                            "This folder has no supported image or video files."
                                        } else {
                                            "This folder has no readable subfolders."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    items(filteredDirectories, key = { it.absolutePath }) { directory ->
                        BrowserEntryCard(
                            title = directory.name.ifBlank { directory.absolutePath },
                            subtitle = "Folder",
                            icon = Icons.Outlined.FolderOpen,
                            onClick = { currentPath = directory.absolutePath },
                        )
                    }
                    if (mode == FileBrowserMode.FILE) {
                        items(filteredFiles, key = { it.absolutePath }) { file ->
                            BrowserEntryCard(
                                title = file.name,
                                subtitle = formatSize(file.length()),
                                icon = when {
                                    looksLikeVideo(file.name) -> Icons.Outlined.Movie
                                    else -> Icons.Outlined.Image
                                },
                                previewFile = file.takeIf { looksLikeImage(it.name) },
                                onClick = { onFileSelected(file) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserEntryCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    previewFile: File? = null,
    onClick: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (previewFile != null) {
                AsyncImage(
                    model = previewFile,
                    contentDescription = null,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Surface(
                    modifier = Modifier.size(56.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun folderToolContent(toolId: String?): FolderToolContent {
    return when (toolId) {
        ToolCatalog.syncPngTimelineFields.id -> FolderToolContent(
            title = ToolCatalog.syncPngTimelineFields.title,
            description = "Scan a folder of PNG images, compare the existing PNG timeline fields with XMP photoshop:DateCreated, EXIF, and the file's last modified time, then write the oldest available date into XMP exif:DateTimeOriginal, XMP xmp:CreateDate, and PNG text Creation Time.",
            runModeDescription = "Preview changes first, then apply them only if the current preview finds PNG timeline fields that need to be aligned.",
            currentValueLabel = "Current timeline value",
            proposedValueLabel = "Oldest date",
            confirmationMessage = { state ->
                "This will update XMP exif:DateTimeOriginal, XMP xmp:CreateDate, and PNG text Creation Time for " +
                    "${state.rows.count { it.status == ToolPreviewStatus.WILL_CHANGE }} PNG image file(s)." +
                    if (state.config.preserveLastModified) {
                        " Original file modified times will be restored when possible."
                    } else {
                        ""
                    }
            },
        )

        else -> FolderToolContent(
            title = ToolCatalog.syncCaptureDate.title,
            description = "Scan a folder, find image files with missing capture metadata, then preview the file's last modified time that will be written into DateTimeOriginal and DateTimeDigitized before applying any EXIF updates.",
            runModeDescription = "Preview changes first, then apply them only if the current preview finds missing dates to fill.",
            currentValueLabel = "Current capture date",
            proposedValueLabel = "Proposed value",
            confirmationMessage = { state ->
                "This will fill missing DateTimeOriginal and DateTimeDigitized values for " +
                    "${state.rows.count { it.status == ToolPreviewStatus.WILL_CHANGE }} image file(s)." +
                    if (state.config.preserveLastModified) {
                        " Original file modified times will be preserved when possible."
                    } else {
                        ""
                    }
            },
        )
    }
}

private fun hasManageAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

private fun createManageAllFilesAccessIntent(context: Context): Intent {
    return Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

private fun defaultFileBrowserDirectory(): File {
    val root = Environment.getExternalStorageDirectory()
    val dcimCamera = File(File(root, Environment.DIRECTORY_DCIM), "Camera")
    val dcim = File(root, Environment.DIRECTORY_DCIM)
    val pictures = File(root, "Pictures")
    val downloads = File(root, "Download")
    return when {
        dcimCamera.exists() && dcimCamera.isDirectory -> dcimCamera
        dcim.exists() && dcim.isDirectory -> dcim
        pictures.exists() && pictures.isDirectory -> pictures
        downloads.exists() && downloads.isDirectory -> downloads
        else -> root
    }
}

private fun buildFolderLabel(directory: File): String = directory.absolutePath

private fun supportsMediaPreview(file: File): Boolean {
    return looksLikeImage(file.name) || looksLikeVideo(file.name)
}

private fun isPngImageTarget(target: MediaTarget): Boolean {
    return target.mimeType.equals("image/png", ignoreCase = true) ||
        target.displayName.substringAfterLast('.', "").equals("png", ignoreCase = true)
}

private fun looksLikeImage(name: String): Boolean {
    return name.substringAfterLast('.', "").lowercase(Locale.getDefault()) in
        setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "dng")
}

private fun looksLikeVideo(name: String): Boolean {
    return name.substringAfterLast('.', "").lowercase(Locale.getDefault()) in
        setOf("mp4", "mov", "m4v", "3gp", "3g2", "mkv", "webm", "avi")
}

private fun buildPreviewFileFacts(result: MetadataReadResult): String {
    return listOfNotNull(
        result.target.sizeBytes?.let(::formatSize),
    ).joinToString(" • ")
}

private fun mediaKindLabel(mediaKind: MediaKind): String {
    return when (mediaKind) {
        MediaKind.IMAGE -> "Image"
        MediaKind.VIDEO -> "Video"
        MediaKind.OTHER -> "File"
    }
}

private fun formatDate(epochMillis: Long): String {
    return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
        .format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))
}

private fun formatSize(sizeBytes: Long): String {
    val kb = sizeBytes / 1024.0
    return when {
        kb < 1024 -> String.format(Locale.US, "%.1f KB", kb)
        else -> String.format(Locale.US, "%.1f MB", kb / 1024.0)
    }
}

private fun ToolRunProgress.fractionOrNull(): Float? {
    val total = totalCount?.takeIf { it > 0 } ?: return null
    return (processedCount.coerceIn(0, total).toFloat() / total.toFloat())
}

private fun ToolRunProgress.label(): String {
    return when (phase) {
        ToolRunPhase.SCANNING -> "Scanning the selected folder..."
        ToolRunPhase.PREVIEWING -> {
            val total = totalCount ?: return "Previewing image metadata..."
            if (total == 0) {
                "Previewing image metadata..."
            } else {
                "Previewing $processedCount of $total image file(s)..."
            }
        }

        ToolRunPhase.APPLYING -> {
            val total = totalCount ?: return "Applying metadata changes..."
            if (total == 0) {
                "Applying metadata changes..."
            } else {
                "Applying changes to $processedCount of $total image file(s)..."
            }
        }
    }
}
