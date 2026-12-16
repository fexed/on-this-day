package dev.fexed.onthisday

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

internal enum class RelativeEventDate { TODAY, YESTERDAY, TOMORROW, OTHER }

internal fun relativeEventDate(date: LocalDate, today: LocalDate): RelativeEventDate = when (date) {
    today -> RelativeEventDate.TODAY
    today.minusDays(1) -> RelativeEventDate.YESTERDAY
    today.plusDays(1) -> RelativeEventDate.TOMORROW
    else -> RelativeEventDate.OTHER
}

internal fun eventMonthDay(id: String): MonthDay? {
    val parts = id.split('-', limit = 3)
    val month = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val day = parts.getOrNull(1)?.toIntOrNull() ?: return null
    return try {
        MonthDay.of(month, day)
    } catch (_: DateTimeException) {
        null
    }
}

internal fun historyEventDate(item: HistoryItem, zone: ZoneId): LocalDate {
    val sentDate = Instant.ofEpochMilli(item.sentAt).atZone(zone).toLocalDate()
    val monthDay = eventMonthDay(item.id) ?: return sentDate
    return (sentDate.year - 1..sentDate.year + 1)
        .filter(monthDay::isValidYear)
        .map(monthDay::atYear)
        .minByOrNull { abs(ChronoUnit.DAYS.between(sentDate, it)) } ?: sentDate
}

internal fun formattedEventDate(date: LocalDate, year: Int, locale: Locale): String =
    "${date.format(DateTimeFormatter.ofPattern("dd MMM", locale))} $year"
