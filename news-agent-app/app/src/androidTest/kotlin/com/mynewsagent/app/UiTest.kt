package com.mynewsagent.app

import android.graphics.Bitmap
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
import java.io.File
import kotlin.test.assertEquals

/** Drives the real screens. Pictures go to files/screens for a visual check. */
@RunWith(AndroidJUnit4::class)
class UiTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()

    private fun shot(name: String) {
        ui.waitForIdle()
        val file = File(app.filesDir, "screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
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
        waitFor("More details"); ui.onNodeWithText("More details").performClick()
        waitFor("More details, quoted from the article"); shot("6-article")
        ui.onNodeWithText("Read original").assertIsDisplayed()
        ui.onNodeWithContentDescription("Save").performClick(); ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Saved"); ui.onNodeWithText("Settings").performClick(); waitFor("Scheduled checks"); shot("7-settings")
        ui.onNodeWithText("Hourly").performClick()
        ui.waitUntil(30_000) { app.settings.state.value.intervalHours == 1 }
    }

    @Test fun chooseWithoutTyping() {
        runBlocking { app.db.clearAllTables() }
        app.settings.update { it.copy(excluded = emptyList()) }
        waitFor("Describe an interest"); ui.onNodeWithText("Describe an interest").performClick()
        waitFor("Add"); ui.onAllNodesWithText("Add")[0].performClick()
        waitFor("Add interests"); ui.onNodeWithText("English").performClick()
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
        waitFor("Or choose a site"); ui.onNodeWithText("বাংলা").performClick(); waitFor("প্রথম আলো"); shot("p5-sites")
        ui.onNodeWithText("View more").performScrollTo().performClick(); waitFor("প্রথম আলো: চাকরি")
        ui.onNodeWithText("প্রথম আলো: চাকরি").performScrollTo(); shot("p6-sites-more")
    }

    private fun list() = ui.onNode(hasScrollToNodeAction())
}
