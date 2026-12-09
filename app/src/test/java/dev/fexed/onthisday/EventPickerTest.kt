package dev.fexed.onthisday

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EventPickerTest {
    private val date = LocalDate.of(2026, 12, 9)
    private val withPage = WikiEvent(
        "A",
        1900,
        listOf(WikiPage(ContentUrls(PageUrl("https://en.wikipedia.org/wiki/A"))))
    )
    private val noPage = WikiEvent("B", 1800)

    @Test fun urlUsesEventPageWhenAvailable() {
        assertEquals("https://en.wikipedia.org/wiki/A", EventPicker.urlFor(date, withPage))
    }

    @Test fun urlFallsBackToDatePage() {
        assertEquals("https://en.wikipedia.org/wiki/December_9", EventPicker.urlFor(date, noPage))
    }

    @Test fun skipsAlreadySentEvents() {
        val sent = setOf(EventPicker.eventId(date, withPage))
        repeat(20) {
            val item = EventPicker.pick(date, listOf(withPage, noPage), sent, 0L, Random(it))
            assertEquals(1800, item?.year)
        }
    }

    @Test fun reusesEventsWhenAllSent() {
        val sent = setOf(EventPicker.eventId(date, noPage))
        assertEquals(1800, EventPicker.pick(date, listOf(noPage), sent, 0L)?.year)
    }

    @Test fun emptyFeedGivesNull() {
        assertNull(EventPicker.pick(date, emptyList(), emptySet(), 0L))
    }

    @Test fun schedulerDelayRollsToNextDay() {
        val now = LocalDateTime.of(2026, 12, 9, 10, 0)
        assertEquals(Duration.ofHours(4), Scheduler.delayUntil(LocalTime.of(14, 0), now))
        assertEquals(Duration.ofHours(23), Scheduler.delayUntil(LocalTime.of(9, 0), now))
    }

    @Test fun schedulerDelayIncludesConfiguredMinutes() {
        val now = LocalDateTime.of(2026, 12, 9, 14, 29)
        assertEquals(Duration.ofMinutes(1), Scheduler.delayUntil(LocalTime.of(14, 30), now))
    }

    @Test fun schedulerDelayAtScheduledTimeRollsToNextDay() {
        val now = LocalDateTime.of(2026, 12, 9, 14, 30)
        assertEquals(Duration.ofHours(24), Scheduler.delayUntil(LocalTime.of(14, 30), now))
    }
}
