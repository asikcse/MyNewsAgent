package com.mynewsagent.core

enum class SourceKind { FEED, PAGE }

/** A place the user approved. Only [approvedHosts] may ever be contacted on its behalf. */
data class SourceSpec(
    val id: Long,
    val url: String,
    val publisher: String,
    val kind: SourceKind,
    val approvedHosts: Set<String>,
    /** For listing pages: only follow links below the source's own path. */
    val sectionOnly: Boolean = false,
)

/** A headline found in a feed or on a listing page, before the article itself is opened. */
data class Candidate(
    val url: String,
    val title: String,
    val publishedAt: Long? = null,
    val excerpt: String = "",
    /** Full text supplied by the feed itself, when there is any. */
    val feedText: String = "",
) {
    /** Changes when the publisher edits the feed entry, which is our cue to fetch the article again. */
    val listingHash: String get() = Text.sha256("$title\n$publishedAt\n$excerpt\n$feedText")
}

data class FetchedArticle(
    val url: String,
    val sourceId: Long,
    val title: String,
    val publisher: String,
    val publishedAt: Long?,
    val text: String,
    val excerptOnly: Boolean,
    val contentHash: String,
    val listingHash: String,
)

/** What storage already knows about an article, used to avoid fetching it again. */
data class KnownArticle(val listingHash: String, val fetchedAt: Long, val excerptOnly: Boolean)

data class SourceResult(
    val articles: List<FetchedArticle>,
    /** Hosts that article links or redirects lead to and that the user has not approved. */
    val pendingHosts: Set<String> = emptySet(),
    val error: String? = null,
    val restricted: Int = 0,
)

data class SourcePreview(
    val url: String,
    val publisher: String,
    val kind: SourceKind,
    val headlines: List<Candidate>,
    /** Every host this source needs, including the one the user typed. */
    val hosts: Set<String>,
    /** Links on the page that sit outside the section the user entered. */
    val outsideSection: Int = 0,
)

sealed interface PreviewResult {
    data class Ok(val preview: SourcePreview) : PreviewResult
    /** The address redirects somewhere the user did not type. Ask before following. */
    data class NeedsHost(val host: String) : PreviewResult
    data class Failed(val message: String) : PreviewResult
}
