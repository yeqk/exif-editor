package io.github.yeqk.exifeditor.data

import android.content.ContentValues
import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.net.URLConnection
import java.util.Date
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream

private val writableMimeTypes = setOf("image/jpeg", "image/png", "image/webp")
private val writableExtensions = setOf("jpg", "jpeg", "png", "webp")
private val writableVideoMimeTypes = setOf("video/mp4", "video/quicktime", "video/3gpp", "video/3gpp2")
private val writableVideoExtensions = setOf("mp4", "m4v", "mov", "qt", "3gp", "3g2")
private const val previewBatchSize = 24
private const val applyBatchSize = 12
private val pngSignature = byteArrayOf(
    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
)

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
        val imageBytes = openInputStream(target.uri)?.use { inputStream ->
            inputStream.readBytes()
        } ?: return unsupportedTarget(target)
        val pngMetadata = extractPngEmbeddedMetadata(target, imageBytes)
        val xmpDateCreated = pngMetadata?.xmpValue("photoshop:DateCreated")?.let(::normalizeMetadataDate)
            ?: extractXmpDateCreated(target, imageBytes)
        val exif = runCatching { ExifInterface(ByteArrayInputStream(imageBytes)) }.getOrNull()
        return if (exif != null) {
            buildExifImageResult(target, exif, xmpDateCreated, pngMetadata)
        } else {
            buildReadOnlyImageResult(target, imageBytes, xmpDateCreated, pngMetadata)
        }
    }

    private fun buildExifImageResult(
        target: MediaTarget,
        exif: ExifInterface,
        xmpDateCreated: String?,
        pngMetadata: PngEmbeddedMetadata?,
    ): MetadataReadResult {
        val latLong = exif.latLong
        val timestampEntries = buildList {
            add(entry(ExifInterface.TAG_DATETIME_ORIGINAL, "DateTimeOriginal", exif, MetadataGroup.TIMESTAMPS, editable = true))
            add(entry(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "OffsetTimeOriginal", exif, MetadataGroup.TIMESTAMPS, editable = false))
            add(entry(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, "SubSecTimeOriginal", exif, MetadataGroup.TIMESTAMPS, editable = false))
            add(entry(ExifInterface.TAG_DATETIME_DIGITIZED, "DateTimeDigitized", exif, MetadataGroup.TIMESTAMPS, editable = true))
            add(entry(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, "OffsetTimeDigitized", exif, MetadataGroup.TIMESTAMPS, editable = false))
            add(entry(ExifInterface.TAG_SUBSEC_TIME_DIGITIZED, "SubSecTimeDigitized", exif, MetadataGroup.TIMESTAMPS, editable = false))
            add(entry(ExifInterface.TAG_DATETIME, "DateTime", exif, MetadataGroup.TIMESTAMPS, editable = false))
            add(entry(ExifInterface.TAG_OFFSET_TIME, "OffsetTime", exif, MetadataGroup.TIMESTAMPS, editable = false))
            add(entry(ExifInterface.TAG_SUBSEC_TIME, "SubSecTime", exif, MetadataGroup.TIMESTAMPS, editable = false))
        }
        val deviceEntries = listOf(
            entry(ExifInterface.TAG_MAKE, "Make", exif, MetadataGroup.DEVICE, editable = false),
            entry(ExifInterface.TAG_MODEL, "Model", exif, MetadataGroup.DEVICE, editable = false),
            entry(ExifInterface.TAG_LENS_MODEL, "Lens Model", exif, MetadataGroup.DEVICE, editable = false),
            entry(ExifInterface.TAG_LENS_MAKE, "Lens Make", exif, MetadataGroup.DEVICE, editable = false),
            entry(ExifInterface.TAG_IMAGE_DESCRIPTION, "Description", exif, MetadataGroup.DEVICE, editable = false),
            entry(ExifInterface.TAG_ARTIST, "Artist", exif, MetadataGroup.DEVICE, editable = false),
            entry(ExifInterface.TAG_COPYRIGHT, "Copyright", exif, MetadataGroup.DEVICE, editable = false),
            entry(ExifInterface.TAG_SOFTWARE, "Software", exif, MetadataGroup.DEVICE, editable = false),
            entry(ExifInterface.TAG_IMAGE_UNIQUE_ID, "Image Unique ID", exif, MetadataGroup.DEVICE, editable = false),
            entry(ExifInterface.TAG_USER_COMMENT, "User Comment", exif, MetadataGroup.DEVICE, editable = false),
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
        val editable = target.canWrite && target.isWriteSupportedImage
        val xmpEntries = buildPngXmpEntries(pngMetadata, editable)
        val pngTextEntries = buildPngTextEntries(pngMetadata, editable)
        val sections = mapOf(
            MetadataGroup.TIMESTAMPS to timestampEntries.filterNotNullOrBlank(),
            MetadataGroup.DEVICE to deviceEntries.filterNotNullOrBlank(),
            MetadataGroup.LOCATION to locationEntries.filterNotNullOrBlank(),
            MetadataGroup.CAMERA to cameraEntries.filterNotNullOrBlank(),
            MetadataGroup.FILE to fileEntries.filterNotNullOrBlank(),
            MetadataGroup.XMP to xmpEntries,
            MetadataGroup.PNG_TEXT to pngTextEntries,
        )
        val captureDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
            ?: xmpDateCreated
        return MetadataReadResult(
            target = target,
            summary = MediaSummary(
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
            ),
            sections = sections,
            draft = EditableMetadataDraft(
                dateTimeOriginal = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL).orEmpty(),
                dateTimeDigitized = exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED).orEmpty(),
                pngXmpDateTimeOriginal = pngMetadata?.xmpValue("exif:DateTimeOriginal")
                    ?.let(::normalizeMetadataDate)
                    .orEmpty(),
                pngXmpCreateDate = pngMetadata?.xmpValue("xmp:CreateDate")
                    ?.let(::normalizeMetadataDate)
                    .orEmpty(),
                pngTextCreationTime = pngMetadata?.textValue("Creation Time")
                    ?.let(::normalizeMetadataDate)
                    .orEmpty(),
                imageDescription = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION).orEmpty(),
                artist = exif.getAttribute(ExifInterface.TAG_ARTIST).orEmpty(),
                copyright = exif.getAttribute(ExifInterface.TAG_COPYRIGHT).orEmpty(),
                userComment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT).orEmpty(),
            ),
            isEditable = editable,
            statusLabel = when {
                editable -> "Writable EXIF image"
                !target.isWriteSupportedImage -> "Read-only image format"
                else -> "Read-only image access"
            },
            supportMessage = when {
                !target.isWriteSupportedImage -> "This image format can be inspected, but metadata editing is not available."
                !target.canWrite -> "This file is available in read-only mode."
                else -> null
            },
        )
    }

    private fun buildReadOnlyImageResult(
        target: MediaTarget,
        imageBytes: ByteArray,
        xmpDateCreated: String?,
        pngMetadata: PngEmbeddedMetadata?,
    ): MetadataReadResult {
        val dimensions = readImageDimensions(imageBytes)
        val sections = mapOf(
            MetadataGroup.TIMESTAMPS to emptyList(),
            MetadataGroup.DEVICE to emptyList(),
            MetadataGroup.LOCATION to emptyList(),
            MetadataGroup.CAMERA to emptyList(),
            MetadataGroup.FILE to listOfNotNull(
                MetadataEntry("mimeType", "MIME Type", target.mimeType ?: "Unknown", false, MetadataGroup.FILE),
                target.lastModified?.let {
                    MetadataEntry("lastModified", "Last Modified", formatDisplayDate(it), false, MetadataGroup.FILE)
                },
                target.sizeBytes?.let {
                    MetadataEntry("sizeBytes", "File Size", formatSize(it), false, MetadataGroup.FILE)
                },
                dimensions?.let {
                    MetadataEntry("dimensions", "Dimensions", it, false, MetadataGroup.FILE)
                },
            ),
            MetadataGroup.XMP to buildPngXmpEntries(pngMetadata, editable = false),
            MetadataGroup.PNG_TEXT to buildPngTextEntries(pngMetadata, editable = false),
        )
        return MetadataReadResult(
            target = target,
            summary = MediaSummary(
                captureDate = xmpDateCreated,
                captureOffset = null,
                dimensions = dimensions,
                gps = null,
                orientationOrDuration = null,
            ),
            sections = sections,
            draft = null,
            isEditable = false,
            statusLabel = "Read-only image format",
            supportMessage = "This image can be inspected, but editable EXIF metadata is not available.",
        )
    }

    private fun readVideo(target: MediaTarget): MetadataReadResult {
        val retriever = MediaMetadataRetriever()
        return try {
            if (target.uri.scheme == ContentResolver.SCHEME_FILE) {
                retriever.setDataSource(requireFilePath(target.uri))
            } else {
                retriever.setDataSource(context, target.uri)
            }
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

    private fun openInputStream(uri: Uri) = when (uri.scheme) {
        ContentResolver.SCHEME_FILE -> FileInputStream(File(requireFilePath(uri)))
        else -> resolver.openInputStream(uri)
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
                writeImageMetadata(target, draft)
                val restoreMessage = if (preserveLastModified) {
                    restoreLastModified(target, originalLastModified)
                } else {
                    null
                }
                WriteResult(
                    success = true,
                    message = buildWriteSuccessMessage("Metadata saved.", restoreMessage),
                    updatedLastModified = buildSingleTarget(context, target.uri).lastModified,
                    lastModifiedPreserved = if (preserveLastModified && originalLastModified != null) {
                        restoreMessage == null
                    } else {
                        null
                    },
                )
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
            openInputStream(target.uri)?.use { input ->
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

            writeVideoBytes(target, outputTemp)

            val restoreMessage = if (preserveLastModified) {
                restoreLastModified(target, originalLastModified)
            } else {
                null
            }
            WriteResult(
                success = true,
                message = buildWriteSuccessMessage("Video metadata saved.", restoreMessage),
                updatedLastModified = buildSingleTarget(context, target.uri).lastModified,
                lastModifiedPreserved = if (preserveLastModified && originalLastModified != null) {
                    restoreMessage == null
                } else {
                    null
                },
            )
        } catch (error: IOException) {
            WriteResult(false, error.message ?: "Saving video metadata failed.")
        } catch (error: SecurityException) {
            WriteResult(false, "The document provider denied write access.")
        } finally {
            sourceTemp.delete()
            outputTemp.delete()
        }
    }

    private fun writeImageMetadata(target: MediaTarget, draft: EditableMetadataDraft) {
        writeImageExif(target, draft)
        if (isPngTarget(target)) {
            writePngMetadata(target, draft)
        }
    }

    private fun writeImageExif(target: MediaTarget, draft: EditableMetadataDraft) {
        if (target.uri.scheme == ContentResolver.SCHEME_FILE) {
            val exif = ExifInterface(requireFilePath(target.uri))
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, normalizedOrNull(draft.dateTimeOriginal))
            exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, normalizedOrNull(draft.dateTimeDigitized))
            exif.saveAttributes()
            return
        }

        resolver.openFileDescriptor(target.uri, "rw")?.use { parcelFileDescriptor ->
            val exif = ExifInterface(parcelFileDescriptor.fileDescriptor)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, normalizedOrNull(draft.dateTimeOriginal))
            exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, normalizedOrNull(draft.dateTimeDigitized))
            exif.saveAttributes()
        } ?: throw IOException("The selected file could not be opened for writing.")
    }

    private fun writePngMetadata(target: MediaTarget, draft: EditableMetadataDraft) {
        val requestedXmpDateTimeOriginal = draft.pngXmpDateTimeOriginal
            .takeIf { it.isNotBlank() }
            ?.let(::toXmpDateTime)
            ?: if (draft.pngXmpDateTimeOriginal.isBlank()) null else throw IOException("XMP exif:DateTimeOriginal is invalid.")
        val requestedXmpCreateDate = draft.pngXmpCreateDate
            .takeIf { it.isNotBlank() }
            ?.let(::toXmpDateTime)
            ?: if (draft.pngXmpCreateDate.isBlank()) null else throw IOException("XMP xmp:CreateDate is invalid.")
        val requestedCreationTime = normalizedOrNull(draft.pngTextCreationTime)

        if (requestedXmpDateTimeOriginal == null && requestedXmpCreateDate == null && requestedCreationTime == null) {
            return
        }

        val imageBytes = openInputStream(target.uri)?.use { it.readBytes() }
            ?: throw IOException("The selected PNG could not be opened.")
        val pngMetadata = extractPngEmbeddedMetadata(target, imageBytes)
        val updatedBytes = updatePngTimelineMetadataBytes(
            imageBytes = imageBytes,
            existingXmpXml = pngMetadata?.xmpXml,
            xmpDateTimeOriginal = requestedXmpDateTimeOriginal,
            xmpCreateDate = requestedXmpCreateDate,
            creationTime = requestedCreationTime,
        )
        writeBytes(target, updatedBytes)
    }

    private fun writeBytes(target: MediaTarget, updatedBytes: ByteArray) {
        if (target.uri.scheme == ContentResolver.SCHEME_FILE) {
            FileOutputStream(File(requireFilePath(target.uri))).use { output ->
                output.write(updatedBytes)
            }
            return
        }
        resolver.openOutputStream(target.uri, "wt")?.use { output ->
            output.write(updatedBytes)
        } ?: throw IOException("The selected file could not be opened for writing.")
    }

    private fun writeVideoBytes(target: MediaTarget, outputTemp: File) {
        if (target.uri.scheme == ContentResolver.SCHEME_FILE) {
            FileOutputStream(File(requireFilePath(target.uri))).channel.use { destination ->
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
            return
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
        } ?: throw IOException("The selected video could not be opened for writing.")
    }

    private fun openInputStream(uri: Uri) = when (uri.scheme) {
        ContentResolver.SCHEME_FILE -> FileInputStream(File(requireFilePath(uri)))
        else -> resolver.openInputStream(uri)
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
            val root = folder.uri.toDirectFileOrNull() ?: return@withContext emptyList()
            if (!root.exists() || !root.isDirectory) return@withContext emptyList()
            val results = mutableListOf<MediaTarget>()
            collectFiles(root, config, results)
            return@withContext results.sortedBy { it.displayName.lowercase(Locale.US) }
        }

    private fun collectFiles(
        current: File,
        config: ToolRunConfig,
        results: MutableList<MediaTarget>,
    ) {
        current.listFiles()?.forEach { file ->
            when {
                file.isDirectory && config.recursive -> collectFiles(file, config, results)
                file.isFile -> {
                    val target = buildTreeTarget(file)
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
                currentValue = readCurrentCaptureDate(target),
                lastModifiedValue = lastModifiedValue,
                proposedValue = lastModifiedValue,
                status = ToolPreviewStatus.UNSUPPORTED,
                message = null,
            )
        }
        if (!target.canWrite) {
            return ToolPreviewRow(
                target = target,
                currentValue = readCurrentCaptureDate(target),
                lastModifiedValue = lastModifiedValue,
                proposedValue = lastModifiedValue,
                status = ToolPreviewStatus.UNSUPPORTED,
                message = "Folder access is read-only for this file.",
            )
        }

        return try {
            val currentValue = readCurrentCaptureDate(target)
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

    private fun readCurrentCaptureDate(target: MediaTarget): String? {
        val imageBytes = openInputStream(target.uri)?.use { it.readBytes() } ?: return null
        val exifDate = runCatching {
            ExifInterface(ByteArrayInputStream(imageBytes)).let { exif ->
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
            }
        }.getOrNull()
        return exifDate ?: extractXmpDateCreated(target, imageBytes)
    }

    private fun openInputStream(uri: Uri) = when (uri.scheme) {
        ContentResolver.SCHEME_FILE -> FileInputStream(File(requireFilePath(uri)))
        else -> resolver.openInputStream(uri)
    }
}

class SyncPngTimelineToolOperation(
    private val context: Context,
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
                    val writeResult = writePngTimelineFields(
                        indexedRow.value.target,
                        proposedValue,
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
        if (target.mediaKind != MediaKind.IMAGE || !isPngTarget(target)) {
            return ToolPreviewRow(
                target = target,
                currentValue = null,
                lastModifiedValue = lastModifiedValue,
                proposedValue = null,
                status = ToolPreviewStatus.UNSUPPORTED,
                message = "Only PNG images are supported by this tool.",
            )
        }
        if (!target.canWrite) {
            return ToolPreviewRow(
                target = target,
                currentValue = readCurrentPngTimelineValue(target),
                lastModifiedValue = lastModifiedValue,
                proposedValue = null,
                status = ToolPreviewStatus.UNSUPPORTED,
                message = "Folder access is read-only for this file.",
            )
        }

        return try {
            val inspection = inspectPngTimeline(target)
            val proposedValue = inspection.sourceValue
            if (proposedValue == null) {
                ToolPreviewRow(
                    target = target,
                    currentValue = inspection.currentDisplayValue,
                    lastModifiedValue = lastModifiedValue,
                    proposedValue = null,
                    status = ToolPreviewStatus.ERROR,
                    message = "Unable to determine a source date for this PNG.",
                )
            } else {
                val status = if (inspection.isSyncedToSource) {
                    ToolPreviewStatus.NO_CHANGE
                } else {
                    ToolPreviewStatus.WILL_CHANGE
                }
                ToolPreviewRow(
                    target = target,
                    currentValue = inspection.currentDisplayValue,
                    lastModifiedValue = lastModifiedValue,
                    proposedValue = proposedValue,
                    status = status,
                    message = when (status) {
                        ToolPreviewStatus.WILL_CHANGE ->
                            "PNG timeline fields will be aligned to the oldest available date from ${inspection.sourceLabel}."
                        ToolPreviewStatus.NO_CHANGE ->
                            "PNG timeline fields already match the oldest available date."
                        ToolPreviewStatus.UNSUPPORTED -> "This file cannot be updated."
                        ToolPreviewStatus.ERROR -> "Unable to build a change plan."
                    },
                    comparisonValues = inspection.comparisonValues,
                )
            }
        } catch (error: IOException) {
            ToolPreviewRow(
                target = target,
                currentValue = null,
                lastModifiedValue = lastModifiedValue,
                proposedValue = null,
                status = ToolPreviewStatus.ERROR,
                message = error.message ?: "Failed to inspect PNG metadata.",
            )
        }
    }

    private fun inspectPngTimeline(target: MediaTarget): PngTimelineInspection {
        val imageBytes = openInputStream(target.uri)?.use { it.readBytes() }
            ?: throw IOException("The selected PNG could not be opened.")
        val pngMetadata = extractPngEmbeddedMetadata(target, imageBytes)
        val exif = runCatching { ExifInterface(ByteArrayInputStream(imageBytes)) }.getOrNull()
        val fieldValues = listOf(
            pngMetadata?.xmpValue("exif:DateTimeOriginal")?.let(::normalizeMetadataDate),
            pngMetadata?.xmpValue("xmp:CreateDate")?.let(::normalizeMetadataDate),
            pngMetadata?.textValue("Creation Time")?.let(::normalizeMetadataDate),
        )
        val datedValues = listOfNotNull(
            fieldValues.getOrNull(0)?.let { PngDateCandidate(it, "XMP exif:DateTimeOriginal") },
            fieldValues.getOrNull(1)?.let { PngDateCandidate(it, "XMP xmp:CreateDate") },
            fieldValues.getOrNull(2)?.let { PngDateCandidate(it, "PNG text Creation Time") },
            pngMetadata?.xmpValue("photoshop:DateCreated")
                ?.let(::normalizeMetadataDate)
                ?.let { PngDateCandidate(it, "XMP photoshop:DateCreated") },
            exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?.let(::normalizeMetadataDate)
                ?.let { PngDateCandidate(it, "EXIF DateTimeOriginal") },
            exif?.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                ?.let(::normalizeMetadataDate)
                ?.let { PngDateCandidate(it, "EXIF DateTimeDigitized") },
            target.lastModified
                ?.let(ExifDateTimeFormatter::formatEpochMillis)
                ?.let { PngDateCandidate(it, "file last modified time") },
        )
        val earliestCandidate = datedValues.minByOrNull { candidate ->
            parseFlexibleMetadataDateTime(candidate.value) ?: LocalDateTime.MAX
        }
        val existingValues = fieldValues.filterNotNull()
        val allFieldsPresent = fieldValues.all { !it.isNullOrBlank() }
        val sourceValue = earliestCandidate?.value
        val sourceLabel = earliestCandidate?.label ?: "available metadata"
        val isSyncedToSource = proposedMatches(fieldValues, sourceValue)
        val currentDisplayValue = when {
            existingValues.isEmpty() -> null
            existingValues.distinct().size == 1 -> existingValues.first()
            else -> "Mixed values"
        }
        return PngTimelineInspection(
            sourceValue = sourceValue,
            sourceLabel = sourceLabel,
            currentDisplayValue = currentDisplayValue,
            isSyncedToSource = isSyncedToSource && allFieldsPresent,
            comparisonValues = datedValues.map { it.label to it.value },
        )
    }

    private fun readCurrentPngTimelineValue(target: MediaTarget): String? {
        return runCatching { inspectPngTimeline(target).currentDisplayValue }.getOrNull()
    }

    private fun proposedMatches(currentValues: List<String?>, proposedValue: String?): Boolean {
        if (proposedValue.isNullOrBlank()) return false
        return currentValues.all { it == proposedValue }
    }

    private fun writePngTimelineFields(
        target: MediaTarget,
        proposedValue: String,
        preserveLastModified: Boolean,
    ): WriteResult {
        val xmpValue = toXmpDateTime(proposedValue)
            ?: return WriteResult(false, "The chosen PNG timestamp could not be converted to XMP format.")
        return try {
            val originalLastModified = target.lastModified
            val imageBytes = openInputStream(target.uri)?.use { it.readBytes() }
                ?: return WriteResult(false, "The selected PNG could not be opened.")
            val pngMetadata = extractPngEmbeddedMetadata(target, imageBytes)
            val updatedBytes = updatePngTimelineMetadataBytes(
                imageBytes = imageBytes,
                existingXmpXml = pngMetadata?.xmpXml,
                xmpDateTimeOriginal = xmpValue,
                xmpCreateDate = xmpValue,
                creationTime = proposedValue,
            )
            writeBytes(target, updatedBytes)
            val restoreMessage = if (preserveLastModified) {
                restoreLastModified(target, originalLastModified)
            } else {
                null
            }
            WriteResult(
                success = true,
                message = buildWriteSuccessMessage("PNG metadata saved.", restoreMessage),
                updatedLastModified = buildSingleTarget(context, target.uri).lastModified,
                lastModifiedPreserved = if (preserveLastModified && originalLastModified != null) {
                    restoreMessage == null
                } else {
                    null
                },
            )
        } catch (error: IOException) {
            WriteResult(false, error.message ?: "Saving PNG metadata failed.")
        } catch (error: SecurityException) {
            WriteResult(false, "The selected PNG could not be updated.")
        }
    }

    private fun writeBytes(target: MediaTarget, updatedBytes: ByteArray) {
        if (target.uri.scheme == ContentResolver.SCHEME_FILE) {
            FileOutputStream(File(requireFilePath(target.uri))).use { output ->
                output.write(updatedBytes)
            }
            return
        }
        resolver.openOutputStream(target.uri, "wt")?.use { output ->
            output.write(updatedBytes)
        } ?: throw IOException("The selected PNG could not be opened for writing.")
    }

    private fun openInputStream(uri: Uri) = when (uri.scheme) {
        ContentResolver.SCHEME_FILE -> FileInputStream(File(requireFilePath(uri)))
        else -> resolver.openInputStream(uri)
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
            lastModifiedValue = writeResult.updatedLastModified?.let(ExifDateTimeFormatter::formatEpochMillis) ?: lastModifiedValue,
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
    uri.toDirectFileOrNull()?.let { file ->
        return buildFileTarget(file)
    }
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

private fun buildTreeTarget(file: File): MediaTarget {
    return buildFileTarget(file)
}

private fun buildFileTarget(file: File): MediaTarget {
    return buildTarget(
        uri = Uri.fromFile(file),
        displayName = file.name,
        mimeType = guessMimeType(file.name),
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
    val resolvedMimeType = mimeType ?: guessMimeType(displayName)
    val mediaKind = detectMediaKind(resolvedMimeType, displayName)
    val extension = displayName.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.US)
    return MediaTarget(
        uri = uri,
        displayName = displayName,
        mimeType = resolvedMimeType,
        mediaKind = mediaKind,
        lastModified = lastModified,
        sizeBytes = sizeBytes,
        canWrite = canWrite,
        isWriteSupportedImage = mediaKind == MediaKind.IMAGE &&
            (resolvedMimeType in writableMimeTypes || extension in writableExtensions),
        isWriteSupportedVideo = mediaKind == MediaKind.VIDEO &&
            (resolvedMimeType in writableVideoMimeTypes || extension in writableVideoExtensions),
    )
}

private fun detectMediaKind(mimeType: String?, displayName: String): MediaKind {
    val normalizedMime = mimeType.orEmpty().lowercase(Locale.US)
    if (normalizedMime.startsWith("image/")) return MediaKind.IMAGE
    if (normalizedMime.startsWith("video/")) return MediaKind.VIDEO
    val extension = displayName.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.US)
    return when (extension) {
        "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "dng", "avif" -> MediaKind.IMAGE
        "mp4", "mov", "mkv", "webm", "avi", "3gp" -> MediaKind.VIDEO
        else -> MediaKind.OTHER
    }
}

private fun Uri.toDirectFileOrNull(): File? {
    if (scheme != ContentResolver.SCHEME_FILE) return null
    val path = path ?: return null
    return File(path)
}

private fun requireFilePath(uri: Uri): String {
    return uri.path ?: throw IOException("The selected file path is unavailable.")
}

private fun guessMimeType(displayName: String): String? =
    URLConnection.guessContentTypeFromName(displayName)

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

private fun isPngTarget(target: MediaTarget): Boolean {
    return target.mimeType.equals("image/png", ignoreCase = true) ||
        target.displayName.substringAfterLast('.', "").equals("png", ignoreCase = true)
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

private fun readImageDimensions(imageBytes: ByteArray): String? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, options)
    val width = options.outWidth.takeIf { it > 0 }
    val height = options.outHeight.takeIf { it > 0 }
    return if (width != null && height != null) "${width} x ${height}" else null
}

private fun extractXmpDateCreated(target: MediaTarget, imageBytes: ByteArray): String? {
    val rawValue = extractPngEmbeddedMetadata(target, imageBytes)
        ?.xmpValue("photoshop:DateCreated")
        ?: return null
    return normalizeMetadataDate(rawValue) ?: rawValue
}

private fun isPng(target: MediaTarget, imageBytes: ByteArray): Boolean {
    if (target.mimeType.equals("image/png", ignoreCase = true)) return true
    val signature = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
    return imageBytes.size >= signature.size && imageBytes.copyOfRange(0, signature.size).contentEquals(signature)
}

private fun extractPngEmbeddedMetadata(target: MediaTarget, imageBytes: ByteArray): PngEmbeddedMetadata? {
    if (!isPng(target, imageBytes)) return null
    val xmpFields = linkedMapOf<String, String>()
    val textFields = linkedMapOf<String, String>()
    var xmpXml: String? = null
    var offset = 8
    while (offset + 8 <= imageBytes.size) {
        val chunkLength = readIntBigEndian(imageBytes, offset)
        val chunkStart = offset + 8
        val chunkEnd = chunkStart + chunkLength
        if (chunkLength < 0 || chunkEnd + 4 > imageBytes.size) return null
        val chunkType = imageBytes.copyOfRange(offset + 4, offset + 8).toString(Charsets.US_ASCII)
        when (chunkType) {
            "iTXt" -> {
                parsePngInternationalTextChunk(imageBytes.copyOfRange(chunkStart, chunkEnd))?.let { chunk ->
                    if (chunk.keyword == "XML:com.adobe.xmp") {
                        if (xmpXml == null) xmpXml = chunk.text
                        parseSimpleXmpFields(chunk.text).forEach { (key, value) ->
                            xmpFields.putIfAbsent(key, value)
                        }
                    } else {
                        textFields.putIfAbsent(chunk.keyword, chunk.text)
                    }
                }
            }
            "tEXt" -> {
                parsePngTextChunk(imageBytes.copyOfRange(chunkStart, chunkEnd))?.let { chunk ->
                    textFields.putIfAbsent(chunk.keyword, chunk.text)
                }
            }
            "zTXt" -> {
                parsePngCompressedTextChunk(imageBytes.copyOfRange(chunkStart, chunkEnd))?.let { chunk ->
                    textFields.putIfAbsent(chunk.keyword, chunk.text)
                }
            }
        }
        if (chunkType == "IEND") break
        offset = chunkEnd + 4
    }
    if (xmpFields.isEmpty() && textFields.isEmpty()) return null
    return PngEmbeddedMetadata(
        xmpFields = xmpFields.entries.map { it.toPair() },
        textFields = textFields.entries.map { it.toPair() },
        xmpXml = xmpXml,
    )
}

private fun parsePngInternationalTextChunk(chunkData: ByteArray): PngTextChunk? {
    var cursor = 0
    val keywordEnd = findByte(chunkData, 0.toByte(), cursor)
    if (keywordEnd == -1) return null
    val keyword = chunkData.copyOfRange(cursor, keywordEnd).toString(Charsets.UTF_8)
    cursor = keywordEnd + 1
    if (cursor + 2 > chunkData.size) return null
    val compressed = chunkData[cursor].toInt() == 1
    cursor += 2
    val languageEnd = findByte(chunkData, 0.toByte(), cursor)
    if (languageEnd == -1) return null
    cursor = languageEnd + 1
    val translatedKeywordEnd = findByte(chunkData, 0.toByte(), cursor)
    if (translatedKeywordEnd == -1) return null
    cursor = translatedKeywordEnd + 1
    val textBytes = chunkData.copyOfRange(cursor, chunkData.size)
    val text = if (compressed) {
        InflaterInputStream(ByteArrayInputStream(textBytes)).use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
    } else {
        textBytes.toString(Charsets.UTF_8)
    }
    return PngTextChunk(keyword = keyword, text = text.trim())
}

private fun parsePngTextChunk(chunkData: ByteArray): PngTextChunk? {
    val keywordEnd = findByte(chunkData, 0.toByte(), 0)
    if (keywordEnd == -1) return null
    val keyword = chunkData.copyOfRange(0, keywordEnd).toString(Charsets.ISO_8859_1)
    val text = chunkData.copyOfRange(keywordEnd + 1, chunkData.size).toString(Charsets.ISO_8859_1).trim()
    if (keyword.isBlank() || text.isBlank()) return null
    return PngTextChunk(keyword = keyword, text = text)
}

private fun parsePngCompressedTextChunk(chunkData: ByteArray): PngTextChunk? {
    val keywordEnd = findByte(chunkData, 0.toByte(), 0)
    if (keywordEnd == -1 || keywordEnd + 2 > chunkData.size) return null
    val keyword = chunkData.copyOfRange(0, keywordEnd).toString(Charsets.ISO_8859_1)
    val compressionMethod = chunkData[keywordEnd + 1].toInt()
    if (compressionMethod != 0) return null
    val compressedText = chunkData.copyOfRange(keywordEnd + 2, chunkData.size)
    val text = InflaterInputStream(ByteArrayInputStream(compressedText)).use { input ->
        input.readBytes().toString(Charsets.ISO_8859_1)
    }.trim()
    if (keyword.isBlank() || text.isBlank()) return null
    return PngTextChunk(keyword = keyword, text = text)
}

private fun parseSimpleXmpFields(xmpXml: String): List<Pair<String, String>> {
    val fields = linkedMapOf<String, String>()
    Regex("<([A-Za-z0-9]+:[A-Za-z0-9]+)>([^<]+)</\\1>")
        .findAll(xmpXml)
        .forEach { match ->
            val key = match.groupValues[1].trim()
            val value = match.groupValues[2].trim()
            if (key.isNotBlank() && value.isNotBlank()) {
                fields.putIfAbsent(key, value)
            }
        }
    return fields.entries.map { it.toPair() }
}

private fun buildPngXmpEntries(pngMetadata: PngEmbeddedMetadata?, editable: Boolean): List<MetadataEntry> {
    if (pngMetadata == null) return emptyList()
    return pngMetadata.xmpFields.map { (key, value) ->
        MetadataEntry(
            "xmp:$key",
            "XMP $key",
            value,
            editable && key in setOf("exif:DateTimeOriginal", "xmp:CreateDate"),
            MetadataGroup.XMP,
        )
    }
}

private fun buildPngTextEntries(pngMetadata: PngEmbeddedMetadata?, editable: Boolean): List<MetadataEntry> {
    if (pngMetadata == null) return emptyList()
    return pngMetadata.textFields.map { (key, value) ->
        MetadataEntry(
            "pngText:$key",
            "PNG text $key",
            value,
            editable && key == "Creation Time",
            MetadataGroup.PNG_TEXT,
        )
    }
}

private data class PngTextChunk(
    val keyword: String,
    val text: String,
)

private data class PngEmbeddedMetadata(
    val xmpFields: List<Pair<String, String>>,
    val textFields: List<Pair<String, String>>,
    val xmpXml: String?,
) {
    fun xmpValue(key: String): String? = xmpFields.firstOrNull { it.first == key }?.second

    fun textValue(key: String): String? = textFields.firstOrNull { it.first == key }?.second
}

private data class PngChunk(
    val type: String,
    val data: ByteArray,
)

private data class PngTimelineInspection(
    val sourceValue: String?,
    val sourceLabel: String,
    val currentDisplayValue: String?,
    val isSyncedToSource: Boolean,
    val comparisonValues: List<Pair<String, String>>,
)

private data class PngDateCandidate(
    val value: String,
    val label: String,
)

private fun updatePngTimelineMetadataBytes(
    imageBytes: ByteArray,
    existingXmpXml: String?,
    xmpDateTimeOriginal: String?,
    xmpCreateDate: String?,
    creationTime: String?,
): ByteArray {
    if (xmpDateTimeOriginal == null && xmpCreateDate == null && creationTime == null) {
        return imageBytes
    }
    val chunks = parsePngChunks(imageBytes).toMutableList()
    val xmpChunk = if (xmpDateTimeOriginal != null || xmpCreateDate != null) {
        val updatedXmpXml = buildUpdatedXmpXml(existingXmpXml, xmpDateTimeOriginal, xmpCreateDate)
        PngChunk(
            type = "iTXt",
            data = buildPngInternationalTextChunkData("XML:com.adobe.xmp", updatedXmpXml),
        )
    } else {
        null
    }
    val creationTimeChunk = creationTime?.let {
        PngChunk(
            type = "tEXt",
            data = buildPngTextChunkData("Creation Time", it),
        )
    }

    val updatedChunks = mutableListOf<PngChunk>()
    var hasInsertedBeforeIdat = false
    var xmpHandled = xmpChunk == null
    var creationTimeHandled = creationTimeChunk == null

    chunks.forEach { chunk ->
        when (chunk.type) {
            "iTXt" -> {
                val parsed = parsePngInternationalTextChunk(chunk.data)
                if (parsed?.keyword == "XML:com.adobe.xmp") {
                    if (xmpChunk == null) {
                        updatedChunks += chunk
                    } else if (!xmpHandled) {
                        updatedChunks += xmpChunk
                        xmpHandled = true
                    }
                } else {
                    updatedChunks += chunk
                }
            }
            "tEXt" -> {
                val parsed = parsePngTextChunk(chunk.data)
                if (parsed?.keyword == "Creation Time") {
                    if (creationTimeChunk == null) {
                        updatedChunks += chunk
                    } else if (!creationTimeHandled) {
                        updatedChunks += creationTimeChunk
                        creationTimeHandled = true
                    }
                } else {
                    updatedChunks += chunk
                }
            }
            "zTXt" -> {
                val parsed = parsePngCompressedTextChunk(chunk.data)
                if (parsed?.keyword == "Creation Time") {
                    if (creationTimeChunk == null) {
                        updatedChunks += chunk
                    } else if (!creationTimeHandled) {
                        updatedChunks += creationTimeChunk
                        creationTimeHandled = true
                    }
                } else {
                    updatedChunks += chunk
                }
            }
            "IDAT" -> {
                if (!hasInsertedBeforeIdat) {
                    if (!xmpHandled && xmpChunk != null) {
                        updatedChunks += xmpChunk
                        xmpHandled = true
                    }
                    if (!creationTimeHandled && creationTimeChunk != null) {
                        updatedChunks += creationTimeChunk
                        creationTimeHandled = true
                    }
                    hasInsertedBeforeIdat = true
                }
                updatedChunks += chunk
            }
            else -> updatedChunks += chunk
        }
    }

    if (!xmpHandled || !creationTimeHandled) {
        val iendIndex = updatedChunks.indexOfFirst { it.type == "IEND" }
            .takeIf { it >= 0 }
            ?: updatedChunks.size
        val missingChunks = buildList {
            if (!xmpHandled && xmpChunk != null) add(xmpChunk)
            if (!creationTimeHandled && creationTimeChunk != null) add(creationTimeChunk)
        }
        updatedChunks.addAll(iendIndex, missingChunks)
    }

    return buildPngImageBytes(updatedChunks)
}

private fun parsePngChunks(imageBytes: ByteArray): List<PngChunk> {
    if (imageBytes.size < pngSignature.size || !imageBytes.copyOfRange(0, pngSignature.size).contentEquals(pngSignature)) {
        throw IOException("The selected file is not a valid PNG.")
    }
    val chunks = mutableListOf<PngChunk>()
    var offset = pngSignature.size
    while (offset + 8 <= imageBytes.size) {
        val chunkLength = readIntBigEndian(imageBytes, offset)
        val chunkStart = offset + 8
        val chunkEnd = chunkStart + chunkLength
        if (chunkLength < 0 || chunkEnd + 4 > imageBytes.size) {
            throw IOException("The PNG metadata structure is invalid.")
        }
        val chunkType = imageBytes.copyOfRange(offset + 4, offset + 8).toString(Charsets.US_ASCII)
        chunks += PngChunk(chunkType, imageBytes.copyOfRange(chunkStart, chunkEnd))
        offset = chunkEnd + 4
        if (chunkType == "IEND") break
    }
    return chunks
}

private fun buildPngImageBytes(chunks: List<PngChunk>): ByteArray {
    val output = ByteArrayOutputStream()
    output.write(pngSignature)
    chunks.forEach { chunk ->
        output.writeIntBigEndian(chunk.data.size)
        val typeBytes = chunk.type.toByteArray(Charsets.US_ASCII)
        output.write(typeBytes)
        output.write(chunk.data)
        val crc32 = CRC32().apply {
            update(typeBytes)
            update(chunk.data)
        }
        output.writeIntBigEndian(crc32.value.toInt())
    }
    return output.toByteArray()
}

private fun buildPngInternationalTextChunkData(keyword: String, text: String): ByteArray {
    val output = ByteArrayOutputStream()
    output.write(keyword.toByteArray(Charsets.UTF_8))
    output.write(0)
    output.write(0)
    output.write(0)
    output.write(0)
    output.write(0)
    output.write(text.toByteArray(Charsets.UTF_8))
    return output.toByteArray()
}

private fun buildPngTextChunkData(keyword: String, text: String): ByteArray {
    val output = ByteArrayOutputStream()
    output.write(keyword.toByteArray(Charsets.ISO_8859_1))
    output.write(0)
    output.write(text.toByteArray(Charsets.ISO_8859_1))
    return output.toByteArray()
}

private fun ByteArrayOutputStream.writeIntBigEndian(value: Int) {
    write((value ushr 24) and 0xFF)
    write((value ushr 16) and 0xFF)
    write((value ushr 8) and 0xFF)
    write(value and 0xFF)
}

private fun buildUpdatedXmpXml(
    existingXml: String?,
    xmpDateTimeOriginal: String?,
    xmpCreateDate: String?,
): String {
    var xml = existingXml?.takeIf { it.contains("<rdf:RDF") } ?: buildMinimalXmpXml()
    if (xmpDateTimeOriginal != null) {
        xml = upsertXmpField(
            xml = xml,
            namespacePrefix = "exif",
            namespaceUri = "http://ns.adobe.com/exif/1.0/",
            qualifiedName = "exif:DateTimeOriginal",
            value = xmpDateTimeOriginal,
        )
    }
    if (xmpCreateDate != null) {
        xml = upsertXmpField(
            xml = xml,
            namespacePrefix = "xmp",
            namespaceUri = "http://ns.adobe.com/xap/1.0/",
            qualifiedName = "xmp:CreateDate",
            value = xmpCreateDate,
        )
    }
    return xml
}

private fun buildMinimalXmpXml(): String {
    return """
        <?xpacket begin='' id='W5M0MpCehiHzreSzNTczkc9d'?>
        <x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="EXIF Editor">
           <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
           </rdf:RDF>
        </x:xmpmeta>
        <?xpacket end='w'?>
    """.trimIndent()
}

private fun upsertXmpField(
    xml: String,
    namespacePrefix: String,
    namespaceUri: String,
    qualifiedName: String,
    value: String,
): String {
    val escapedValue = escapeXml(value)
    val fieldPattern = Regex("<$qualifiedName>.*?</$qualifiedName>", setOf(RegexOption.DOT_MATCHES_ALL))
    if (fieldPattern.containsMatchIn(xml)) {
        return xml.replaceFirst(fieldPattern, "<$qualifiedName>$escapedValue</$qualifiedName>")
    }

    val escapedNamespace = Regex.escape(namespaceUri)
    val descriptionPattern = Regex("<rdf:Description([^>]*\\bxmlns:$namespacePrefix=\"$escapedNamespace\"[^>]*)>", setOf(RegexOption.DOT_MATCHES_ALL))
    descriptionPattern.find(xml)?.let { match ->
        val insertion = "${match.value}<$qualifiedName>$escapedValue</$qualifiedName>"
        return xml.replaceRange(match.range, insertion)
    }

    val newDescription =
        """<rdf:Description xmlns:$namespacePrefix="$namespaceUri"><$qualifiedName>$escapedValue</$qualifiedName></rdf:Description>"""
    val rdfCloseTag = "</rdf:RDF>"
    val insertionIndex = xml.indexOf(rdfCloseTag)
    return if (insertionIndex >= 0) {
        xml.substring(0, insertionIndex) + newDescription + xml.substring(insertionIndex)
    } else {
        buildMinimalXmpXml().replace(rdfCloseTag, "$newDescription$rdfCloseTag")
    }
}

private fun escapeXml(value: String): String {
    return buildString(value.length) {
        value.forEach { character ->
            append(
                when (character) {
                    '&' -> "&amp;"
                    '<' -> "&lt;"
                    '>' -> "&gt;"
                    '"' -> "&quot;"
                    '\'' -> "&apos;"
                    else -> character
                },
            )
        }
    }
}

private fun normalizeMetadataDate(value: String): String? {
    return try {
        parseFlexibleMetadataDateTime(value)?.let(ExifDateTimeFormatter::format)
    } catch (_: DateTimeParseException) {
        null
    }
}

private fun parseFlexibleMetadataDateTime(value: String): LocalDateTime? {
    ExifDateTimeFormatter.parseOrNull(value)?.let { return it }
    return try {
        OffsetDateTime.parse(value).toLocalDateTime()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(value)
        } catch (_: DateTimeParseException) {
            try {
                LocalDate.parse(value).atStartOfDay()
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }
}

private fun toXmpDateTime(value: String): String? {
    return parseFlexibleMetadataDateTime(value)
        ?.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
}

private fun readIntBigEndian(bytes: ByteArray, offset: Int): Int {
    return ((bytes[offset].toInt() and 0xFF) shl 24) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
        (bytes[offset + 3].toInt() and 0xFF)
}

private fun findByte(bytes: ByteArray, target: Byte, startOffset: Int): Int {
    for (index in startOffset until bytes.size) {
        if (bytes[index] == target) return index
    }
    return -1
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
