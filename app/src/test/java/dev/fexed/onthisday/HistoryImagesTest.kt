package dev.fexed.onthisday

import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryImagesTest {
    private val date = LocalDate.of(2026, 12, 9)
    private val firstUrl = "https://en.wikipedia.org/wiki/First"
    private val otherUrl = "https://en.wikipedia.org/wiki/Other"
    private val event = WikiEvent(
        "An event", 1935,
        listOf(
            WikiPage(ContentUrls(PageUrl(firstUrl)), thumbnail = WikiThumbnail("first")),
            WikiPage(ContentUrls(PageUrl(otherUrl)), thumbnail = WikiThumbnail("other"))
        )
    )
    private val item = HistoryItem(EventPicker.eventId(date, event), event.year, event.text, firstUrl, 1)

    @Test fun legacyHistoryUsesOnlyMatchingLiveEventAndKeepsOriginalLinkFirst() = runBlocking {
        val backfill = HistoryImageBackfill({ _, _ -> error("already have today's feed") }, { date })
        assertEquals(
            listOf(firstUrl, otherUrl),
            backfill.candidates(item, DailyEvents.Available(date, listOf(event)))
        )
        val differentText = event.copy(text = "Another event")
        assertEquals(
            listOf(firstUrl),
            backfill.candidates(item, DailyEvents.Available(date, listOf(differentText)))
        )
        assertEquals(listOf(firstUrl), backfill.candidates(item, DailyEvents.Loading))
    }

    @Test fun oldDatesAreFetchedOnceAndMissingMatchesFallBackToOriginalArticle() = runBlocking {
        var fetches = 0
        val backfill = HistoryImageBackfill({ month, day ->
            fetches++
            assertEquals(12, month)
            assertEquals(9, day)
            listOf(event)
        }, { LocalDate.of(2026, 12, 10) })
        assertEquals(listOf(firstUrl, otherUrl), backfill.candidates(item, DailyEvents.Unavailable))
        assertEquals(listOf(firstUrl, otherUrl), backfill.candidates(item, DailyEvents.Unavailable))
        assertEquals(1, fetches)
        assertEquals(listOf(firstUrl), backfill.candidates(item.copy(id = "invalid"), DailyEvents.Unavailable))
    }

    @Test fun savedCandidatesDoNotRequireFeedLookup() = runBlocking {
        val backfill = HistoryImageBackfill({ _, _ -> error("unexpected fetch") }, { date })
        assertEquals(
            listOf(firstUrl, otherUrl),
            backfill.candidates(item.copy(articleUrls = listOf(otherUrl)), DailyEvents.Loading)
        )
    }
}
