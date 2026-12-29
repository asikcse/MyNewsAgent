package com.mynewsagent.app.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import com.mynewsagent.core.KnownArticle
import com.mynewsagent.core.SourceKind
import com.mynewsagent.core.SourceSpec
import com.mynewsagent.ml.EmbeddingCache
import kotlinx.coroutines.flow.Flow
import java.nio.ByteBuffer

/** Lists of short strings are stored one per line. None of the values can contain a line break. */
internal fun String.toLines(): List<String> = split('\n').filter { it.isNotBlank() }
internal fun Collection<String>.asLines(): String = joinToString("\n")

@Entity(tableName = "topics")
data class TopicRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val keywords: String = "",
    val priority: Int = 3,
) {
    val keywordList get() = keywords.toLines()
}

@Entity(tableName = "sources", indices = [Index("url", unique = true)])
data class SourceRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val publisher: String,
    val kind: SourceKind,
    val approvedHosts: String,
    val sectionOnly: Boolean = false,
    val enabled: Boolean = true,
    val lastSuccessAt: Long? = null,
    val lastCheckedAt: Long? = null,
    val lastError: String? = null,
    val pendingHosts: String = "",
) {
    val pendingHostList get() = pendingHosts.toLines()
    fun spec() = SourceSpec(id, url, publisher, kind, approvedHosts.toLines().toSet(), sectionOnly)
}

/** Article embeddings, so a re-rank after a restart does not run the model over every article again. */
@Entity(tableName = "embeddings")
class EmbeddingRow(@PrimaryKey val key: String, val vector: ByteArray, val usedAt: Long)

enum class RankState { NEW, RANKED, NOT_RELEVANT, EXCLUDED, UNSUPPORTED_LANGUAGE }

@Entity(tableName = "articles", indices = [Index("contentHash"), Index("sourceId"), Index("state", "score")])
data class ArticleRow(
    @PrimaryKey val url: String,
    val sourceId: Long,
    val title: String,
    val publisher: String,
    val publishedAt: Long?,
    val fetchedAt: Long,
    val text: String,
    val excerptOnly: Boolean,
    val contentHash: String,
    val listingHash: String,
    /** Set when another address already carries the same text. The row stays so it is not fetched again. */
    val duplicateOf: String? = null,
    val read: Boolean = false,
    val saved: Boolean = false,
    val dismissed: Boolean = false,
    val notified: Boolean = false,
    val state: RankState = RankState.NEW,
    val topicId: Long? = null,
    val topicName: String? = null,
    val topicPriority: Int = 0,
    val score: Double = 0.0,
    val why: String? = null,
    val summary: String? = null,
    val summaryGenerated: Boolean = false,
    /** The language model installed when this summary was made. A copied summary is only retried with another model. */
    val summaryModel: String? = null,
    val details: String? = null,
    val detailsGenerated: Boolean = false,
)

/** What lists show. Article text stays in the database. */
data class ArticleItem(
    val url: String,
    val sourceId: Long,
    val title: String,
    val publisher: String,
    val publishedAt: Long?,
    val excerptOnly: Boolean,
    val read: Boolean,
    val saved: Boolean,
    val state: RankState,
    val topicId: Long?,
    val topicName: String?,
    val topicPriority: Int,
    val why: String?,
    val summary: String?,
    val summaryGenerated: Boolean,
)

private const val ITEM =
    "url, sourceId, title, publisher, publishedAt, excerptOnly, read, saved, state, topicId, topicName, topicPriority, why, summary, summaryGenerated"
private const val VISIBLE = "duplicateOf IS NULL AND dismissed = 0"

@Dao
interface NewsDao {
    @Query("SELECT * FROM topics ORDER BY priority DESC, name") fun topics(): Flow<List<TopicRow>>
    @Query("SELECT * FROM topics") suspend fun topicsNow(): List<TopicRow>
    @Insert suspend fun insert(topic: TopicRow): Long
    @Update suspend fun update(topic: TopicRow)
    @Query("DELETE FROM topics WHERE id = :id") suspend fun deleteTopic(id: Long)

    @Query("SELECT * FROM sources ORDER BY publisher") fun sources(): Flow<List<SourceRow>>
    @Query("SELECT * FROM sources WHERE enabled = 1") suspend fun enabledSources(): List<SourceRow>
    @Query("SELECT * FROM sources WHERE id = :id") suspend fun source(id: Long): SourceRow?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(source: SourceRow): Long
    @Query("UPDATE sources SET publisher = :publisher, sectionOnly = :sectionOnly WHERE id = :id")
    suspend fun editSource(id: Long, publisher: String, sectionOnly: Boolean)
    @Query("UPDATE sources SET enabled = :enabled WHERE id = :id") suspend fun setEnabled(id: Long, enabled: Boolean)
    @Query("UPDATE sources SET lastCheckedAt = :at, lastSuccessAt = CASE WHEN :error IS NULL THEN :at ELSE lastSuccessAt END, lastError = :error, pendingHosts = :pending WHERE id = :id")
    suspend fun recordCheck(id: Long, at: Long, error: String?, pending: String)
    @Query("UPDATE sources SET approvedHosts = :approved, pendingHosts = '' WHERE id = :id") suspend fun setApproved(id: Long, approved: String)
    @Query("UPDATE sources SET pendingHosts = '' WHERE id = :id") suspend fun clearPending(id: Long)
    /** Excerpts stored while a host was not approved become due for a proper read. */
    @Query("UPDATE articles SET fetchedAt = 0 WHERE sourceId = :sourceId AND excerptOnly = 1") suspend fun recheckExcerpts(sourceId: Long)
    @Query("DELETE FROM sources WHERE id = :id") suspend fun deleteSourceRow(id: Long)
    @Query("DELETE FROM articles WHERE sourceId = :id AND saved = 0") suspend fun deleteArticlesOf(id: Long)
    @Transaction suspend fun deleteSource(id: Long) { deleteArticlesOf(id); deleteSourceRow(id) }

