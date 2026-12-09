package dev.fexed.onthisday

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private val Context.previewDataStore by preferencesDataStore(name = "tomorrow_preview")

class PreviewSelectionStore(private val context: Context) {
    private val dateKey = stringPreferencesKey("selection_date")
    private val eventKey = stringPreferencesKey("event_id")

    suspend fun select(
        today: LocalDate,
        events: List<WikiEvent>,
        lastNotificationTime: LocalTime?
    ): PreviewSelection {
        var result: PreviewSelection = PreviewSelection.Stale
        context.previewDataStore.edit { preferences ->
            val now = LocalDateTime.now()
            if (now.toLocalDate() == today && isPreviewAvailable(now, lastNotificationTime)) {
                val savedId = savedPreviewId(today, preferences[dateKey], preferences[eventKey])
                val selection = choosePreviewEvent(events, savedId)
                result = selection
                if (savedId == null && selection is PreviewSelection.Selected) {
                    preferences[dateKey] = today.toString()
                    preferences[eventKey] = previewEventId(selection.event)
                }
            }
        }
        return result
    }
}
