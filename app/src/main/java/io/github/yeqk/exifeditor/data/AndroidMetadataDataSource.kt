package io.github.yeqk.exifeditor.data

import android.content.ContentValues
import android.content.ContentResolver
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import androidx.exifinterface.media.ExifInterface
import com.coremedia.iso.IsoFile
import com.coremedia.iso.boxes.MediaHeaderBox
import com.coremedia.iso.boxes.MovieHeaderBox
import com.coremedia.iso.boxes.TrackHeaderBox
import com.googlecode.mp4parser.FileDataSourceImpl
import com.googlecode.mp4parser.util.Path
import io.github.yeqk.exifeditor.domain.model.DateSyncPlanner
import io.github.yeqk.exifeditor.domain.model.EditableMetadataDraft
import io.github.yeqk.exifeditor.domain.model.ExifDateTimeFormatter
import io.github.yeqk.exifeditor.domain.model.FolderSelection
import io.github.yeqk.exifeditor.domain.model.FolderToolOperation
import io.github.yeqk.exifeditor.domain.model.FolderTreeScanner
import io.github.yeqk.exifeditor.domain.model.MediaKind
import io.github.yeqk.exifeditor.domain.model.MediaSummary
import io.github.yeqk.exifeditor.domain.model.MediaTarget
import io.github.yeqk.exifeditor.domain.model.MetadataEntry
import io.github.yeqk.exifeditor.domain.model.MetadataGroup
import io.github.yeqk.exifeditor.domain.model.MetadataReadResult
import io.github.yeqk.exifeditor.domain.model.MetadataReader
import io.github.yeqk.exifeditor.domain.model.MetadataWriter
import io.github.yeqk.exifeditor.domain.model.ToolPreviewRow
import io.github.yeqk.exifeditor.domain.model.ToolPreviewStatus
import io.github.yeqk.exifeditor.domain.model.ToolRunConfig
import io.github.yeqk.exifeditor.domain.model.ToolRunPhase
import io.github.yeqk.exifeditor.domain.model.ToolRunProgress
import io.github.yeqk.exifeditor.domain.model.ToolRunResult
import io.github.yeqk.exifeditor.domain.model.ToolRunSummary
import io.github.yeqk.exifeditor.domain.model.WriteResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.time.ZoneId
import java.util.Date
import java.util.Locale

private val writableMimeTypes = setOf("image/jpeg", "image/png", "image/webp")
private val writableExtensions = setOf("jpg", "jpeg", "png", "webp")
private val writableVideoMimeTypes = setOf("video/mp4", "video/quicktime", "video/3gpp", "video/3gpp2")
private val writableVideoExtensions = setOf("mp4", "m4v", "mov", "qt", "3gp", "3g2")
private const val previewBatchSize = 24
private const val applyBatchSize = 12

class AndroidMetadataReader(private val context: Context) : MetadataReader {
    private val resolver: ContentResolver = context.contentResolver

    override suspend fun read(targetUri: Uri): MetadataReadResult = withContext(Dispatchers.IO) {
        val target = buildSingleTarget(context, targetUri)
        when (target.mediaKind) {
            MediaKind.IMAGE -> readImage(target)
            MediaKind.VIDEO -> readVideo(target)
            MediaKind.OTHER -> unsupportedTarget(target)
        }
    }

