package dev.fexed.onthisday

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalTime

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

internal data class AppSettings(
    val times: List<LocalTime>,
    val tutorialVersion: Int,
    val tutorialPermissionPending: Boolean
)

class NotificationSettingsStore(private val context: Context) {
    private val timesKey = stringPreferencesKey("notification_times")

    internal val settings: Flow<AppSettings> = context.settingsDataStore.data.map { preferences ->
        AppSettings(
            times = preferences[timesKey]?.let(::decode) ?: Scheduler.DEFAULT_TIMES,
            tutorialVersion = readTutorialVersion(preferences),
            tutorialPermissionPending = tutorialPermissionPending(preferences)
        )
    }

    val times: Flow<List<LocalTime>> = settings.map { it.times }

    suspend fun completeTutorial() {
        context.settingsDataStore.edit { preferences ->
            markTutorialComplete(preferences)
        }
    }

    suspend fun consumeTutorialPermissionRequest() {
        context.settingsDataStore.edit(::clearTutorialPermissionPending)
    }

    suspend fun setTimes(times: List<LocalTime>) {
        require(times.size <= Scheduler.MAX_TIMES)
        require(times == times.distinct().sorted())
        context.settingsDataStore.edit { preferences ->
            preferences[timesKey] = times.joinToString(",")
        }
    }

    private fun decode(value: String): List<LocalTime> =
        value.split(",")
            .mapNotNull { runCatching { LocalTime.parse(it) }.getOrNull() }
            .distinct()
            .sorted()
            .take(Scheduler.MAX_TIMES)
}
