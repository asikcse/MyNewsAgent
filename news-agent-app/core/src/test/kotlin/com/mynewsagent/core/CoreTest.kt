package com.mynewsagent.core

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreTest {
    private val server = MockWebServer()
    private val routes = HashMap<String, MockResponse>()
    private val web = WebClient(minDelayMs = 0, allowHttp = true)
    private val reader = SourceReader(web)

    private val story = "A wallet provider in Bangladesh is testing same-day payouts to participating shops. The pilot starts Monday and covers 50 shops. "

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = routes[request.path] ?: MockResponse().setResponseCode(404)
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private val base get() = server.url("/").toString().removeSuffix("/")
    private fun html(body: String, head: String = "") =
        MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody("<html><head>$head</head><body>$body</body></html>")
    private fun page(extra: String = "") = html(
        "<nav><p>${"Home World Sport and many other places ".repeat(20)}</p></nav><article><h1>Payouts</h1>" +
            (1..4).joinToString("") { "<p>$it. $story</p>" } + "<script>alert(1)</script></article>" +
            "<footer><p>We accept Bangla QR and cards in every shop near you.</p></footer>$extra")
    private fun feed(vararg items: Triple<String, String, String>) = MockResponse().setHeader("Content-Type", "application/rss+xml").setBody(
        "<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>Dhaka Desk</title>" + items.joinToString("") { (l, t, d) ->
            "<item><title>$t</title><link>$l</link><description><![CDATA[<b>$d</b>]]></description><pubDate>Mon, 14 Dec 2026 10:00:00 +0600</pubDate></item>"
        } + "</channel></rss>")
    private fun spec(path: String = "/feed", kind: SourceKind = SourceKind.FEED, section: Boolean = false) =
        SourceSpec(1, base + path, "Dhaka Desk", kind, setOf(server.hostName), section)
    private fun collect(s: SourceSpec = spec(), known: Map<String, KnownArticle> = emptyMap()) =
        runBlocking { reader.collect(s, known = { known[it] }) }

    @Test fun normalizesUrls() {
        assertEquals("https://example.com/a?id=2", Urls.normalize("https://EXAMPLE.com:443/a/?utm_source=x&id=2&fbclid=9#top"))
        assertEquals("https://example.com/", Urls.normalize("https://example.com"))
        assertEquals("https://example.com/news", Urls.fromInput(" example.com/news "))
        assertNull(Urls.fromInput("not a site"))
        assertNull(Urls.fromInput("ftp://example.com"))
        assertNull(Urls.fromInput("https://user:pw@example.com"))
    }

    @Test fun sectionBoundary() {
        val s = "https://e.com/business/".toHttpUrl()
        assertTrue(Urls.inSection("https://e.com/business/a-b-c".toHttpUrl(), s))
        assertFalse(Urls.inSection("https://e.com/businesses/a".toHttpUrl(), s))
        assertTrue(Urls.inSection("https://e.com/x".toHttpUrl(), "https://e.com/".toHttpUrl()))
    }

    @Test fun robotsRules() {
        val r = Robots.parse("User-agent: *\nDisallow: /private\nAllow: /private/ok\nDisallow: /*.pdf$\nCrawl-delay: 2\n\nUser-agent: Other\nDisallow: /", "MyNewsAgent")
        assertTrue(r.allows("/news")); assertFalse(r.allows("/private/x")); assertTrue(r.allows("/private/ok/1"))
        assertFalse(r.allows("/a/b.pdf")); assertTrue(r.allows("/a/b.pdf?x")); assertEquals(2000, r.crawlDelayMs)
        assertFalse(Robots.parse("User-agent: *\nAllow: /\nUser-agent: mynewsagent\nDisallow: /", "MyNewsAgent").allows("/x"))
    }

    @Test fun dates() {
        val t = 1797220800000L // 2026-12-14T04:00:00Z
        for (s in listOf("Mon, 14 Dec 2026 10:00:00 +0600", "Mon, 14 Dec 2026 04:00:00 GMT", "2026-12-14T04:00:00Z", "2026-12-14T10:00:00+06:00", "2026-12-14T10:00:00+0600", "13 Dec 2026 23:00 EST"))
            assertEquals(t, Dates.parse(s), s)
        assertNull(Dates.parse("yesterday"))
    }

    @Test fun atomFeed() {
        val f = FeedParser.parse("""<feed xmlns="http://www.w3.org/2005/Atom"><title>T</title><entry><title type="html">A &amp;amp; B</title>
            <link rel="self" href="/self"/><link rel="alternate" href="/a?utm_medium=rss"/><updated>2026-12-14T04:00:00Z</updated><summary>S</summary></entry></feed>""".toByteArray(), null, "https://e.com/feed".toHttpUrl())!!
        assertEquals(Candidate("https://e.com/a", "A & B", 1797220800000L, "S"), f.items.single())
    }

    @Test fun readsFeedArticlesAndStripsFurniture() {
        routes["/feed"] = feed(Triple("$base/a?utm_source=rss", "Same-day payouts", "Short"))
        routes["/a"] = page()
        val a = collect().articles.single()
        assertEquals("$base/a", a.url)
        assertFalse(a.excerptOnly)
        assertTrue("50 shops" in a.text)
        assertFalse("Bangla QR" in a.text); assertFalse("alert" in a.text); assertFalse("Sport" in a.text)
    }

    @Test fun skipsUnchangedAndRereadsEdited() {
        routes["/feed"] = feed(Triple("$base/a", "Title", "Short")); routes["/a"] = page()
        val first = collect().articles.single()
        val known = mapOf(first.url to KnownArticle(first.listingHash, System.currentTimeMillis(), false))
        assertEquals(0, collect(known = known).articles.size)
        routes["/feed"] = feed(Triple("$base/a", "Title", "Corrected")); routes["/a"] = page("").also { it.setBody(it.getBody()!!.readUtf8().replace("50 shops", "80 shops")) }
        val edited = collect(known = known).articles.single()
        assertNotEquals(first.contentHash, edited.contentHash)
    }

    @Test fun sameTextGivesSameHash() = assertEquals(Text.contentHash("Pilot starts  Monday."), Text.contentHash("pilot starts monday"))

    @Test fun unapprovedRedirectIsNotFollowed() {
        val other = MockWebServer().apply { start() }
        val target = "http://127.0.0.1:${other.port}/a"
        routes["/feed"] = feed(Triple("$base/a", "Title", "Excerpt text"))
        routes["/a"] = MockResponse().setResponseCode(302).setHeader("Location", target)
        val s = spec().copy(approvedHosts = setOf(server.hostName))
        val r = collect(s)
        if (server.hostName != "127.0.0.1") {
            assertEquals(setOf("127.0.0.1"), r.pendingHosts)
            assertEquals(0, other.requestCount)
            assertTrue(r.articles.single().excerptOnly)
        }
        other.shutdown()
    }

    @Test fun restrictedPagesBecomeExcerpts() {
        routes["/robots.txt"] = MockResponse().setBody("User-agent: *\nDisallow: /secret")
        routes["/feed"] = feed(Triple("$base/secret/a", "One", "First excerpt"), Triple("$base/pay", "Two", "Second excerpt"), Triple("$base/wall", "Three", "Third excerpt"))
        routes["/pay"] = MockResponse().setResponseCode(403)
        routes["/wall"] = html("<article>" + "<p>$story</p>".repeat(5) + "</article>", "<script type=\"application/ld+json\">{\"isAccessibleForFree\":false}</script>")
        val r = collect()
        assertEquals(listOf("First excerpt", "Second excerpt", "Third excerpt"), r.articles.map { it.text })
        assertTrue(r.articles.all { it.excerptOnly })
        assertEquals(2, r.restricted)
        val paths = (1..server.requestCount).map { server.takeRequest().path }
        assertFalse("/secret/a" in paths)
    }

    @Test fun requestsCarryNothingPersonal() {
        routes["/feed"] = feed(Triple("$base/a", "Title", "Short")); routes["/a"] = page().setHeader("Set-Cookie", "id=1")
        collect(); collect()
        repeat(server.requestCount) {
            val r = server.takeRequest()
            assertNull(r.getHeader("Cookie")); assertNull(r.getHeader("Referer"))
        }
    }

    @Test fun listingPageAndSections() {
        routes["/business"] = html("""<nav><a href="/business/menu-item-that-is-long-enough">Menu item that is long enough to pass</a></nav>
            <article><h2><a href="/business/shops-get-faster-payouts">Shops get faster payouts</a></h2><time datetime="2026-12-14T04:00:00Z"></time></article>
            <h2><a href="/sport/team-wins-the-final-match">Team wins the final match</a></h2>
            <a href="https://elsewhere.example/business/some-other-long-story">A long headline on somebody else's site</a>""", "<meta property=\"og:site_name\" content=\"Desk\">")
        routes["/business/shops-get-faster-payouts"] = page()
        routes["/sport/team-wins-the-final-match"] = page()
        val p = assertIs<PreviewResult.Ok>(runBlocking { reader.preview("$base/business") }).preview
        assertEquals("Desk", p.publisher); assertEquals(1, p.outsideSection)
        assertEquals(listOf("Shops get faster payouts"), p.headlines.map { it.title })
        assertEquals(1, collect(spec("/business", SourceKind.PAGE, true)).articles.size)
        assertEquals(2, collect(spec("/business", SourceKind.PAGE, false)).articles.size)
    }

    @Test fun previewFindsFeedAndListsItsHosts() {
        routes["/"] = html("<p>x</p>", "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"/feed\">")
        routes["/feed"] = feed(Triple("https://articles.example/one", "One", "x"))
        val p = assertIs<PreviewResult.Ok>(runBlocking { reader.preview("$base/") }).preview
        assertEquals(SourceKind.FEED, p.kind); assertEquals("Dhaka Desk", p.publisher)
        assertTrue("articles.example" in p.hosts)
    }

    @Test fun busySiteIsLeftAlone() {
        routes["/feed"] = MockResponse().setResponseCode(429).setHeader("Retry-After", "600")
        collect(); val n = server.requestCount
        assertTrue(collect().error!!.contains("wait")); assertEquals(n, server.requestCount)
    }

    @Test fun serverErrorIsReported() {
        routes["/feed"] = MockResponse().setResponseCode(500)
        assertTrue(collect().error!!.contains("500"))
    }

    @Test fun banglaSectionPageAndArticle() {
        val headline = "দোকানে একই দিনে ওয়ালেটের টাকা পাবেন ব্যবসায়ীরা"
        val body = "বাংলাদেশের একটি ওয়ালেট সেবাদাতা অংশগ্রহণকারী দোকানে একই দিনে টাকা পরিশোধ পরীক্ষা করছে। সোমবার শুরু হওয়া এই কার্যক্রমে ৫০টি দোকান থাকছে।"
        routes["/business"] = html("""<nav><a href="/business/abcd1234ef">মেনু থেকে অন্য একটি পাতার দীর্ঘ লিংক</a></nav>
            <div><h3><a href="/business/bank/5w8zs6mhr5">$headline</a></h3></div>
            <a href="/business/953803/%E0%A6%AC%E0%A6%BE%E0%A6%82%E0%A6%B2%E0%A6%BE">বাংলা কিউআরে যুক্ত হলো আরও একটি প্রতিষ্ঠান</a><a href="/topic/bkash">বিকাশ নিয়ে সব খবর একসঙ্গে এখানে পড়ুন</a>""")
        val story = html("<article><h1>$headline</h1><p>নিজস্ব প্রতিবেদক, ঢাকা</p>" + (1..4).joinToString("") { "<p>$body</p><p>অনুচ্ছেদ নম্বর $it আরও কিছু তথ্য যোগ করে।</p>" } + "</article><footer><p>আমরা বাংলা কিউআর গ্রহণ করি সব দোকানে।</p></footer>")
        routes["/business/bank/5w8zs6mhr5"] = story
        val r = collect(spec("/business", SourceKind.PAGE, true)).articles
        assertEquals(setOf(Text.clean(headline), "বাংলা কিউআরে যুক্ত হলো আরও একটি প্রতিষ্ঠান"), assertIs<PreviewResult.Ok>(runBlocking { reader.preview("$base/business") }).preview.headlines.map { it.title }.toSet())
        val a = r.single { it.title == Text.clean(headline) }
        assertTrue(a.text.startsWith(Text.clean(body).substringBefore('।'))); assertFalse("কিউআর" in a.text); assertFalse(a.excerptOnly)
    }

    @Test fun headlinesDrawnByScript() {
        routes["/business"] = html("<div id=app></div><script type=\"application/json\">{\"items\":[{\"story\":{\"headline\":\"পাটপণ্যে ভারতের নতুন শুল্ক\",\"url\":\"$base/business/industry/3lia117z17\",\"published-at\":1798476913577}},{\"headline\":[\"x\"]},{\"headline\":\"Somebody else's story\",\"url\":\"https://other.example/a-b-c-d\"}]}</script>")
        val h = assertIs<PreviewResult.Ok>(runBlocking { reader.preview("$base/business") }).preview.headlines.single()
        assertEquals(1798476913577L, h.publishedAt); assertEquals(Text.clean("পাটপণ্যে ভারতের নতুন শুল্ক"), h.title)
    }

    @Test fun storyCutIntoBlocksIsReadWhole() {
        routes["/feed"] = feed(Triple("$base/a", "Title", "x"))
        routes["/a"] = html("<div class=page><div class=story>" + listOf("The first block says the pilot starts Monday.", "The second block is by far the longest one and says that 50 shops take part in it. ".repeat(5), "The third block quotes the central bank on the matter.").joinToString("<div>Advertisement</div>") { "<div class=card><div><p>$it</p></div></div>" } + "</div><div class=other><a href=/x>Another headline</a></div></div>")
        val t = collect().articles.single().text
        assertTrue(t.startsWith("The first block")); assertTrue("third block" in t); assertFalse("Another" in t)
    }

    @Test fun stopsOpeningArticlesWhenTimeIsUp() {
        routes["/feed"] = feed(Triple("$base/a", "One", "x"), Triple("$base/b", "Two", "x")); routes["/a"] = page(); routes["/b"] = page()
        assertEquals(0, runBlocking { reader.collect(spec(), until = 0, known = { null }) }.articles.size)
    }

    @Test fun suggestionsAreUsable() {
        for (lang in Lang.entries) {
            val ideas = Suggestions.interests(lang)
            assertEquals(ideas.size, ideas.map { it.name }.toSet().size)
            for (i in ideas) { assertEquals(lang, Suggestions.languageOf(i.description), i.name); assertTrue(i.keywords.size >= 3 && i.keywords.none { it.isEmpty() }, i.name) }
            val sites = Suggestions.sites(lang)
            assertEquals(sites.size, sites.map { it.url }.toSet().size)
            for (s in sites) assertEquals(s.url, Urls.fromInput(s.url))
        }
        assertEquals(mapOf(Suggestions.BANGLADESH to 15, Suggestions.INTERNATIONAL to 5), Suggestions.topSites.groupingBy { it.group }.eachCount())
        for (s in Suggestions.topSites + Suggestions.refusedSites) assertEquals(s.url, Urls.fromInput(s.url))
        assertTrue("IPO" in Suggestions.keywordsFor("Share market", "")); assertTrue("বিকাশ" in Suggestions.keywordsFor("", "মোবাইল ব্যাংকিং নিয়ে খবর"))
        assertEquals(emptyList(), Suggestions.keywordsFor("", ""))
    }

    @Test fun banglaDatesAndSpelling() {
        assertEquals(Dates.parse("2026-12-28"), Dates.parse("২৮ ডিসেম্বর ২০২৬"))
        assertEquals(Dates.parse("2026-01-05"), Dates.parse("৫ জানুয়ারি, ২০২৬"))
        // The same word typed with one code point or two.
        assertEquals(Text.clean("\u09DF"), Text.clean("\u09AF\u09BC"))
        assertEquals(Text.contentHash("বড় খবর।"), Text.contentHash("বড\u09BC  খবর"))
        assertNotEquals(Text.contentHash("কল"), Text.contentHash("কাল"))
    }

    @Test fun changelogBeatsCodeBlock() {
        routes["/feed"] = feed(Triple("$base/r", "Release", "x"))
        routes["/r"] = html("<main><p>This release fixes several problems.</p><ul>" + (1..8).joinToString("") { "<li>Fix number $it for the payment timeout on slow phones</li>" } + "</ul><div><pre>" + "0a1b2c3d ".repeat(400) + "</pre></div></main>")
        val a = collect().articles.single()
        assertTrue("payment timeout" in a.text); assertFalse("0a1b2c3d" in a.text)
    }

    @Test fun readsStoriesThatArriveHiddenOrOnlyAsData() {
        val url = "https://news.example/a".toHttpUrl()
        val story = (1..4).joinToString("") { "<p>Paragraph $it of the story says something long enough to be read as real text by the app.</p>" }
        fun text(html: String) = PageReader.article(PageReader.parse(html.toByteArray(), "utf-8", url), url).text
        assertTrue("Paragraph 4" in text("<body><main>Loading</main><div hidden id=\"S:1\"><article>$story</article></div></body>"))
        assertEquals("", text("<body><div hidden id=\"menu\"><article>$story</article></div></body>"))
        val escaped = story.replace("<", "&lt;").replace(">", "&gt;")
        val fromData = text("<body><h1>T</h1><script type=\"application/ld+json\">{\"@type\":\"NewsArticle\",\"articleBody\":\"$escaped\"}</script></body>")
        assertEquals(4, fromData.lines().size); assertTrue(fromData.startsWith("Paragraph 1"))
    }
}
