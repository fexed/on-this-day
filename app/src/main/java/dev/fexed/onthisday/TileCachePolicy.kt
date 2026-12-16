package dev.fexed.onthisday

import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import okhttp3.Response

internal fun tileCacheResponse(response: Response, nowMillis: Long): Response {
    val control = response.cacheControl
    if (control.noStore) {
        response.close()
        throw IOException("Tile provider forbids caching")
    }
    val dateMillis = response.headers.getDate("Date")?.time ?: nowMillis
    val ageSeconds = response.header("Age")?.toLongOrNull()?.coerceAtLeast(0) ?: 0
    val apparentAge = (nowMillis - dateMillis).coerceAtLeast(0) / 1000
    val age = maxOf(ageSeconds, apparentAge)
    val expiresAt = when {
        control.noCache -> nowMillis
        control.maxAgeSeconds >= 0 -> {
            val remaining = (control.maxAgeSeconds.toLong() - age).coerceAtLeast(0)
            nowMillis + remaining * 1000
        }
        response.header("Expires") != null -> {
            val expiry = response.headers.getDate("Expires")?.time ?: nowMillis
            val lifetime = ((expiry - dateMillis) / 1000).coerceAtLeast(0)
            nowMillis + (lifetime - age).coerceAtLeast(0) * 1000
        }
        response.code == 304 -> return response
        else -> nowMillis + 7L * 24 * 60 * 60 * 1000
    }
    val expires = DateTimeFormatter.RFC_1123_DATE_TIME.format(
        Instant.ofEpochMilli(expiresAt).atZone(ZoneOffset.UTC)
    )
    val builder = response.newBuilder().header("Expires", expires)
    if (control.noCache) {
        builder.header("Cache-Control", "${response.header("Cache-Control").orEmpty()}, must-revalidate")
    }
    return builder.build()
}