    private fun readImage(target: MediaTarget): MetadataReadResult {
        return resolver.openInputStream(target.uri)?.use { inputStream ->
            val exif = ExifInterface(inputStream)
            val latLong = exif.latLong
            val timestampEntries = listOf(
                entry(ExifInterface.TAG_DATETIME_ORIGINAL, "DateTimeOriginal", exif, MetadataGroup.TIMESTAMPS, editable = true),
                entry(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "OffsetTimeOriginal", exif, MetadataGroup.TIMESTAMPS, editable = false),
                entry(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, "SubSecTimeOriginal", exif, MetadataGroup.TIMESTAMPS, editable = false),
                entry(ExifInterface.TAG_DATETIME_DIGITIZED, "DateTimeDigitized", exif, MetadataGroup.TIMESTAMPS, editable = true),
                entry(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, "OffsetTimeDigitized", exif, MetadataGroup.TIMESTAMPS, editable = false),
                entry(ExifInterface.TAG_SUBSEC_TIME_DIGITIZED, "SubSecTimeDigitized", exif, MetadataGroup.TIMESTAMPS, editable = false),
                entry(ExifInterface.TAG_DATETIME, "DateTime", exif, MetadataGroup.TIMESTAMPS, editable = false),
                entry(ExifInterface.TAG_OFFSET_TIME, "OffsetTime", exif, MetadataGroup.TIMESTAMPS, editable = false),
                entry(ExifInterface.TAG_SUBSEC_TIME, "SubSecTime", exif, MetadataGroup.TIMESTAMPS, editable = false),
            )
            val deviceEntries = listOf(
                entry(ExifInterface.TAG_MAKE, "Make", exif, MetadataGroup.DEVICE, editable = false),
                entry(ExifInterface.TAG_MODEL, "Model", exif, MetadataGroup.DEVICE, editable = false),
                entry(ExifInterface.TAG_LENS_MODEL, "Lens Model", exif, MetadataGroup.DEVICE, editable = false),
                entry(ExifInterface.TAG_LENS_MAKE, "Lens Make", exif, MetadataGroup.DEVICE, editable = false),
                entry(ExifInterface.TAG_IMAGE_DESCRIPTION, "Description", exif, MetadataGroup.DEVICE, editable = true),
                entry(ExifInterface.TAG_ARTIST, "Artist", exif, MetadataGroup.DEVICE, editable = true),
                entry(ExifInterface.TAG_COPYRIGHT, "Copyright", exif, MetadataGroup.DEVICE, editable = true),
                entry(ExifInterface.TAG_SOFTWARE, "Software", exif, MetadataGroup.DEVICE, editable = false),
                entry(ExifInterface.TAG_IMAGE_UNIQUE_ID, "Image Unique ID", exif, MetadataGroup.DEVICE, editable = false),
                entry(ExifInterface.TAG_USER_COMMENT, "User Comment", exif, MetadataGroup.DEVICE, editable = true),
            )
            val locationEntries = buildList {
                if (latLong != null) {
                    add(MetadataEntry("latitude", "Latitude", "%.5f".format(Locale.US, latLong[0]), false, MetadataGroup.LOCATION))
                    add(MetadataEntry("longitude", "Longitude", "%.5f".format(Locale.US, latLong[1]), false, MetadataGroup.LOCATION))
                }
                exif.getAltitude(0.0).takeIf { it != 0.0 }?.let {
                    add(MetadataEntry("altitude", "Altitude", "${"%.1f".format(Locale.US, it)} m", false, MetadataGroup.LOCATION))
                }
                attr(exif, ExifInterface.TAG_GPS_DATESTAMP, "GPSDateStamp", MetadataGroup.LOCATION)?.let(::add)
                attr(exif, ExifInterface.TAG_GPS_TIMESTAMP, "GPSTimeStamp", MetadataGroup.LOCATION)?.let(::add)
                attr(exif, ExifInterface.TAG_GPS_PROCESSING_METHOD, "GPSProcessingMethod", MetadataGroup.LOCATION)?.let(::add)
            }
            val cameraEntries = listOfNotNull(
                attr(exif, ExifInterface.TAG_F_NUMBER, "F-Number", MetadataGroup.CAMERA),
                attr(exif, ExifInterface.TAG_EXPOSURE_TIME, "Exposure", MetadataGroup.CAMERA),
                attr(exif, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "ISO", MetadataGroup.CAMERA),
                attr(exif, ExifInterface.TAG_FOCAL_LENGTH, "Focal Length", MetadataGroup.CAMERA),
                attr(exif, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, "35mm Focal Length", MetadataGroup.CAMERA),
                attr(exif, ExifInterface.TAG_FLASH, "Flash", MetadataGroup.CAMERA),
                attr(exif, ExifInterface.TAG_WHITE_BALANCE, "White Balance", MetadataGroup.CAMERA),
                attr(exif, ExifInterface.TAG_ORIENTATION, "Orientation", MetadataGroup.CAMERA)?.copy(
                    value = orientationLabel(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)),
                ),
            )
            val fileEntries = listOfNotNull(
                MetadataEntry("mimeType", "MIME Type", target.mimeType ?: "Unknown", false, MetadataGroup.FILE),
                target.lastModified?.let {
                    MetadataEntry("lastModified", "Last Modified", formatDisplayDate(it), false, MetadataGroup.FILE)
                },
                target.sizeBytes?.let {
                    MetadataEntry("sizeBytes", "File Size", formatSize(it), false, MetadataGroup.FILE)
                },
                formatImageDimensions(exif)?.let {
                    MetadataEntry("dimensions", "Dimensions", it, false, MetadataGroup.FILE)
                },
                attr(exif, ExifInterface.TAG_COLOR_SPACE, "Color Space", MetadataGroup.FILE),
                attr(exif, ExifInterface.TAG_X_RESOLUTION, "X Resolution", MetadataGroup.FILE),
                attr(exif, ExifInterface.TAG_Y_RESOLUTION, "Y Resolution", MetadataGroup.FILE),
                attr(exif, ExifInterface.TAG_RESOLUTION_UNIT, "Resolution Unit", MetadataGroup.FILE),
            )
            val sections = mapOf(
                MetadataGroup.TIMESTAMPS to timestampEntries.filterNotNullOrBlank(),
                MetadataGroup.DEVICE to deviceEntries.filterNotNullOrBlank(),
                MetadataGroup.LOCATION to locationEntries.filterNotNullOrBlank(),
                MetadataGroup.CAMERA to cameraEntries.filterNotNullOrBlank(),
                MetadataGroup.FILE to fileEntries.filterNotNullOrBlank(),
            )
            val captureDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
            val summary = MediaSummary(
                captureDate = captureDate,
                captureOffset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED),
                dimensions = formatImageDimensions(exif),
                gps = latLong?.let {
                    "%.5f, %.5f".format(Locale.US, it[0], it[1])
                },
                orientationOrDuration = orientationLabel(
                    exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED),
                ),
            )
            val draft = EditableMetadataDraft(
                dateTimeOriginal = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL).orEmpty(),
                dateTimeDigitized = exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED).orEmpty(),
                imageDescription = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION).orEmpty(),
                artist = exif.getAttribute(ExifInterface.TAG_ARTIST).orEmpty(),
                copyright = exif.getAttribute(ExifInterface.TAG_COPYRIGHT).orEmpty(),
                userComment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT).orEmpty(),
            )
            val editable = target.canWrite && target.isWriteSupportedImage
            val supportMessage = when {
                !target.isWriteSupportedImage -> "This image format can be viewed but not written in v1."
                !target.canWrite -> "This file is available in read-only mode."
                else -> null
            }
            val statusLabel = when {
                editable -> "Writable EXIF image"
                !target.isWriteSupportedImage -> "Read-only image format"
                else -> "Read-only image access"
            }
            MetadataReadResult(
                target = target,
                summary = summary,
                sections = sections,
                draft = draft,
                isEditable = editable,
                statusLabel = statusLabel,
                supportMessage = supportMessage,
            )
        } ?: unsupportedTarget(target)
    }

    private fun readVideo(target: MediaTarget): MetadataReadResult {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, target.uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val date = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
            val embeddedTimes = readSupportedVideoTimestamps(resolver, target)
            val editable = target.canWrite && target.isWriteSupportedVideo
            val sections = mapOf(
                MetadataGroup.TIMESTAMPS to listOfNotNull(
                    embeddedTimes?.creationTime?.let {
                        MetadataEntry("videoCreationTime", "Embedded Creation Time", it, editable, MetadataGroup.TIMESTAMPS)
                    },
                    embeddedTimes?.modificationTime?.let {
                        MetadataEntry("videoModificationTime", "Embedded Modification Time", it, editable, MetadataGroup.TIMESTAMPS)
                    },
                    date?.takeIf { embeddedTimes == null }?.let {
                        MetadataEntry("date", "Embedded Date", it, false, MetadataGroup.TIMESTAMPS)
                    },
                ),
                MetadataGroup.DEVICE to emptyList(),
                MetadataGroup.LOCATION to emptyList(),
                MetadataGroup.CAMERA to emptyList(),
                MetadataGroup.FILE to listOfNotNull(
                    MetadataEntry("mimeType", "MIME Type", target.mimeType ?: "Unknown", false, MetadataGroup.FILE),
                    target.lastModified?.let {
                        MetadataEntry("lastModified", "Last Modified", formatDisplayDate(it), false, MetadataGroup.FILE)
                    },
                    durationMs?.let {
                        MetadataEntry("duration", "Duration", formatDuration(it), false, MetadataGroup.FILE)
                    },
                    if (width != null && height != null) {
                        MetadataEntry("dimensions", "Dimensions", "${width} x ${height}", false, MetadataGroup.FILE)
                    } else {
                        null
                    },
                    target.sizeBytes?.let {
                        MetadataEntry("sizeBytes", "File Size", formatSize(it), false, MetadataGroup.FILE)
                    },
                ),
            )
            MetadataReadResult(
                target = target,
                summary = MediaSummary(
                    captureDate = embeddedTimes?.creationTime ?: date,
                    captureOffset = null,
                    dimensions = if (width != null && height != null) "${width} x ${height}" else null,
                    gps = null,
                    orientationOrDuration = durationMs?.let(::formatDuration),
                ),
                sections = sections,
                draft = EditableMetadataDraft(
                    videoCreationTime = embeddedTimes?.creationTime.orEmpty(),
                    videoModificationTime = embeddedTimes?.modificationTime.orEmpty(),
                ),
                isEditable = editable,
                statusLabel = when {
                    editable -> "Writable video metadata"
                    !target.isWriteSupportedVideo -> "Read-only video format"
                    else -> "Read-only video access"
                },
                supportMessage = when {
                    !target.isWriteSupportedVideo -> "Only MP4, MOV, M4V, and 3GP-style video containers can be edited in v1."
                    !target.canWrite -> "This video is available in read-only mode."
                    else -> null
                },
            )
        } finally {
            retriever.release()
        }
    }

    private fun unsupportedTarget(target: MediaTarget): MetadataReadResult {
        return MetadataReadResult(
            target = target,
            summary = MediaSummary(null, null, null, null, null),
            sections = emptyMap(),
            draft = null,
            isEditable = false,
            statusLabel = "Unsupported file",
            supportMessage = "This file type is not supported yet.",
        )
    }
}

