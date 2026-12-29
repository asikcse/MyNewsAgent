package com.mynewsagent.core

import okhttp3.HttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Feed(val title: String, val items: List<Candidate>)

/** Reads RSS 2.0, RSS 1.0 and Atom. jsoup's XML parser never resolves external entities. */
object FeedParser {
    fun looksLikeFeed(body: ByteArray): Boolean {
        val head = body.decodeToString(0, minOf(body.size, 2048)).lowercase()
        return "<rss" in head || "<feed" in head || "<rdf:rdf" in head
    }

    fun parse(body: ByteArray, charset: String?, base: HttpUrl): Feed? {
        val doc = Jsoup.parse(body.inputStream(), charset, base.toString(), Parser.xmlParser())
        val root = doc.children().firstOrNull { it.tagName().lowercase() in setOf("rss", "feed", "rdf:rdf") } ?: return null
        val atom = root.tagName().equals("feed", true)
        val channel = if (atom) root else root.child("channel") ?: root
        val entries = if (atom) root.children().filter { it.tagName() == "entry" } else root.getElementsByTag("item").toList()
        return Feed(plain(channel.child("title")), entries.mapNotNull { if (atom) atomItem(it, base) else rssItem(it, base) }.distinctBy { it.url })
    }

    private fun rssItem(e: Element, base: HttpUrl): Candidate? {
        val guid = e.child("guid")?.takeIf { !it.attr("isPermaLink").equals("false", true) }?.wholeText()
        val link = sequenceOf(e.child("link")?.wholeText(), e.child("feedburner:origLink")?.wholeText(), guid)
            .filterNotNull().firstNotNullOfOrNull { resolve(it, base) } ?: return null
        return candidate(e, link, date(e, "pubDate", "dc:date", "published"), e.child("description"), e.child("content:encoded"))
    }

    private fun atomItem(e: Element, base: HttpUrl): Candidate? {
        val links = e.children().filter { it.tagName() == "link" }
        val href = (links.firstOrNull { it.attr("rel") == "alternate" } ?: links.firstOrNull { it.attr("rel").isEmpty() })?.attr("href")
        val link = href?.let { resolve(it, base) } ?: return null
        return candidate(e, link, date(e, "published", "updated"), e.child("summary"), e.child("content"))
    }

    private fun candidate(e: Element, url: String, date: Long?, summary: Element?, content: Element?): Candidate? {
        val title = plain(e.child("title")).ifEmpty { return null }
        return Candidate(url, title, date, plain(summary).take(2_000), plain(content))
    }

    private fun Element.child(tag: String) = children().firstOrNull { it.tagName().equals(tag, true) }

    /** Feed text may be escaped HTML, CDATA or inline XHTML. All three end up as plain words. */
    private fun plain(e: Element?): String {
        if (e == null) return ""
        val html = if (e.childrenSize() > 0) e.html() else e.wholeText()
        val body = Jsoup.parseBodyFragment(html).body()
        body.select("script,style,iframe,figure,img").remove()
        return Text.clean(body.text())
    }

    private fun resolve(raw: String, base: HttpUrl): String? = raw.trim().takeIf { it.isNotEmpty() }?.let(base::resolve)?.let(Urls::normalize)

    private fun date(e: Element, vararg tags: String): Long? = tags.firstNotNullOfOrNull { e.child(it)?.text()?.let(Dates::parse) }
}

object Dates {
    private val zones = mapOf("EST" to "-0500", "EDT" to "-0400", "CST" to "-0600", "CDT" to "-0500", "MST" to "-0700", "MDT" to "-0600", "PST" to "-0800", "PDT" to "-0700", "GMT" to "+0000", "UTC" to "+0000", "UT" to "+0000", "Z" to "+0000", "BST" to "+0100", "IST" to "+0530")
    private val rfc822 = listOf("d MMM yyyy H:mm:ss Z", "d MMM yyyy H:mm Z", "d MMM yy H:mm:ss Z").map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    fun parse(raw: String): Long? {
        val s = english(Text.clean(raw))
        fun <T> attempt(f: () -> T): T? = runCatching(f).getOrNull()
        return attempt { OffsetDateTime.parse(s).toInstant() }?.toEpochMilli()
            ?: attempt { OffsetDateTime.parse(s, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxx")).toInstant() }?.toEpochMilli()
            ?: rfc(s)
            ?: attempt { LocalDateTime.parse(s.replace(' ', 'T')).toInstant(ZoneOffset.UTC) }?.toEpochMilli()
            ?: attempt { LocalDate.parse(s.replace(",", ""), DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)).atStartOfDay().toInstant(ZoneOffset.UTC) }?.toEpochMilli()
            ?: attempt { LocalDate.parse(s).atStartOfDay().toInstant(ZoneOffset.UTC) }?.toEpochMilli()
    }

    private const val BANGLA_DIGITS = "০১২৩৪৫৬৭৮৯"
    private val banglaMonths = listOf(
        "জানুয়ারি" to "Jan", "জানুয়ারী" to "Jan", "ফেব্রুয়ারি" to "Feb", "ফেব্রুয়ারী" to "Feb", "মার্চ" to "Mar", "এপ্রিল" to "Apr", "মে" to "May", "জুন" to "Jun",
        "জুলাই" to "Jul", "আগস্ট" to "Aug", "আগষ্ট" to "Aug", "সেপ্টেম্বর" to "Sep", "অক্টোবর" to "Oct", "নভেম্বর" to "Nov", "ডিসেম্বর" to "Dec",
    ).map { (bangla, short) -> Text.clean(bangla) to short }

    /** Rewrites "২৮ ডিসেম্বর ২০২৬" so the parsers below can read it. */
    private fun english(s: String): String {
        if (s.none { it in '\u0980'..'\u09FF' }) return s
        val digits = s.map { c -> BANGLA_DIGITS.indexOf(c).let { if (it >= 0) '0' + it else c } }.joinToString("")
        return banglaMonths.fold(digits) { t, (bangla, short) -> t.replace(bangla, short) }
    }

    private fun rfc(s: String): Long? {
        var t = s.substringAfter(", ", s)
        val zone = t.substringAfterLast(' ')
        t = zones[zone.uppercase()]?.let { t.removeSuffix(zone) + it } ?: t.replace(Regex("([+-]\\d\\d):(\\d\\d)$"), "$1$2")
        return rfc822.firstNotNullOfOrNull { f -> runCatching { ZonedDateTime.parse(t, f).toInstant() }.getOrNull() }?.let(Instant::toEpochMilli)
    }
}
