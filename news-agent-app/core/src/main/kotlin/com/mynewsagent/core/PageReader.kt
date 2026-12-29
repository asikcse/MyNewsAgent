package com.mynewsagent.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

data class Listing(val publisher: String, val feedUrl: String?, val inside: List<Candidate>, val outside: List<Candidate>)

data class Extracted(val title: String, val publisher: String, val publishedAt: Long?, val text: String, val paywalled: Boolean)

/** Turns publisher HTML into headlines or plain article text. Scripts are dropped, never run. */
object PageReader {
    private const val FURNITURE =
        "script,style,noscript,template,svg,iframe,form,button,input,select,nav,footer,aside,dialog,figcaption," +
            "[role=navigation],[role=banner],[role=contentinfo],[role=complementary],[role=dialog],[hidden],[aria-hidden=true]"
    private val junk = Regex(
        "(^|[\\s_-])(ad|ads|advert|advertisement|sponsored|promo|related|recommended|newsletter|subscribe|share|sharing|social|comments?|" +
            "cookie|consent|breadcrumbs?|sidebar|footer|menu|navbar|popup|modal|trending|most-read|read-more|tags?|payment-methods)($|[\\s_-])",
        RegexOption.IGNORE_CASE,
    )
    private val notArticles = setOf("tag", "tags", "archive", "photo", "photos", "topic", "topics", "category", "author", "authors", "login", "signin", "register", "subscribe", "about", "contact", "privacy", "terms", "search", "video", "videos", "gallery", "account", "newsletter", "newsletters")

    fun parse(body: ByteArray, charset: String?, url: HttpUrl): Document = Jsoup.parse(body.inputStream(), charset, url.toString()).also { doc ->
        // React sends late parts of a page in hidden blocks that its script then moves into place. They are part of the page.
        doc.select("div[hidden][id^=S:]").forEach { it.removeAttr("hidden") }
    }

    fun listing(doc: Document, page: HttpUrl): Listing {
        val feed = doc.select("link[rel~=(?i)alternate][type~=(?i)application/(rss|atom)\\+xml]")
            .firstOrNull { !it.attr("title").contains("comment", true) }?.absUrl("href")?.toHttpUrlOrNull()?.toString()
        val found = LinkedHashMap<String, Candidate>()
        for (a in doc.select("a[href]")) {
            if (a.closest("nav,footer,aside,[role=navigation]") != null) continue
            val target = a.absUrl("href").toHttpUrlOrNull() ?: continue
            if (Urls.hostKey(target.host) != Urls.hostKey(page.host) || !looksLikeArticle(target)) continue
            val heading = a.selectFirst("h1,h2,h3,h4,h5") ?: a.closest("h1,h2,h3,h4,h5")
            val title = Text.clean((heading ?: a).text())
            // A linked headline counts even when short; bare link text needs to read like a headline.
            val minimum = if (heading != null) 12 else 28
            if (title.length !in minimum..300) continue
            val key = Urls.normalize(target)
            if (key == Urls.normalize(page)) continue
            val old = found[key]
            if (old == null || title.length > old.title.length && heading != null) {
                val time = a.closest("article,li")?.selectFirst("time[datetime]")?.attr("datetime")?.let(Dates::parse)
                found[key] = Candidate(key, title, time)
            }
        }
        // Some sites draw their headlines with a script, from data that is already in the page. Read the data instead.
        if (found.size < 5) embedded(doc, page).forEach { found.putIfAbsent(it.url, it) }
        val (inside, outside) = found.values.partition { Urls.inSection(it.url.toHttpUrlOrNull()!!, page) }
        return Listing(publisher(doc, page), feed, inside, outside)
    }

