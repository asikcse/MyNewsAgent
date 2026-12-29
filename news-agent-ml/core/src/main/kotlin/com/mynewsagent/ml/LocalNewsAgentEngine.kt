package com.mynewsagent.ml

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Platform-independent engine. Android apps should use `NewsAgent.create(context)`. */
class LocalNewsAgentEngine(
    private val loadEmbedder: () -> Embedder,
    private val loadGenerator: (File) -> TextGenerator,
    private val calibration: Calibration = DEFAULT_CALIBRATION,
    private val cache: EmbeddingCache = MemoryEmbeddingCache(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : NewsAgentEngine {
    private val matching = Mutex()
    private val writing = Mutex()
    private var embedder: Embedder? = null
    private var matcher: Matcher? = null
    private var generator: TextGenerator? = null
    @Volatile private var modelFile: File? = null

    override val canGenerate: Boolean get() = modelFile?.isFile == true

    override suspend fun rank(articles: List<Article>, preferences: Preferences): MlResult<Briefing> =
        withEmbedder { e ->
            val m = matcher ?: Matcher(e, calibration, cache).also { matcher = it }
            MlResult.Ok(m.rank(articles, preferences, currentCoroutineContext()::ensureActive))
        }

    override suspend fun summarize(article: Article): MlResult<Summary> {
        if (article.text.isBlank()) return noText()
        generated(article, Writer.summaryPrompt(article), 200) { Writer.checkedSummary(it, article) }
            ?.let { return MlResult.Ok(Summary(it, TextOrigin.GENERATED, article.excerptOnly)) }
        return withEmbedder { e ->
            val sentences = Writer.extract(article, 2, e)
            if (sentences.isEmpty()) noText()
            else MlResult.Ok(Summary(sentences.joinToString(" "), TextOrigin.EXTRACTED, article.excerptOnly))
        }
    }

    override suspend fun details(article: Article): MlResult<Details> {
        if (article.excerptOnly) return MlResult.Unavailable(MlResult.Reason.EXCERPT_ONLY, "Only an excerpt is available.")
        if (article.text.isBlank()) return noText()
        generated(article, Writer.detailsPrompt(article), 480) { raw -> Writer.checkedPoints(raw, article).takeIf { it.isNotEmpty() } }
            ?.let { return MlResult.Ok(Details(it, TextOrigin.GENERATED)) }
        return withEmbedder { e ->
            val points = Writer.extract(article, 5, e)
            if (points.isEmpty()) noText() else MlResult.Ok(Details(points, TextOrigin.EXTRACTED))
        }
    }

    override suspend fun setLanguageModel(file: File?) = withContext(dispatcher) {
        writing.withLock {
            if (file != modelFile) { closeGenerator(); modelFile = file }
        }
    }

    override suspend fun releaseMemory() = withContext(dispatcher) { writing.withLock { closeGenerator() } }

    override fun close() = runBlocking(dispatcher) {
        writing.withLock { closeGenerator(); modelFile = null }
        matching.withLock { embedder?.close(); embedder = null; matcher = null }
    }

    private fun closeGenerator() { generator?.close(); generator = null }

    /** Null when there is no language model, it fails, or its output does not pass the checks. */
    private suspend fun <T : Any> generated(article: Article, prompt: String, maxTokens: Int, check: (String) -> T?): T? =
        withContext(dispatcher) {
            writing.withLock {
                val file = modelFile?.takeIf { it.isFile && canWrite(it, article) } ?: return@withLock null
                try {
                    val g = generator ?: loadGenerator(file).also { generator = it }
                    check(g.generate(Writer.SYSTEM, prompt, maxTokens))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    closeQuietly()
                    null
                }
            }
        }

    /** Extraction works in every supported language; writing only in those the model handles well. */
    private fun canWrite(model: File, article: Article): Boolean {
        val language = if (Text.isBangla(article.text)) "bn" else "en"
        return language in (LanguageModels.all.firstOrNull { it.fileName == model.name }?.languages ?: setOf("en"))
    }

    private fun closeQuietly() { try { closeGenerator() } catch (_: Exception) { generator = null } }

    private suspend fun <T> withEmbedder(block: suspend (Embedder) -> MlResult<T>): MlResult<T> = withContext(dispatcher) {
        matching.withLock {
            val e = embedder ?: try {
                loadEmbedder().also { embedder = it }
            } catch (x: Exception) {
                return@withLock MlResult.Unavailable(MlResult.Reason.MODEL_MISSING, x.message ?: "The matching model could not be loaded.")
            }
            try {
                block(e)
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                MlResult.Unavailable(MlResult.Reason.MODEL_FAILED, x.message ?: "The matching model failed.")
            }
        }
    }

    private fun noText() = MlResult.Unavailable(MlResult.Reason.NO_TEXT, "The article has no text to summarise.")

    companion object {
        /** Fitted on eval.json and eval_bn.json together, in all four combinations of interest and article language. */
        val DEFAULT_CALIBRATION = Calibration(midpoint = 0.188, slope = 14.0)
    }
}
