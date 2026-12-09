package dev.fexed.onthisday

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "history")

class HistoryStore(private val context: Context) {
    private val key = stringPreferencesKey("items")
    private val serializer = ListSerializer(HistoryItem.serializer())

    /** Newest first. */
    val items: Flow<List<HistoryItem>> = context.dataStore.data.map { decode(it[key]) }

    suspend fun current(): List<HistoryItem> = items.first()

    suspend fun add(item: HistoryItem) {
        context.dataStore.edit { prefs ->
            val updated = (listOf(item) + decode(prefs[key])).take(MAX_ITEMS)
            prefs[key] = Json.encodeToString(serializer, updated)
        }
    }

    private fun decode(raw: String?): List<HistoryItem> =
        raw?.let { runCatching { Json.decodeFromString(serializer, it) }.getOrNull() }
            ?: emptyList()

    companion object {
        const val MAX_ITEMS = 200
    }
}