    private fun embedded(doc: Document, page: HttpUrl): List<Candidate> {
        val out = mutableListOf<Candidate>()
        fun text(o: JsonObject, key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
        fun visit(e: JsonElement, depth: Int) {
            if (depth > 60) return
            when (e) {
                is JsonArray -> e.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val title = text(e, "headline")?.let(Text::clean).orEmpty()
                    val url = text(e, "url")?.let(page::resolve)
                    if (title.length in 12..300 && url != null && Urls.hostKey(url.host) == Urls.hostKey(page.host) && looksLikeArticle(url)) {
                        val time = text(e, "datePublished")?.let(Dates::parse) ?: text(e, "published-at")?.toLongOrNull()?.takeIf { it > 1_000_000_000_000 }
                        out += Candidate(Urls.normalize(url), title, time)
                    }
                    e.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        for (s in doc.select("script[type=application/json],script[type=application/ld+json]")) {
            runCatching { Json.parseToJsonElement(s.data()) }.getOrNull()?.let { visit(it, 0) }
        }
        return out.distinctBy { it.url }.take(100)
    }

    private fun looksLikeArticle(url: HttpUrl): Boolean {
        val path = url.pathSegments.filter { it.isNotEmpty() }
        if (path.isEmpty() || path.first().lowercase() in notArticles) return false
        val last = path.last()
        if (last.substringAfterLast('.', "").lowercase() in setOf("jpg", "png", "pdf", "mp3", "mp4", "zip", "xml")) return false
        return last.count { it == '-' || it == '_' } >= 2 || last.count(Char::isDigit) >= 4 ||
            // Short generated ids, such as "5w8zs6mhr5" on Prothom Alo.
            last.length in 8..14 && last.any(Char::isDigit) && last.any(Char::isLetter) || path.any { it.length >= 5 && it.all(Char::isDigit) } ||
            last.length > 40 || url.querySize > 0 && url.queryParameterNames.any { it.equals("id", true) || it.equals("p", true) }
    }

    fun article(doc: Document, url: HttpUrl): Extracted {
        val title = meta(doc, "og:title").ifEmpty { Text.clean(doc.selectFirst("h1")?.text().orEmpty()) }.ifEmpty { Text.clean(doc.title()) }
        val jsonLd = doc.select("script[type=application/ld+json]").joinToString("\n") { it.data() }
        val published = meta(doc, "article:published_time").let(Dates::parse)
            ?: Regex("\"datePublished\"\\s*:\\s*\"([^\"]+)\"").find(jsonLd)?.groupValues?.get(1)?.let(Dates::parse)
            ?: doc.selectFirst("article time[datetime], time[itemprop=datePublished]")?.attr("datetime")?.let(Dates::parse)
        val paywalled = Regex("\"isAccessibleForFree\"\\s*:\\s*\"?false", RegexOption.IGNORE_CASE).containsMatchIn(jsonLd) ||
            meta(doc, "article:content_tier").lowercase() in setOf("locked", "metered")
        val name = publisher(doc, url)
        var text = bodyText(doc)
        if (text.length < SHORT) text = dataText(doc).takeIf { it.length > text.length } ?: text
        return Extracted(title, name, published, text, paywalled)
    }

    /** The story as the publisher states it in the page's search-engine data, for sites that draw it with a script. */
    private fun dataText(doc: Document): String {
        fun find(e: JsonElement, depth: Int): String? = when {
            depth > 8 -> null
            e is JsonObject -> (e["articleBody"] as? JsonPrimitive)?.contentOrNull ?: e.values.firstNotNullOfOrNull { find(it, depth + 1) }
            e is JsonArray -> e.firstNotNullOfOrNull { find(it, depth + 1) }
            else -> null
        }
        val raw = doc.select("script[type=application/ld+json]").firstNotNullOfOrNull { s ->
            runCatching { find(Json.parseToJsonElement(s.data()), 0) }.getOrNull()
        } ?: return ""
        // Some sites escape the HTML once more inside the data.
        val html = if ("&lt;" in raw) Parser.unescapeEntities(raw, false) else raw
        val body = Jsoup.parse(html).body()
        val blocks = body.select("p,li,h2,h3").map { Text.clean(it.text()) }.filter { it.length > 1 }
        return blocks.ifEmpty { body.wholeText().lines().map(Text::clean).filter { it.isNotEmpty() } }.joinToString("\n").take(MAX_TEXT)
    }

    fun description(doc: Document): String = meta(doc, "og:description").ifEmpty { meta(doc, "description") }

    private fun bodyText(doc: Document): String {
        val copy = doc.clone()
        copy.select(FURNITURE).remove()
        copy.select("div,section,ul,ol,p,span,header").filter { e ->
            e.parent() != null && (junk.containsMatchIn(e.className()) || junk.containsMatchIn(e.id())) && !e.hasArticleBody()
        }.forEach { it.remove() }

        // Credit each paragraph to its parent and, at half weight, its grandparent. The densest block is the article.
        val scores = HashMap<Element, Double>()
        val paragraphs = mutableListOf<Pair<Element, Double>>()
        // Code blocks and signatures are long but are not the story, so they earn nothing.
        for (p in copy.select("p,blockquote,li")) {
            val listItem = p.tagName() == "li"
            if (listItem && p.selectFirst("p") != null) continue
            val words = Text.clean(p.text())
            if (words.length < 25) continue
            val linkText = p.select("a").sumOf { it.text().length }
            val score = words.length * (1.0 - linkText.toDouble() / words.length).coerceAtLeast(0.0)
            paragraphs += p to score
            if (!listItem) p.parent()?.let { scores.merge(it, score, Double::plus) }
            p.parent()?.parent()?.let { scores.merge(it, if (listItem) score else score / 2, Double::plus) }
        }
        val explicit = copy.selectFirst("[itemprop=articleBody]")?.takeIf { it.text().length > 200 }
        val best = explicit ?: scores.maxByOrNull { it.value }?.key?.let { whole(it, paragraphs) } ?: return ""
        return best.select("p,h2,h3,li,blockquote").asSequence()
            .filter { e -> e.parents().none { it !== best && it.tagName() in setOf("li", "blockquote") && best in it.parents() } }
            .filter { e -> e.select("a").sumOf { it.text().length } < e.text().length * 0.6 }
            .map { Text.clean(it.text()) }.filter { it.length > 1 }.distinct()
            // Bylines and labels above the story would otherwise be read as its first sentence.
            .dropWhile { it.length < 60 && it.last() !in ".!?।”\"" }
            .joinToString("\n").take(MAX_TEXT)
    }

    /** Many sites cut a story into several blocks with ads between them. Widen the choice until it holds nearly all of the story. */
    private fun whole(densest: Element, paragraphs: List<Pair<Element, Double>>): Element {
        val top = densest.closest("article") ?: densest.closest("main") ?: densest.ownerDocument()?.body() ?: return densest
        fun held(e: Element) = paragraphs.sumOf { (p, score) -> if (e in p.parents()) score else 0.0 }
        val enough = held(top) * 0.9
        return generateSequence(densest) { it.parent() }.takeWhile { it !== top }.firstOrNull { held(it) >= enough } ?: top
    }

    private fun Element.hasArticleBody() = selectFirst("article,[itemprop=articleBody]") != null || tagName() == "article"

    private fun publisher(doc: Document, url: HttpUrl) =
        meta(doc, "og:site_name").ifEmpty { meta(doc, "application-name") }.ifEmpty { Urls.hostKey(url.host) }

    private fun meta(doc: Document, key: String) =
        Text.clean(doc.selectFirst("meta[property=$key],meta[name=$key]")?.attr("content").orEmpty())

    private const val SHORT = 280
    private const val MAX_TEXT = 40_000
}
