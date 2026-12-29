package com.mynewsagent.app

import com.mynewsagent.ml.*
import java.io.File

/** Keyword-only fake so these tests exercise the app, not the model. */
class FakeEngine : NewsAgentEngine {
    var fail = false
    var rankCalls = 0
    override var canGenerate = false
    override suspend fun setLanguageModel(file: File?) { canGenerate = file != null }

    override suspend fun rank(articles: List<Article>, preferences: Preferences): MlResult<Briefing> {
        rankCalls++
        if (fail) return MlResult.Unavailable(MlResult.Reason.MODEL_FAILED, "Stand-in failure")
        val ranked = mutableListOf<RankedArticle>()
        val skipped = mutableListOf<SkippedArticle>()
        for (a in articles) {
            val text = "${a.title} ${a.text}".lowercase()
            if (preferences.excludedPhrases.any { it.lowercase() in text }) { skipped += SkippedArticle(a, SkipReason.EXCLUDED); continue }
            val best = preferences.topics.mapNotNull { t ->
                val hits = t.keywords.filter { it.lowercase() in text }
                if (hits.isEmpty()) null
                else RankedArticle(a, t, 0.8, hits, 58 + 6.0 * t.priority, "You follow ${t.name}.")
            }.maxByOrNull { it.score }
            if (best == null) skipped += SkippedArticle(a, SkipReason.NOT_RELEVANT) else ranked += best
        }
        return MlResult.Ok(Briefing(ranked.sortedByDescending { it.score }, skipped))
    }

    override suspend fun summarize(article: Article): MlResult<Summary> =
        if (article.text.isBlank()) MlResult.Unavailable(MlResult.Reason.NO_TEXT, "No text")
        else MlResult.Ok(Summary(article.text.split(". ").take(2).joinToString(". "), TextOrigin.EXTRACTED, article.excerptOnly))

    override suspend fun details(article: Article): MlResult<Details> =
        if (article.excerptOnly) MlResult.Unavailable(MlResult.Reason.EXCERPT_ONLY, "Excerpt only")
        else MlResult.Ok(Details(article.text.lines().take(5), TextOrigin.EXTRACTED))

    override suspend fun releaseMemory() = Unit
    override fun close() = Unit
}
