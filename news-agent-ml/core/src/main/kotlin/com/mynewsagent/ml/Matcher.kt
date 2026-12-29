package com.mynewsagent.ml

import java.util.Collections
import kotlin.math.exp
import kotlin.math.ln

/**
 * Maps a raw similarity margin to 0..1 relevance.
 * [midpoint] is the margin that maps exactly to the 0.60 threshold; [slope] is how sharply it rises.
 */
data class Calibration(val midpoint: Double, val slope: Double) {
    fun relevance(margin: Double): Double =
        1.0 / (1.0 + exp(-(slope * (margin - midpoint) + ln(THRESHOLD / (1 - THRESHOLD)))))

    companion object { const val THRESHOLD = 0.60 }
}

/**
 * Exclusion, matching and ranking.
 *
 * Raw cosine similarity is poorly calibrated: some articles sit close to everything. Each score is therefore
 * the similarity to the user's topic minus the similarity to the closest of a fixed set of everyday news subjects.
 */
internal class Matcher(
    private val embedder: Embedder,
    private val calibration: Calibration,
    private val cache: EmbeddingCache,
) {
    private val background by lazy { BACKGROUND.map(embedder::embed) }
    private val banglaBackground by lazy { BANGLA_BACKGROUND.map(embedder::embed) }

    suspend fun rank(articles: List<Article>, preferences: Preferences, checkActive: () -> Unit): Briefing {
        val topics = preferences.topics.filter { embedder.supports(it.name + " " + it.description) }
            .map { it to embedder.embed(topicText(it)) }
        val ranked = ArrayList<RankedArticle>()
        val skipped = ArrayList<SkippedArticle>()
        for (article in articles) {
            checkActive()
            val full = article.title + "\n" + article.text
            if (preferences.excludedPhrases.any { Text.containsPhrase(full, it) }) {
                skipped += SkippedArticle(article, SkipReason.EXCLUDED)
                continue
            }
            if (!embedder.supports(full)) {
                skipped += SkippedArticle(article, SkipReason.UNSUPPORTED_LANGUAGE)
                continue
            }
            val vector = articleVector(article)
            fun nearest(subjects: List<FloatArray>) = subjects.map { dot(it, vector) }.sortedDescending().take(NEAREST).average()
            // Similarities run at different levels in each language, so compare a topic with subjects in its own.
            val english by lazy { nearest(background) }
            val bangla by lazy { nearest(banglaBackground) }
            val best = topics.mapNotNull { (topic, topicVector) ->
                val common = if (Text.isBangla(topicText(topic))) bangla else english
                val relevance = calibration.relevance(dot(topicVector, vector) - common)
                if (relevance < Calibration.THRESHOLD) return@mapNotNull null
                val hits = topic.keywords.filter { Text.containsPhrase(full, it) }
                RankedArticle(article, topic, relevance, hits, score(relevance, topic.priority, hits.isNotEmpty()), whyMatched(topic))
            }.maxByOrNull { it.score }
            if (best == null) skipped += SkippedArticle(article, SkipReason.NOT_RELEVANT) else ranked += best
        }
        ranked.sortWith(
            compareByDescending<RankedArticle> { it.score }.thenByDescending { it.article.publishedAtMillis ?: Long.MIN_VALUE },
        )
        return Briefing(ranked, skipped)
    }

    private suspend fun articleVector(article: Article): FloatArray {
        val text = articleText(article)
        val key = embedder.id + ":" + Text.sha256(text)
        return cache.get(key) ?: embedder.embed(text).also { cache.put(key, it) }
    }

    companion object {
        private const val NEAREST = 12

        fun score(relevance: Double, priority: Int, keywordHit: Boolean): Double =
            60 * relevance + 30 * (priority / 5.0) + if (keywordHit) 10 else 0

        /** Title and opening only, so that a passing mention further down cannot carry an article. */
        fun articleText(a: Article): String =
            a.title.trim().trimEnd('.') + ". " + Text.sentences(a.text).take(2).joinToString(" ")

        fun topicText(t: Topic): String = t.description.ifBlank { t.name }

        private val firstPerson = mapOf(
            "i" to "you", "i'm" to "you're", "i’m" to "you’re", "i've" to "you've", "i’ve" to "you’ve", "i'd" to "you'd",
            "i’d" to "you’d", "am" to "are", "my" to "your", "mine" to "yours", "me" to "you", "myself" to "yourself",
            "we" to "you", "our" to "your", "us" to "you",
        )

        /** Restates the user's own words in the second person. Never draws on the article. */
        fun whyMatched(topic: Topic): String {
            val first = Text.sentences(topic.description).firstOrNull() .orEmpty()
            // Turning Bangla into the second person also changes its verbs, so name the interest instead.
            if (Text.isBangla(topicText(topic))) return "আপনার আগ্রহের বিষয়: ${topic.name}।"
            if (first.isEmpty()) return "You follow ${topic.name}."
            val opensInFirstPerson = Regex("(?i)^I(?:['’](?:m|ve|d))?\\b").containsMatchIn(first)
            if (!opensInFirstPerson) return "You follow ${topic.name}: ${first.replaceFirstChar { if (first.drop(1).firstOrNull()?.isLowerCase() == true) it.lowercaseChar() else it }}"
            val swapped = Regex("[\\p{L}\\p{M}]+(?:['’][\\p{L}]+)?").replace(first) { m ->
                // "US" the country must not become "you".
                if (m.value == "US") m.value else firstPerson[m.value.lowercase()] ?: m.value
            }
            return swapped.replaceFirstChar { it.uppercaseChar() }.let { if (it.last() in ".!?") it else "$it." }
        }

        val BACKGROUND = listOf(
            "Football league results and player transfers.", "Tennis and athletics championships.",
            "Film and television releases and celebrity news.", "Recipes, restaurants and cooking tips.",
            "Fashion trends and beauty products.", "Holiday travel destinations, hotels and flights.",
            "Parliament debates, elections and political parties.", "Foreign policy, diplomacy and visits between leaders.",
            "Court rulings, police investigations and crime.", "Stock markets, interest rates, inflation and the economy.",
            "Company profits and quarterly earnings.", "House prices, rents and property development.",
            "School exams, universities and teachers.", "Books, museums and art exhibitions.", "Music albums and concerts.",
            "Consumer gadget reviews and buying guides.", "Video games and consoles.",
            "Computer software and internet services.", "Road traffic, buses, trains and public transport.",
            "Oil, gas and electricity supply.", "Farming, crops and food prices.", "Wildlife, forests and conservation.",
            "Weather forecasts and air pollution.", "Medical research and hospital care.", "Fitness, diet and wellbeing.",
            "Workers' pay, strikes and trade unions.", "Religion, festivals and community events.",
            "Government budgets, taxes and public works.", "Physics, chemistry and scientific discoveries.",
            "War, armed forces and defence.",
        )

        /** The same subjects in Bangla. */
        val BANGLA_BACKGROUND = listOf(
            "ফুটবল লিগের ফল ও খেলোয়াড় বদল।", "টেনিস ও অ্যাথলেটিকস প্রতিযোগিতা।",
            "সিনেমা, টেলিভিশন ও তারকাদের খবর।", "রান্না, রেসিপি ও রেস্তোরাঁ।",
            "ফ্যাশন ও রূপচর্চা।", "ভ্রমণ, হোটেল ও বিমানযাত্রা।",
            "সংসদ, নির্বাচন ও রাজনৈতিক দল।", "পররাষ্ট্রনীতি, কূটনীতি ও নেতাদের সফর।",
            "আদালতের রায়, পুলিশি তদন্ত ও অপরাধ।", "শেয়ারবাজার, সুদহার, মূল্যস্ফীতি ও অর্থনীতি।",
            "কোম্পানির মুনাফা ও আর্থিক প্রতিবেদন।", "বাড়ির দাম, ভাড়া ও আবাসন।",
            "স্কুলের পরীক্ষা, বিশ্ববিদ্যালয় ও শিক্ষক।", "বই, জাদুঘর ও চিত্রপ্রদর্শনী।",
            "গান ও কনসার্ট।", "নতুন ফোন ও যন্ত্রপাতির পর্যালোচনা।",
            "ভিডিও গেম।", "কম্পিউটার সফটওয়্যার ও ইন্টারনেট সেবা।",
            "সড়ক, বাস, ট্রেন ও গণপরিবহন।", "তেল, গ্যাস ও বিদ্যুৎ সরবরাহ।",
            "কৃষি, ফসল ও খাদ্যের দাম।", "বন্য প্রাণী, বন ও পরিবেশ সংরক্ষণ।",
            "আবহাওয়ার পূর্বাভাস ও বায়ুদূষণ।", "চিকিৎসা গবেষণা ও হাসপাতালের সেবা।",
            "ব্যায়াম, খাদ্যাভ্যাস ও সুস্থতা।", "শ্রমিকদের বেতন, ধর্মঘট ও শ্রমিক সংগঠন।",
            "ধর্ম, উৎসব ও সামাজিক অনুষ্ঠান।", "সরকারি বাজেট, কর ও উন্নয়নকাজ।",
            "পদার্থবিজ্ঞান, রসায়ন ও বৈজ্ঞানিক আবিষ্কার।", "যুদ্ধ, সেনাবাহিনী ও প্রতিরক্ষা।",
        )
    }
}

/** Least-recently-used, in memory. */
class MemoryEmbeddingCache(private val capacity: Int = 2000) : EmbeddingCache {
    private val map = Collections.synchronizedMap(object : LinkedHashMap<String, FloatArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>) = size > capacity
    })
    override suspend fun get(key: String) = map[key]
    override suspend fun put(key: String, value: FloatArray) { map[key] = value }
}