class AndroidMetadataWriter(private val context: Context) : MetadataWriter {
    private val resolver: ContentResolver = context.contentResolver

    override suspend fun write(
        target: MediaTarget,
        draft: EditableMetadataDraft,
        preserveLastModified: Boolean,
    ): WriteResult =
        withContext(Dispatchers.IO) {
            if (target.mediaKind == MediaKind.VIDEO) {
                if (!target.isWriteSupportedVideo) {
                    return@withContext WriteResult(false, "This video container is read-only in v1.")
                }
                if (!target.canWrite) {
                    return@withContext WriteResult(false, "This document is not writable.")
                }
                if (!draft.isValid()) {
                    return@withContext WriteResult(false, "Please fix invalid date values before saving.")
                }
                return@withContext writeVideoMetadata(target, draft, preserveLastModified)
            }
            if (target.mediaKind != MediaKind.IMAGE) {
                return@withContext WriteResult(false, "This file type cannot be edited yet.")
            }
            if (!target.isWriteSupportedImage) {
                return@withContext WriteResult(false, "This image format is read-only in v1.")
            }
            if (!target.canWrite) {
                return@withContext WriteResult(false, "This document is not writable.")
            }
            if (!draft.isValid()) {
                return@withContext WriteResult(false, "Please fix invalid EXIF date values before saving.")
            }

            return@withContext try {
                val originalLastModified = target.lastModified
                resolver.openFileDescriptor(target.uri, "rw")?.use { parcelFileDescriptor ->
                    val exif = ExifInterface(parcelFileDescriptor.fileDescriptor)
                    exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, normalizedOrNull(draft.dateTimeOriginal))
                    exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, normalizedOrNull(draft.dateTimeDigitized))
                    exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, normalizedOrNull(draft.imageDescription))
                    exif.setAttribute(ExifInterface.TAG_ARTIST, normalizedOrNull(draft.artist))
                    exif.setAttribute(ExifInterface.TAG_COPYRIGHT, normalizedOrNull(draft.copyright))
                    exif.setAttribute(ExifInterface.TAG_USER_COMMENT, normalizedOrNull(draft.userComment))
                    exif.saveAttributes()
                } ?: return@withContext WriteResult(false, "The selected file could not be opened for writing.")
                val restoreMessage = if (preserveLastModified) {
                    restoreLastModified(target, originalLastModified)
                } else {
                    null
                }
                WriteResult(true, buildWriteSuccessMessage("Metadata saved.", restoreMessage))
            } catch (error: IOException) {
                WriteResult(false, error.message ?: "Saving metadata failed.")
            } catch (error: SecurityException) {
                WriteResult(false, "The document provider denied write access.")
            }
        }

    private fun writeVideoMetadata(
        target: MediaTarget,
        draft: EditableMetadataDraft,
        preserveLastModified: Boolean,
    ): WriteResult {
        val creationTime = ExifDateTimeFormatter.parseOrNull(draft.videoCreationTime)
            ?: return WriteResult(false, "Please choose an embedded creation time.")
        val modificationTime = ExifDateTimeFormatter.parseOrNull(
            draft.videoModificationTime.ifBlank { draft.videoCreationTime },
        ) ?: return WriteResult(false, "Please choose an embedded modification time.")

        val sourceTemp = File.createTempFile("video-metadata-src", ".mp4", context.cacheDir)
        val outputTemp = File.createTempFile("video-metadata-out", ".mp4", context.cacheDir)

        return try {
            val originalLastModified = target.lastModified
            resolver.openInputStream(target.uri)?.use { input ->
                FileOutputStream(sourceTemp).use { output -> input.copyTo(output) }
            } ?: return WriteResult(false, "The selected video could not be opened for reading.")

            IsoFile(FileDataSourceImpl(sourceTemp)).use { isoFile ->
                val movieHeaderBox = Path.getPath<MovieHeaderBox>(isoFile, "moov/mvhd")
                    ?: return WriteResult(false, "This video container does not expose editable movie timestamps.")
                val creationDate = creationTime.toVideoDate()
                val modificationDate = modificationTime.toVideoDate()
                movieHeaderBox.setCreationTime(creationDate)
                movieHeaderBox.setModificationTime(modificationDate)
                Path.getPaths<TrackHeaderBox>(isoFile, "moov/trak/tkhd").forEach { trackHeader ->
                    trackHeader.setCreationTime(creationDate)
                    trackHeader.setModificationTime(modificationDate)
                }
                Path.getPaths<MediaHeaderBox>(isoFile, "moov/trak/mdia/mdhd").forEach { mediaHeader ->
                    mediaHeader.setCreationTime(creationDate)
                    mediaHeader.setModificationTime(modificationDate)
                }
                FileOutputStream(outputTemp).channel.use { channel ->
                    isoFile.getBox(channel)
                    channel.force(true)
                }
            }

            resolver.openFileDescriptor(target.uri, "rw")?.use { parcelFileDescriptor ->
                FileOutputStream(parcelFileDescriptor.fileDescriptor).channel.use { destination ->
                    destination.truncate(0)
                    destination.position(0)
                    FileInputStream(outputTemp).channel.use { source ->
                        var copied = 0L
                        val size = source.size()
                        while (copied < size) {
                            copied += source.transferTo(copied, size - copied, destination)
                        }
                    }
                    destination.force(true)
                }
            } ?: return WriteResult(false, "The selected video could not be opened for writing.")

            val restoreMessage = if (preserveLastModified) {
                restoreLastModified(target, originalLastModified)
            } else {
                null
            }
            WriteResult(true, buildWriteSuccessMessage("Video metadata saved.", restoreMessage))
        } catch (error: IOException) {
            WriteResult(false, error.message ?: "Saving video metadata failed.")
        } catch (error: SecurityException) {
            WriteResult(false, "The document provider denied write access.")
        } finally {
            sourceTemp.delete()
            outputTemp.delete()
        }
    }

    private fun restoreLastModified(target: MediaTarget, originalLastModified: Long?): String? {
        if (originalLastModified == null) return null

        return when (target.uri.scheme) {
            ContentResolver.SCHEME_FILE -> {
                val path = target.uri.path ?: return "Original file modified time could not be restored."
                if (File(path).setLastModified(originalLastModified)) {
                    null
                } else {
                    "Original file modified time could not be restored."
                }
            }

            ContentResolver.SCHEME_CONTENT -> {
                val restored = runCatching {
                    resolver.update(
                        target.uri,
                        ContentValues().apply {
                            put(DocumentsContract.Document.COLUMN_LAST_MODIFIED, originalLastModified)
                        },
                        null,
                        null,
                    ) > 0
                }.getOrElse { false } || runCatching {
                    resolver.update(
                        target.uri,
                        ContentValues().apply {
                            put(MediaStore.MediaColumns.DATE_MODIFIED, originalLastModified / 1000)
                        },
                        null,
                        null,
                    ) > 0
                }.getOrElse { false }

                if (restored) {
                    null
                } else {
                    "Original file modified time could not be preserved by this document provider."
                }
            }

            else -> "Original file modified time could not be restored."
        }
    }
}

