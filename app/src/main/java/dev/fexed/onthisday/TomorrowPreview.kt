package dev.fexed.onthisday

import java.security.MessageDigest
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.random.Random
import kotlinx.coroutines.CancellationException

sealed interface TomorrowPreview {
    data object Loading : TomorrowPreview
    data object Empty : TomorrowPreview
    data object Unavailable : TomorrowPreview
    data object SelectedEventUnavailable : TomorrowPreview
    data object Locked : TomorrowPreview
    data object Stale : TomorrowPreview
    data class Available(val date: LocalDate, val event: WikiEvent) : TomorrowPreview
}

fun isPreviewAvailable(now: LocalDateTime, lastNotificationTime: LocalTime?): Boolean =
    lastNotificationTime != null && !now.toLocalTime().isBefore(lastNotificationTime)

fun previewClockDelay(now: ZonedDateTime, lastNotificationTime: LocalTime?): Long {
    val nextDay = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
    val nextUnlock = lastNotificationTime
        ?.takeIf { now.toLocalTime().isBefore(it) }
        ?.let { now.toLocalDate().atTime(it).atZone(now.zone) }
    val nextCheck = if (nextUnlock != null && nextUnlock.isBefore(nextDay)) nextUnlock else nextDay
    return Duration.between(now, nextCheck).toMillis().coerceIn(1, 30_000)
}

sealed interface PreviewSelection {
    data class Selected(val event: WikiEvent) : PreviewSelection
    data object Missing : PreviewSelection
    data object Stale : PreviewSelection
}

fun previewEventId(event: WikiEvent): String {
    val bytes = "${event.year}\u0000${event.text}".toByteArray(Charsets.UTF_8)
    return MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

fun savedPreviewId(today: LocalDate, savedDate: String?, savedId: String?): String? =
    if (savedDate == today.toString()) {
        checkNotNull(savedId) { "Missing saved preview identity" }
    } else {
        null
    }

fun choosePreviewEvent(
    events: List<WikiEvent>,
    selectedId: String?,
    random: Random = Random.Default
): PreviewSelection {
    require(events.isNotEmpty())
    val event = if (selectedId == null) {
        events.random(random)
    } else {
        events.firstOrNull { previewEventId(it) == selectedId }
    }
    return event?.let { PreviewSelection.Selected(it) } ?: PreviewSelection.Missing
}

suspend fun loadTomorrowPreview(
    today: LocalDate,
    lastNotificationTime: LocalTime?,
    fetchEvents: suspend (LocalDate) -> List<WikiEvent>,
    selectEvent: suspend (LocalDate, List<WikiEvent>) -> PreviewSelection,
    currentDateTime: () -> LocalDateTime = LocalDateTime::now
): TomorrowPreview {
    fun blocked(): TomorrowPreview? {
        val now = currentDateTime()
        return when {
            now.toLocalDate() != today -> TomorrowPreview.Stale
            !isPreviewAvailable(now, lastNotificationTime) -> TomorrowPreview.Locked
            else -> null
        }
    }
    blocked()?.let { return it }
    return try {
        val tomorrow = today.plusDays(1)
        val events = fetchEvents(tomorrow)
        blocked()?.let { return it }
        if (events.isEmpty()) return TomorrowPreview.Empty
        val selection = selectEvent(today, events)
        blocked()?.let { return it }
        when (selection) {
            is PreviewSelection.Selected -> TomorrowPreview.Available(tomorrow, selection.event)
            PreviewSelection.Missing -> TomorrowPreview.SelectedEventUnavailable
            PreviewSelection.Stale -> TomorrowPreview.Stale
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        blocked() ?: TomorrowPreview.Unavailable
    }
}
