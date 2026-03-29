package io.github.yeqk.exifeditor.domain.model

import java.time.Instant
import java.time.LocalDateTime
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

    fun format(localDateTime: LocalDateTime): String = exifFormatter.format(localDateTime)

    fun normalize(value: String): String = value.trim()

    fun parseOrNull(value: String): LocalDateTime? {
        val normalized = normalize(value)
        if (normalized.isBlank()) return null
        return try {
            LocalDateTime.parse(normalized, exifFormatter)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun isValid(value: String): Boolean {
        return parseOrNull(value) != null
    }
}
