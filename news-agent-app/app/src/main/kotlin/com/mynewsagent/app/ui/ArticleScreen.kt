package com.mynewsagent.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mynewsagent.app.NewsApp
import com.mynewsagent.app.data.toLines
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleScreen(app: NewsApp, url: String, read: (String) -> Unit, back: () -> Unit) {
    val row by remember(url) { app.dao.articleFlow(url) }.collectAsState(null)
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(url) {
        app.dao.setRead(url, true)
        val a = app.dao.article(url)
        if (a != null && a.summary == null && a.text.isNotBlank()) { busy = true; message = app.agent.summarizeOne(url); busy = false }
        // Quoting key points is quick. Writing them with a language model is not, so that waits for the button.
        if (a != null && a.details == null && !a.excerptOnly && a.text.isNotBlank() && !app.engine.canGenerate) app.agent.details(url)
    }

    Scaffold(topBar = {
        TopAppBar({}, navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } }, actions = {
            row?.let { a ->
                IconButton({ scope.launch { app.dao.setRead(url, false); back() } }) { Icon(Icons.Outlined.MarkEmailUnread, "Mark as unread") }
                IconButton({ scope.launch { app.dao.setSaved(url, !a.saved) } }) { Icon(if (a.saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, if (a.saved) "Remove from saved" else "Save") }
                IconButton({ scope.launch { app.dao.setDismissed(url, true); back() } }) { Icon(Icons.Outlined.Close, "Dismiss") }
            }
        })
    }) { padding ->
        val a = row
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp), Arrangement.spacedBy(14.dp)) {
            if (a == null) return@Column
            Text(listOfNotNull(a.publisher, a.publishedAt?.let(::ago)).joinToString("  ·  "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            Text(a.title, style = MaterialTheme.typography.headlineSmall)
            if (a.excerptOnly) Text("Excerpt only. The publisher did not make the full article available to read here.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            a.summary?.let {
                Origin(if (a.summaryGenerated) "Summary, written on this phone" else "From the article")
                Text(it, style = MaterialTheme.typography.bodyLarge)
            }
            if (a.why != null) Column {
                Origin("Why this matched: ${a.topicName}")
                Text(a.why, color = MaterialTheme.colorScheme.secondary)
            }
            val points = a.details?.toLines().orEmpty()
            if (points.isNotEmpty()) {
                Origin(if (a.detailsGenerated) "More details, written on this phone" else "More details, quoted from the article")
                points.forEach { Row(Modifier.fillMaxWidth()) { Text("•  "); Text(it, style = MaterialTheme.typography.bodyLarge) } }
            }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text("Reading the article on your phone") }
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button({ read(a.url) }, Modifier.fillMaxWidth()) { Text("Read original") }
            if (points.isEmpty()) OutlinedButton({ scope.launch { busy = true; message = app.agent.details(url); busy = false } }, Modifier.fillMaxWidth(), enabled = !busy && !a.excerptOnly) { Text("More details") }
        }
    }
}

@Composable
private fun Origin(text: String) = Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
