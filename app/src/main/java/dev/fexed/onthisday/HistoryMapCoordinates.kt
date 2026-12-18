package dev.fexed.onthisday

import android.util.Log
import java.io.IOException
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

internal data class RelatedLocation(val title: String, val latitude: Double, val longitude: Double)

internal data class MapEvent(
    val key: String,
    val year: Int,
    val text: String,
    val eventUrl: String,
    val titles: List<String>,
    val date: LocalDate,
    val dated: Boolean = true
)

internal data class LocatedEvent(val event: MapEvent, val location: RelatedLocation)

internal data class CoordinateResult(
    val events: List<LocatedEvent>,
    val unresolvedCount: Int,
    val incomplete: Boolean,
    val failed: Boolean
)

internal class HistoryMapCoordinates(
    private val request: suspend (String) -> String = ::fetchCoordinates,
    private val now: () -> Long = System::currentTimeMillis
) {
    private data class CacheEntry(val value: RelatedLocation?, val timestamp: Long)
    private val cache = LinkedHashMap<String, CacheEntry>()

    suspend fun resolve(events: List<MapEvent>): CoordinateResult {
        val titles = events.flatMap { it.titles.take(MAX_TITLES_PER_EVENT) }.distinct()
        val selected = titles.take(MAX_TITLES)
        val missing = selected.filter { title ->
            cache[title]?.let { now() - it.timestamp < CACHE_MILLIS } != true
        }
        var failed = false
        for (batch in missing.chunked(BATCH_SIZE)) {
            try {
                val found = query(batch)
                batch.forEach { cache[it] = CacheEntry(found[it], now()) }
                while (cache.size > MAX_CACHE) cache.remove(cache.keys.first())
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Log.w("HistoryMap", "Unable to load related coordinates", e)
                failed = true
            } catch (e: IllegalArgumentException) {
                Log.w("HistoryMap", "Invalid coordinate response", e)
                failed = true
            }
        }
        val selectedSet = selected.toSet()
        val located = events.mapNotNull { event ->
            event.titles.take(MAX_TITLES_PER_EVENT).firstNotNullOfOrNull { title ->
                if (title !in selectedSet) null else cache[title]?.value
            }?.let { LocatedEvent(event, it) }
        }
        return CoordinateResult(
            events = located,
            unresolvedCount = events.size - located.size,
            incomplete = titles.size > selected.size || events.any { it.titles.size > MAX_TITLES_PER_EVENT },
            failed = failed
        )
    }

    private suspend fun query(titles: List<String>): Map<String, RelatedLocation> {
        val encoded = URLEncoder.encode(titles.joinToString("|"), "UTF-8")
        val url = "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
            "&prop=coordinates&coprop=globe&colimit=max&redirects=1&titles=$encoded"
        val aliases = mutableMapOf<String, String>()
        val locations = mutableMapOf<String, RelatedLocation>()
        var continuation: JsonObject? = null
        var requests = 0
        do {
            if (++requests > 8) throw IOException("Wikipedia continuation limit exceeded")
            val nextUrl = url.toHttpUrl().newBuilder().apply {
                continuation?.forEach { (key, value) ->
                    val token = (value as? JsonPrimitive)?.contentOrNull
                        ?: throw IOException("Invalid Wikipedia continuation")
                    addQueryParameter(key, token)
                }
            }.build().toString()
            val root = Json.parseToJsonElement(request(nextUrl)) as? JsonObject
                ?: throw IOException("Invalid Wikipedia response")
            if (root["error"] != null) throw IOException("Wikipedia returned an error")
            val query = root["query"] as? JsonObject ?: throw IOException("Missing Wikipedia query")
            for (key in listOf("normalized", "redirects")) {
                (query[key] as? JsonArray).orEmpty().forEach { value ->
                    val item = value as? JsonObject ?: return@forEach
                    val from = item.string("from")?.replace('_', ' ') ?: return@forEach
                    val to = item.string("to")?.replace('_', ' ') ?: return@forEach
                    aliases[from] = to
                }
            }
            (query["pages"] as? JsonArray ?: throw IOException("Missing Wikipedia pages")).forEach { value ->
                val page = value as? JsonObject ?: return@forEach
                val title = page.string("title") ?: return@forEach
                val coordinates = (page["coordinates"] as? JsonArray)?.firstOrNull() as? JsonObject
                    ?: return@forEach
                val globe = coordinates.string("globe")
                val latitude = coordinates.string("lat")?.toDoubleOrNull() ?: return@forEach
                val longitude = coordinates.string("lon")?.toDoubleOrNull() ?: return@forEach
                if (globe == "earth" && latitude in -90.0..90.0 && longitude in -180.0..180.0) {
                    locations[title] = RelatedLocation(title, latitude, longitude)
                }
            }
            continuation = root["continue"] as? JsonObject
        } while (continuation != null)
        return titles.mapNotNull { title ->
            var canonical = title.replace('_', ' ')
            val seen = mutableSetOf<String>()
            while (seen.add(canonical) && aliases[canonical] != null) canonical = aliases.getValue(canonical)
            locations[canonical]?.let { title to it }
        }.toMap()
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    companion object {
        val shared by lazy { HistoryMapCoordinates() }
        private val http = WikimediaHttp(OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build())
        private suspend fun fetchCoordinates(url: String): String =
            http.request(url, 512 * 1024).toString(Charsets.UTF_8)
        private const val BATCH_SIZE = 30
        private const val MAX_TITLES = 600
        private const val MAX_TITLES_PER_EVENT = 8
        private const val MAX_CACHE = 1200
        private val CACHE_MILLIS = TimeUnit.HOURS.toMillis(12)
    }
}
