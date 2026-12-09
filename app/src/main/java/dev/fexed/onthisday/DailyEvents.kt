package dev.fexed.onthisday

import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

sealed interface DailyEvents {
    data object Loading : DailyEvents
    data class Available(val date: LocalDate, val events: List<WikiEvent>) : DailyEvents
    data object Unavailable : DailyEvents
}

@OptIn(ExperimentalCoroutinesApi::class)
fun dailyEvents(
    dates: Flow<LocalDate>,
    fetchEvents: suspend (LocalDate) -> List<WikiEvent>,
    currentDate: () -> LocalDate = LocalDate::now
): Flow<DailyEvents> = dates.distinctUntilChanged().transformLatest { date ->
    emit(DailyEvents.Loading)
    val result = try {
        DailyEvents.Available(date, fetchEvents(date).sortedByDescending { it.year })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        DailyEvents.Unavailable
    }
    if (date == currentDate()) emit(result)
}
