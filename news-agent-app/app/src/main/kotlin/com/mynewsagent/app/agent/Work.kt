package com.mynewsagent.app.agent

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.mynewsagent.app.NewsApp
import com.mynewsagent.app.data.SettingsState
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** One full pass: fetch, rank, summarise and, for scheduled runs, notify. */
class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = NewsApp.of(applicationContext)
        app.ready()
        val scheduled = inputData.getBoolean(SCHEDULED, false)
        // Android stops background work after ten minutes, so leave room to finish cleanly.
        // Some publishers ask for ten seconds between pages; reading gets the first half of the time, matching the rest.
        val deadline = System.currentTimeMillis() + 8 * 60_000

        val (ok, total, ranked) = try {
            val (ok, total) = app.agent.fetchAll(until = deadline - 4 * 60_000, matching = true) { status(it) }
            status("Matching your interests")
            Triple(ok, total, app.agent.rank())
        } finally {
            withContext(NonCancellable) { app.agent.finishLog() }
        }
        if (ranked) {
            val settings = app.settings.state.value
            // Notify before the slow summaries so the alert is not lost if Android cuts the run short.
            if (scheduled) app.notifier.newMatches(settings, Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
            else app.dao.markNotified()
            app.agent.summarize(deadline = deadline) { i, n -> status("Writing summary $i of $n") }
        }
        val message = when {
            total == 0 -> "Add a source first"
            ok == 0 -> "No source could be reached. Your last briefing is still here."
            ok < total -> "$ok of $total sources checked. See Sources for details."
            else -> null
        }
        return Result.success(workDataOf(MESSAGE to message))
    }

    private suspend fun status(text: String) = setProgress(workDataOf(STATUS to text))

    companion object {
        const val SCHEDULED = "scheduled"
        const val STATUS = "status"
        const val MESSAGE = "message"
    }
}

data class CheckStatus(val running: Boolean = false, val text: String? = null)

class Scheduler(private val context: Context) {
    private val work get() = WorkManager.getInstance(context)

    fun checkNow() {
        val request = OneTimeWorkRequestBuilder<CheckWorker>().build()
        work.enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
    }

    fun apply(s: SettingsState) {
        if (s.intervalHours <= 0) { work.cancelUniqueWork(PERIODIC); return }
        val hours = s.intervalHours.toLong()
        val request = PeriodicWorkRequestBuilder<CheckWorker>(hours, TimeUnit.HOURS)
            .setInitialDelay(hours, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true).build(),
            )
            .setInputData(workDataOf(CheckWorker.SCHEDULED to true))
            .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    val status: Flow<CheckStatus> get() = work.getWorkInfosForUniqueWorkFlow(NOW).map { infos ->
        val i = infos.firstOrNull() ?: return@map CheckStatus()
        when (i.state) {
            WorkInfo.State.RUNNING -> CheckStatus(true, i.progress.getString(CheckWorker.STATUS) ?: "Starting")
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> CheckStatus(true, "Starting")
            WorkInfo.State.FAILED -> CheckStatus(false, "The check stopped early. Try again.")
            else -> CheckStatus(false, i.outputData.getString(CheckWorker.MESSAGE))
        }
    }

    fun downloadModel(id: String, wifiOnly: Boolean) {
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(ModelDownloadWorker.MODEL to id))
            .addTag(id)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        work.enqueueUniqueWork(MODEL, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancelDownload() { work.cancelUniqueWork(MODEL) }

    val modelWork: Flow<WorkInfo?> get() = work.getWorkInfosForUniqueWorkFlow(MODEL).map { it.firstOrNull() }

    private companion object { const val NOW = "check-now"; const val PERIODIC = "scheduled-check"; const val MODEL = "model-download" }
}

class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = NewsApp.of(applicationContext)
        // Without this Android would stop a large download after ten minutes. If refused, resume covers it.
        runCatching { setForeground(foreground(0)) }
        var last = -1
        return when (val r = app.models.download(inputData.getString(MODEL)) { percent ->
            if (percent != last) {
                last = percent
                setProgress(workDataOf(PERCENT to percent))
                runCatching { setForeground(foreground(percent)) }
            }
        }) {
            is ModelFiles.Outcome.Done -> Result.success()
            is ModelFiles.Outcome.Retry -> if (runAttemptCount < 8) Result.retry() else Result.failure(workDataOf(CheckWorker.MESSAGE to r.message))
            is ModelFiles.Outcome.Failed -> Result.failure(workDataOf(CheckWorker.MESSAGE to r.message))
        }
    }

    private fun foreground(percent: Int) =
        ForegroundInfo(Notifier.DOWNLOAD_ID, NewsApp.of(applicationContext).notifier.download(percent), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    companion object { const val PERCENT = "percent"; const val MODEL = "model" }
}
