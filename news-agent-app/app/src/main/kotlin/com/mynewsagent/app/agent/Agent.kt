package com.mynewsagent.app.agent

import androidx.room.withTransaction
import com.mynewsagent.app.data.ArticleRow
import com.mynewsagent.app.data.NewsDb
import com.mynewsagent.app.data.RankState
import com.mynewsagent.app.data.Settings
import com.mynewsagent.app.data.SourceRow
import com.mynewsagent.app.data.asLines
import com.mynewsagent.app.data.toLines
import com.mynewsagent.core.FetchedArticle
import com.mynewsagent.core.SourceReader
import com.mynewsagent.ml.Article
import com.mynewsagent.ml.MlResult
import com.mynewsagent.ml.NewsAgentEngine
import com.mynewsagent.ml.Preferences
import com.mynewsagent.ml.SkipReason
import com.mynewsagent.ml.TextOrigin
import com.mynewsagent.ml.Topic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** Fetch, store, rank, summarise. Network code and the model never meet: they only share the database. */
class Agent(
    private val db: NewsDb,
    private val settings: Settings,
    private val reader: SourceReader,
    private val engine: NewsAgentEngine,
    private val installedModel: () -> String? = { null },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.dao()
    private val ranking = Mutex()
    private val storing = Mutex()

    private val _modelProblem = MutableStateFlow<String?>(null)
    /** Why articles could not be matched, or null when matching works. */
    val modelProblem: StateFlow<String?> = _modelProblem

    /** Checks every enabled source. Returns how many answered. A failed source keeps its earlier articles. */
    suspend fun fetchAll(until: Long = Long.MAX_VALUE, progress: suspend (String) -> Unit = {}): Pair<Int, Int> = coroutineScope {
        val sources = dao.enabledSources()
        val parallel = Semaphore(4)
        val ok = sources.map { s ->
            async { parallel.withPermit { progress("Checking ${s.publisher}"); fetch(s, until) } }
        }.awaitAll().count { it }
        dao.prune(now() - KEEP_MS)
        dao.pruneEmbeddings(now() - KEEP_MS)
        ok to sources.size
    }

    private suspend fun fetch(s: SourceRow, until: Long): Boolean {
        val result = try {
            reader.collect(s.spec(), until = until, known = dao::known, onArticle = ::store)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.recordCheck(s.id, now(), "Could not read this source", s.pendingHosts)
            return false
        }
        dao.recordCheck(s.id, now(), result.error, (s.pendingHostList + result.pendingHosts).distinct().asLines())
        return result.error == null
    }

    private suspend fun store(a: FetchedArticle) = storing.withLock {
        db.withTransaction {
            val old = dao.article(a.url)
            // A failed re-read must not replace full text we already have.
            if (old != null && !old.excerptOnly && a.excerptOnly) {
                dao.put(old.copy(listingHash = a.listingHash, fetchedAt = now()))
                return@withTransaction
            }
            val same = old != null && old.contentHash == a.contentHash
            // Very short excerpts can match by chance, so only compare real text.
            val twin = if (a.text.length >= 120) dao.sameText(a.contentHash, a.url) else null
            val base = if (same) old!! else (old ?: blank(a)).copy(summary = null, summaryGenerated = false, details = null, detailsGenerated = false, state = RankState.NEW)
            dao.put(
                base.copy(
                    title = a.title, publisher = a.publisher, publishedAt = a.publishedAt ?: old?.publishedAt, fetchedAt = now(), text = a.text,
                    excerptOnly = a.excerptOnly, contentHash = a.contentHash, listingHash = a.listingHash, duplicateOf = twin,
                ),
            )
        }
    }

    private fun blank(a: FetchedArticle) =
        ArticleRow(a.url, a.sourceId, a.title, a.publisher, a.publishedAt, now(), a.text, a.excerptOnly, a.contentHash, a.listingHash)

    /** Matches every cached article against the current interests. Needs no network. */
    suspend fun rank(): Boolean = ranking.withLock {
        val topics = dao.topicsNow()
        if (topics.isEmpty()) {
            dao.clearRanks()
            _modelProblem.value = null
            return true
        }
        val rows = dao.rankable(now() - RANK_WINDOW_MS)
        val prefs = Preferences(
            topics.map { Topic(it.id.toString(), it.name, it.description, it.keywordList, it.priority) },
            settings.state.value.excluded,
        )
        when (val r = guarded { engine.rank(rows.map(::toArticle), prefs) }) {
            is MlResult.Unavailable -> { _modelProblem.value = r.message; false }
            is MlResult.Ok -> {
                db.withTransaction {
                    for (m in r.value.ranked) {
                        dao.setRank(m.article.id, RankState.RANKED, m.topic.id.toLong(), m.topic.name, m.topic.priority, m.score, m.whyMatched)
                    }
                    for (s in r.value.skipped) {
                        val state = when (s.reason) {
                            SkipReason.EXCLUDED -> RankState.EXCLUDED
                            SkipReason.NOT_RELEVANT -> RankState.NOT_RELEVANT
                            SkipReason.UNSUPPORTED_LANGUAGE -> RankState.UNSUPPORTED_LANGUAGE
                        }
                        dao.setRank(s.article.id, state, null, null, 0, 0.0, null)
                    }
                }
                _modelProblem.value = null
                true
            }
        }
    }

    /** Writes missing summaries, best matches first. Stops at [deadline] so a background run ends in time. */
    suspend fun summarize(limit: Int = 20, deadline: Long = Long.MAX_VALUE, progress: suspend (Int, Int) -> Unit = { _, _ -> }) {
        val urls = dao.needSummary(limit, installedModel())
        for ((i, url) in urls.withIndex()) {
            if (now() >= deadline) return
            progress(i + 1, urls.size)
            summarizeOne(url)
        }
    }

    /** Returns null on success, otherwise a message for the user. */
    suspend fun summarizeOne(url: String): String? {
        val row = dao.article(url) ?: return "This article is no longer stored"
        val model = installedModel()
        return when (val r = guarded { engine.summarize(toArticle(row)) }) {
            is MlResult.Ok -> { dao.setSummary(url, row.contentHash, r.value.text, r.value.origin == TextOrigin.GENERATED, model); null }
            is MlResult.Unavailable -> r.message
        }
    }

    suspend fun details(url: String): String? {
        val row = dao.article(url) ?: return "This article is no longer stored"
        if (row.excerptOnly) return "Only an excerpt is available, so there are no further details"
        return when (val r = guarded { engine.details(toArticle(row)) }) {
            is MlResult.Ok -> {
                dao.setDetails(url, row.contentHash, r.value.points.map { it.replace('\n', ' ') }.asLines(), r.value.origin == TextOrigin.GENERATED)
                null
            }
            is MlResult.Unavailable -> r.message
        }
    }

    suspend fun approveHosts(id: Long) {
        val s = dao.source(id) ?: return
        dao.setApproved(id, (s.approvedHosts.toLines() + s.pendingHostList).distinct().asLines())
        dao.recheckExcerpts(id)
    }

    private fun toArticle(r: ArticleRow) = Article(r.url, r.url, r.title, r.text, r.publisher, r.publishedAt, r.excerptOnly)

    /** A crash in native model code surfaces as an exception; the briefing must survive it. */
    private suspend fun <T> guarded(block: suspend () -> MlResult<T>): MlResult<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        MlResult.Unavailable(MlResult.Reason.MODEL_FAILED, "The on-device model stopped unexpectedly")
    }

    private companion object {
        const val DAY = 24L * 3600 * 1000
        const val KEEP_MS = 30 * DAY
        const val RANK_WINDOW_MS = 14 * DAY
    }
}