class AndroidFolderTreeScanner(private val context: Context) : FolderTreeScanner {
    override suspend fun scan(folder: FolderSelection, config: ToolRunConfig): List<MediaTarget> =
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, folder.uri) ?: return@withContext emptyList()
            val results = mutableListOf<MediaTarget>()
            collectFiles(root, config, results)
            return@withContext results.sortedBy { it.displayName.lowercase(Locale.US) }
        }

    private fun collectFiles(
        current: DocumentFile,
        config: ToolRunConfig,
        results: MutableList<MediaTarget>,
    ) {
        current.listFiles().forEach { file ->
            when {
                file.isDirectory && config.recursive -> collectFiles(file, config, results)
                file.isFile -> {
                    val target = buildTreeTarget(context, file)
                    if (target.matches(config)) {
                        results += target
                    }
                }
            }
        }
    }
}

class SyncCaptureDateToolOperation(
    private val context: Context,
    private val metadataWriter: MetadataWriter,
) : FolderToolOperation {
    private val resolver: ContentResolver = context.contentResolver

    override suspend fun preview(
        targets: List<MediaTarget>,
        config: ToolRunConfig,
        onProgress: suspend (ToolRunProgress) -> Unit,
    ): ToolRunResult =
        withContext(Dispatchers.IO) {
            val rows = ArrayList<ToolPreviewRow>(targets.size)
            onProgress(ToolRunProgress(phase = ToolRunPhase.PREVIEWING, processedCount = 0, totalCount = targets.size))
            targets.chunked(previewBatchSize).forEach { batch ->
                currentCoroutineContext().ensureActive()
                batch.forEach { target ->
                    rows += buildPreviewRow(target)
                }
                onProgress(
                    ToolRunProgress(
                        phase = ToolRunPhase.PREVIEWING,
                        processedCount = rows.size,
                        totalCount = targets.size,
                    ),
                )
                yield()
            }
            ToolRunResult(rows, summarize(rows))
        }

    override suspend fun apply(
        rows: List<ToolPreviewRow>,
        config: ToolRunConfig,
        onProgress: suspend (ToolRunProgress) -> Unit,
    ): ToolRunResult =
        withContext(Dispatchers.IO) {
            val updatedRows = rows.toMutableList()
            val actionableRows = rows.withIndex().filter { it.value.status == ToolPreviewStatus.WILL_CHANGE }
            var processedCount = 0

            onProgress(ToolRunProgress(phase = ToolRunPhase.APPLYING, processedCount = 0, totalCount = actionableRows.size))

            actionableRows.chunked(applyBatchSize).forEach { batch ->
                currentCoroutineContext().ensureActive()
                batch.forEach { indexedRow ->
                    val proposedValue = indexedRow.value.proposedValue ?: return@forEach
                    val draft = EditableMetadataDraft(
                        dateTimeOriginal = proposedValue,
                        dateTimeDigitized = proposedValue,
                    )
                    val writeResult = metadataWriter.write(
                        indexedRow.value.target,
                        draft,
                        preserveLastModified = config.preserveLastModified,
                    )
                    updatedRows[indexedRow.index] = indexedRow.value.afterApply(writeResult)
                    processedCount += 1
                }
                onProgress(
                    ToolRunProgress(
                        phase = ToolRunPhase.APPLYING,
                        processedCount = processedCount,
                        totalCount = actionableRows.size,
                    ),
                )
                yield()
            }

            ToolRunResult(updatedRows, summarize(updatedRows))
        }

    private fun buildPreviewRow(target: MediaTarget): ToolPreviewRow {
        val lastModifiedValue = target.lastModified?.let(ExifDateTimeFormatter::formatEpochMillis)
        if (target.mediaKind == MediaKind.VIDEO) {
            return ToolPreviewRow(
                target = target,
                currentValue = null,
                lastModifiedValue = lastModifiedValue,
                proposedValue = lastModifiedValue,
                status = ToolPreviewStatus.UNSUPPORTED,
                message = "Video metadata writing is not supported yet.",
            )
        }
        if (target.mediaKind != MediaKind.IMAGE) {
            return ToolPreviewRow(
                target = target,
                currentValue = null,
                lastModifiedValue = lastModifiedValue,
                proposedValue = lastModifiedValue,
                status = ToolPreviewStatus.UNSUPPORTED,
                message = "Unsupported file type.",
            )
        }
        if (lastModifiedValue == null) {
            return ToolPreviewRow(
                target = target,
                currentValue = null,
                lastModifiedValue = null,
                proposedValue = null,
                status = ToolPreviewStatus.ERROR,
                message = "Missing file modified timestamp.",
            )
        }
        if (!target.isWriteSupportedImage) {
            return ToolPreviewRow(
                target = target,
                currentValue = readCurrentExifDate(target),
                lastModifiedValue = lastModifiedValue,
                proposedValue = lastModifiedValue,
                status = ToolPreviewStatus.UNSUPPORTED,
                message = "This image format is read-only in v1.",
            )
        }
        if (!target.canWrite) {
            return ToolPreviewRow(
                target = target,
                currentValue = readCurrentExifDate(target),
                lastModifiedValue = lastModifiedValue,
                proposedValue = lastModifiedValue,
                status = ToolPreviewStatus.UNSUPPORTED,
                message = "Folder access is read-only for this file.",
            )
        }

        return try {
            val currentValue = readCurrentExifDate(target)
            val status = DateSyncPlanner.classify(
                target = target,
                currentValue = currentValue,
                proposedValue = lastModifiedValue,
            )
            ToolPreviewRow(
                target = target,
                currentValue = currentValue,
                lastModifiedValue = lastModifiedValue,
                proposedValue = if (status == ToolPreviewStatus.WILL_CHANGE) lastModifiedValue else null,
                status = status,
                message = when (status) {
                    ToolPreviewStatus.WILL_CHANGE -> "Missing capture metadata will be filled from the file's last modified time."
                    ToolPreviewStatus.NO_CHANGE -> "Capture metadata already exists, so this file will be skipped."
                    ToolPreviewStatus.UNSUPPORTED -> "This file cannot be updated."
                    ToolPreviewStatus.ERROR -> "Unable to build a change plan."
                },
            )
        } catch (error: IOException) {
            ToolPreviewRow(
                target = target,
                currentValue = null,
                lastModifiedValue = lastModifiedValue,
                proposedValue = lastModifiedValue,
                status = ToolPreviewStatus.ERROR,
                message = error.message ?: "Failed to inspect the image metadata.",
            )
        }
    }

    private fun readCurrentExifDate(target: MediaTarget): String? {
        resolver.openInputStream(target.uri)?.use { inputStream ->
            val exif = ExifInterface(inputStream)
            return exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
        }
        return null
    }
}

