package com.mynewsagent.app

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mynewsagent.app.data.ArticleRow
import com.mynewsagent.app.data.SourceRow
import com.mynewsagent.app.data.TopicRow
import com.mynewsagent.core.SourceKind
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.File
import java.security.KeyStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import kotlin.test.assertEquals

/** Drives the real screens. Pictures go to files/screens for a visual check. */
@RunWith(AndroidJUnit4::class)
class UiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()

    private fun shot(name: String) {
        ui.waitForIdle()
        val file = File(app.filesDir, "screens/$name.png").apply { parentFile!!.mkdirs() }
        // A slow device can fail to deliver a picture. The pictures are for people; the checks do not depend on them.
        val picture = (1..3).firstNotNullOfOrNull { InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() } ?: return
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun waitFor(text: String) = ui.waitUntil(60_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun setUpThenReadAnArticle() {
        runBlocking { app.db.clearAllTables() }
        waitFor("Set up your agent"); shot("1-start")
        ui.onNodeWithText("Describe an interest").performClick()
        waitFor("Add"); ui.onAllNodesWithText("Add")[0].performClick()
        waitFor("Write my own"); ui.onNodeWithText("Write my own").performClick()
        waitFor("New interest")
        ui.onNodeWithText("Name").performTextInput("Digital payments")
        ui.onNodeWithText("What matters to you").performTextInput("I follow changes affecting how merchants receive wallet payments in Bangladesh.")
        ui.onNodeWithText("Keyword or phrase").performTextInput("payouts, পরীক্ষা")
        ui.onAllNodesWithText("Add")[0].performClick()
        ui.onNodeWithText("5").performScrollTo().performClick(); shot("2-interest")
        ui.onNodeWithText("Save interest").performScrollTo().performClick()
        waitFor("Digital payments"); shot("3-interests")

        runBlocking {
            val id = app.dao.insert(SourceRow(url = "https://desk.example/feed", publisher = "Dhaka Desk", kind = SourceKind.FEED, approvedHosts = "desk.example", lastSuccessAt = System.currentTimeMillis() - 600_000, lastCheckedAt = 1, pendingHosts = "money.desk.example"))
            val text = "A wallet provider in Bangladesh is testing same-day payouts to participating shops. The pilot starts Monday and covers 50 shops."
            for ((i, t) in listOf("Wallet provider tests same-day payouts for shops", "Merchants to see payouts settle overnight").withIndex())
                app.dao.put(ArticleRow("https://desk.example/$i", id, t, "Dhaka Desk", System.currentTimeMillis() - (i + 2) * 3_600_000L, System.currentTimeMillis(), text, i == 1, "h$i", "l$i"))
            val bangla = "বাংলাদেশের একটি ওয়ালেট সেবাদাতা অংশগ্রহণকারী দোকানে একই দিনে টাকা পরিশোধ পরীক্ষা করছে। সোমবার শুরু হওয়া এই কার্যক্রমে ৫০টি দোকান থাকছে।"
            app.dao.put(ArticleRow("https://desk.example/bn", id, "দোকানে একই দিনে ওয়ালেটের টাকা পাবেন ব্যবসায়ীরা", "ঢাকা ডেস্ক", System.currentTimeMillis() - 3_600_000L, System.currentTimeMillis(), com.mynewsagent.core.Text.clean(bangla), false, "hb", "lb"))
            app.agent.rank(); app.agent.summarize()
        }
        ui.onNodeWithText("Sources").performClick(); waitFor("Dhaka Desk"); shot("4-sources")
        ui.onNodeWithText("Briefing").performClick(); waitFor("Wallet provider tests same-day payouts for shops"); waitFor("দোকানে একই দিনে ওয়ালেটের টাকা পাবেন ব্যবসায়ীরা"); shot("5-briefing")
        ui.onNodeWithText("Wallet provider tests same-day payouts for shops").performClick()
        waitFor("More details, quoted from the article"); shot("6-article")
        ui.onNodeWithText("Read original").assertIsDisplayed()
        ui.onNodeWithContentDescription("Save").performClick(); ui.onNodeWithContentDescription("Back").performClick()
        waitFor("News"); ui.onNodeWithText("Settings").performClick(); waitFor("Scheduled checks"); shot("7-settings")
        ui.onNodeWithText("Hourly").performClick()
        ui.waitUntil(30_000) { app.settings.state.value.intervalHours == 1 }
    }

    @Test fun chooseWithoutTyping() {
        runBlocking { app.db.clearAllTables() }
        app.settings.update { it.copy(excluded = emptyList()) }
        waitFor("Describe an interest"); ui.onNodeWithText("Describe an interest").performClick()
        waitFor("Add"); ui.onAllNodesWithText("Add")[0].performClick()
        waitFor("Add interests"); ui.onNodeWithText("English").performClick()
        // The twentieth common interest is there without "View more".
        list().performScrollToNode(hasText(com.mynewsagent.core.Suggestions.interests(com.mynewsagent.core.Lang.EN)[19].name)); shot("p0-twentieth")
        list().performScrollToNode(hasText("Digital payments"))
        ui.onNodeWithText("Digital payments").performClick(); waitFor("Add 1 interest"); shot("p1-interests")
        ui.onNodeWithText("বাংলা").performClick(); waitFor("কৃত্রিম বুদ্ধিমত্তা"); ui.onNodeWithText("কৃত্রিম বুদ্ধিমত্তা").performClick()
        waitFor("Add 2 interests"); list().performScrollToNode(hasText("View more")); ui.onNodeWithText("View more").performClick()
        list().performScrollToNode(hasText("শেয়ারবাজার".let(com.mynewsagent.core.Text::clean))); shot("p2-more")
        ui.onNodeWithText("Add 2 interests").performClick()
        waitFor("Never show"); assertEquals(setOf("Digital payments", "কৃত্রিম বুদ্ধিমত্তা"), runBlocking { app.dao.topicsNow().map { it.name }.toSet() })

        ui.onNodeWithText("View more").performClick(); waitFor("Done"); ui.onNodeWithText("English").performClick()
        waitFor("betting"); ui.onAllNodesWithText("betting").onLast().performClick()
        // Both the chip on the page behind and the one in the sheet must show the choice.
        ui.waitUntil(60_000) { ui.onAllNodes(hasText("betting") and isSelected()).fetchSemanticsNodes().size == 2 }
        ui.onAllNodesWithText("coupon").onLast().performClick()
        ui.waitUntil(60_000) { ui.onAllNodes(hasText("coupon") and isSelected()).fetchSemanticsNodes().size == 2 }
        Thread.sleep(1500); shot("p3-exclude")
        ui.onNodeWithText("Done").performClick()
        ui.waitUntil(30_000) { app.settings.state.value.excluded == listOf("betting", "coupon") }

        ui.onNodeWithText("Digital payments").performClick(); waitFor("Edit interest"); ui.onNodeWithText("Keyword or phrase").performScrollTo(); shot("p4-keywords")
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Sources").performClick(); waitFor("Where should your agent look?"); ui.onNodeWithText("Add").performClick()
        waitFor("Or choose from the top 20"); waitFor("Bangladesh (15)"); shot("p5-sites")
        ui.onNodeWithText("International (5)").performScrollTo(); shot("p6-international")
        ui.onNodeWithText("The Guardian").performScrollTo(); ui.onNodeWithText("New Age").performScrollTo(); shot("p7-refused")
        ui.onNodeWithText("বাংলা").performScrollTo().performClick()
        ui.onNodeWithText("View more").performScrollTo().performClick(); waitFor("প্রথম আলো: চাকরি")
        ui.onNodeWithText("প্রথম আলো: চাকরি").performScrollTo(); shot("p8-sections")
    }

    /** A real check against a small web site on the phone: watch it, see what matched, then read the story in the app. */
    @Test fun watchACheckAndReadInTheApp() {
        val server = MockWebServer().apply { useHttps(certificate(), false) }
        val slow = CountDownLatch(1)
        fun page(title: String, body: String) = MockResponse().setHeader("Content-Type", "text/html; charset=utf-8")
            .setBody("<html><body><h1>$title</h1><article>" + (1..5).joinToString("") { "<p>$body This is paragraph number $it of the story.</p>" } + "</article><a href=\"/next\">Next page</a></body></html>")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/feed" -> MockResponse().setBody("<rss><channel><title>T</title>" + listOf("/payout" to "Shops get wallet payouts the same day", "/cricket" to "Cricket team wins by six wickets", "/slow" to "Merchants wait for payout rules")
                    .mapIndexed { i, (p, t) -> "<item><title>$t</title><link>${server.url(p)}</link><pubDate>Tue, 29 Dec 2026 0${9 - i}:00:00 GMT</pubDate></item>" }.joinToString("") + "</channel></rss>")
                "/payout" -> page("Shops get wallet payouts the same day", "Shops in Dhaka now get payouts from a wallet provider within hours.")
                "/cricket" -> page("Cricket team wins by six wickets", "The home side chased the target with two overs left.")
                "/slow" -> { slow.await(120, TimeUnit.SECONDS); page("Merchants wait for payout rules", "New payout rules for merchants are expected soon.") }
                "/next" -> page("Second page", "Another page of the same site.")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        runBlocking {
            app.db.clearAllTables()
            app.settings.update { it.copy(excluded = emptyList()) }
            app.dao.insert(TopicRow(name = "Digital payments", description = "I follow wallet payments.", keywords = "payout"))
            app.dao.insert(SourceRow(url = server.url("/feed").toString(), publisher = "Dhaka Desk", kind = SourceKind.FEED, approvedHosts = server.hostName))
        }
        waitFor("Check now"); ui.onNodeWithText("Check now").performClick()
        // All headlines are listed, and the first match shows, while the last article is still loading.
        waitFor("Checking your sites"); waitFor("3 headlines found, 1 matched"); waitFor("Reading the article"); Thread.sleep(3_000); shot("c1-checking")
        slow.countDown()
        waitFor("Latest check"); waitFor("3 headlines found, 2 matched"); shot("c2-done")
        assertEquals(2, ui.onAllNodesWithText("Your words in the article: payout").fetchSemanticsNodes().size)
        waitFor("Not close to any of your interests")
        ui.onNodeWithContentDescription("Back").performClick()

        waitFor("News"); ui.onNodeWithText("News").performClick(); waitFor("Picked (2)"); shot("c3-news")
        ui.onNodeWithText("By site").performClick(); waitFor("Dhaka Desk (2)")
        ui.onNodeWithText("By interest").performClick(); waitFor("Digital payments (2)"); shot("c4-by-interest")
        ui.onNodeWithText("Shops get wallet payouts the same day").performClick()
        waitFor("More details, quoted from the article"); shot("c5-story")
        fun opened() = generateSequence { server.takeRequest(0, TimeUnit.SECONDS) }.count { it.path == "/payout" }
        opened()
        ui.onNodeWithText("Read original").performScrollTo().performClick()
        ui.waitUntil(120_000) { opened() > 0 }; Thread.sleep(20_000); shot("c6-browser")
        ui.onNodeWithContentDescription("Close").performClick(); waitFor("Read original")
        ui.onNodeWithContentDescription("Back").performClick(); waitFor("Digital payments (2)")
        server.shutdown()
        // With the site gone, the browser says so instead of showing a blank page.
        ui.onNodeWithText("Merchants wait for payout rules").performClick(); waitFor("Read original")
        ui.onNodeWithText("Read original").performScrollTo().performClick(); waitFor("This page did not open"); shot("c7-offline")
    }

    /** Needs a phone or an emulator whose own WebView works; Android's web engine crashes on software-only emulators. */
    @Test fun inAppBrowserShowsThePage() {
        val server = MockWebServer().apply { useHttps(certificate(), false) }
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody("<html><body><p>The story as the publisher shows it.</p></body></html>"))
        server.start()
        runBlocking {
            app.db.clearAllTables()
            app.dao.put(ArticleRow(server.url("/story").toString(), 1, "A story", "Dhaka Desk", null, System.currentTimeMillis(), "Text.", true, "h", "l", saved = true))
        }
        waitFor("News"); ui.onNodeWithText("News").performClick(); waitFor("Saved (1)"); ui.onNodeWithText("Saved (1)").performClick()
        waitFor("A story"); ui.onNodeWithText("A story").performClick(); waitFor("Read original")
        ui.onNodeWithText("Read original").performScrollTo().performClick()
        ui.waitUntil(120_000) { webText().contains("as the publisher shows it") }; shot("w1-browser")
        server.shutdown()
    }

    /** The text of the page shown in the in-app browser. */
    private fun webText(): String {
        var text = ""
        val done = CountDownLatch(1)
        ui.runOnUiThread {
            fun find(v: View): WebView? = v as? WebView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
            val web = find(ui.activity.window.decorView)
            if (web == null) done.countDown() else web.evaluateJavascript("document.body ? document.body.innerText : ''") { text = it; done.countDown() }
        }
        done.await(10, TimeUnit.SECONDS)
        return text
    }

    private fun certificate(): SSLSocketFactory {
        val keys = KeyStore.getInstance("PKCS12").apply { load(UiTest::class.java.getResourceAsStream("/test-server.p12"), "test".toCharArray()) }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, "test".toCharArray()) }
        return SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }.socketFactory
    }

    private fun list() = ui.onNode(hasScrollToNodeAction())
}
