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
    private val captureDateToolOperation: FolderToolOperation,
    private val pngTimelineToolOperation: FolderToolOperation,
) : ViewModel() {
    var availableTools: List<ToolDefinition> by mutableStateOf(ToolCatalog.all)
        private set

    var selectedTool: ToolDefinition? by mutableStateOf(null)
        private set

    var dateSyncState: DateSyncToolUiState by mutableStateOf(DateSyncToolUiState())
        private set

    var pngTimelineState: DateSyncToolUiState by mutableStateOf(DateSyncToolUiState())
        private set

    val activeToolState: DateSyncToolUiState
        get() = stateFor(selectedTool?.id)

    var message: String? by mutableStateOf(null)
        private set

    fun openTool(toolId: String) {
        selectedTool = availableTools.firstOrNull { it.id == toolId }
    }

    fun closeTool() {
        selectedTool = null
    }

    fun setFolder(uri: Uri, label: String) {
        updateActiveState {
            it.copy(
                folderSelection = FolderSelection(uri = uri, label = label),
            ).withoutPreview()
        }
    }

    fun setRecursive(value: Boolean) {
        updateActiveState {
            it.copy(
                config = it.config.copy(recursive = value),
            ).withoutPreview()
        }
    }

    fun setPreserveLastModified(value: Boolean) {
        updateActiveState {
            it.copy(
                config = it.config.copy(preserveLastModified = value),
            ).withoutPreview()
        }
    }

    fun runDryRun() {
        val toolId = selectedTool?.id ?: return
        val state = stateFor(toolId)
        val folder = state.folderSelection
        if (folder == null) {
            message = "Choose a folder before previewing changes."
            return
        }
        val config = state.config
        setStateFor(
            toolId,
            state.copy(
                isRunning = true,
                progress = ToolRunProgress(phase = ToolRunPhase.SCANNING),
                showApplyConfirmation = false,
            ),
        )
        viewModelScope.launch {
            runCatching {
                val targets = folderTreeScanner.scan(folder, config)
                updateProgress(
                    toolId = toolId,
                    progress = ToolRunProgress(
                        phase = ToolRunPhase.PREVIEWING,
                        processedCount = 0,
                        totalCount = targets.size,
                    ),
                )
                val runResult = operationFor(toolId).preview(targets, config) { progress ->
                    updateProgress(toolId, progress)
                }
                stateFor(toolId).copy(
                    isRunning = false,
                    progress = null,
                    summary = runResult.summary,
                    rows = runResult.rows,
                    previewSignature = config.signature(folder.uri),
                )
            }.onSuccess { updatedState ->
                setStateFor(toolId, updatedState)
                message = buildPreviewCompleteMessage(updatedState.summary)
            }.onFailure { error ->
                updateStateFor(toolId) { it.copy(isRunning = false, progress = null) }
                message = error.message ?: "Preview failed."
            }
        }
    }

    fun requestApply() {
        val toolId = selectedTool?.id ?: return
        val state = stateFor(toolId)
        if (!state.canApply) {
            message = "Run a fresh preview before applying changes."
            return
        }
        setStateFor(toolId, state.copy(showApplyConfirmation = true))
    }

    fun dismissApplyDialog() {
        updateActiveState { it.copy(showApplyConfirmation = false) }
    }

    fun confirmApply() {
        val toolId = selectedTool?.id ?: return
        val state = stateFor(toolId)
        if (!state.canApply) {
            message = "Preview results are out of date."
            return
        }

        val rows = state.rows
        val config = state.config
        setStateFor(
            toolId,
            state.copy(
                isRunning = true,
                progress = ToolRunProgress(
                    phase = ToolRunPhase.APPLYING,
                    processedCount = 0,
                    totalCount = state.pendingChangeCount,
                ),
                showApplyConfirmation = false,
            ),
        )
        viewModelScope.launch {
            runCatching {
                operationFor(toolId).apply(rows, config) { progress ->
                    updateProgress(toolId, progress)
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
                setStateFor(
                    toolId,
                    stateFor(toolId).copy(
                        isRunning = false,
                        progress = null,
                        summary = result.summary,
                        rows = result.rows,
                        previewSignature = state.currentSignature(),
                    ),
                )
                message = buildApplyCompleteMessage(
                    appliedCount = appliedCount,
                    failedCount = failedCount,
                    preserveWarningCount = preserveWarningCount,
                )
            }.onFailure { error ->
                updateStateFor(toolId) { it.copy(isRunning = false, progress = null) }
                message = error.message ?: "Applying metadata updates failed."
            }
        }
    }

    fun dismissMessage() {
        message = null
    }

    private fun updateActiveState(transform: (DateSyncToolUiState) -> DateSyncToolUiState) {
        updateStateFor(selectedTool?.id, transform)
    }

    private fun updateStateFor(
        toolId: String?,
        transform: (DateSyncToolUiState) -> DateSyncToolUiState,
    ) {
        setStateFor(toolId, transform(stateFor(toolId)))
    }

    private fun setStateFor(toolId: String?, state: DateSyncToolUiState) {
        when (toolId) {
            ToolCatalog.syncPngTimelineFields.id -> pngTimelineState = state
            else -> dateSyncState = state
        }
    }

    private fun stateFor(toolId: String?): DateSyncToolUiState {
        return when (toolId) {
            ToolCatalog.syncPngTimelineFields.id -> pngTimelineState
            else -> dateSyncState
        }
    }

    private fun operationFor(toolId: String?): FolderToolOperation {
        return when (toolId) {
            ToolCatalog.syncPngTimelineFields.id -> pngTimelineToolOperation
            else -> captureDateToolOperation
        }
    }

    private fun DateSyncToolUiState.withoutPreview(): DateSyncToolUiState = copy(
        progress = null,
        summary = null,
        rows = emptyList(),
        previewSignature = null,
        showApplyConfirmation = false,
    )

    private suspend fun updateProgress(toolId: String?, progress: ToolRunProgress) {
        withContext(Dispatchers.Main.immediate) {
            updateStateFor(toolId) { it.copy(progress = progress) }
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
