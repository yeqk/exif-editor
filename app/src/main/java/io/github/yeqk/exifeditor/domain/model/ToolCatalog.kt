package io.github.yeqk.exifeditor.domain.model

object ToolCatalog {
    val syncCaptureDate = ToolDefinition(
        id = "sync_capture_date",
        title = "Sync capture date from file modified date",
        description = "Preview and apply DateTimeOriginal fixes for image files in a folder.",
        kind = ToolKind.FOLDER_SCAN,
    )

    val all = listOf(syncCaptureDate)
}

object DateSyncPlanner {
    fun classify(
        target: MediaTarget,
        currentValue: String?,
        proposedValue: String?,
    ): ToolPreviewStatus {
        return classify(
            mediaKind = target.mediaKind,
            canWrite = target.canWrite,
            isWriteSupportedImage = target.isWriteSupportedImage,
            currentValue = currentValue,
            proposedValue = proposedValue,
        )
    }

    fun classify(
        mediaKind: MediaKind,
        canWrite: Boolean,
        isWriteSupportedImage: Boolean,
        currentValue: String?,
        proposedValue: String?,
    ): ToolPreviewStatus {
        if (mediaKind == MediaKind.VIDEO) return ToolPreviewStatus.UNSUPPORTED
        if (!isWriteSupportedImage || !canWrite) return ToolPreviewStatus.UNSUPPORTED
        if (proposedValue.isNullOrBlank()) return ToolPreviewStatus.ERROR
        return if (currentValue == proposedValue) {
            ToolPreviewStatus.NO_CHANGE
        } else {
            ToolPreviewStatus.WILL_CHANGE
        }
    }
}
