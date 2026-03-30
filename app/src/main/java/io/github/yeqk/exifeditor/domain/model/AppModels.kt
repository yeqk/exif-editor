package io.github.yeqk.exifeditor.domain.model

import android.net.Uri

enum class AppTab(val title: String, val label: String) {
    INSPECT(title = "Inspect", label = "Inspect"),
    TOOLS(title = "Tools", label = "Tools"),
}

enum class MediaKind {
    IMAGE,
    VIDEO,
    OTHER,
}

data class MediaTarget(
    val uri: Uri,
    val displayName: String,
    val mimeType: String?,
    val mediaKind: MediaKind,
    val lastModified: Long?,
    val sizeBytes: Long?,
    val canWrite: Boolean,
    val isWriteSupportedImage: Boolean,
    val isWriteSupportedVideo: Boolean,
)

enum class MetadataGroup(val title: String) {
    TIMESTAMPS("Timestamps"),
    DEVICE("Device & Author"),
    LOCATION("Location"),
    CAMERA("Camera"),
    FILE("File & Format"),
    XMP("XMP"),
    PNG_TEXT("PNG text"),
    ADVANCED("Advanced"),
}

data class MetadataEntry(
    val key: String,
    val label: String,
    val value: String,
    val isEditable: Boolean,
    val group: MetadataGroup,
)

data class MediaSummary(
    val captureDate: String?,
    val captureOffset: String?,
    val dimensions: String?,
    val gps: String?,
    val orientationOrDuration: String?,
)

data class EditableMetadataDraft(
    val dateTimeOriginal: String = "",
    val dateTimeDigitized: String = "",
    val pngXmpDateTimeOriginal: String = "",
    val pngXmpCreateDate: String = "",
    val pngTextCreationTime: String = "",
    val videoCreationTime: String = "",
    val videoModificationTime: String = "",
    val imageDescription: String = "",
    val artist: String = "",
    val copyright: String = "",
    val userComment: String = "",
) {
    fun isValid(): Boolean {
        return listOf(
            dateTimeOriginal,
            dateTimeDigitized,
            pngXmpDateTimeOriginal,
            pngXmpCreateDate,
            pngTextCreationTime,
            videoCreationTime,
            videoModificationTime,
        )
            .filter { it.isNotBlank() }
            .all { ExifDateTimeFormatter.isValid(it) }
    }
}

data class MetadataReadResult(
    val target: MediaTarget,
    val summary: MediaSummary,
    val sections: Map<MetadataGroup, List<MetadataEntry>>,
    val draft: EditableMetadataDraft?,
    val isEditable: Boolean,
    val statusLabel: String,
    val supportMessage: String?,
)

data class WriteResult(
    val success: Boolean,
    val message: String,
    val updatedLastModified: Long? = null,
    val lastModifiedPreserved: Boolean? = null,
)

enum class ToolKind {
    SINGLE_ITEM,
    FOLDER_SCAN,
}

data class ToolDefinition(
    val id: String,
    val title: String,
    val description: String,
    val kind: ToolKind,
)

data class FolderSelection(
    val uri: Uri,
    val label: String,
)

data class ToolRunConfig(
    val recursive: Boolean = true,
    val includeImages: Boolean = true,
    val includeVideos: Boolean = true,
    val preserveLastModified: Boolean = true,
) {
    fun signature(folderUri: Uri?): String {
        return listOf(
            folderUri?.toString().orEmpty(),
            recursive.toString(),
            includeImages.toString(),
            includeVideos.toString(),
            preserveLastModified.toString(),
        ).joinToString("|")
    }
}

enum class ToolRunPhase {
    SCANNING,
    PREVIEWING,
    APPLYING,
}

data class ToolRunProgress(
    val phase: ToolRunPhase,
    val processedCount: Int = 0,
    val totalCount: Int? = null,
)

enum class ToolPreviewStatus(val label: String) {
    WILL_CHANGE("Will change"),
    NO_CHANGE("No change"),
    UNSUPPORTED("Unsupported"),
    ERROR("Error"),
}

data class ToolPreviewRow(
    val target: MediaTarget,
    val currentValue: String?,
    val lastModifiedValue: String?,
    val proposedValue: String?,
    val status: ToolPreviewStatus,
    val message: String?,
    val comparisonValues: List<Pair<String, String>> = emptyList(),
)

data class ToolRunSummary(
    val scannedCount: Int,
    val eligibleCount: Int,
    val willChangeCount: Int,
    val noChangeCount: Int,
    val unsupportedCount: Int,
    val errorCount: Int,
)

data class ToolRunResult(
    val rows: List<ToolPreviewRow>,
    val summary: ToolRunSummary,
)

interface MetadataReader {
    suspend fun read(targetUri: Uri): MetadataReadResult
}

interface MetadataWriter {
    suspend fun write(
        target: MediaTarget,
        draft: EditableMetadataDraft,
        preserveLastModified: Boolean = false,
    ): WriteResult
}

interface FolderTreeScanner {
    suspend fun scan(folder: FolderSelection, config: ToolRunConfig): List<MediaTarget>
}

interface FolderToolOperation {
    suspend fun preview(
        targets: List<MediaTarget>,
        config: ToolRunConfig,
        onProgress: suspend (ToolRunProgress) -> Unit = {},
    ): ToolRunResult

    suspend fun apply(
        rows: List<ToolPreviewRow>,
        config: ToolRunConfig,
        onProgress: suspend (ToolRunProgress) -> Unit = {},
    ): ToolRunResult
}

fun EditableMetadataDraft.differsFrom(other: EditableMetadataDraft): Boolean = this != other