    @Query("SELECT $ITEM FROM articles WHERE $VISIBLE AND state = 'RANKED' ORDER BY score DESC, publishedAt DESC") fun briefing(): Flow<List<ArticleItem>>
    @Query("SELECT $ITEM FROM articles WHERE $VISIBLE AND state = 'RANKED' ORDER BY COALESCE(publishedAt, fetchedAt) DESC") fun picked(): Flow<List<ArticleItem>>
    @Query("SELECT $ITEM FROM articles WHERE $VISIBLE AND state IN ('NEW', 'UNSUPPORTED_LANGUAGE') ORDER BY COALESCE(publishedAt, fetchedAt) DESC LIMIT 200") fun unranked(): Flow<List<ArticleItem>>
    @Query("SELECT $ITEM FROM articles WHERE saved = 1 ORDER BY COALESCE(publishedAt, fetchedAt) DESC") fun saved(): Flow<List<ArticleItem>>
    @Query("SELECT * FROM articles WHERE url = :url") fun articleFlow(url: String): Flow<ArticleRow?>
    @Query("SELECT * FROM articles WHERE url = :url") suspend fun article(url: String): ArticleRow?
    @Query("SELECT listingHash, fetchedAt, excerptOnly FROM articles WHERE url = :url") suspend fun known(url: String): KnownArticle?
    @Query("SELECT url FROM articles WHERE contentHash = :hash AND url != :url AND duplicateOf IS NULL LIMIT 1") suspend fun sameText(hash: String, url: String): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(article: ArticleRow)

    @Query("SELECT * FROM articles WHERE duplicateOf IS NULL AND dismissed = 0 AND (fetchedAt > :since OR saved = 1)") suspend fun rankable(since: Long): List<ArticleRow>
    @Query("UPDATE articles SET state = :state, topicId = :topicId, topicName = :topicName, topicPriority = :priority, score = :score, why = :why WHERE url = :url")
    suspend fun setRank(url: String, state: RankState, topicId: Long?, topicName: String?, priority: Int, score: Double, why: String?)
    @Query("UPDATE articles SET state = 'NEW', topicId = NULL, topicName = NULL, topicPriority = 0, score = 0, why = NULL WHERE saved = 0") suspend fun clearRanks()

    @Query("SELECT url FROM articles WHERE $VISIBLE AND state = 'RANKED' AND text != '' AND (summary IS NULL OR (:model IS NOT NULL AND summaryGenerated = 0 AND summaryModel IS NOT :model)) ORDER BY score DESC, publishedAt DESC LIMIT :limit")
    suspend fun needSummary(limit: Int, model: String?): List<String>
    /** The hash guard drops a result whose article changed while the model was working. */
    @Query("UPDATE articles SET summary = :summary, summaryGenerated = :generated, summaryModel = :model WHERE url = :url AND contentHash = :hash") suspend fun setSummary(url: String, hash: String, summary: String, generated: Boolean, model: String?)
    @Query("UPDATE articles SET details = :details, detailsGenerated = :generated WHERE url = :url AND contentHash = :hash") suspend fun setDetails(url: String, hash: String, details: String, generated: Boolean)

    @Query("UPDATE articles SET read = :read WHERE url = :url") suspend fun setRead(url: String, read: Boolean)
    @Query("UPDATE articles SET saved = :saved WHERE url = :url") suspend fun setSaved(url: String, saved: Boolean)
    @Query("UPDATE articles SET dismissed = :dismissed WHERE url = :url") suspend fun setDismissed(url: String, dismissed: Boolean)

    @Query("SELECT $ITEM FROM articles WHERE $VISIBLE AND state = 'RANKED' AND notified = 0 AND read = 0 AND topicPriority >= :minPriority ORDER BY score DESC, publishedAt DESC") suspend fun toNotify(minPriority: Int): List<ArticleItem>
    @Query("UPDATE articles SET notified = 1 WHERE state = 'RANKED'") suspend fun markNotified()
    /** Makes the next check read listed articles again, so they benefit from better extraction after an update. */
    @Query("UPDATE articles SET listingHash = ''") suspend fun readAgain()
    @Query("DELETE FROM articles WHERE saved = 0 AND fetchedAt < :before") suspend fun prune(before: Long)

    @Query("SELECT vector FROM embeddings WHERE `key` = :key") suspend fun embedding(key: String): ByteArray?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(embedding: EmbeddingRow)
    @Query("DELETE FROM embeddings WHERE usedAt < :before") suspend fun pruneEmbeddings(before: Long)
}

class DbEmbeddingCache(private val dao: NewsDao) : EmbeddingCache {
    override suspend fun get(key: String): FloatArray? = dao.embedding(key)?.let { bytes ->
        FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).asFloatBuffer().get(it) }
    }

    override suspend fun put(key: String, value: FloatArray) {
        val bytes = ByteBuffer.allocate(value.size * 4).also { it.asFloatBuffer().put(value) }.array()
        dao.put(EmbeddingRow(key, bytes, System.currentTimeMillis()))
    }
}

@Database(entities = [TopicRow::class, SourceRow::class, ArticleRow::class, EmbeddingRow::class], version = 2, autoMigrations = [AutoMigration(from = 1, to = 2)])
abstract class NewsDb : RoomDatabase() {
    abstract fun dao(): NewsDao
}
