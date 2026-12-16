package dev.fexed.onthisday

import java.io.IOException
import java.time.Instant
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TileCachePolicyTest {
    private val now = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli()

    private fun response(vararg headers: Pair<String, String>): Response {
        val builder = Response.Builder().request(Request.Builder().url("https://tile.openstreetmap.org/0/0/0.png").build())
            .protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body("tile".toResponseBody("image/png".toMediaType()))
        headers.forEach { (name, value) -> builder.header(name, value) }
        return builder.build()
    }

    @Test
    fun `max-age takes precedence over expires and accounts for age`() {
        val adjusted = tileCacheResponse(response(
            "Cache-Control" to "max-age=3600",
            "Date" to "Wed, 01 Jan 2025 00:00:00 GMT",
            "Age" to "600",
            "Expires" to "Tue, 31 Dec 2024 00:00:00 GMT"
        ), now)
        assertEquals(now + 3_000_000, adjusted.headers.getDate("Expires")!!.time)
    }

    @Test
    fun `missing caching headers retain tiles for seven days`() {
        val adjusted = tileCacheResponse(response(), now)
        assertEquals(now + 7L * 24 * 60 * 60 * 1000, adjusted.headers.getDate("Expires")!!.time)
    }

    @Test
    fun `expires honors response age without max-age`() {
        val adjusted = tileCacheResponse(response(
            "Date" to "Wed, 01 Jan 2025 00:00:00 GMT",
            "Age" to "600",
            "Expires" to "Wed, 01 Jan 2025 01:00:00 GMT"
        ), now)
        assertEquals(now + 3_000_000, adjusted.headers.getDate("Expires")!!.time)
    }

    @Test
    fun `no-cache revalidates and no-store fails explicitly`() {
        val adjusted = tileCacheResponse(response("Cache-Control" to "no-cache"), now)
        assertEquals(now, adjusted.headers.getDate("Expires")!!.time)
        assertTrue(adjusted.header("Cache-Control")!!.contains("must-revalidate"))
        var failed = false
        try {
            tileCacheResponse(response("Cache-Control" to "no-store"), now)
        } catch (_: IOException) {
            failed = true
        }
        assertTrue(failed)
    }
}
