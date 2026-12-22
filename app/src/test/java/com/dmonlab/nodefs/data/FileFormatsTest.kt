package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.TimestampFormat
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class FileFormatsTest {
    private val utc = ZoneId.of("UTC")
    private val fixedEpoch = Instant.parse("2026-12-21T14:05:00Z").toEpochMilli()
    private val now = Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()

    @Test
    fun exactAndDateOnlyFormats() {
        assertEquals("Dec 21, 2026 · 14:05", FileFormats.formatDate(fixedEpoch, utc))
        assertEquals("Dec 21, 2026", FileFormats.formatShortDate(fixedEpoch, utc))
        assertEquals("Unknown", FileFormats.formatDate(0L, utc))
        assertEquals("Unknown", FileFormats.formatShortDate(0L, utc))
    }

    @Test
    fun relativeTimeUsesCompactAgoAndFutureLabels() {
        assertEquals("Just now", FileFormats.formatRelativeTime(now - 30_000L, now))
        assertEquals("In a moment", FileFormats.formatRelativeTime(now + 30_000L, now))
        assertEquals("1 min ago", FileFormats.formatRelativeTime(now - 60_000L, now))
        assertEquals("5 min ago", FileFormats.formatRelativeTime(now - 5 * 60_000L, now))
        assertEquals("1 hr ago", FileFormats.formatRelativeTime(now - 60 * 60_000L, now))
        assertEquals("2 hrs ago", FileFormats.formatRelativeTime(now - 2 * 60 * 60_000L, now))
        assertEquals("1 day ago", FileFormats.formatRelativeTime(now - 24 * 60 * 60_000L, now))
        assertEquals("2 days ago", FileFormats.formatRelativeTime(now - 2 * 24 * 60 * 60_000L, now))
        assertEquals("1 week ago", FileFormats.formatRelativeTime(now - 7 * 24 * 60 * 60_000L, now))
        assertEquals("2 weeks ago", FileFormats.formatRelativeTime(now - 14 * 24 * 60 * 60_000L, now))
        assertEquals("1 month ago", FileFormats.formatRelativeTime(now - 30 * 24 * 60 * 60_000L, now))
        assertEquals("2 months ago", FileFormats.formatRelativeTime(now - 60 * 24 * 60 * 60_000L, now))
        assertEquals("1 year ago", FileFormats.formatRelativeTime(now - 365 * 24 * 60 * 60_000L, now))
        assertEquals("2 years ago", FileFormats.formatRelativeTime(now - 730 * 24 * 60 * 60_000L, now))
        assertEquals("In 2 hrs", FileFormats.formatRelativeTime(now + 2 * 60 * 60_000L, now))
        assertEquals("Unknown", FileFormats.formatRelativeTime(0L, now))
    }

    @Test
    fun formatTimestampDispatchesByStyle() {
        assertEquals("Dec 21, 2026 · 14:05", FileFormats.formatTimestamp(fixedEpoch, TimestampFormat.EXACT_TIME, now, utc))
        assertEquals("Dec 21, 2026", FileFormats.formatTimestamp(fixedEpoch, TimestampFormat.DATE_ONLY, now, utc))
        assertEquals("21 hrs ago", FileFormats.formatTimestamp(fixedEpoch, TimestampFormat.RELATIVE, now, utc))
        assertEquals("Unknown", FileFormats.formatTimestamp(0L, TimestampFormat.RELATIVE, now, utc))
    }
}
