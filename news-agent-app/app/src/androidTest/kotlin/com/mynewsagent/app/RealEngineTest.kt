package com.mynewsagent.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mynewsagent.ml.Article
import com.mynewsagent.ml.MlResult
import com.mynewsagent.ml.NewsAgent
import com.mynewsagent.ml.Preferences
import com.mynewsagent.ml.Topic
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The acceptance example from CONTEXT.md, on the packaged matching model rather than the fake. */
@RunWith(AndroidJUnit4::class)
class RealEngineTest {
    @Test fun matchesTheExampleAndRejectsTheShoppingGuide() = runBlocking<Unit> {
        NewsAgent.create(InstrumentationRegistry.getInstrumentation().targetContext).use { engine ->
            val topic = Topic("1", "Digital payments", "I follow changes affecting how merchants receive wallet payments in Bangladesh.", listOf("Bangla QR", "merchant settlement"), 5)
            val pilot = Article("p", "https://e.com/p", "Wallet provider tests same-day payouts for shops", "A wallet provider in Bangladesh is testing same-day payouts to participating shops. The pilot starts Monday and covers 50 shops.")
            val guide = Article("g", "https://e.com/g", "The best winter jackets to buy this week", "We compared ten winter jackets for warmth and price. The wool coat was our favourite. You can pay in store with Bangla QR.")
            val briefing = assertIs<MlResult.Ok<com.mynewsagent.ml.Briefing>>(engine.rank(listOf(pilot, guide), Preferences(listOf(topic)))).value
            assertEquals(listOf("p"), briefing.ranked.map { it.article.id })
            val summary = assertIs<MlResult.Ok<com.mynewsagent.ml.Summary>>(engine.summarize(pilot)).value
            assertTrue("50 shops" in summary.text)
        }
    }

    @Test fun matchesBanglaBothWays() = runBlocking<Unit> {
        NewsAgent.create(InstrumentationRegistry.getInstrumentation().targetContext).use { engine ->
            val about = "বাংলাদেশে ব্যবসায়ীরা কীভাবে ওয়ালেট পেমেন্টের টাকা পান, সে বিষয়ের পরিবর্তন আমি অনুসরণ করি।"
            val english = Topic("en", "Digital payments", "I follow changes affecting how merchants receive wallet payments in Bangladesh.", priority = 5)
            val bangla = Topic("bn", "ডিজিটাল পেমেন্ট", about, priority = 5)
            val pilot = Article("p", "https://e.com/p", "দোকানে একই দিনে ওয়ালেটের টাকা পাবেন ব্যবসায়ীরা", "বাংলাদেশের একটি ওয়ালেট সেবাদাতা অংশগ্রহণকারী দোকানে একই দিনে টাকা পরিশোধ পরীক্ষা করছে। সোমবার শুরু হওয়া এই কার্যক্রমে ৫০টি দোকান থাকছে।")
            val cricket = Article("c", "https://e.com/c", "ছয় উইকেটে জিতল বাংলাদেশ", "মিরপুরে সিরিজের শেষ ম্যাচে বাংলাদেশ ছয় উইকেটে জিতেছে। অধিনায়ক বোলারদের প্রশংসা করেছেন।")
            for (topic in listOf(english, bangla)) {
                val b = assertIs<MlResult.Ok<com.mynewsagent.ml.Briefing>>(engine.rank(listOf(pilot, cricket), Preferences(listOf(topic)))).value
                assertEquals(listOf("p"), b.ranked.map { it.article.id }, topic.id)
            }
            assertTrue("৫০টি" in assertIs<MlResult.Ok<com.mynewsagent.ml.Summary>>(engine.summarize(pilot)).value.text)
        }
    }
}
