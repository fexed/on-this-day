package dev.fexed.onthisday

import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryMapCoordinatesTest {
    private fun event(key: String, year: Int, text: String, url: String, titles: List<String>) =
        MapEvent(key, year, text, url, titles, LocalDate.of(2026, 1, 1))

    @Test
    fun `uses first related earth location and caches missing results`() = runBlocking {
        var calls = 0
        val resolver = HistoryMapCoordinates(request = {
            calls++
            """{"query":{"normalized":[{"from":"london","to":"London"}],"pages":[
              {"title":"London","coordinates":[{"lat":51.5,"lon":-0.1,"globe":"earth"}]},
              {"title":"Mars","coordinates":[{"lat":1,"lon":2,"globe":"mars"}]}]}}"""
        })
        val events = listOf(
            event("a", 1, "Event", "url", listOf("Mars", "london")),
            event("b", 2, "Other", "url", listOf("Mars"))
        )
        val result = resolver.resolve(events)
        assertEquals("London", result.events.single().location.title)
        assertEquals(1, result.unresolvedCount)
        assertFalse(result.failed)
        resolver.resolve(events)
        assertEquals(1, calls)
    }

    @Test
    fun `reports lookup failure and allows retry`() = runBlocking {
        var calls = 0
        val resolver = HistoryMapCoordinates(request = {
            calls++
            if (calls == 1) throw IOException("offline")
            """{"query":{"pages":[{"title":"Paris","coordinates":[{"lat":48.8,"lon":2.3,"globe":"earth"}]}]}}"""
        })
        val events = listOf(event("a", 1, "Event", "url", listOf("Paris")))
        assertTrue(resolver.resolve(events).failed)
        assertEquals("Paris", resolver.resolve(events).events.single().location.title)
    }

    @Test
    fun `follows continuation and redirects while rejecting invalid coordinates`() = runBlocking {
        var calls = 0
        val resolver = HistoryMapCoordinates(request = { url ->
            calls++
            if (calls == 1) {
                """{"continue":{"continue":"||","cocontinue":"next"},
                    "query":{"redirects":[{"from":"Old name","to":"New name"}],
                    "pages":[{"title":"Bad","coordinates":[{"lat":91,"lon":3}]}]}}"""
            } else {
                assertTrue(url.contains("cocontinue=next"))
                """{"query":{"pages":[{"title":"New name",
                    "coordinates":[{"lat":12,"lon":13,"globe":"earth"}]}]}}"""
            }
        })
        val events = listOf(event("a", 1, "Event", "url", listOf("Bad", "Old_name")))
        val result = resolver.resolve(events)
        assertEquals(2, calls)
        assertEquals("New name", result.events.single().location.title)
        assertFalse(result.failed)
    }

    @Test
    fun `batches distinct titles and reports the lookup limit`() = runBlocking {
        val requests = mutableListOf<String>()
        val resolver = HistoryMapCoordinates(request = { url ->
            requests.add(url)
            """{"query":{"pages":[]}}"""
        })
        val events = (0 until 610).map { index ->
            event(index.toString(), 1, "Event", "url", listOf("Title$index", "Title$index"))
        }
        val result = resolver.resolve(events)
        assertEquals(20, requests.size)
        assertTrue(result.incomplete)
        assertEquals(610, result.unresolvedCount)
        resolver.resolve(events)
        assertEquals(20, requests.size)
    }

    @Test
    fun `propagates cancellation without caching failed requests`() = runBlocking {
        var calls = 0
        val resolver = HistoryMapCoordinates(request = {
            calls++
            if (calls == 1) throw CancellationException("cancelled")
            """{"query":{"pages":[]}}"""
        })
        val events = listOf(event("a", 1, "Event", "url", listOf("Paris")))
        var cancelled = false
        try {
            resolver.resolve(events)
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        resolver.resolve(events)
        assertEquals(2, calls)
    }

    @Test
    fun `keeps successful batches when another fails and retries the failed batch`() = runBlocking {
        var calls = 0
        val resolver = HistoryMapCoordinates(request = {
            calls++
            when (calls) {
                1 -> """{"query":{"pages":[{"title":"Title0","coordinates":[{"lat":1,"lon":2,"globe":"earth"}]}]}}"""
                2 -> throw IOException("offline")
                else -> """{"query":{"pages":[{"title":"Title30","coordinates":[{"lat":3,"lon":4,"globe":"earth"}]}]}}"""
            }
        })
        val events = (0..30).map { index ->
            event(index.toString(), 1, "Event", "url", listOf("Title$index"))
        }
        val partial = resolver.resolve(events)
        assertTrue(partial.failed)
        assertEquals(listOf("Title0"), partial.events.map { it.location.title })
        val retried = resolver.resolve(events)
        assertFalse(retried.failed)
        assertEquals(listOf("Title0", "Title30"), retried.events.map { it.location.title })
        assertEquals(3, calls)
    }

    @Test
    fun `reports failure when continuation exceeds request limit`() = runBlocking {
        var calls = 0
        val resolver = HistoryMapCoordinates(request = {
            calls++
            """{"continue":{"continue":"||","cocontinue":"next"},"query":{"pages":[]}}"""
        })
        val result = resolver.resolve(listOf(event("a", 1, "Event", "url", listOf("Paris"))))
        assertTrue(result.failed)
        assertEquals(8, calls)
    }
}
