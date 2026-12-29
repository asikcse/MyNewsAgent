package com.mynewsagent.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.work.WorkInfo
import com.mynewsagent.app.NewsApp
import com.mynewsagent.app.agent.CheckWorker
import com.mynewsagent.app.agent.ModelDownloadWorker
import com.mynewsagent.app.data.SettingsState
import com.mynewsagent.ml.ModelSpec
import kotlinx.coroutines.launch

private val intervals = listOf(0 to "Off", 1 to "Hourly", 3 to "3 hours", 6 to "6 hours", 12 to "12 hours", 24 to "Daily")

@Composable
fun SettingsScreen(app: NewsApp) {
    val s by app.settings.state.collectAsState()
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(app.notifier.allowed()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = app.notifier.allowed() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = app.notifier.allowed() }

    fun change(f: (SettingsState) -> SettingsState) { app.settings.update(f); app.scheduler.apply(app.settings.state.value) }
    fun ask() { if (Build.VERSION.SDK_INT >= 33 && !allowed) permission.launch(Manifest.permission.POST_NOTIFICATIONS) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenTitle("Settings")
        Section("Scheduled checks") {
            Chips(intervals, s.intervalHours) { h -> change { it.copy(intervalHours = h) }; if (h > 0 && s.notify) ask() }
            Text("Android decides the exact moment, so a check can run later than planned, especially when the battery is low.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            SwitchRow("Wi-Fi only", "Do not use mobile data for scheduled checks", s.wifiOnly) { v -> change { it.copy(wifiOnly = v) } }
        }
        Section("Notifications") {
            SwitchRow("Notify me about new matches", "Sent after a scheduled check", s.notify) { v -> change { it.copy(notify = v) }; if (v) ask() }
            if (s.notify && !allowed) Notice("Notifications are blocked", "Android is not letting this app send notifications.") {
                TextButton({ context.startActivity(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, context.packageName)) }) { Text("Open Android settings") }
            }
            if (s.notify) {
                Text("Only for interests with priority")
                Chips((1..5).map { it to if (it == 5) "5" else "$it or higher" }, s.notifyMinPriority) { p -> change { it.copy(notifyMinPriority = p) } }
                SwitchRow("Quiet from 22:00 to 07:00", "Matches found at night arrive with the first check in the morning", s.quietHours) { v -> change { it.copy(quietHours = v) } }
            }
        }
        ModelSection(app)
        Section("Privacy") {
            Text("Matching and summaries run on this phone. Your interests, articles and reading history stay here. The app uses the internet only to read the sources you approve, to download the model if you ask, and to open articles.")
        }
    }
}

@Composable
private fun ModelSection(app: NewsApp) {
    if (app.models.specs.isEmpty()) return
    val context = LocalContext.current
    val installed by app.models.installed.collectAsState()
    val work by remember { app.scheduler.modelWork }.collectAsState(null)
    var confirm by remember { mutableStateOf<ModelSpec?>(null) }
    val scope = rememberCoroutineScope()
    fun size(m: ModelSpec) = Formatter.formatShortFileSize(context, m.sizeBytes)
    val current = work?.takeIf { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }

    Section("Summary model") {
        Text("Matching already works. Without a summary model, summaries are sentences copied from the article. With one, your phone writes them. One model is kept at a time.")
        if (current == null) work?.outputData?.getString(CheckWorker.MESSAGE)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        for (m in app.models.specs) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            Text(m.displayName, style = MaterialTheme.typography.titleMedium)
            Text("Writes in ${languages(m)}. ${size(m)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            when {
                m == installed -> {
                    Text("Installed", color = MaterialTheme.colorScheme.primary)
                    TextButton({ scope.launch { app.models.delete() } }) { Text("Delete and free ${size(m)}") }
                }
                current != null && m.id in current.tags -> {
                    val percent = current.progress.getInt(ModelDownloadWorker.PERCENT, 0)
                    Text(if (current.state == WorkInfo.State.ENQUEUED) "Waiting for a connection" else "Downloading, $percent%")
                    LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth())
                    TextButton({ app.scheduler.cancelDownload() }) { Text("Pause download") }
                }
                else -> OutlinedButton({ confirm = m }, enabled = current == null) { Text("Download") }
            }
        }
    }
    confirm?.let { m ->
        AlertDialog(
            { confirm = null }, title = { Text("Download ${m.displayName}?") },
            text = { Text("This uses ${size(m)} of data and storage. ${if (installed != null) "It replaces ${installed!!.displayName}. " else ""}Licence: ${m.licence}. No information about you is sent.") },
            confirmButton = { TextButton({ confirm = null; app.scheduler.downloadModel(m.id, wifiOnly = true) }) { Text("Use Wi-Fi") } },
            dismissButton = { TextButton({ confirm = null; app.scheduler.downloadModel(m.id, wifiOnly = false) }) { Text("Use any connection") } },
        )
    }
}

private fun languages(m: ModelSpec) = when {
    "bn" in m.languages -> "English and Bangla"
    else -> "English. Bangla summaries stay copied from the article"
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
    }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun Chips(options: List<Pair<Int, String>>, selected: Int, pick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) -> FilterChip(v == selected, { pick(v) }, { Text(label) }) }
    }
}
