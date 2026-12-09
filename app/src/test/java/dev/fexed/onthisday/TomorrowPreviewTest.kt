package dev.fexed.onthisday

import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TomorrowPreviewTest {
    private val today = LocalDate.of(2026, 12, 9)
    private val first = WikiEvent("First event", 1900)
    private val second = WikiEvent("Second event", 2000)
    private val lastTime = LocalTime.of(19, 0)
    private val evening = today.atTime(20, 0)

    @Test fun selectedEventRemainsStableAcrossReopeningAndReordering() = runBlocking {
        var savedId: String? = null
        val selector: suspend (LocalDate, List<WikiEvent>) -> PreviewSelection = { _, events ->
            val selection = choosePreviewEvent(events, savedId, Random(5))
            if (selection is PreviewSelection.Selected) {
                savedId = previewEventId(selection.event)
            }
            selection
        }
        val firstPreview = loadTomorrowPreview(
            today, lastTime, { listOf(first, second) }, selector, { evening }
        )
        val reopenedPreview = loadTomorrowPreview(
            today, lastTime, { listOf(second, first) }, selector, { evening }
        )
        assertTrue(firstPreview is TomorrowPreview.Available)
        assertEquals(firstPreview, reopenedPreview)
    }

    @Test fun missingSavedEventDoesNotSelectAnother() = runBlocking {
        val result = loadTomorrowPreview(
            today,
            lastTime,
            { listOf(second) },
            { _, events -> choosePreviewEvent(events, previewEventId(first)) },
            { evening }
        )
        assertEquals(TomorrowPreview.SelectedEventUnavailable, result)
    }

    @Test fun savedIdentityIsUsedOnlyForTheDayItWasSelected() {
        val savedId = previewEventId(first)
        assertEquals(savedId, savedPreviewId(today, today.toString(), savedId))
        assertNull(savedPreviewId(today.plusDays(1), today.toString(), savedId))
    }

    @Test fun dateUsesCalendarTomorrowAcrossYearAndLeapDay() = runBlocking {
        val dates = listOf(
            LocalDate.of(2026, 12, 31) to LocalDate.of(2027, 1, 1),
            LocalDate.of(2028, 2, 28) to LocalDate.of(2028, 2, 29),
            LocalDate.of(2028, 2, 29) to LocalDate.of(2028, 3, 1)
        )
        dates.forEach { (current, expected) ->
            var requested: LocalDate? = null
            val result = loadTomorrowPreview(
                current,
                lastTime,
                { requested = it; listOf(first) },
                { _, _ -> PreviewSelection.Selected(first) },
                { current.atTime(20, 0) }
            )
            assertEquals(expected, requested)
            assertEquals(TomorrowPreview.Available(expected, first), result)
        }
    }

    @Test fun emptyAndFailedFeedsAreExplicit() = runBlocking {
        val select: suspend (LocalDate, List<WikiEvent>) -> PreviewSelection = { _, _ ->
            throw AssertionError("Selection should not be called")
        }
        assertEquals(
            TomorrowPreview.Empty,
            loadTomorrowPreview(today, lastTime, { emptyList() }, select, { evening })
        )
        assertEquals(
            TomorrowPreview.Unavailable,
            loadTomorrowPreview(today, lastTime, { throw IOException() }, select, { evening })
        )
    }

    @Test fun cancellationPropagates() = runBlocking {
        try {
            loadTomorrowPreview(
                today,
                lastTime,
                { throw CancellationException() },
                { _, _ -> PreviewSelection.Selected(first) },
                { evening }
            )
            throw AssertionError("Expected cancellation")
        } catch (_: CancellationException) {
            // Cancellation is not shown as a network error.
        }
    }

    @Test fun obsoleteFetchDoesNotSelectOrExposeAnEvent() = runBlocking {
        var current = evening
        var selected = false
        val result = loadTomorrowPreview(
            today,
            lastTime,
            { current = evening.plusDays(1); listOf(first) },
            { _, _ -> selected = true; PreviewSelection.Selected(first) },
            { current }
        )
        assertEquals(TomorrowPreview.Stale, result)
        assertEquals(false, selected)
    }

    @Test fun obsoleteSelectionIsNotExposed() = runBlocking {
        var current = evening
        val result = loadTomorrowPreview(
            today,
            lastTime,
            { listOf(first) },
            { _, _ -> current = evening.plusDays(1); PreviewSelection.Selected(first) },
            { current }
        )
        assertEquals(TomorrowPreview.Stale, result)
    }

    @Test fun fallbackLinkUsesTomorrow() {
        val date = today.plusDays(1)
        assertEquals(
            "https://en.wikipedia.org/wiki/December_10",
            EventPicker.urlFor(date, first)
        )
    }

    @Test fun previewUnlocksAtTheLatestConfiguredTimeAndLocksAtMidnight() {
        val latest = listOf(LocalTime.of(22, 30), LocalTime.of(9, 0), lastTime).maxOrNull()
        assertEquals(false, isPreviewAvailable(today.atTime(22, 29, 59), latest))
        assertEquals(true, isPreviewAvailable(today.atTime(22, 30), latest))
        assertEquals(true, isPreviewAvailable(today.atTime(23, 59, 59), latest))
        assertEquals(false, isPreviewAvailable(today.plusDays(1).atStartOfDay(), latest))
        assertEquals(false, isPreviewAvailable(evening, null))
    }

    @Test fun laterSettingsImmediatelyLockThePreview() {
        assertEquals(true, isPreviewAvailable(evening, lastTime))
        assertEquals(false, isPreviewAvailable(evening, LocalTime.of(21, 0)))
    }

    @Test fun lockedPreviewDoesNotFetchOrSelect() = runBlocking {
        var called = false
        val fetch: suspend (LocalDate) -> List<WikiEvent> = {
            called = true
            listOf(first)
        }
        val select: suspend (LocalDate, List<WikiEvent>) -> PreviewSelection = { _, _ ->
            called = true
            PreviewSelection.Selected(first)
        }
        assertEquals(
            TomorrowPreview.Locked,
            loadTomorrowPreview(today, lastTime, fetch, select, { today.atTime(18, 59) })
        )
        assertEquals(
            TomorrowPreview.Locked,
            loadTomorrowPreview(today, null, fetch, select, { evening })
        )
        assertEquals(false, called)
    }

    @Test fun clockMovingBeforeUnlockDoesNotExposeFetchedEvent() = runBlocking {
        var current = evening
        var selected = false
        val result = loadTomorrowPreview(
            today,
            lastTime,
            { current = today.atTime(18, 0); listOf(first) },
            { _, _ -> selected = true; PreviewSelection.Selected(first) },
            { current }
        )
        assertEquals(TomorrowPreview.Locked, result)
        assertEquals(false, selected)
    }

    @Test fun fetchIsAllowedExactlyAtLastNotificationTime() = runBlocking {
        val result = loadTomorrowPreview(
            today,
            lastTime,
            { listOf(first) },
            { _, _ -> PreviewSelection.Selected(first) },
            { today.atTime(lastTime) }
        )
        assertEquals(TomorrowPreview.Available(today.plusDays(1), first), result)
    }

    @Test fun clockMovingBeforeUnlockDuringSelectionDoesNotRevealEvent() = runBlocking {
        var current = evening
        val result = loadTomorrowPreview(
            today,
            lastTime,
            { listOf(first) },
            { _, _ -> current = today.atTime(18, 0); PreviewSelection.Selected(first) },
            { current }
        )
        assertEquals(TomorrowPreview.Locked, result)
    }

    @Test fun clockChecksAtUnlockAndMidnight() {
        val zone = ZoneId.of("Europe/Rome")
        assertEquals(1_000L, previewClockDelay(today.atTime(18, 59, 59).atZone(zone), lastTime))
        assertEquals(1_000L, previewClockDelay(today.atTime(23, 59, 59).atZone(zone), lastTime))
    }
}
