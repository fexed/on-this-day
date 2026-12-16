package dev.fexed.onthisday

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class EventDatesTest {
    private val today = LocalDate.of(2026, 12, 9)
    private val zone = ZoneId.of("UTC")

    @Test fun labelsUseCalendarDaysAcrossYearBoundaries() {
        val newYear = LocalDate.of(2027, 1, 1)
        assertEquals(RelativeEventDate.TODAY, relativeEventDate(today, today))
        assertEquals(RelativeEventDate.YESTERDAY, relativeEventDate(newYear.minusDays(1), newYear))
        assertEquals(RelativeEventDate.TOMORROW, relativeEventDate(newYear, newYear.minusDays(1)))
        assertEquals(RelativeEventDate.OTHER, relativeEventDate(today.minusDays(2), today))
        assertEquals(RelativeEventDate.OTHER, relativeEventDate(today.plusDays(2), today))
    }

    @Test fun historyUsesEventDateAcrossMidnightAndNewYear() {
        val sent = LocalDate.of(2027, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026, 12, 31), historyEventDate(item("12-31-1935-42", sent), zone))
        assertEquals(LocalDate.of(2027, 1, 2), historyEventDate(item("1-2-1935-42", sent), zone))
    }

    @Test fun historyHandlesLeapDaysAndInvalidIds() {
        val sent = LocalDate.of(2024, 3, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2024, 2, 29), historyEventDate(item("2-29-1935-42", sent), zone))
        assertEquals(LocalDate.of(2024, 3, 1), historyEventDate(item("2-30-1935-42", sent), zone))
        assertEquals(LocalDate.of(2024, 3, 1), historyEventDate(item("legacy", sent), zone))
    }

    @Test fun historyRetainsEventDateWhenTimeZoneChanges() {
        val sent = LocalDate.of(2027, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val earlierZone = ZoneId.of("America/Los_Angeles")
        assertEquals(LocalDate.of(2027, 1, 1), historyEventDate(item("1-1-1935-42", sent), earlierZone))
    }

    @Test fun mapDateUsesFeedDayAndHistoricalYear() {
        assertEquals("29 Feb 1900", formattedEventDate(LocalDate.of(2024, 2, 29), 1900, Locale.UK))
        assertEquals("31 Dec -44", formattedEventDate(LocalDate.of(2026, 12, 31), -44, Locale.UK))
    }

    private fun item(id: String, sentAt: Long) =
        HistoryItem(id = id, year = 1935, text = "event", url = "", sentAt = sentAt)
}
