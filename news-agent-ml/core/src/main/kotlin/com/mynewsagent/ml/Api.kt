package com.mynewsagent.ml

import java.io.File

/** One thing the user follows. [id] is the app's own stable key. */
data class Topic(
    val id: String,
    val name: String,
    /** Plain-language description, e.g. "I follow changes affecting how merchants receive wallet payments". */
    val description: String,
    val keywords: List<String> = emptyList(),
    /** 1 (lowest) to 5 (highest). */
    val priority: Int = 3,
) {
    init { require(priority in 1..5) { "priority must be 1..5, was $priority" } }
}

data class Preferences(
    val topics: List<Topic>,
    /** An article whose title or text contains any of these as whole words is dropped before matching. */
    val excludedPhrases: List<String> = emptyList(),
)

/** An article the app has already fetched, cleaned and deduplicated. */
data class Article(
    val id: String,
    /** Original publisher URL from source metadata. Returned unchanged; never shown to a model. */
    val url: String,
    val title: String,
    /** Cleaned body text, or the publisher's excerpt when [excerptOnly]. May be empty. */
    val text: String,
    val publisher: String? = null,
    val publishedAtMillis: Long? = null,
    val excerptOnly: Boolean = false,
)

/** An article that passed the relevance threshold, with its best-scoring topic. */
data class RankedArticle(
    val article: Article,
    val topic: Topic,
    /** Calibrated semantic relevance, 0..1. Always at or above the threshold. */
    val relevance: Double,
    val matchedKeywords: List<String>,
    /** 60 * relevance + 30 * (priority / 5) + 10 * keywordHit, so 0..100. */
    val score: Double,
    /** One line about the user's interest, in the second person. Makes no claim about the article. */
    val whyMatched: String,
) {
    val url: String get() = article.url
}

enum class SkipReason {
    /** Contains a globally excluded phrase. */
    EXCLUDED,
    /** Below the relevance threshold for every topic. */
    NOT_RELEVANT,
    /** The matching model cannot read this language. Show these unranked rather than hiding them. */
    UNSUPPORTED_LANGUAGE,
}

data class SkippedArticle(val article: Article, val reason: SkipReason)

data class Briefing(
    /** Highest score first; ties broken by newest publication time. */
    val ranked: List<RankedArticle>,
    val skipped: List<SkippedArticle>,
)

enum class TextOrigin {
    /** Written by the on-device language model and checked against the article. */
    GENERATED,
    /** Sentences copied word for word from the article. Label it, e.g. "From the article". */
    EXTRACTED,
}

data class Summary(val text: String, val origin: TextOrigin, val excerptOnly: Boolean)

/** One to five points. */
data class Details(val points: List<String>, val origin: TextOrigin)

sealed interface MlResult<out T> {
    data class Ok<T>(val value: T) : MlResult<T>
    /** Show the publisher headline and link; never invent text. */
    data class Unavailable(val reason: Reason, val message: String) : MlResult<Nothing>

    enum class Reason { MODEL_MISSING, MODEL_FAILED, EXCERPT_ONLY, NO_TEXT }
}

/**
 * The library's entry point. Everything runs on the phone and nothing here opens a network connection.
 * All functions are main-safe and cancellable. Keep one instance and [close] it when finished.
 */
interface NewsAgentEngine : AutoCloseable {
    /**
     * Excludes, matches and ranks. Call it again with cached articles when preferences change:
     * article embeddings are reused through [EmbeddingCache], so only the topics are recomputed.
     */
    suspend fun rank(articles: List<Article>, preferences: Preferences): MlResult<Briefing>

    /** Up to two sentences. Call for the highest-ranked results first; it is the slow step. */
    suspend fun summarize(article: Article): MlResult<Summary>

    /** Up to five supported points. Returns EXCERPT_ONLY when only an excerpt is available. */
    suspend fun details(article: Article): MlResult<Details>

    /** True when a language model is installed. Whether it writes in a given language depends on [ModelSpec.languages]. */
    val canGenerate: Boolean

    /**
     * Points the library at a downloaded, already verified language model, or null to stop using one.
     * Loading happens on first use, not here. Keep the file name from [ModelSpec.fileName]: it identifies the model.
     */
    suspend fun setLanguageModel(file: File?)

    /** Frees the language model's memory. It reloads on next use. Call from onTrimMemory. */
    suspend fun releaseMemory()
}

/** Optional persistence for article embeddings, keyed by content hash. The default is in memory. */
interface EmbeddingCache {
    suspend fun get(key: String): FloatArray?
    suspend fun put(key: String, value: FloatArray)
}

/** A model the user can choose to download. The app downloads, verifies and stores it. */
data class ModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val licence: String,
    /** ISO codes the model may write in. Articles in other languages get extracted text. */
    val languages: Set<String> = setOf("en"),
)
