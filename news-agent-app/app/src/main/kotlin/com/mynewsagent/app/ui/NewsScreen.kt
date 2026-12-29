package com.mynewsagent.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mynewsagent.app.NewsApp
import com.mynewsagent.app.data.ArticleItem
import kotlinx.coroutines.launch

private enum class Order(val label: String) { NEWEST("Newest"), SITE("By site"), INTEREST("By interest") }

/** Every story the agent picked, one short row each. The briefing shows the same stories ranked, with summaries. */
@Composable
fun NewsScreen(app: NewsApp, open: (String) -> Unit) {
    val picked by remember { app.dao.picked() }.collectAsState(null)
    val saved by remember { app.dao.saved() }.collectAsState(null)
    var showSaved by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(Order.NEWEST) }
    val scope = rememberCoroutineScope()
    val news = picked ?: return
    val kept = saved ?: return

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("News")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            SegmentedButton(!showSaved, { showSaved = false }, SegmentedButtonDefaults.itemShape(0, 2), icon = {}) { Text("Picked (${news.size})") }
            SegmentedButton(showSaved, { showSaved = true }, SegmentedButtonDefaults.itemShape(1, 2), icon = {}) { Text("Saved (${kept.size})") }
        }
        if (showSaved) {
            if (kept.isEmpty()) Empty("Nothing saved", "Save an article to keep it here. Saved summaries work offline.")
            LazyColumn { items(kept, key = { it.url }) { a -> ArticleCard(a, { open(a.url) }, { scope.launch { app.dao.setSaved(a.url, !a.saved) } }, null) } }
            return@Column
        }
        if (news.isEmpty()) { Empty("No picked news yet", "Stories that match your interests are listed here after a check."); return@Column }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
            Order.entries.forEach { o -> FilterChip(o == order, { order = o }, { Text(o.label) }) }
        }
        val groups = when (order) {
            Order.NEWEST -> listOf("" to news)
            Order.SITE -> news.groupBy { it.publisher }.toList().sortedBy { it.first }
            Order.INTEREST -> news.groupBy { it.topicName.orEmpty() }.toList().sortedBy { it.first }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            groups.forEach { (name, list) ->
                if (name.isNotEmpty()) item(key = "group $name") { Text("$name (${list.size})", Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp).semantics { heading() }, MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium) }
                items(list, key = { it.url }) { a -> NewsRow(a) { open(a.url) } }
            }
        }
    }
}

@Composable
private fun NewsRow(a: ArticleItem, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(3.dp)) {
        Text(a.title, color = if (a.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
        Text(listOfNotNull(a.publisher, a.publishedAt?.let(::ago)).joinToString("  ·  "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (a.topicName != null) Text("Matched: ${a.topicName}", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
}