private fun MediaTarget.matches(config: ToolRunConfig): Boolean {
    return when (mediaKind) {
        MediaKind.IMAGE -> config.includeImages
        MediaKind.VIDEO -> config.includeVideos
        MediaKind.OTHER -> false
    }
}

private fun ToolPreviewRow.afterApply(writeResult: WriteResult): ToolPreviewRow {
    return if (writeResult.success) {
        copy(
            currentValue = proposedValue,
            proposedValue = null,
            status = ToolPreviewStatus.NO_CHANGE,
            message = writeResult.message,
        )
    } else {
        copy(
            status = ToolPreviewStatus.ERROR,
            message = writeResult.message,
        )
    }
}

private fun buildWriteSuccessMessage(baseMessage: String, restoreMessage: String?): String {
    return if (restoreMessage == null) {
        baseMessage
    } else {
        "$baseMessage $restoreMessage"
    }
}

fun buildSingleTarget(context: Context, uri: Uri): MediaTarget {
    val documentFile = DocumentFile.fromSingleUri(context, uri)
    return buildTarget(
        uri = uri,
        displayName = documentFile?.name ?: uri.lastPathSegment.orEmpty(),
        mimeType = documentFile?.type ?: context.contentResolver.getType(uri),
        lastModified = documentFile?.lastModified()?.takeIf { it > 0L },
        sizeBytes = documentFile?.length()?.takeIf { it >= 0L },
        canWrite = documentFile?.canWrite() == true,
    )
}

