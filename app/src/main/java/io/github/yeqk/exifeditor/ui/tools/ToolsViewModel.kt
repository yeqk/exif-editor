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
import io.github.yeqk.exifeditor.domain.model.ToolCatalog
import io.github.yeqk.exifeditor.domain.model.ToolDefinition
import io.github.yeqk.exifeditor.domain.model.ToolPreviewRow
import io.github.yeqk.exifeditor.domain.model.ToolPreviewStatus
import io.github.yeqk.exifeditor.domain.model.ToolRunConfig
import io.github.yeqk.exifeditor.domain.model.ToolRunPhase
import io.github.yeqk.exifeditor.domain.model.ToolRunProgress
import io.github.yeqk.exifeditor.domain.model.ToolRunSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DateSyncToolUiState(
    val folderSelection: FolderSelection? = null,
    val config: ToolRunConfig = ToolRunConfig(includeImages = true, includeVideos = false),
    val isRunning: Boolean = false,
    val progress: ToolRunProgress? = null,
    val summary: ToolRunSummary? = null,
    val rows: List<ToolPreviewRow> = emptyList(),
    val previewSignature: String? = null,
    val showApplyConfirmation: Boolean = false,
) {
    fun currentSignature(): String = config.signature(folderSelection?.uri)

    val hasFreshPreview: Boolean
        get() = previewSignature == currentSignature() && summary != null

    val canApply: Boolean
        get() = !isRunning &&
            hasFreshPreview &&
            rows.any { it.status == ToolPreviewStatus.WILL_CHANGE }

    val pendingChangeCount: Int
        get() = rows.count { it.status == ToolPreviewStatus.WILL_CHANGE }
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

    fun setPreserveLastModified(value: Boolean) {
        dateSyncState = dateSyncState.copy(
            config = dateSyncState.config.copy(preserveLastModified = value),
        ).withoutPreview()
    }

    fun runDryRun() {
        val folder = dateSyncState.folderSelection
        if (folder == null) {
            message = "Choose a folder before previewing changes."
            return
        }
        val config = dateSyncState.config
        dateSyncState = dateSyncState.copy(
            isRunning = true,
            progress = ToolRunProgress(phase = ToolRunPhase.SCANNING),
            showApplyConfirmation = false,
        )
        viewModelScope.launch {
            runCatching {
                val targets = folderTreeScanner.scan(folder, config)
                updateProgress(
                    ToolRunProgress(
                        phase = ToolRunPhase.PREVIEWING,
                        processedCount = 0,
                        totalCount = targets.size,
                    ),
                )
                val runResult = folderToolOperation.preview(targets, config) { progress ->
                    updateProgress(progress)
                }
                dateSyncState.copy(
                    isRunning = false,
                    progress = null,
                    summary = runResult.summary,
                    rows = runResult.rows,
                    previewSignature = config.signature(folder.uri),
                )
            }.onSuccess { updatedState ->
                dateSyncState = updatedState
                message = buildPreviewCompleteMessage(updatedState.summary)
            }.onFailure { error ->
                dateSyncState = dateSyncState.copy(isRunning = false, progress = null)
                message = error.message ?: "Preview failed."
            }
        }
    }

    fun requestApply() {
        if (!dateSyncState.canApply) {
            message = "Run a fresh preview before applying changes."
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

        val rows = dateSyncState.rows
        val config = dateSyncState.config
        dateSyncState = dateSyncState.copy(
            isRunning = true,
            progress = ToolRunProgress(
                phase = ToolRunPhase.APPLYING,
                processedCount = 0,
                totalCount = dateSyncState.pendingChangeCount,
            ),
            showApplyConfirmation = false,
        )
        viewModelScope.launch {
            runCatching {
                folderToolOperation.apply(rows, config) { progress ->
                    updateProgress(progress)
                }
            }.onSuccess { result ->
                val appliedCount = rows.zip(result.rows)
                    .count { (before, after) ->
                        before.status == ToolPreviewStatus.WILL_CHANGE &&
                            after.status == ToolPreviewStatus.NO_CHANGE
                    }
                val failedCount = rows.zip(result.rows)
                    .count { (before, after) ->
                        before.status == ToolPreviewStatus.WILL_CHANGE &&
                            after.status == ToolPreviewStatus.ERROR
                    }
                val preserveWarningCount = rows.zip(result.rows)
                    .count { (before, after) ->
                        before.status == ToolPreviewStatus.WILL_CHANGE &&
                            after.status == ToolPreviewStatus.NO_CHANGE &&
                            after.hasLastModifiedPreserveWarning()
                    }
                dateSyncState = dateSyncState.copy(
                    isRunning = false,
                    progress = null,
                    summary = result.summary,
                    rows = result.rows,
                    previewSignature = dateSyncState.currentSignature(),
                )
                message = buildApplyCompleteMessage(
                    appliedCount = appliedCount,
                    failedCount = failedCount,
                    preserveWarningCount = preserveWarningCount,
                )
            }.onFailure { error ->
                dateSyncState = dateSyncState.copy(isRunning = false, progress = null)
                message = error.message ?: "Applying metadata updates failed."
            }
        }
    }

    fun dismissMessage() {
        message = null
    }

    private fun DateSyncToolUiState.withoutPreview(): DateSyncToolUiState = copy(
        progress = null,
        summary = null,
        rows = emptyList(),
        previewSignature = null,
        showApplyConfirmation = false,
    )

    private suspend fun updateProgress(progress: ToolRunProgress) {
        withContext(Dispatchers.Main.immediate) {
            dateSyncState = dateSyncState.copy(progress = progress)
        }
    }

    private fun buildPreviewCompleteMessage(summary: ToolRunSummary?): String {
        val pendingCount = summary?.willChangeCount ?: 0
        return if (pendingCount == 0) {
            "Preview complete. No files need changes."
        } else {
            "Preview complete. $pendingCount file(s) need changes."
        }
    }

    private fun buildApplyCompleteMessage(
        appliedCount: Int,
        failedCount: Int,
        preserveWarningCount: Int,
    ): String {
        return when {
            failedCount > 0 && appliedCount > 0 ->
                "Updated $appliedCount file(s). $failedCount could not be updated.${preserveWarningSuffix(preserveWarningCount)}"
            failedCount > 0 ->
                "$failedCount file(s) could not be updated.${preserveWarningSuffix(preserveWarningCount)}"
            else -> "Applied changes to $appliedCount file(s).${preserveWarningSuffix(preserveWarningCount)}"
        }
    }

    private fun preserveWarningSuffix(count: Int): String {
        return if (count > 0) {
            " Original modified time could not be preserved for $count file(s)."
        } else {
            ""
        }
    }

    private fun ToolPreviewRow.hasLastModifiedPreserveWarning(): Boolean {
        val text = message.orEmpty()
        return text.contains("could not be preserved", ignoreCase = true) ||
            text.contains("could not be restored", ignoreCase = true)
    }
}
