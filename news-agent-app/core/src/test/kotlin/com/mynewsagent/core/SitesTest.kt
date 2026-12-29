package com.mynewsagent.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Reads every suggested site for real: LIVE_SITES=all gradle :core:test --tests '*SitesTest' -i
 * LIVE_SITES=top reads only the top 20. It may also be a comma-separated list of addresses to try before suggesting them.
 */
class SitesTest {
    @Test fun suggestedSitesCanBeRead() = runBlocking<Unit> {
        val wanted = System.getenv("LIVE_SITES").orEmpty()
        assumeTrue(wanted.isNotEmpty())
        val urls = if (wanted == "top") Suggestions.topSites.filter { it.note == null }.map { it.url } else if (wanted == "all") (Suggestions.topSites.filter { it.note == null } + Lang.entries.flatMap(Suggestions::sites)).map { it.url }.distinct() else wanted.split(',')
        val reader = SourceReader(WebClient())
        val failed = urls.map { url -> async { url.takeUnless { check(reader, url) } } }.awaitAll().filterNotNull()
        assertEquals(emptyList(), failed)
    }

    private suspend fun check(reader: SourceReader, url: String): Boolean {
        val p = when (val r = reader.preview(url)) {
            is PreviewResult.Ok -> r.preview
            else -> { println("SITE NO  $url $r"); return false }
        }
        val r = reader.collect(SourceSpec(1, p.url, p.publisher, p.kind, p.hosts), limit = 4, known = { null })
        val full = r.articles.count { !it.excerptOnly }
        println("SITE ${if (full >= 2) "OK" else "BAD"} $url -> ${p.url} | ${p.publisher} ${p.kind} headlines=${p.headlines.size} full=$full/${r.articles.size} hosts=${p.hosts} err=${r.error}\n" +
            r.articles.joinToString("\n") { "SITE      ${it.excerptOnly} ${it.text.length} ${it.publishedAt} ${it.title.take(60)} | ${it.text.take(70).replace('\n', '/')}" })
        return full >= 2
    }
}