private fun buildTreeTarget(context: Context, file: DocumentFile): MediaTarget {
    return buildTarget(
        uri = file.uri,
        displayName = file.name ?: file.uri.lastPathSegment.orEmpty(),
        mimeType = file.type ?: context.contentResolver.getType(file.uri),
        lastModified = file.lastModified().takeIf { it > 0L },
        sizeBytes = file.length().takeIf { it >= 0L },
        canWrite = file.canWrite(),
    )
}

private fun buildTarget(
    uri: Uri,
    displayName: String,
    mimeType: String?,
    lastModified: Long?,
    sizeBytes: Long?,
    canWrite: Boolean,
): MediaTarget {
    val mediaKind = detectMediaKind(mimeType, displayName)
    val extension = displayName.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.US)
    return MediaTarget(
        uri = uri,
        displayName = displayName,
        mimeType = mimeType,
        mediaKind = mediaKind,
        lastModified = lastModified,
        sizeBytes = sizeBytes,
        canWrite = canWrite,
        isWriteSupportedImage = mediaKind == MediaKind.IMAGE &&
            (mimeType in writableMimeTypes || extension in writableExtensions),
        isWriteSupportedVideo = mediaKind == MediaKind.VIDEO &&
            (mimeType in writableVideoMimeTypes || extension in writableVideoExtensions),
    )
}

