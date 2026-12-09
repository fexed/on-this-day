package dev.fexed.onthisday

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.Html
import android.util.Log
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

private const val MAX_API_BYTES = 512 * 1024
private const val MAX_FEED_BYTES = 2 * 1024 * 1024
private const val MAX_IMAGE_BYTES = 1024 * 1024
private const val MAX_PREVIEW_BYTES = 4 * 1024 * 1024

internal data class PublicDomainProof(val title: String, val sha1: String, val licenseUrl: String)
internal data class ArticleImageCandidate(val file: String, val info: String)

internal object ImageMetadata {
    private val datePage = Regex(
        "^(January|February|March|April|May|June|July|August|September|October|November|December)_\\d{1,2}$",
        RegexOption.IGNORE_CASE
    )
    private const val CC0_URL = "https://creativecommons.org/publicdomain/zero/1.0/"
    private const val FAL_URL = "https://commons.wikimedia.org/wiki/Commons:Free_Art_License_1.3"
    private val publicDomainTemplates = setOf("PD-self", "PD-author", "PD-user")
    private val ports = mapOf(
        "1.0" to setOf("fi", "il", "nl"),
        "2.0" to setOf("au", "at", "be", "br", "ca", "cl", "hr", "fr", "de", "it", "jp", "nl", "pl", "kr", "es", "tw", "uk"),
        "2.1" to setOf("au", "jp", "es"),
        "2.5" to setOf("ar", "au", "br", "bg", "ca", "cn", "co", "hr", "dk", "hu", "in", "il", "it", "mk", "my", "mt", "mx", "nl", "pe", "pl", "pt", "scotland", "si", "za", "es", "se", "ch", "tw"),
        "3.0" to setOf("au", "at", "br", "cl", "cn", "cr", "hr", "cz", "ec", "eg", "ee", "fr", "de", "gr", "gt", "hk", "igo", "ie", "it", "lu", "nl", "nz", "no", "ph", "pl", "pt", "pr", "ro", "rs", "sg", "za", "es", "ch", "tw", "th", "ug", "us", "ve", "vn")
    )

    fun articleTitle(url: String): String? {
        val uri = safeUri(url, "en.wikipedia.org") ?: return null
        val rawPath = uri.rawPath ?: return null
        if (!rawPath.startsWith("/wiki/") || uri.rawQuery != null || uri.rawFragment != null) return null
        val title = decodePath(rawPath.removePrefix("/wiki/")) ?: return null
        return title.takeIf { it.isNotBlank() && !datePage.matches(it.replace(' ', '_')) }
    }

    fun parsePageImage(body: String): String? {
        val page = firstPage(body) ?: return null
        return page.string("pageimage")?.takeIf { it.isNotBlank() }
    }

