package dev.fexed.onthisday

import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

sealed interface DailyEventCount {
    data object Loading : DailyEventCount
    data class Available(val count: Int) : DailyEventCount
    data object Unavailable : DailyEventCount
}

@OptIn(ExperimentalCoroutinesApi::class)
fun dailyEventCounts(
    dates: Flow<LocalDate>,
    fetchEvents: suspend (LocalDate) -> List<WikiEvent>,
    currentDate: () -> LocalDate = LocalDate::now
): Flow<DailyEventCount> = dates.distinctUntilChanged().transformLatest { date ->
    emit(DailyEventCount.Loading)
    val result = try {
        DailyEventCount.Available(fetchEvents(date).size)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        DailyEventCount.Unavailable
    }
    if (date == currentDate()) emit(result)
}
