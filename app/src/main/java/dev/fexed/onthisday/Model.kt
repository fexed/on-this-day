package dev.fexed.onthisday

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FeedResponse(val events: List<WikiEvent> = emptyList())

@Serializable
data class WikiEvent(
    val text: String,
    val year: Int,
    val pages: List<WikiPage> = emptyList(),
)

@Serializable
data class WikiPage(
    @SerialName("content_urls") val contentUrls: ContentUrls? = null,
)

@Serializable
data class ContentUrls(val desktop: PageUrl? = null)

@Serializable
data class PageUrl(val page: String? = null)

/** A notification that was sent; this is the only locally persisted data. */
@Serializable
data class HistoryItem(
    val id: String,
    val year: Int,
    val text: String,
    val url: String,
    val sentAt: Long,
)
