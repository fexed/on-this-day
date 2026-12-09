package dev.fexed.onthisday

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.random.Random

object EventPicker {
    fun imageCandidates(event: WikiEvent): List<String> = event.pages.mapNotNull {
        if (it.thumbnail?.source != null) it.contentUrls?.desktop?.page?.takeIf(String::isNotBlank)
        else null
    }.distinct()

    fun eventId(date: LocalDate, event: WikiEvent): String =
        "${date.monthValue}-${date.dayOfMonth}-${event.year}-${event.text.hashCode()}"

    /** Event article if available, otherwise the Wikipedia page of the date (e.g. December_9). */
    fun urlFor(date: LocalDate, event: WikiEvent): String = event.pages.firstNotNullOfOrNull {
        it.contentUrls?.desktop?.page?.takeIf(String::isNotBlank)
    }
        ?: datePageUrl(date)

    fun datePageUrl(date: LocalDate): String {
        val month = date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        return "https://en.wikipedia.org/wiki/${month}_${date.dayOfMonth}"
    }

    /** Random event not yet sent; falls back to any event once all have been sent. */
    fun pick(
        date: LocalDate,
        events: List<WikiEvent>,
        sentIds: Set<String>,
        now: Long,
        random: Random = Random.Default
    ): HistoryItem? {
        val candidates = events.filter { eventId(date, it) !in sentIds }.ifEmpty { events }
        val event = candidates.randomOrNull(random) ?: return null
        return HistoryItem(
            id = eventId(date, event),
            year = event.year,
            text = event.text,
            url = urlFor(date, event),
            sentAt = now,
            articleUrls = imageCandidates(event)
        )
    }
}