    fun needsPublicDomainProof(body: String): Boolean {
        val page = firstPage(body) ?: return false
        val info = ((page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject) ?: return false
        val metadata = info["extmetadata"] as? JsonObject ?: return false
        return (metadata["LicenseShortName"] as? JsonObject)?.string("value") == "Public domain"
    }

    fun articleImages(body: String): List<ArticleImageCandidate> {
        val root = Json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        if (root["error"] != null) throw IOException("Wikimedia API returned an error")
        val pages = ((root["query"] as? JsonObject)?.get("pages") as? JsonObject) ?: return emptyList()
        return pages.values.mapNotNull { value ->
            val page = value as? JsonObject ?: return@mapNotNull null
            if (page.string("imagerepository") != "shared") return@mapNotNull null
            val title = page.string("title")?.takeIf { it.startsWith("File:") } ?: return@mapNotNull null
            val info = ((page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject)
                ?: return@mapNotNull null
            if (info.string("mime") !in setOf("image/jpeg", "image/png", "image/webp") ||
                (info.string("width")?.toIntOrNull() ?: 0) < 300 ||
                (info.string("height")?.toIntOrNull() ?: 0) < 200
            ) return@mapNotNull null
            val wrapped = JsonObject(mapOf("query" to JsonObject(mapOf("pages" to JsonObject(mapOf("1" to page))))))
            ArticleImageCandidate(title.removePrefix("File:"), wrapped.toString())
        }.sortedBy { needsPublicDomainProof(it.info) }
    }

    fun parseImageInfo(
        body: String, expectedFile: String, proof: PublicDomainProof? = null,
        plainText: (String) -> String
    ): EventImage? {
        val page = firstPage(body) ?: return null
        if (page.string("imagerepository") != "shared") return null
        val title = page.string("title") ?: return null
        if (title.replace('_', ' ') != "File:$expectedFile".replace('_', ' ')) return null
        val info = ((page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject) ?: return null
        val metadata = info["extmetadata"] as? JsonObject ?: return null
        fun meta(key: String) = (metadata[key] as? JsonObject)?.string("value")
        if (!meta("Restrictions").isNullOrBlank()) return null
        val shortName = meta("LicenseShortName") ?: return null
        val required = meta("AttributionRequired")?.lowercase()
        val licenseInfo = when {
            shortName == "Public domain" && meta("License") == "pd" &&
                meta("Copyrighted")?.lowercase() == "false" && required == "false" &&
                proof != null && proof.title.replace('_', ' ') == title.replace('_', ' ') &&
                proof.sha1 == info.string("sha1") -> "Public domain" to proof.licenseUrl
            shortName.equals("CC0", true) && meta("License") == "cc0" && required == "false" &&
                cc0Url(meta("LicenseUrl")) -> "CC0 1.0" to CC0_URL
            shortName == "FAL" && required == "true" &&
                meta("LicenseUrl")?.trimEnd('/') in setOf(
                    "http://artlibre.org/licence/lal/en", "https://artlibre.org/licence/lal/en"
                ) -> "Free Art License 1.3" to FAL_URL
            required == "true" -> creativeCommons(meta("LicenseUrl"), shortName)
            else -> null
        } ?: return null
        val (license, licenseUrl) = licenseInfo
        val creator = (meta("Attribution")?.takeIf { it.isNotBlank() } ?: meta("Artist"))
            ?.let(plainText)?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (creator.length > 240 || (creator.isBlank() && required == "true")) return null
        val thumbnail = info.string("thumburl")?.substringBefore('?') ?: return null
        val fileUrl = info.string("descriptionurl") ?: return null
        val imageTitle = meta("ObjectName")?.let(plainText)?.replace(Regex("\\s+"), " ")?.trim()
            ?.takeIf { it.isNotBlank() }
        if (imageTitle != null && imageTitle.length > 240) return null
        val width = info.string("thumbwidth")?.toIntOrNull() ?: return null
        val height = info.string("thumbheight")?.toIntOrNull() ?: return null
        if (width !in 1..1024 || height !in 1..1024) return null
        val result = EventImage(thumbnail, creator.ifBlank { "Unknown creator" }, license, licenseUrl, fileUrl, imageTitle)
        if (!valid(result)) return null
        val filePath = safeUri(fileUrl, "commons.wikimedia.org")?.rawPath ?: return null
        val fileTitle = decodePath(filePath.removePrefix("/wiki/")) ?: return null
        if (fileTitle.replace('_', ' ') != title.replace('_', ' ')) return null
        return result
    }

    fun valid(image: EventImage): Boolean {
        val thumbnail = safeUri(image.thumbnailUrl, "upload.wikimedia.org")
            ?: safeUri(image.thumbnailUrl, "thumb.wikimedia.org")
            ?: return false
        val file = safeUri(image.fileUrl, "commons.wikimedia.org") ?: return false
        if (image.creator.length > 240 || image.title?.let { it.isBlank() || it.length > 240 } == true ||
            image.thumbnailUrl.length > 2048 || image.fileUrl.length > 2048 ||
            thumbnail.rawQuery != null || thumbnail.rawFragment != null ||
            file.rawQuery != null || file.rawFragment != null ||
            !validLicense(image.licenseUrl, image.license) || image.creator.isBlank()
        ) return false
        val filePath = file.rawPath ?: return false
        if (!filePath.startsWith("/wiki/File:")) return false
        val fileName = decodePath(filePath.removePrefix("/wiki/File:")) ?: return false
        if (fileName.isBlank() || fileName.length > 240) return false
        val parts = (thumbnail.rawPath ?: return false).split('/')
        if (parts.size < 6 || parts[1] != "wikipedia" || parts[2] != "commons") return false
        val scaled = parts[3] == "thumb"
        if (scaled && parts.size != 8 || !scaled && parts.size != 6) return false
        val thumbnailFile = decodePath(if (scaled) parts[parts.size - 2] else parts.last()) ?: return false
        if (thumbnailFile.replace('_', ' ') != fileName.replace('_', ' ')) return false
        if (!scaled) return true
        val rendered = decodePath(parts.last()) ?: return false
        val width = rendered.substringBefore("px-", "").toIntOrNull() ?: return false
        val renderedFile = rendered.substringAfter("px-", "")
        return width in 1..1024 && renderedFile in listOf(
            thumbnailFile, "$thumbnailFile.png", "$thumbnailFile.jpg", "$thumbnailFile.webp"
        )
    }

    fun previewUrl(image: EventImage): String? {
        if (!valid(image)) return null
        val url = image.thumbnailUrl
        val lastSlash = url.lastIndexOf('/')
        val file = url.substring(lastSlash + 1)
        if (!url.contains("/wikipedia/commons/thumb/")) return url
        return url.substring(0, lastSlash + 1) + "1280px-" + file.substringAfter("px-")
    }

    fun publicDomainProof(body: String, expectedFile: String): PublicDomainProof? {
        val root = Json.parseToJsonElement(body) as? JsonObject ?: return null
        if ((root["continue"] as? JsonObject)?.containsKey("tlcontinue") == true) return null
        val page = firstPage(body) ?: return null
        val title = page.string("title") ?: return null
        if (title.replace('_', ' ') != "File:$expectedFile".replace('_', ' ')) return null
        val info = ((page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject) ?: return null
        val sha1 = info.string("sha1")?.takeIf { it.matches(Regex("[a-f0-9]{40}")) } ?: return null
        val templates = page["templates"] as? JsonArray ?: return null
        val template = templates.mapNotNull { (it as? JsonObject)?.string("title") }
            .firstOrNull { it.removePrefix("Template:") in publicDomainTemplates } ?: return null
        return PublicDomainProof(title, sha1, "https://commons.wikimedia.org/wiki/$template")
    }

    private fun validLicense(url: String, license: String): Boolean =
        (license == "CC0 1.0" && url == CC0_URL) ||
            (license == "Free Art License 1.3" && url == FAL_URL) ||
            (license == "Public domain" && publicDomainTemplates.any {
                url == "https://commons.wikimedia.org/wiki/Template:$it"
            }) || creativeCommons(url, license)?.let { it.first == license && it.second == url } == true

    private fun cc0Url(value: String?): Boolean {
        val normalized = value?.replaceFirst("http://creativecommons.org/", "https://creativecommons.org/")
            ?: return false
        val uri = safeUri(normalized, "creativecommons.org") ?: return false
        return uri.rawQuery == null && uri.rawFragment == null &&
            uri.path.matches(Regex("/publicdomain/zero/1\\.0/?(deed\\.[a-z-]+)?/?"))
    }

    private fun creativeCommons(value: String?, shortName: String): Pair<String, String>? {
        val normalized = value?.replaceFirst("http://creativecommons.org/", "https://creativecommons.org/") ?: return null
        val uri = safeUri(normalized, "creativecommons.org") ?: return null
        if (uri.rawQuery != null || uri.rawFragment != null) return null
        val rawParts = uri.path.trim('/').split('/')
        val parts = if (rawParts.last().matches(Regex("deed\\.[a-z-]+"))) rawParts.dropLast(1) else rawParts
        if (parts.size !in 3..4 || parts[0] != "licenses" || parts[1] !in setOf("by", "by-sa")) return null
        val version = parts[2]
        val port = parts.getOrNull(3)
        if (port == null && version !in setOf("1.0", "2.0", "2.5", "3.0", "4.0")) return null
        if (port != null && port !in (ports[version] ?: return null)) return null
        val license = "CC ${parts[1].uppercase()} $version" + if (port != null) " $port" else ""
        if (!shortName.equals(license, ignoreCase = true)) return null
        return license to "https://creativecommons.org/${parts.joinToString("/")}/"
    }

    fun title(image: EventImage): String? {
        if (!valid(image)) return null
        val filePath = safeUri(image.fileUrl, "commons.wikimedia.org")?.rawPath ?: return null
        return image.title ?: decodePath(filePath.removePrefix("/wiki/File:"))?.replace('_', ' ')
    }

    private fun firstPage(body: String): JsonObject? {
        val root = Json.parseToJsonElement(body) as? JsonObject ?: return null
        if (root["error"] != null) throw IOException("Wikimedia API returned an error")
        val query = root["query"] as? JsonObject ?: return null
        val pages = query["pages"] as? JsonObject ?: return null
        return pages.values.firstOrNull() as? JsonObject
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun safeUri(value: String, host: String): URI? {
        val uri = try {
            URI(value)
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: java.net.URISyntaxException) {
            return null
        }
        return uri.takeIf {
            it.scheme == "https" && it.host == host && it.userInfo == null &&
                (it.port == -1 || it.port == 443)
        }
    }

    private fun decodePath(path: String): String? = try {
        URLDecoder.decode(path.replace("+", "%2B"), "UTF-8")
    } catch (_: IllegalArgumentException) {
        null
    }
}

object EventImages {
    private const val TAG = "EventImages"
    private val http = WikimediaHttp(OkHttpClient.Builder()
        .callTimeout(3, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build())
    private val metadataLock = Mutex()
    private val bytesLock = Mutex()
    private val metadata = object : LinkedHashMap<String, EventImage?>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, EventImage?>) = size > 128
    }
    private val bytes = object : LruCache<String, ByteArray>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }

    internal suspend fun fetchHistoryEvents(month: Int, day: Int): List<WikiEvent> {
        val date = "%02d/%02d".format(month, day)
        val body = http.request(
            "https://api.wikimedia.org/feed/v1/wikipedia/en/onthisday/events/$date", MAX_FEED_BYTES
        )
        return WikiApi.decodeEvents(body.toString(Charsets.UTF_8))
    }

    suspend fun resolve(urls: List<String>): EventImage? {
        for (url in urls.distinct()) {
            val title = ImageMetadata.articleTitle(url) ?: continue
            try {
                val image = metadataLock.withLock {
                    if (metadata.containsKey(title)) {
                        metadata[title]
                    } else {
                        val page = http.request(apiUrl("prop=pageimages&piprop=name", title), MAX_API_BYTES)
                        val file = ImageMetadata.parsePageImage(page.toString(Charsets.UTF_8))
                        val lead = if (file == null) null else {
                            val info = http.request(
                                apiUrl("prop=imageinfo&iiprop=url%7Cextmetadata%7Csize%7Csha1&iiurlwidth=330", "File:$file"),
                                MAX_API_BYTES
                            )
                            verifiedImage(file, info.toString(Charsets.UTF_8))
                        }
                        val result = lead ?: articleImage(title, file)
                        metadata[title] = result
                        result
                    }
                }
                if (image != null) return image
            } catch (e: IOException) {
                Log.w(TAG, "Image metadata lookup failed", e)
            } catch (e: SerializationException) {
                Log.w(TAG, "Invalid image metadata", e)
            }
        }
        return null
    }

    private suspend fun articleImage(title: String, leadFile: String?): EventImage? {
        val body = http.request(
            apiUrl(
                "generator=images&gimnamespace=6&gimlimit=50&prop=imageinfo" +
                    "&iiprop=url%7Cextmetadata%7Csize%7Csha1%7Cmime&iiurlwidth=330",
                title
            ), MAX_FEED_BYTES
        ).toString(Charsets.UTF_8)
        var publicDomainLookups = 0
        for (candidate in ImageMetadata.articleImages(body)) {
            if (candidate.file.replace('_', ' ') == leadFile?.replace('_', ' ')) continue
            if (ImageMetadata.needsPublicDomainProof(candidate.info) && ++publicDomainLookups > 3) continue
            val image = verifiedImage(candidate.file, candidate.info)
            if (image != null) return image
        }
        return null
    }

    private suspend fun verifiedImage(file: String, infoBody: String): EventImage? {
        val proof = if (ImageMetadata.needsPublicDomainProof(infoBody)) {
            val title = URLEncoder.encode("File:$file", "UTF-8")
            val commons = http.request(
                "https://commons.wikimedia.org/w/api.php?action=query&format=json" +
                    "&prop=templates%7Cimageinfo&iiprop=sha1&iilimit=1&tllimit=max&titles=$title",
                MAX_API_BYTES
            )
            ImageMetadata.publicDomainProof(commons.toString(Charsets.UTF_8), file)
        } else null
        return ImageMetadata.parseImageInfo(infoBody, file, proof) {
            Html.fromHtml(it, Html.FROM_HTML_MODE_COMPACT).toString()
        }
    }

    suspend fun load(image: EventImage): ByteArray? {
        if (!ImageMetadata.valid(image)) return null
        return download(image.thumbnailUrl, MAX_IMAGE_BYTES, 1024)
    }

    suspend fun loadPreview(image: EventImage): ByteArray? {
        val url = ImageMetadata.previewUrl(image) ?: return null
        return download(url, MAX_PREVIEW_BYTES, 2048)
    }

    private suspend fun download(url: String, limit: Int, maxDimension: Int): ByteArray? {
        return try {
            bytesLock.withLock {
                bytes.get(url) ?: http.request(url, limit).let { data ->
                    val validDimensions = withContext(Dispatchers.Default) {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                        bounds.outWidth in 1..maxDimension && bounds.outHeight in 1..maxDimension
                    }
                    if (!validDimensions) throw IOException("Invalid image dimensions")
                    bytes.put(url, data)
                    data
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Image download failed", e)
            null
        }
    }

    suspend fun bitmap(data: ByteArray): Bitmap? = withContext(Dispatchers.Default) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth !in 1..1024 || bounds.outHeight !in 1..1024) return@withContext null
        val options = BitmapFactory.Options().apply { inSampleSize = 1 }
        while (bounds.outWidth / options.inSampleSize > 192 || bounds.outHeight / options.inSampleSize > 192) {
            options.inSampleSize *= 2
        }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
    }

    private fun apiUrl(properties: String, title: String): String =
        "https://en.wikipedia.org/w/api.php?action=query&format=json&$properties&titles=" +
            URLEncoder.encode(title, "UTF-8")

}

internal class WikimediaHttp(private val client: OkHttpClient) {
    suspend fun request(url: String, limit: Int): ByteArray = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).header("User-Agent", WikiApi.USER_AGENT).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        if (!it.isSuccessful) throw IOException("Wikimedia returned HTTP ${it.code}")
                        val body = it.body ?: throw IOException("Empty Wikimedia response")
                        if (body.contentLength() > limit) throw IOException("Wikimedia response too large")
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        body.byteStream().use { input ->
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (output.size() + count > limit) throw IOException("Wikimedia response too large")
                                output.write(buffer, 0, count)
                            }
                        }
                        output.toByteArray()
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }
}
