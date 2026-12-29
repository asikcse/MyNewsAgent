package com.mynewsagent.core

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Reads one real source. Runs only when asked: LIVE_SOURCE=https://example.com/feed gradle :core:test */
class LiveTest {
    @Test fun readsARealSource() = runBlocking<Unit> {
        val url = System.getenv("LIVE_SOURCE").orEmpty()
        assumeTrue(url.isNotEmpty())
        val reader = SourceReader(WebClient())
        val result = reader.preview(url)
        println("result=$result")
        val p = assertIs<PreviewResult.Ok>(result).preview
        println("${p.publisher} ${p.kind} hosts=${p.hosts} headlines=${p.headlines.size}")
        val r = reader.collect(SourceSpec(1, p.url, p.publisher, p.kind, p.hosts), limit = System.getenv("LIVE_LIMIT")?.toInt() ?: 4, known = { null })
        r.articles.forEach { println("${it.publishedAt} excerpt=${it.excerptOnly} ${it.title} | ${it.text.take(260).replace('\n', '/')}") }
        System.getenv("LIVE_DUMP")?.let { f -> java.io.File(f).writeText(r.articles.joinToString("\u0001") { it.title + "\u0002" + it.text }) }
        assertTrue(r.articles.isNotEmpty(), r.error)
    }
}
