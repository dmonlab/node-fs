package com.dmonlab.lattice.data

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object FileFormats {
    private val sizeFormat = DecimalFormat("0.#", DecimalFormatSymbols(Locale.US))
    private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", Locale.US)
    private val shortDateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    private val units = arrayOf("B", "KB", "MB", "GB", "TB")

    fun formatSize(bytes: Long): String {
        if (bytes < 0L) return "—"
        if (bytes < 1024L) return "$bytes B"
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024.0 && unit < units.lastIndex) {
            value /= 1024.0
            unit++
        }
        return "${sizeFormat.format(value)} ${units[unit]}"
    }

    fun formatDate(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (epochMillis <= 0L) return "Unknown"
        return dateFormat.format(Instant.ofEpochMilli(epochMillis).atZone(zoneId))
    }

    fun formatShortDate(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (epochMillis <= 0L) return "Unknown"
        return shortDateFormat.format(Instant.ofEpochMilli(epochMillis).atZone(zoneId))
    }

    fun humanName(path: String): String {
        val trimmed = path.trimEnd('/')
        if (trimmed.isEmpty()) return "/"
        return trimmed.substringAfterLast('/').ifEmpty { trimmed }
    }
}
