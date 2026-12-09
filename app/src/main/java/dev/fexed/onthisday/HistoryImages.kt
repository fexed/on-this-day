package dev.fexed.onthisday

import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class HistoryImageBackfill(
    private val fetch: suspend (Int, Int) -> List<WikiEvent>,
    private val today: () -> LocalDate = LocalDate::now
) {
    private val lock = Mutex()
    private val cachedEvents = object : LinkedHashMap<Pair<Int, Int>, List<WikiEvent>>(12, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, List<WikiEvent>>) = size > 12
    }

    suspend fun candidates(item: HistoryItem, daily: DailyEvents): List<String> {
        val original = (listOf(item.url) + item.articleUrls).distinct()
        if (item.articleUrls.isNotEmpty()) return original
        val date = eventMonthDay(item.id)?.atYear(2000) ?: return original
        val currentDate = today()
        val events = when {
            daily is DailyEvents.Available &&
                daily.date.monthValue == date.monthValue && daily.date.dayOfMonth == date.dayOfMonth -> daily.events
            currentDate.monthValue == date.monthValue && currentDate.dayOfMonth == date.dayOfMonth -> return original
            else -> lock.withLock {
                val key = date.monthValue to date.dayOfMonth
                cachedEvents[key] ?: fetch(key.first, key.second).also { cachedEvents[key] = it }
            }
        }
        val event = events.firstOrNull {
            it.year == item.year && it.text == item.text && EventPicker.eventId(date, it) == item.id
        } ?: return original
        return (original + EventPicker.imageCandidates(event)).distinct()
    }
}

internal object HistoryImages {
    val backfill = HistoryImageBackfill(EventImages::fetchHistoryEvents)
}
