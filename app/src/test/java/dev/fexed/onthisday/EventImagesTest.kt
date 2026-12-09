package dev.fexed.onthisday

import java.io.IOException
import java.util.concurrent.TimeUnit
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EventImagesTest {
    private fun imageInfo(
        repository: String = "shared",
        title: String = "File:Example.jpg",
        thumbnailFile: String = "Example.jpg",
        renderedFile: String = thumbnailFile,
        thumbnailUrl: String = "https://thumb.wikimedia.org/wikipedia/commons/thumb/a/ab/$thumbnailFile/330px-$renderedFile?utm_source=en.wikipedia.org",
        descriptionFile: String = "Example.jpg",
        licenseUrl: String = "https://creativecommons.org/licenses/by/4.0",
        shortName: String = "CC BY 4.0",
        attributionRequired: String = "true",
        licenseCode: String = "",
        copyrighted: String = "True",
        sha1: String = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        artist: String = "Example Creator",
        objectName: String = "",
        restrictions: String = ""
    ) = """
        {"query":{"pages":{"1":{"title":"$title","imagerepository":"$repository",
          "imageinfo":[{"thumburl":"$thumbnailUrl","sha1":"$sha1",
            "descriptionurl":"https://commons.wikimedia.org/wiki/File:$descriptionFile",
            "thumbwidth":330,"thumbheight":200,"extmetadata":{
              "LicenseUrl":{"value":"$licenseUrl"},
              "LicenseShortName":{"value":"$shortName"},
              "License":{"value":"$licenseCode"},
              "Copyrighted":{"value":"$copyrighted"},
              "AttributionRequired":{"value":"$attributionRequired"},
              "Artist":{"value":"$artist"},
              "ObjectName":{"value":"$objectName"},
              "Restrictions":{"value":"$restrictions"}
            }}]}}}}
    """.trimIndent()

    private fun parse(json: String) = ImageMetadata.parseImageInfo(json, "Example.jpg") { it }

    @Test fun resolvesEligibleCommonsFileWithCreditAndLicense() {
        val image = parse(imageInfo())
        assertNotNull(image)
        assertEquals("Example Creator", image?.creator)
        assertEquals("CC BY 4.0", image?.license)
        assertEquals("https://creativecommons.org/licenses/by/4.0/", image?.licenseUrl)
        assertFalse(image!!.thumbnailUrl.contains("?"))
        assertTrue(ImageMetadata.valid(image))
    }

    @Test fun resolvesEncodedCommonsFileNamesFromLiveApiFormat() {
        val filename = "Tornado outbreak of December 10\u201311, 2021.png"
        val encoded = "Tornado_outbreak_of_December_10%E2%80%9311%2C_2021.png"
        val response = imageInfo(
            title = "File:$filename", thumbnailFile = encoded, descriptionFile = encoded
        )
        assertNotNull(ImageMetadata.parseImageInfo(response, filename) { it })
    }

    @Test fun resolvesOlderCreativeCommonsImagesFromTodaysFeed() {
        val svg = "Central_America_%28configurable_orthographic_projection%29.svg"
        val map = imageInfo(
            title = "File:Central America (configurable orthographic projection).svg",
            thumbnailFile = svg,
            renderedFile = "$svg.png",
            descriptionFile = svg,
            licenseUrl = "https://creativecommons.org/licenses/by-sa/3.0",
            shortName = "CC BY-SA 3.0",
            objectName = "Central America (configurable orthographic projection)"
        )
        val image = ImageMetadata.parseImageInfo(map, "Central_America_(configurable_orthographic_projection).svg") { it }
        assertNotNull(image)
        assertEquals("Central America (configurable orthographic projection)", ImageMetadata.title(image!!))

        val photo = imageInfo(
            title = "File:White Island 2013.jpg",
            thumbnailFile = "White_Island_2013.jpg",
            descriptionFile = "White_Island_2013.jpg",
            licenseUrl = "http://creativecommons.org/licenses/by-sa/2.0",
            shortName = "CC BY-SA 2.0"
        )
        assertNotNull(ImageMetadata.parseImageInfo(photo, "White_Island_2013.jpg") { it })
    }

    @Test fun supportsPortedCreativeCommonsAndFreeArtLicense() {
        val port = parse(imageInfo(
            licenseUrl = "https://creativecommons.org/licenses/by-sa/3.0/de/deed.en",
            shortName = "CC BY-SA 3.0 de"
        ))!!
        assertEquals("https://creativecommons.org/licenses/by-sa/3.0/de/", port.licenseUrl)
        assertTrue(ImageMetadata.valid(port))
        assertNull(parse(imageInfo(
            licenseUrl = "https://creativecommons.org/licenses/by-sa/3.0/xx/",
            shortName = "CC BY-SA 3.0 xx"
        )))
        assertNull(parse(imageInfo(
            licenseUrl = "https://creativecommons.org/licenses/by-nc/3.0/",
            shortName = "CC BY-NC 3.0"
        )))
        val art = parse(imageInfo(
            licenseUrl = "http://artlibre.org/licence/lal/en",
            shortName = "FAL"
        ))!!
        assertEquals("Free Art License 1.3", art.license)
        assertTrue(ImageMetadata.valid(art))
    }

    @Test fun cc0AllowsMissingCreatorButNotUnverifiedTerms() {
        val cc0 = imageInfo(
            licenseUrl = "http://creativecommons.org/publicdomain/zero/1.0/deed.en",
            shortName = "CC0", licenseCode = "cc0", attributionRequired = "false", artist = ""
        )
        val image = parse(cc0)!!
        assertEquals("Unknown creator", image.creator)
        assertEquals("https://creativecommons.org/publicdomain/zero/1.0/", image.licenseUrl)
        assertTrue(ImageMetadata.valid(image))
        assertNull(parse(imageInfo(
            licenseUrl = "https://creativecommons.org/publicdomain/mark/1.0/",
            shortName = "CC0", licenseCode = "cc0", attributionRequired = "false"
        )))
    }

    private fun commonsProof(template: String = "PD-self", sha1: String = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa") =
        """{"query":{"pages":{"1":{"title":"File:Example.jpg","imageinfo":[{"sha1":"$sha1"}],"templates":[{"title":"Template:$template"}]}}}}"""

    @Test fun publicDomainRequiresMatchingFileAndWorldwideRelease() {
        val info = imageInfo(
            shortName = "Public domain", licenseCode = "pd", copyrighted = "False",
            attributionRequired = "false", licenseUrl = ""
        )
        val proof = ImageMetadata.publicDomainProof(commonsProof(), "Example.jpg")!!
        val image = ImageMetadata.parseImageInfo(info, "Example.jpg", proof) { it }!!
        assertEquals("Public domain", image.license)
        assertTrue(ImageMetadata.valid(image))
        assertNull(parse(info))
        assertNull(ImageMetadata.publicDomainProof(commonsProof("PD-US"), "Example.jpg"))
        assertNull(ImageMetadata.publicDomainProof(commonsProof(), "Other.jpg"))
        val wrongHash = ImageMetadata.publicDomainProof(commonsProof(sha1 = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"), "Example.jpg")!!
        assertNull(ImageMetadata.parseImageInfo(info, "Example.jpg", wrongHash) { it })
        val partial = commonsProof().replaceFirst("{", """{"continue":{"tlcontinue":"more"},""")
        assertNull(ImageMetadata.publicDomainProof(partial, "Example.jpg"))
    }

    @Test fun acceptsMatchingUnscaledImageAndGeneratesSafePreview() {
        val unscaled = parse(imageInfo(
            thumbnailUrl = "https://upload.wikimedia.org/wikipedia/commons/a/ab/Example.jpg"
        ))!!
        assertEquals(unscaled.thumbnailUrl, ImageMetadata.previewUrl(unscaled))
        assertNull(parse(imageInfo(
            thumbnailUrl = "https://upload.wikimedia.org/wikipedia/commons/a/ab/Other.jpg"
        )))
        val scaled = parse(imageInfo())!!
        assertEquals(
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/a/ab/Example.jpg/1280px-Example.jpg",
            ImageMetadata.previewUrl(scaled)
        )
        assertNull(ImageMetadata.previewUrl(scaled.copy(fileUrl = "https://example.com/File:Example.jpg")))
    }

    @Test fun previewZoomAndPanStayWithinBounds() {
        val size = IntSize(400, 200)
        val zoomed = imageTransform(ImageTransform(), size, 2f, centroid = Offset(300f, 100f))
        assertEquals(2f, zoomed.zoom)
        assertEquals(Offset(-100f, 0f), zoomed.offset)
        val panned = imageTransform(zoomed, size, 2f, pan = Offset(1000f, -1000f))
        assertEquals(Offset(200f, -100f), panned.offset)
        val reset = imageTransform(panned, size, 0.1f)
        assertEquals(1f, reset.zoom)
        assertEquals(Offset.Zero, reset.offset)
        assertEquals(5f, imageTransform(reset, size, 20f).zoom)
    }

    @Test fun notificationUsesImageOnlyWhenBothCreditAndBitmapAreAvailable() {
        val image = parse(imageInfo())!!
        val item = HistoryItem("id", 1900, "event", "https://en.wikipedia.org/wiki/Example", 1, image = image)
        assertNull(notificationImage(item, false))
        assertNull(notificationImage(item.copy(image = null), true))
        assertNull(notificationImage(item.copy(image = image.copy(creator = "")), true))
        assertEquals(image, notificationImage(item, true))
    }

    @Test fun skipsUnverifiedOrRestrictedFiles() {
        assertNull(parse(imageInfo(repository = "local")))
        assertNull(parse(imageInfo(title = "File:Different.jpg")))
        assertNull(parse(imageInfo(thumbnailFile = "Different.jpg")))
        assertNull(parse(imageInfo(restrictions = "other restrictions")))
        assertNull(parse(imageInfo(attributionRequired = "false")))
        assertNull(parse(imageInfo(artist = "")))
        assertNull(parse(imageInfo(artist = "a".repeat(241))))
        assertNull(parse(imageInfo(licenseUrl = "https://example.com/license")))
        assertNull(parse(imageInfo(shortName = "Public domain")))
    }

    @Test fun rejectsDatePagesAndUntrustedArticleUrls() {
        assertNull(ImageMetadata.articleTitle("https://en.wikipedia.org/wiki/December_9"))
        assertNull(ImageMetadata.articleTitle("https://en.wikipedia.org/wiki/December%209"))
        assertNull(ImageMetadata.articleTitle("https://example.com/wiki/Example"))
        assertNull(ImageMetadata.articleTitle("https://en.wikipedia.org.evil.test/wiki/Example"))
        assertEquals("A+B", ImageMetadata.articleTitle("https://en.wikipedia.org/wiki/A+B"))
    }

    @Test fun historyAndFeedWithoutImageFieldsRemainReadable() {
        val history = Json.decodeFromString<HistoryItem>(
            """{"id":"old","year":1900,"text":"event","url":"https://en.wikipedia.org/wiki/Example","sentAt":1}"""
        )
        assertTrue(history.articleUrls.isEmpty())
        assertNull(history.image)
        val feed = Json { ignoreUnknownKeys = true }.decodeFromString<FeedResponse>(
            """{"events":[{"text":"event","year":1900,"pages":[{"content_urls":{"desktop":{"page":"https://en.wikipedia.org/wiki/Example"}}}]}]}"""
        )
        assertTrue(EventPicker.imageCandidates(feed.events.single()).isEmpty())
    }

    @Test fun pageImageMustExist() {
        assertEquals(
            "Example.jpg",
            ImageMetadata.parsePageImage("""{"query":{"pages":{"1":{"pageimage":"Example.jpg"}}}}""")
        )
        assertNull(ImageMetadata.parsePageImage("""{"query":{"pages":{"1":{}}}}"""))
        assertThrows(IOException::class.java) {
            ImageMetadata.parsePageImage("""{"error":{"code":"ratelimited"}}""")
        }
    }

    @Test fun articleFallbackUsesOnlyLargeCommonsRasterImages() {
        fun page(repository: String, mime: String, width: Int, height: Int): String {
            val info = imageInfo(repository = repository).replace(
                "\"thumbwidth\":330",
                "\"mime\":\"$mime\",\"width\":$width,\"height\":$height,\"thumbwidth\":330"
            )
            return Json.parseToJsonElement(info).jsonObject["query"]!!.jsonObject["pages"]!!
                .jsonObject["1"].toString()
        }
        val body = """{"query":{"pages":{
          "1":${page("local", "image/jpeg", 500, 300)},
          "2":${page("shared", "image/svg+xml", 500, 300)},
          "3":${page("shared", "image/png", 16, 16)},
          "4":${page("shared", "image/jpeg", 500, 300)}
        }}}"""
        val candidates = ImageMetadata.articleImages(body)
        assertEquals(1, candidates.size)
        assertEquals("Example.jpg", candidates.single().file)
        assertNotNull(parse(candidates.single().info))
    }

    @Test fun downloadsEnforceSizeLimitAndSupportCancellation() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("12345"))
            server.enqueue(MockResponse().setChunkedBody("12345", 2))
            server.enqueue(MockResponse().setBody("delayed").setBodyDelay(2, TimeUnit.SECONDS))
            val http = WikimediaHttp(OkHttpClient())
            val url = server.url("/").toString()
            assertThrows(IOException::class.java) { runBlocking { http.request(url, 4) } }
            assertThrows(IOException::class.java) { runBlocking { http.request(url, 4) } }
            assertThrows(TimeoutCancellationException::class.java) {
                runBlocking { withTimeout(100) { http.request(url, 100) } }
            }
        }
    }
}
