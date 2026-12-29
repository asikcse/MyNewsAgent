package com.mynewsagent.ml

import android.app.ActivityManager
import android.content.Context
import java.io.File

object NewsAgent {
    /** The recommended optional download: writes in English, copies sentences for Bangla. */
    val languageModel get() = LanguageModels.standard

    /** Writes in English and Bangla, and is more careful with facts, but three times the download. */
    val largeLanguageModel get() = LanguageModels.large

    /** Creates the engine. Pass a persistent [cache] to keep article embeddings between launches. */
    fun create(context: Context, cache: EmbeddingCache? = null): NewsAgentEngine {
        val app = context.applicationContext
        return LocalNewsAgentEngine(
            loadEmbedder = {
                val model = app.assets.open("matching/model.onnx").use { it.readBytes() }
                val tokenizer = app.assets.open("matching/tokenizer.bin").use { it.readBytes() }
                OnnxEmbedder(model, tokenizer, id = MATCHING_MODEL_ID)
            },
            loadGenerator = { LiteRtGenerator(it, File(app.cacheDir, "litertlm").apply { mkdirs() }) },
            cache = cache ?: MemoryEmbeddingCache(),
        )
    }

    /** False on phones that are likely to run out of memory with the language model. Extracted summaries still work. */
    fun canRunLanguageModel(context: Context): Boolean {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        return info.totalMem >= 5_000_000_000L
    }

    private const val MATCHING_MODEL_ID = "bekko-a25m-en-bn-int8-1"
}
