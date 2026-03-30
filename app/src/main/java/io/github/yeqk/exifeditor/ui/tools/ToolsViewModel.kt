package io.github.yeqk.exifeditor.ui.tools

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yeqk.exifeditor.domain.model.FolderSelection
import io.github.yeqk.exifeditor.domain.model.FolderToolOperation
import io.github.yeqk.exifeditor.domain.model.FolderTreeScanner
import io.github.yeqk.exifeditor.domain.model.MediaTarget
import io.github.yeqk.exifeditor.domain.model.ToolCatalog
import io.github.yeqk.exifeditor.domain.model.ToolDefinition
import io.github.yeqk.exifeditor.domain.model.ToolPreviewRow
import io.github.yeqk.exifeditor.domain.model.ToolPreviewStatus
import io.github.yeqk.exifeditor.domain.model.ToolRunConfig
import io.github.yeqk.exifeditor.domain.model.ToolRunSummary
import kotlinx.coroutines.launch

data class DateSyncToolUiState(
    val folderSelection: FolderSelection? = null,
    val config: ToolRunConfig = ToolRunConfig(),
    val isRunning: Boolean = false,
    val summary: ToolRunSummary? = null,
    val rows: List<ToolPreviewRow> = emptyList(),
    val lastScannedTargets: List<MediaTarget> = emptyList(),
    val previewSignature: String? = null,
    val showApplyConfirmation: Boolean = false,
) {
    fun currentSignature(): String = config.signature(folderSelection?.uri)

    val canApply: Boolean
        get() = !isRunning &&
            previewSignature == currentSignature() &&
            rows.any { it.status == ToolPreviewStatus.WILL_CHANGE }
}

class ToolsViewModel(
    private val folderTreeScanner: FolderTreeScanner,
    private val folderToolOperation: FolderToolOperation,
) : ViewModel() {
    var availableTools: List<ToolDefinition> by mutableStateOf(ToolCatalog.all)
        private set

    var selectedTool: ToolDefinition? by mutableStateOf(null)
        private set

    var dateSyncState: DateSyncToolUiState by mutableStateOf(DateSyncToolUiState())
        private set

    var message: String? by mutableStateOf(null)
        private set

    fun openTool(toolId: String) {
        selectedTool = availableTools.firstOrNull { it.id == toolId }
    }

    fun closeTool() {
        selectedTool = null
    }

    fun setFolder(uri: Uri, label: String) {
        dateSyncState = dateSyncState.copy(
            folderSelection = FolderSelection(uri = uri, label = label),
        ).withoutPreview()
    }

    fun setRecursive(value: Boolean) {
        dateSyncState = dateSyncState.copy(
            config = dateSyncState.config.copy(recursive = value),
        ).withoutPreview()
    }

    fun setIncludeImages(value: Boolean) {
        dateSyncState = dateSyncState.copy(
            config = dateSyncState.config.copy(includeImages = value),
        ).withoutPreview()
    }

    fun setIncludeVideos(value: Boolean) {
        dateSyncState = dateSyncState.copy(
            config = dateSyncState.config.copy(includeVideos = value),
        ).withoutPreview()
    }

    fun setPreserveLastModified(value: Boolean) {
        dateSyncState = dateSyncState.copy(
            config = dateSyncState.config.copy(preserveLastModified = value),
        ).withoutPreview()
    }

    fun runDryRun() {
        val folder = dateSyncState.folderSelection
        if (folder == null) {
            message = "Choose a folder before running a dry run."
            return
        }
        if (!dateSyncState.config.includeImages && !dateSyncState.config.includeVideos) {
            message = "Enable at least one media type before scanning."
            return
        }

        dateSyncState = dateSyncState.copy(isRunning = true, showApplyConfirmation = false)
        viewModelScope.launch {
            runCatching {
                val targets = folderTreeScanner.scan(folder, dateSyncState.config)
                val runResult = folderToolOperation.preview(targets, dateSyncState.config)
                dateSyncState.copy(
                    isRunning = false,
                    summary = runResult.summary,
                    rows = runResult.rows,
                    lastScannedTargets = targets,
                    previewSignature = dateSyncState.config.signature(folder.uri),
                )
            }.onSuccess { updatedState ->
                dateSyncState = updatedState
                message = "Dry run complete."
            }.onFailure { error ->
                dateSyncState = dateSyncState.copy(isRunning = false)
                message = error.message ?: "Dry run failed."
            }
        }
    }

    fun requestApply() {
        if (!dateSyncState.canApply) {
            message = "Run a fresh dry run before applying changes."
            return
        }
        dateSyncState = dateSyncState.copy(showApplyConfirmation = true)
    }

    fun dismissApplyDialog() {
        dateSyncState = dateSyncState.copy(showApplyConfirmation = false)
    }

    fun confirmApply() {
        if (!dateSyncState.canApply) {
            message = "Dry run results are out of date."
            return
        }

        val targets = dateSyncState.lastScannedTargets
        val config = dateSyncState.config
        val appliedCount = dateSyncState.rows.count { it.status == ToolPreviewStatus.WILL_CHANGE }
        dateSyncState = dateSyncState.copy(isRunning = true, showApplyConfirmation = false)
        viewModelScope.launch {
            runCatching {
                folderToolOperation.apply(targets, config)
            }.onSuccess { result ->
                dateSyncState = dateSyncState.copy(
                    isRunning = false,
                    summary = result.summary,
                    rows = result.rows,
                    previewSignature = dateSyncState.currentSignature(),
                )
                message = "Applied changes to $appliedCount file(s)."
            }.onFailure { error ->
                dateSyncState = dateSyncState.copy(isRunning = false)
                message = error.message ?: "Applying metadata updates failed."
            }
        }
    }

    fun dismissMessage() {
        message = null
    }

    private fun DateSyncToolUiState.withoutPreview(): DateSyncToolUiState = copy(
        summary = null,
        rows = emptyList(),
        lastScannedTargets = emptyList(),
        previewSignature = null,
        showApplyConfirmation = false,
    )
}
