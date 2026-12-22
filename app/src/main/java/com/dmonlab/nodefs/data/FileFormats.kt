package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.TimestampFormat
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

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60L * MINUTE_MS
    private const val DAY_MS = 24L * HOUR_MS
    private const val WEEK_MS = 7L * DAY_MS
    private const val MONTH_MS = 30L * DAY_MS
    private const val YEAR_MS = 365L * DAY_MS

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

    fun formatRelativeTime(epochMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        if (epochMillis <= 0L) return "Unknown"
        val delta = nowMillis - epochMillis
        val future = delta < 0L
        val elapsed = if (future) -delta else delta
        if (elapsed < MINUTE_MS) return if (future) "In a moment" else "Just now"
        val (value, unit) = when {
            elapsed < HOUR_MS -> (elapsed / MINUTE_MS) to "min"
            elapsed < DAY_MS -> (elapsed / HOUR_MS) to "hr"
            elapsed < WEEK_MS -> (elapsed / DAY_MS) to "day"
            elapsed < MONTH_MS -> (elapsed / WEEK_MS) to "week"
            elapsed < YEAR_MS -> (elapsed / MONTH_MS) to "month"
            else -> (elapsed / YEAR_MS) to "year"
        }
        val span = if (unit == "min") "$value min" else "$value $unit${if (value == 1L) "" else "s"}"
        return if (future) "In $span" else "$span ago"
    }

    fun formatTimestamp(
        epochMillis: Long,
        format: TimestampFormat,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = when (format) {
        TimestampFormat.EXACT_TIME -> formatDate(epochMillis, zoneId)
        TimestampFormat.RELATIVE -> formatRelativeTime(epochMillis, nowMillis)
        TimestampFormat.DATE_ONLY -> formatShortDate(epochMillis, zoneId)
    }

    fun humanName(path: String): String {
        val trimmed = path.trimEnd('/')
        if (trimmed.isEmpty()) return "/"
        return trimmed.substringAfterLast('/').ifEmpty { trimmed }
    }
}
