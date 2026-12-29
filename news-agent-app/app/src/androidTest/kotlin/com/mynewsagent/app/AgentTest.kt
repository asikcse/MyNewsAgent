package com.mynewsagent.app

import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.mynewsagent.app.agent.Agent
import com.mynewsagent.app.agent.Look
import com.mynewsagent.app.agent.ModelFiles
import com.mynewsagent.app.agent.Notifier
import com.mynewsagent.app.data.DbEmbeddingCache
import com.mynewsagent.app.data.NewsDb
import com.mynewsagent.app.data.RankState
import com.mynewsagent.app.data.Settings
import com.mynewsagent.app.data.SettingsState
import com.mynewsagent.app.data.SourceRow
import com.mynewsagent.app.data.TopicRow
import com.mynewsagent.core.SourceKind
import com.mynewsagent.core.SourceReader
import com.mynewsagent.core.Text
import com.mynewsagent.core.WebClient
import com.mynewsagent.ml.ModelSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fetching, storage, ranking state and notifications together, with a real database and a local web server. */
@RunWith(AndroidJUnit4::class)
class AgentTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val server = MockWebServer()
    private val routes = HashMap<String, () -> MockResponse>()
    private val engine = FakeEngine()
    private lateinit var db: NewsDb
    private var installed: String? = null
    private lateinit var agent: Agent
    private lateinit var settings: Settings
    private val dao get() = db.dao()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = routes[request.path]?.invoke() ?: MockResponse().setResponseCode(404)
        }
        server.start()
        db = Room.inMemoryDatabaseBuilder(context, NewsDb::class.java).build()
        settings = Settings(context).apply { update { SettingsState() } }
        agent = Agent(db, settings, SourceReader(WebClient(minDelayMs = 0, allowHttp = true)), engine, { installed })
    }

    @After fun tearDown() { db.close(); server.shutdown() }

    private fun url(p: String) = server.url(p).toString()
    private fun article(path: String, body: String) {
        routes[path] = { MockResponse().setHeader("Content-Type", "text/html").setBody("<article>" + (1..5).joinToString("") { "<p>$body Paragraph number $it adds more.</p>" } + "</article>") }
    }
    private fun feed(vararg items: Pair<String, String>) {
        routes["/feed"] = { MockResponse().setBody("<rss><channel><title>T</title>" + items.joinToString("") { "<item><title>${it.second}</title><link>${url(it.first)}</link></item>" } + "</channel></rss>") }
    }
    private suspend fun source() = dao.insert(SourceRow(url = url("/feed"), publisher = "Desk", kind = SourceKind.FEED, approvedHosts = server.hostName))
    private suspend fun topic(name: String = "Payments", word: String = "payout", priority: Int = 5) =
        dao.insert(TopicRow(name = name, description = "I follow $name", keywords = word, priority = priority))
    private suspend fun run() { agent.fetchAll(); agent.rank(); agent.summarize() }
    private suspend fun briefing() = dao.briefing().first()

    @Test fun wholePath() = runBlocking<Unit> {
        source(); topic()
        article("/a", "Shops get payout money the same day in Dhaka."); article("/b", "The cricket team won by six wickets.")
        feed("/a?utm_source=x" to "Payout news", "/b" to "Cricket")
        run()
        val a = briefing().single()
        assertEquals(url("/a"), a.url); assertEquals("Payments", a.topicName); assertNotNull(a.summary)
        assertNull(agent.details(a.url)); assertNotNull(dao.article(a.url)!!.details)
        assertEquals(RankState.NOT_RELEVANT, dao.article(url("/b"))!!.state)
    }

    @Test fun checkShowsWhatBecameOfEachHeadline() = runBlocking<Unit> {
        source(); topic(); settings.update { it.copy(excluded = listOf("lottery")) }
        article("/a", "Shops get payout money."); article("/copy", "Shops get payout money."); article("/b", "Cricket."); article("/c", "A payout lottery.")
        routes["/gone"] = { MockResponse().setResponseCode(500) }
        feed("/a" to "Payout news", "/copy" to "Payout again", "/b" to "Cricket", "/c" to "Lottery", "/gone" to "Broken")
        agent.fetchAll(matching = true)
        val a = agent.log.value.found[url("/a")]!!
        assertEquals(Look.MATCHED, a.look, "matched before the last step"); assertEquals("Payments", a.topic); assertEquals(listOf("payout"), a.words)
        agent.rank(); agent.finishLog()
        fun look(p: String) = agent.log.value.found[url(p)]!!.look
        assertEquals(listOf(Look.MATCHED, Look.DUPLICATE, Look.NOT_MATCHED, Look.EXCLUDED, Look.NOT_READ), listOf("/a", "/copy", "/b", "/c", "/gone").map(::look))
        // A second check costs no article requests, yet still explains every headline.
        agent.fetchAll(matching = true); agent.rank(); agent.finishLog()
        assertEquals(5, agent.log.value.found.size); assertEquals(Look.MATCHED, look("/a")); assertEquals(Look.DUPLICATE, look("/copy"))
        settings.update { it.copy(excluded = emptyList()) }
    }

    @Test fun sameTextAtTwoAddressesIsShownOnce() = runBlocking<Unit> {
        source(); topic(); article("/a", "Same payout text."); article("/copy", "Same payout text."); feed("/a" to "One", "/copy" to "One again")
        run(); assertEquals(1, briefing().size)
        val requests = server.requestCount
        run(); assertEquals(requests + 1, server.requestCount, "only the feed is read again")
    }

    @Test fun editedArticleKeepsSavedAndReadButGetsNewSummary() = runBlocking<Unit> {
        source(); topic(); article("/a", "Old payout text."); feed("/a" to "One"); run()
        val u = url("/a"); dao.setSaved(u, true); dao.setRead(u, true)
        article("/a", "New payout text."); feed("/a" to "One, corrected"); run()
        val row = dao.article(u)!!
        assertTrue(row.saved && row.read); assertTrue("New" in row.summary!!); assertEquals("One, corrected", row.title)
    }

    @Test fun preferencesReRankWithoutNetwork() = runBlocking<Unit> {
        source(); topic(); article("/a", "A payout story."); feed("/a" to "One"); run()
        server.shutdown()
        val t = dao.topicsNow().single()
        val before = dao.article(url("/a"))!!.score
        dao.update(t.copy(priority = 1)); agent.rank()
        assertTrue(dao.article(url("/a"))!!.score < before)
        settings.update { it.copy(excluded = listOf("payout")) }; agent.rank()
        assertEquals(0, briefing().size)
        settings.update { it.copy(excluded = emptyList()) }
    }

    @Test fun offlineKeepsBriefingAndReportsError() = runBlocking<Unit> {
        val id = source(); topic(); article("/a", "A payout story."); feed("/a" to "One"); run()
        val success = dao.source(id)!!.lastSuccessAt
        routes["/feed"] = { MockResponse().setResponseCode(500) }
        assertEquals(0 to 1, agent.fetchAll()); agent.rank()
        assertEquals(1, briefing().size)
        assertNotNull(dao.source(id)!!.lastError); assertEquals(success, dao.source(id)!!.lastSuccessAt)
    }

    @Test fun modelFailureLeavesHeadlinesUnranked() = runBlocking<Unit> {
        source(); topic(); article("/a", "A payout story."); feed("/a" to "One"); engine.fail = true
        agent.fetchAll(); assertFalse(agent.rank())
        assertNotNull(agent.modelProblem.value); assertEquals(1, dao.unranked().first().size); assertNull(dao.article(url("/a"))!!.summary)
        engine.fail = false; assertTrue(agent.rank()); assertNull(agent.modelProblem.value); assertEquals(1, briefing().size)
    }

    @Test fun removingSourceKeepsSavedArticles() = runBlocking<Unit> {
        val id = source(); topic(); article("/a", "A payout story."); article("/b", "Another payout story."); feed("/a" to "One", "/b" to "Two"); run()
        dao.setSaved(url("/a"), true); dao.deleteSource(id)
        assertNotNull(dao.article(url("/a"))); assertNull(dao.article(url("/b")))
    }

    @Test fun notifiesOnceAboveThresholdAndWaitsForMorning() = runBlocking<Unit> {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancelAll()
        suspend fun titles(expected: Int): List<String?> {
            for (i in 1..50) { if (manager.activeNotifications.size == expected) break; delay(100) }
            return manager.activeNotifications.map { it.notification.extras.getString("android.title") }
        }
        val notifier = Notifier(context, dao)
        source(); topic(); topic("Sport", "cricket", 1)
        article("/a", "A payout story."); article("/b", "A cricket story."); feed("/a" to "Payout news", "/b" to "Cricket"); run()
        val s = SettingsState(notifyMinPriority = 3)
        notifier.newMatches(s, hour = 23); assertEquals(emptyList(), titles(0))
        notifier.newMatches(s, hour = 8); assertEquals(listOf<String?>("Payout news"), titles(1))
        manager.cancelAll(); titles(0)
        notifier.newMatches(s, hour = 9); delay(1_000); assertEquals(emptyList(), titles(0))
    }

    @Test fun quietHours() {
        val s = SettingsState()
        assertTrue(s.isQuiet(23)); assertTrue(s.isQuiet(6)); assertFalse(s.isQuiet(7)); assertFalse(s.copy(quietHours = false).isQuiet(23))
    }

    @Test fun embeddingCacheRoundTrip() = runBlocking<Unit> {
        val c = DbEmbeddingCache(dao); val v = floatArrayOf(0.25f, -1f, 3.5f)
        c.put("k", v); assertContentEquals(v, c.get("k")!!); assertNull(c.get("other"))
    }

    @Test fun modelDownloadResumesVerifiesAndDeletes() = runBlocking<Unit> {
        val data = ByteArray(700_000) { (it * 31).toByte() }
        val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        val dir = File(context.cacheDir, "m").apply { deleteRecursively(); mkdirs() }
        File(dir, "m.bin.part").writeBytes(data.copyOf(200_000))
        val requests = mutableListOf<String?>()
        routes["/m"] = { MockResponse().setResponseCode(206).setBody(Buffer().write(data, 200_000, 500_000)) }
        fun files(sha: String) = ModelFiles(dir, listOf(ModelSpec("m", "M", "m.bin", url("/m"), data.size.toLong(), sha, "x")), OkHttpClient()) { requests += it?.name }
        val m = files(hash)
        assertIs<ModelFiles.Outcome.Done>(m.download("m") { }); assertNotNull(m.installed.value); assertContentEquals(data, m.file()!!.readBytes())
        assertEquals("bytes=200000-", server.takeRequest().getHeader("Range"))
        m.delete(); assertNull(m.file()); assertEquals(listOf("m.bin", null), requests)
        routes["/m"] = { MockResponse().setBody(Buffer().write(data)) }
        assertIs<ModelFiles.Outcome.Failed>(files(Text.sha256("wrong")).download("m") { }); assertEquals(0, dir.list()!!.size)
    }

    @Test fun copiedSummaryIsRetriedOncePerModel() = runBlocking<Unit> {
        source(); topic(); article("/a", "A payout story."); feed("/a" to "One"); run()
        assertEquals(0, dao.needSummary(9, null).size)
        installed = "small"; assertEquals(1, dao.needSummary(9, "small").size)
        agent.summarize(); assertEquals(0, dao.needSummary(9, "small").size)
        assertEquals(1, dao.needSummary(9, "large").size)
    }
}
