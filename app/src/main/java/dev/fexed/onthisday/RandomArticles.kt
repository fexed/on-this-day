package dev.fexed.onthisday

import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

internal data class RandomArticle(val id: Long, val title: String, val summary: String, val url: String)

@Serializable
private data class RandomResponse(val query: RandomQuery? = null, val error: RandomError? = null)

@Serializable
private data class RandomQuery(val pages: List<RandomPage>)

@Serializable
private data class RandomPage(val pageid: Long, val title: String, val extract: String? = null, val fullurl: String)

@Serializable
private data class RandomError(val code: String, val info: String = "")

internal class RandomArticleApi(private val http: WikimediaHttp, private val url: String = URL) {
    suspend fun fetch(): List<RandomArticle> =
        decode(http.request(url, MAX_RESPONSE_BYTES).toString(Charsets.UTF_8))

    companion object {
        private const val MAX_RESPONSE_BYTES = 512 * 1024
        private const val URL = "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
            "&generator=random&grnnamespace=0&grnlimit=5&prop=extracts%7Cinfo" +
            "&exintro=1&explaintext=1&exsentences=2&inprop=url"
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(body: String): List<RandomArticle> {
            val response = json.decodeFromString<RandomResponse>(body)
            response.error?.let { throw IOException("Wikimedia API error ${it.code}: ${it.info}") }
            val pages = response.query?.pages ?: throw IOException("Missing random article results")
            if (pages.size > 5 || pages.map { it.pageid }.distinct().size != pages.size) {
                throw IOException("Invalid random article result count")
            }
            return pages.map { page ->
                val uri = try {
                    URI(page.fullurl)
                } catch (e: URISyntaxException) {
                    throw IOException("Invalid random article URL", e)
                }
                if (page.title.isBlank() || page.pageid <= 0 ||
                    uri.scheme != "https" || uri.host != "en.wikipedia.org" || uri.userInfo != null ||
                    (uri.port != -1 && uri.port != 443) || uri.path?.startsWith("/wiki/") != true ||
                    uri.rawQuery != null || uri.rawFragment != null
                ) throw IOException("Invalid random article")
                RandomArticle(page.pageid, page.title, page.extract.orEmpty(), page.fullurl)
            }
        }
    }
}

internal sealed interface RandomArticlesState {
    data object Loading : RandomArticlesState
    data class Available(val articles: List<RandomArticle>) : RandomArticlesState
    data class Unavailable(val cause: Exception) : RandomArticlesState
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun randomArticleStates(
    requests: Flow<Int>,
    fetch: suspend () -> List<RandomArticle>
): Flow<RandomArticlesState> = requests.transformLatest {
    emit(RandomArticlesState.Loading)
    val result = try {
        RandomArticlesState.Available(fetch())
    } catch (e: IOException) {
        RandomArticlesState.Unavailable(e)
    } catch (e: SerializationException) {
        RandomArticlesState.Unavailable(e)
    }
    emit(result)
}

internal object RandomArticles {
    private val api = RandomArticleApi(
        WikimediaHttp(OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build())
    )
    suspend fun fetch(): List<RandomArticle> = api.fetch()
}
