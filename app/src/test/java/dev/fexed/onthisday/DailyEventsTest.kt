package dev.fexed.onthisday

import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyEventsTest {
    private val date = LocalDate.of(2026, 12, 9)

    @Test fun ordersAllApiEventsByDescendingYear() = runBlocking {
        val events = listOf(
            WikiEvent("First", 1900),
            WikiEvent("Older", -44),
            WikiEvent("Newest", 2000),
            WikiEvent("Same year", 1900)
        )
        val result = dailyEvents(flowOf(date), { events }, { date }).toList()
        assertEquals(
            listOf(
                DailyEvents.Loading,
                DailyEvents.Available(date, listOf(events[2], events[0], events[3], events[1]))
            ),
            result
        )
    }

    @Test fun emptyResponseIsZero() = runBlocking {
        val result = dailyEvents(flowOf(date), { emptyList() }, { date }).toList()
        assertEquals(listOf(DailyEvents.Loading, DailyEvents.Available(date, emptyList())), result)
    }

    @Test fun failureIsUnavailable() = runBlocking {
        val result = dailyEvents(flowOf(date), { throw IOException() }, { date }).toList()
        assertEquals(listOf(DailyEvents.Loading, DailyEvents.Unavailable), result)
    }

    @Test fun cancellationIsNotReportedAsFailure() = runBlocking {
        val result =
            dailyEvents(flowOf(date), { throw CancellationException() }, { date }).toList()
        assertEquals(listOf(DailyEvents.Loading), result)
    }

    @Test fun oldDateResponseIsNotPublished() = runBlocking {
        val result = dailyEvents(
            flowOf(date),
            { listOf(WikiEvent("Old", 1900)) },
            { date.plusDays(1) }
        ).toList()
        assertEquals(listOf(DailyEvents.Loading), result)
    }

    @Test fun dayChangeCancelsOldFetchAndLoadsNewDate() = runBlocking {
        withTimeout(5_000) {
            val dates = MutableSharedFlow<LocalDate>()
            val firstFetchStarted = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            var currentDate = date
            val results = async {
                dailyEvents(dates, { requestedDate ->
                    if (requestedDate == date) {
                        try {
                            firstFetchStarted.complete(Unit)
                            CompletableDeferred<Unit>().await()
                            emptyList()
                        } finally {
                            cancelled.complete(Unit)
                        }
                    } else {
                        listOf(WikiEvent("New", 2000))
                    }
                }, { currentDate }).take(3).toList()
            }
            dates.subscriptionCount.first { it > 0 }
            dates.emit(date)
            firstFetchStarted.await()
            currentDate = date.plusDays(1)
            dates.emit(currentDate)
            assertEquals(
                listOf(
                    DailyEvents.Loading,
                    DailyEvents.Loading,
                    DailyEvents.Available(currentDate, listOf(WikiEvent("New", 2000)))
                ),
                results.await()
            )
            assertTrue(cancelled.isCompleted)
        }
    }
}
