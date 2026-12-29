package com.mynewsagent.core

import okhttp3.HttpUrl

/** Finds and reads articles for one source. It never leaves the hosts the user approved. */
class SourceReader(private val web: WebClient, private val now: () -> Long = System::currentTimeMillis) {

    suspend fun preview(url: String, alsoApproved: Set<String> = emptySet()): PreviewResult {
        val host = Urls.host(url) ?: return PreviewResult.Failed("Enter a website or feed address, such as example.com/news")
        val approved = alsoApproved + host
        val page = when (val r = web.get(url, approved)) {
            is FetchResult.Ok -> r
            is FetchResult.NeedsHost -> return PreviewResult.NeedsHost(r.host)
            is FetchResult.Restricted -> return PreviewResult.Failed(r.reason)
            is FetchResult.Failed -> return PreviewResult.Failed(r.message)
        }
        feed(page)?.let { return feedPreview(page.url, it, approved, Urls.hostKey(page.url.host)) }

        val listing = PageReader.listing(PageReader.parse(page.body, page.charset, page.url), page.url)
        // Use the page's own feed when it is on an approved host. A whole-site feed must not replace a section page.
        val feedHost = listing.feedUrl?.let(Urls::host)
        val wholeSite = page.url.pathSegments.all { it.isEmpty() }
        if (listing.feedUrl != null && feedHost != null && wholeSite && Urls.isApproved(feedHost, approved)) {
            val r = web.get(listing.feedUrl, approved)
            if (r is FetchResult.Ok) feed(r)?.takeIf { it.items.isNotEmpty() }?.let { return feedPreview(r.url, it, approved, listing.publisher) }
        }
        val all = listing.inside.ifEmpty { listing.outside }
        if (all.isEmpty()) return PreviewResult.Failed("No headlines found on this page. Try the site's RSS address or a section page.")
        return PreviewResult.Ok(
            SourcePreview(page.url.toString(), listing.publisher, SourceKind.PAGE, all, approved + page.url.host, listing.outside.size),
        )
    }

    private fun feedPreview(url: HttpUrl, feed: Feed, approved: Set<String>, fallback: String): PreviewResult {
        if (feed.items.isEmpty()) return PreviewResult.Failed("This feed has no articles right now")
        val hosts = approved + url.host + feed.items.mapNotNull { Urls.host(it.url) }
        return PreviewResult.Ok(
            SourcePreview(url.toString(), feed.title.ifEmpty { fallback }, SourceKind.FEED, feed.items, hosts.distinctBy(Urls::hostKey).toSet()),
        )
    }

    /** Reads new or edited articles. [known] says what is already stored, so unchanged articles cost no request. */
    suspend fun collect(
        source: SourceSpec,
        limit: Int = 25,
        /** Stop opening articles at this time. The rest are picked up by the next check. */
        until: Long = Long.MAX_VALUE,
        known: suspend (url: String) -> KnownArticle?,
        /** The headlines this check will look at, before any of them is opened. */
        onListed: suspend (List<Candidate>) -> Unit = {},
        onOpening: suspend (Candidate) -> Unit = {},
        onArticle: suspend (FetchedArticle) -> Unit = {},
    ): SourceResult {
        val page = when (val r = web.get(source.url, source.approvedHosts)) {
            is FetchResult.Ok -> r
            is FetchResult.NeedsHost -> return SourceResult(emptyList(), setOf(r.host), "This source now redirects to ${r.host}. Approve it to continue.")
            is FetchResult.Restricted -> return SourceResult(emptyList(), error = r.reason)
            is FetchResult.Failed -> return SourceResult(emptyList(), error = r.message)
        }
        val candidates = when (source.kind) {
            SourceKind.FEED -> feed(page)?.items ?: return SourceResult(emptyList(), error = "This address no longer returns a feed")
            SourceKind.PAGE -> PageReader.listing(PageReader.parse(page.body, page.charset, page.url), page.url)
                .let { if (source.sectionOnly) it.inside else it.inside + it.outside }
        }
        if (candidates.isEmpty()) return SourceResult(emptyList(), error = "No headlines found this time")

        val pending = mutableSetOf<String>()
        val articles = mutableListOf<FetchedArticle>()
        var restricted = 0
        val listed = candidates.sortedByDescending { it.publishedAt ?: Long.MAX_VALUE }.take(limit)
        onListed(listed)
        for (c in listed) {
            if (now() >= until) break
            if (!needsReading(c, known(c.url), source.kind)) continue
            onOpening(c)
            val article = read(c, source) { r ->
                if (r is FetchResult.NeedsHost) pending += r.host
                if (r is FetchResult.Restricted) restricted++
            } ?: continue
            articles += article
            onArticle(article)
        }
        return SourceResult(articles, pending, null, restricted)
    }

    private fun needsReading(c: Candidate, k: KnownArticle?, kind: SourceKind): Boolean = when {
        k == null -> true
        c.listingHash != k.listingHash -> true
        // Listing pages carry no edit signal, so look again now and then while the headline is still listed.
        kind == SourceKind.PAGE || k.excerptOnly -> now() - k.fetchedAt > RECHECK_MS
        else -> false
    }

    private suspend fun read(c: Candidate, source: SourceSpec, note: (FetchResult) -> Unit): FetchedArticle? {
        if (c.feedText.length >= FULL_TEXT_IN_FEED) return article(c, source, c.title, source.publisher, c.publishedAt, c.feedText, false)
        val r = web.get(c.url, source.approvedHosts)
        note(r)
        if (r is FetchResult.Ok && "html" in r.contentType) {
            val doc = PageReader.parse(r.body, r.charset, r.url)
            val x = PageReader.article(doc, r.url)
            val published = c.publishedAt ?: x.publishedAt
            if (!x.paywalled && x.text.length >= MIN_ARTICLE) return article(c, source, c.title, source.publisher, published, x.text, false)
            val excerpt = c.excerpt.ifEmpty { PageReader.description(doc).takeIf { it.length >= 20 }.orEmpty() }.ifEmpty { x.text.takeIf { !x.paywalled }.orEmpty() }
            return article(c, source, c.title, source.publisher, published, excerpt, true)
        }
        // A temporary failure on a new article: leave it for the next check instead of storing a poor copy.
        if (r is FetchResult.Failed && c.excerpt.isEmpty()) return null
        return article(c, source, c.title, source.publisher, c.publishedAt, c.excerpt.ifEmpty { c.feedText }, true)
    }

    private fun article(c: Candidate, s: SourceSpec, title: String, publisher: String, published: Long?, text: String, excerptOnly: Boolean) =
        FetchedArticle(c.url, s.id, title, publisher, published?.coerceAtMost(now()), text, excerptOnly, Text.contentHash(text.ifEmpty { title }), c.listingHash)

    private fun feed(r: FetchResult.Ok): Feed? = if (FeedParser.looksLikeFeed(r.body)) FeedParser.parse(r.body, r.charset, r.url) else null

    private companion object {
        const val FULL_TEXT_IN_FEED = 1_500
        const val MIN_ARTICLE = 280
        const val RECHECK_MS = 12L * 3600 * 1000
    }
}
