package io.github.yeqk.exifeditor.domain.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

object ExifDateTimeFormatter {
    private val exifFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US)

    fun formatEpochMillis(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        return exifFormatter.format(Instant.ofEpochMilli(epochMillis).atZone(zoneId))
    }

    fun normalize(value: String): String = value.trim()

    fun isValid(value: String): Boolean {
        return try {
            exifFormatter.parse(normalize(value))
            true
        } catch (_: DateTimeParseException) {
            false
        }
    }
}