private fun detectMediaKind(mimeType: String?, displayName: String): MediaKind {
    val normalizedMime = mimeType.orEmpty().lowercase(Locale.US)
    if (normalizedMime.startsWith("image/")) return MediaKind.IMAGE
    if (normalizedMime.startsWith("video/")) return MediaKind.VIDEO
    val extension = displayName.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.US)
    return when (extension) {
        "jpg", "jpeg", "png", "webp", "heic", "heif", "dng", "avif" -> MediaKind.IMAGE
        "mp4", "mov", "mkv", "webm", "avi", "3gp" -> MediaKind.VIDEO
        else -> MediaKind.OTHER
    }
}

private fun summarize(rows: List<ToolPreviewRow>): ToolRunSummary {
    return ToolRunSummary(
        scannedCount = rows.size,
        eligibleCount = rows.count { it.status == ToolPreviewStatus.WILL_CHANGE || it.status == ToolPreviewStatus.NO_CHANGE },
        willChangeCount = rows.count { it.status == ToolPreviewStatus.WILL_CHANGE },
        noChangeCount = rows.count { it.status == ToolPreviewStatus.NO_CHANGE },
        unsupportedCount = rows.count { it.status == ToolPreviewStatus.UNSUPPORTED },
        errorCount = rows.count { it.status == ToolPreviewStatus.ERROR },
    )
}

