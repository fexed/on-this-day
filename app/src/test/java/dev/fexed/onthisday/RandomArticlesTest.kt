package dev.fexed.onthisday

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RandomArticlesTest {
    @Test fun decodesArticlesAndOptionalSummaries() {
        val body = """
            {"query":{"pages":[
                {"pageid":1,"title":"First","extract":"Summary","fullurl":"https://en.wikipedia.org/wiki/First"},
                {"pageid":2,"title":"Second","fullurl":"https://en.wikipedia.org/wiki/Second"},
                {"pageid":3,"title":"Third","extract":null,"fullurl":"https://en.wikipedia.org/wiki/Third"}
            ]}}
        """.trimIndent()
        assertEquals(
            listOf(
                RandomArticle(1, "First", "Summary", "https://en.wikipedia.org/wiki/First"),
                RandomArticle(2, "Second", "", "https://en.wikipedia.org/wiki/Second"),
                RandomArticle(3, "Third", "", "https://en.wikipedia.org/wiki/Third")
            ),
            RandomArticleApi.decode(body)
        )
        assertEquals(emptyList<RandomArticle>(), RandomArticleApi.decode("""{"query":{"pages":[]}}"""))
    }

    @Test fun rejectsErrorsMissingResultsAndUnsafeUrls() {
        val invalid = listOf(
            """{"error":{"code":"badrequest","info":"Invalid query"}}""",
            """{}""",
            """{"query":{"pages":[{"pageid":1,"title":"Title","fullurl":"https://example.com/wiki/Title"}]}}""",
            """{"query":{"pages":[{"pageid":1,"title":"Title","fullurl":"https://en.wikipedia.org"}]}}""",
            """{"query":{"pages":[{"pageid":1,"title":"Title","fullurl":"https://en.wikipedia.org/wiki/Title#fragment"}]}}""",
            """{"query":{"pages":[{"pageid":1,"title":"A","fullurl":"https://en.wikipedia.org/wiki/A"},{"pageid":1,"title":"B","fullurl":"https://en.wikipedia.org/wiki/B"}]}}"""
        )
        invalid.forEach { body ->
            try {
                RandomArticleApi.decode(body)
                fail("Expected an invalid response to fail: $body")
            } catch (_: IOException) {
            }
        }
    }

    @Test fun httpFailureBecomesUnavailable() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            val api = RandomArticleApi(WikimediaHttp(OkHttpClient()), server.url("/").toString())
            val states = randomArticleStates(flowOf(0), api::fetch).toList()
            assertEquals(RandomArticlesState.Loading, states.first())
            assertTrue(states.last() is RandomArticlesState.Unavailable)
        }
    }

    @Test fun fetchDecodesSuccessfulResponse() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(
                """{"query":{"pages":[{"pageid":1,"title":"First","extract":"Summary","fullurl":"https://en.wikipedia.org/wiki/First"}]}}"""
            ))
            val api = RandomArticleApi(WikimediaHttp(OkHttpClient()), server.url("/").toString())
            assertEquals(
                listOf(RandomArticle(1, "First", "Summary", "https://en.wikipedia.org/wiki/First")),
                api.fetch()
            )
        }
    }

    @Test fun malformedJsonBecomesUnavailable() = runBlocking {
        val states = randomArticleStates(flowOf(0)) { RandomArticleApi.decode("{") }.toList()
        assertEquals(RandomArticlesState.Loading, states.first())
        assertTrue(states.last() is RandomArticlesState.Unavailable)
    }

    @Test fun cancellationIsNotReportedAsFailure() = runBlocking {
        val states = randomArticleStates(flowOf(0)) { throw CancellationException() }.toList()
        assertEquals(listOf(RandomArticlesState.Loading), states)
    }

    @Test fun refreshCancelsOldRequestAndShowsOnlyNewResults() = runBlocking {
        withTimeout(5_000) {
            val requests = MutableSharedFlow<Int>()
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val article = RandomArticle(1, "New", "Summary", "https://en.wikipedia.org/wiki/New")
            var calls = 0
            val results = async {
                randomArticleStates(requests) {
                    if (calls++ == 0) {
                        try {
                            started.complete(Unit)
                            CompletableDeferred<Unit>().await()
                            emptyList()
                        } finally {
                            cancelled.complete(Unit)
                        }
                    } else listOf(article)
                }.take(3).toList()
            }
            requests.subscriptionCount.first { it > 0 }
            requests.emit(0)
            started.await()
            requests.emit(1)
            assertEquals(
                listOf(RandomArticlesState.Loading, RandomArticlesState.Loading, RandomArticlesState.Available(listOf(article))),
                results.await()
            )
            assertTrue(cancelled.isCompleted)
        }
    }
}
