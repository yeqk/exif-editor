package io.github.yeqk.exifeditor.ui.inspect

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yeqk.exifeditor.domain.model.EditableMetadataDraft
import io.github.yeqk.exifeditor.domain.model.MetadataReadResult
import io.github.yeqk.exifeditor.domain.model.MetadataReader
import io.github.yeqk.exifeditor.domain.model.MetadataWriter
import io.github.yeqk.exifeditor.domain.model.WriteResult
import io.github.yeqk.exifeditor.domain.model.differsFrom
import kotlinx.coroutines.launch

sealed interface InspectEditUiState {
    data object Empty : InspectEditUiState
    data object Loading : InspectEditUiState
    data class Error(val message: String) : InspectEditUiState
    data class Loaded(
        val result: MetadataReadResult,
        val originalDraft: EditableMetadataDraft,
        val draft: EditableMetadataDraft,
        val isSaving: Boolean = false,
        val pendingTargetUri: Uri? = null,
        val showDiscardDialog: Boolean = false,
    ) : InspectEditUiState {
        val hasUnsavedChanges: Boolean get() = draft.differsFrom(originalDraft)
        val canSave: Boolean get() = result.isEditable && draft.isValid() && hasUnsavedChanges && !isSaving
    }
}

class InspectEditViewModel(
    private val metadataReader: MetadataReader,
    private val metadataWriter: MetadataWriter,
) : ViewModel() {
    var uiState: InspectEditUiState by mutableStateOf(InspectEditUiState.Empty)
        private set

    var message: String? by mutableStateOf(null)
        private set

    fun openTarget(uri: Uri) {
        val loaded = uiState as? InspectEditUiState.Loaded
        if (loaded != null && loaded.hasUnsavedChanges) {
            uiState = loaded.copy(pendingTargetUri = uri, showDiscardDialog = true)
            return
        }
        loadTarget(uri)
    }

    fun confirmDiscardAndOpenPending() {
        val loaded = uiState as? InspectEditUiState.Loaded ?: return
        val pendingUri = loaded.pendingTargetUri ?: return
        loadTarget(pendingUri)
    }

    fun dismissDiscardDialog() {
        val loaded = uiState as? InspectEditUiState.Loaded ?: return
        uiState = loaded.copy(pendingTargetUri = null, showDiscardDialog = false)
    }

    fun updateDraft(transform: (EditableMetadataDraft) -> EditableMetadataDraft) {
        val loaded = uiState as? InspectEditUiState.Loaded ?: return
        uiState = loaded.copy(draft = transform(loaded.draft))
    }

    fun resetDraft() {
        val loaded = uiState as? InspectEditUiState.Loaded ?: return
        uiState = loaded.copy(draft = loaded.originalDraft)
    }

    fun saveChanges() {
        val loaded = uiState as? InspectEditUiState.Loaded ?: return
        if (!loaded.canSave) return

        uiState = loaded.copy(isSaving = true)
        viewModelScope.launch {
            val writeResult: WriteResult = metadataWriter.write(loaded.result.target, loaded.draft)
            if (writeResult.success) {
                message = writeResult.message
                loadTarget(loaded.result.target.uri)
            } else {
                val current = uiState as? InspectEditUiState.Loaded ?: loaded
                uiState = current.copy(isSaving = false)
                message = writeResult.message
            }
        }
    }

    fun dismissMessage() {
        message = null
    }

    private fun loadTarget(uri: Uri) {
        uiState = InspectEditUiState.Loading
        viewModelScope.launch {
            runCatching { metadataReader.read(uri) }
                .onSuccess { result ->
                    val draft = result.draft ?: EditableMetadataDraft()
                    uiState = InspectEditUiState.Loaded(
                        result = result,
                        originalDraft = draft,
                        draft = draft,
                    )
                }
                .onFailure { error ->
                    uiState = InspectEditUiState.Error(
                        message = error.message ?: "Failed to read the selected media file.",
                    )
                }
        }
    }
}