private fun entry(
    tag: String,
    label: String,
    exif: ExifInterface,
    group: MetadataGroup,
    editable: Boolean,
): MetadataEntry? {
    return attr(exif, tag, label, group, editable)
}

private fun attr(
    exif: ExifInterface,
    tag: String,
    label: String,
    group: MetadataGroup,
    editable: Boolean = false,
): MetadataEntry? {
    val value = exif.getAttribute(tag)?.takeIf { it.isNotBlank() } ?: return null
    return MetadataEntry(tag, label, value, editable, group)
}

private fun List<MetadataEntry?>.filterNotNullOrBlank(): List<MetadataEntry> =
    filterNotNull().filter { it.value.isNotBlank() }

private fun formatImageDimensions(exif: ExifInterface): String? {
    val width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
        .takeIf { it > 0 }
        ?: exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0).takeIf { it > 0 }
    val height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
        .takeIf { it > 0 }
        ?: exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0).takeIf { it > 0 }
    return if (width != null && height != null) "${width} x ${height}" else null
}

private fun normalizedOrNull(value: String): String? = value.trim().ifBlank { null }

private fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}

private data class VideoTimestampMetadata(
    val creationTime: String?,
    val modificationTime: String?,
)

private fun readSupportedVideoTimestamps(
    resolver: ContentResolver,
    target: MediaTarget,
): VideoTimestampMetadata? {
    if (!target.isWriteSupportedVideo) return null
    return resolver.openFileDescriptor(target.uri, "r")?.use { parcelFileDescriptor ->
        FileInputStream(parcelFileDescriptor.fileDescriptor).channel.use { channel ->
            IsoFile(FileDataSourceImpl(channel, target.displayName)).use { isoFile ->
                val movieHeaderBox = Path.getPath<MovieHeaderBox>(isoFile, "moov/mvhd") ?: return@use null
                VideoTimestampMetadata(
                    creationTime = movieHeaderBox.creationTime?.toExifDateTime(),
                    modificationTime = movieHeaderBox.modificationTime?.toExifDateTime(),
                )
            }
        }
    }
}

private fun Date.toExifDateTime(): String =
    ExifDateTimeFormatter.formatEpochMillis(time, ZoneId.systemDefault())

private fun java.time.LocalDateTime.toVideoDate(): Date =
    Date.from(atZone(ZoneId.systemDefault()).toInstant())

private fun formatDisplayDate(epochMillis: Long): String {
    return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
        .format(java.time.Instant.ofEpochMilli(epochMillis).atZone(java.time.ZoneId.systemDefault()))
}

private fun formatSize(sizeBytes: Long): String {
    val kb = sizeBytes / 1024.0
    return when {
        kb < 1024 -> String.format(Locale.US, "%.1f KB", kb)
        else -> String.format(Locale.US, "%.1f MB", kb / 1024.0)
    }
}

private fun orientationLabel(value: Int): String {
    return when (value) {
        ExifInterface.ORIENTATION_NORMAL -> "Normal"
        ExifInterface.ORIENTATION_ROTATE_90 -> "Rotate 90"
        ExifInterface.ORIENTATION_ROTATE_180 -> "Rotate 180"
        ExifInterface.ORIENTATION_ROTATE_270 -> "Rotate 270"
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> "Flip horizontal"
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> "Flip vertical"
        else -> "Unknown"
    }
}
