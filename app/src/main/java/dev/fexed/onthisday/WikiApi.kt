package dev.fexed.onthisday

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

object WikiApi {
    const val USER_AGENT = "OnThisDayAndroid/0.1 (https://github.com/fexed/on-this-day)"
    private val json = Json { ignoreUnknownKeys = true }

    internal fun decodeEvents(body: String): List<WikiEvent> = json.decodeFromString<FeedResponse>(body).events

    suspend fun fetchEvents(month: Int, day: Int): List<WikiEvent> = withContext(Dispatchers.IO) {
        val url = URL(
            "https://api.wikimedia.org/feed/v1/wikipedia/en/onthisday/events/%02d/%02d".format(
                month,
                day
            )
        )
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            check(conn.responseCode == 200) { "Wikipedia API returned ${conn.responseCode}" }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            decodeEvents(body)
        } finally {
            conn.disconnect()
        }
    }
}
