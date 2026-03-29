package io.github.yeqk.exifeditor

import io.github.yeqk.exifeditor.domain.model.DateSyncPlanner
import io.github.yeqk.exifeditor.domain.model.EditableMetadataDraft
import io.github.yeqk.exifeditor.domain.model.ExifDateTimeFormatter
import io.github.yeqk.exifeditor.domain.model.MediaKind
import io.github.yeqk.exifeditor.domain.model.ToolPreviewStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class MetadataLogicTest {
    @Test
    fun exifFormatterProducesExpectedShape() {
        val formatted = ExifDateTimeFormatter.formatEpochMillis(
            epochMillis = 0L,
            zoneId = ZoneId.of("UTC"),
        )

        assertEquals("1970:01:01 00:00:00", formatted)
    }

    @Test
    fun draftValidationRejectsInvalidExifDates() {
        val invalidDraft = EditableMetadataDraft(
            dateTimeOriginal = "2026-03-29 12:00:00",
        )
        val validDraft = EditableMetadataDraft(
            dateTimeOriginal = "2026:03:29 12:00:00",
        )

        assertFalse(invalidDraft.isValid())
        assertTrue(validDraft.isValid())
    }

    @Test
    fun dateSyncPlannerMarksUnsupportedTargets() {
        val status = DateSyncPlanner.classify(
            mediaKind = MediaKind.VIDEO,
            canWrite = true,
            isWriteSupportedImage = false,
            currentValue = null,
            proposedValue = "2026:03:29 12:00:00",
        )

        assertEquals(ToolPreviewStatus.UNSUPPORTED, status)
    }

    @Test
    fun dateSyncPlannerMarksNoChangeWhenDatesMatch() {
        val status = DateSyncPlanner.classify(
            mediaKind = MediaKind.IMAGE,
            canWrite = true,
            isWriteSupportedImage = true,
            currentValue = "2026:03:29 12:00:00",
            proposedValue = "2026:03:29 12:00:00",
        )

        assertEquals(ToolPreviewStatus.NO_CHANGE, status)
    }

    @Test
    fun dateSyncPlannerMarksWillChangeWhenDatesDiffer() {
        val status = DateSyncPlanner.classify(
            mediaKind = MediaKind.IMAGE,
            canWrite = true,
            isWriteSupportedImage = true,
            currentValue = "2025:01:01 00:00:00",
            proposedValue = "2026:03:29 12:00:00",
        )

        assertEquals(ToolPreviewStatus.WILL_CHANGE, status)
    }
}
