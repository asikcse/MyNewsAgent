package com.mynewsagent.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import androidx.room.Room
import com.mynewsagent.app.agent.Agent
import com.mynewsagent.app.agent.ModelFiles
import com.mynewsagent.app.agent.Notifier
import com.mynewsagent.app.agent.Scheduler
import com.mynewsagent.app.data.DbEmbeddingCache
import com.mynewsagent.app.data.NewsDb
import com.mynewsagent.app.data.Settings
import com.mynewsagent.core.SourceReader
import com.mynewsagent.core.WebClient
import com.mynewsagent.ml.NewsAgent
import com.mynewsagent.ml.NewsAgentEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File

open class NewsApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http by lazy { OkHttpClient() }
    val db by lazy { Room.databaseBuilder(this, NewsDb::class.java, "news.db").build() }
    val dao by lazy { db.dao() }
    val settings by lazy { Settings(this) }
    open val engine: NewsAgentEngine by lazy { NewsAgent.create(this, DbEmbeddingCache(dao)) }
    val reader by lazy { SourceReader(WebClient(http)) }
    val agent by lazy { Agent(db, settings, reader, engine, { models.installed.value?.id.takeIf { engine.canGenerate } }) }
    val notifier by lazy { Notifier(this, dao) }
    val scheduler by lazy { Scheduler(this) }
    private val languageModels get() = listOf(NewsAgent.languageModel, NewsAgent.largeLanguageModel).filter { NewsAgent.canRunLanguageModel(this) }
    val models by lazy { ModelFiles(File(filesDir, "models"), languageModels, http) { engine.setLanguageModel(it) } }

    /** Points the engine at an already downloaded model. Work that needs the engine waits for this. */
    suspend fun ready() { if (!engine.canGenerate) models.file()?.let { engine.setLanguageModel(it) } }

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            ready()
            val version = PackageInfoCompat.getLongVersionCode(packageManager.getPackageInfo(packageName, 0))
            if (settings.isNewVersion(version)) { dao.readAgain(); preferencesChanged() }
        }
    }

    /** Interests or exclusions changed: re-rank what is already on the phone, then fill in summaries. */
    fun preferencesChanged() { scope.launch { if (agent.rank()) agent.summarize(limit = 10) } }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) scope.launch { engine.releaseMemory() }
    }

    companion object { fun of(context: Context) = context.applicationContext as NewsApp }
}
