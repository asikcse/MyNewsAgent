package com.mynewsagent.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mynewsagent.app.NewsApp
import com.mynewsagent.app.agent.CheckStatus
import com.mynewsagent.app.data.ArticleItem
import com.mynewsagent.app.data.RankState
import kotlinx.coroutines.launch

@Composable
fun BriefingScreen(app: NewsApp, snackbar: SnackbarHostState, open: (String) -> Unit, go: (Tab) -> Unit) {
    val ranked by remember { app.dao.briefing() }.collectAsState(null)
    val unranked by remember { app.dao.unranked() }.collectAsState(emptyList())
    val topics by remember { app.dao.topics() }.collectAsState(null)
    val sources by remember { app.dao.sources() }.collectAsState(null)
    val status by remember { app.scheduler.status }.collectAsState(CheckStatus())
    val settings by app.settings.state.collectAsState()
    val problem by app.agent.modelProblem.collectAsState()
    val scope = rememberCoroutineScope()

    var topic by rememberSaveable { mutableStateOf<Long?>(null) }
    var source by rememberSaveable { mutableStateOf<Long?>(null) }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var showUnranked by rememberSaveable { mutableStateOf(false) }

    val t = topics ?: return
    val s = sources ?: return
    val r = ranked ?: return
    val ready = t.isNotEmpty() && s.isNotEmpty()
    val unrankedView = problem != null || showUnranked
    val shown = (if (unrankedView) (if (problem != null) (r + unranked).sortedByDescending { it.publishedAt ?: 0 } else unranked) else r)
        .filter { (topic == null || unrankedView || it.topicId == topic) && (source == null || it.sourceId == source) && (!unreadOnly || !it.read) }

    fun dismiss(a: ArticleItem) = scope.launch {
        app.dao.setDismissed(a.url, true)
        if (snackbar.showSnackbar("Dismissed", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) app.dao.setDismissed(a.url, false)
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Briefing") { if (ready) Button({ app.scheduler.checkNow() }, enabled = !status.running) { Text("Check now") } }
        if (status.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        status.text?.let { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (!ready) item { SetupCard(t.isNotEmpty(), s.isNotEmpty(), settings.intervalHours > 0, go) }
            if (problem != null) item {
                Notice("Not ranked", "$problem. These are the publishers' own headlines, newest first.") { TextButton({ app.preferencesChanged() }) { Text("Try again") } }
            }
            if (r.isNotEmpty() || unranked.isNotEmpty()) item {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
                    FilterChip(unreadOnly, { unreadOnly = !unreadOnly }, { Text("Unread") })
                    if (!unrankedView) Picker("Interest", topic, t.map { it.id to it.name }) { topic = it }
                    Picker("Source", source, s.map { it.id to it.publisher }) { source = it }
                    if (unranked.isNotEmpty() && problem == null) FilterChip(showUnranked, { showUnranked = !showUnranked }, { Text("Not ranked (${unranked.size})") })
                }
            }
            if (showUnranked && problem == null) item {
                Text("The matching model reads English and Bangla, so articles in other languages are listed here, newest first. So are articles it has not reached yet.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            items(shown, key = { it.url }) { a -> ArticleCard(a, { open(a.url) }, { scope.launch { app.dao.setSaved(a.url, !a.saved) } }, { dismiss(a) }) }
            if (shown.isEmpty() && ready && !status.running) item {
                when {
                    r.isNotEmpty() || unrankedView -> Empty("Nothing fits these filters", "Clear a filter to see more.") { TextButton({ topic = null; source = null; unreadOnly = false; showUnranked = false }) { Text("Clear filters") } }
                    unranked.isNotEmpty() -> Empty("Nothing ranked yet", "${unranked.size} articles could not be matched. The matching model reads English and Bangla.") { TextButton({ showUnranked = true }) { Text("Show them") } }
                    s.all { it.lastCheckedAt == null } -> Empty("Ready to go", "Check your sources to get your first briefing.")
                    else -> Empty("No matches yet", "Your sources had nothing on your interests. A longer description or more keywords can help.") { TextButton({ go(Tab.Interests) }) { Text("Edit interests") } }
                }
            }
        }
    }
}

@Composable
private fun SetupCard(hasTopic: Boolean, hasSource: Boolean, scheduled: Boolean, go: (Tab) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(vertical = 16.dp)) {
            Text("Set up your agent", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
            Text("It reads the sites you choose, on this phone, and tells you what matters to you.", Modifier.padding(horizontal = 20.dp, vertical = 6.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            Step(hasTopic, "Describe an interest", "What you want to follow, in your own words") { go(Tab.Interests) }
            Step(hasSource, "Add a news source", "A website, a section page or an RSS feed") { go(Tab.Sources) }
            Step(scheduled, "Turn on scheduled checks", "Optional. Get notified about new matches") { go(Tab.Settings) }
        }
    }
}

@Composable
private fun Step(done: Boolean, title: String, body: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Icon(if (done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, if (done) "Done" else "To do", tint = MaterialTheme.colorScheme.primary)
        Column { Text(title, fontWeight = FontWeight.Medium); Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
fun Notice(title: String, body: String, action: @Composable () -> Unit = {}) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) { Text(title, fontWeight = FontWeight.SemiBold); Text(body, style = MaterialTheme.typography.bodyMedium); action() }
    }
}

@Composable
private fun Picker(label: String, selected: Long?, options: List<Pair<Long, String>>, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        FilterChip(selected != null, { open = true }, { Text(options.firstOrNull { it.first == selected }?.second ?: label) })
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("All") }, { onPick(null); open = false })
            options.forEach { (id, name) -> DropdownMenuItem({ Text(name) }, { onPick(id); open = false }) }
        }
    }
}

@Composable
fun ArticleCard(a: ArticleItem, open: () -> Unit, save: () -> Unit, dismiss: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(start = 20.dp, end = 8.dp, top = 16.dp)) {
        Column(Modifier.padding(end = 12.dp), Arrangement.spacedBy(6.dp)) {
            Text(listOfNotNull(a.publisher, a.publishedAt?.let(::ago), "Excerpt only".takeIf { a.excerptOnly }).joinToString("  ·  "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            Text(a.title, color = if (a.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge)
            if (a.summary != null && !a.summaryGenerated) Text("From the article", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            if (a.summary != null) Text(a.summary, style = MaterialTheme.typography.bodyLarge)
            else if (a.state == RankState.RANKED) Text("Summary not ready yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (a.why != null) Text(a.why, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(a.topicName.orEmpty(), Modifier.weight(1f), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            IconButton(save) { Icon(if (a.saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, if (a.saved) "Remove from saved" else "Save") }
            if (dismiss != null) IconButton(dismiss) { Icon(Icons.Outlined.Close, "Dismiss") }
        }
        HorizontalDivider(Modifier.padding(end = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
fun SavedScreen(app: NewsApp, open: (String) -> Unit) {
    val saved by remember { app.dao.saved() }.collectAsState(null)
    val scope = rememberCoroutineScope()
    val list = saved ?: return
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Saved")
        if (list.isEmpty()) Empty("Nothing saved", "Save an article to keep it here. Saved summaries work offline.")
        LazyColumn { items(list, key = { it.url }) { a -> ArticleCard(a, { open(a.url) }, { scope.launch { app.dao.setSaved(a.url, !a.saved) } }, null) } }
    }
}
