package com.mynewsagent.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mynewsagent.app.NewsApp
import com.mynewsagent.app.agent.CheckStatus
import com.mynewsagent.app.agent.Found
import com.mynewsagent.app.agent.Look

/** A check at work: every headline it found, its link, and what it matched. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckScreen(app: NewsApp, open: (String) -> Unit, web: (String) -> Unit, back: () -> Unit) {
    val log by app.agent.log.collectAsState()
    val status by remember { app.scheduler.status }.collectAsState(CheckStatus())
    val problem by app.agent.modelProblem.collectAsState()

    val all = log.found.values
    val matched = all.filter { it.look == Look.MATCHED }.sortedByDescending { it.score }
    // The one being read now comes first, so the screen visibly moves.
    val pending = all.filter { it.look in setOf(Look.READING, Look.READ, Look.WAITING) }.sortedBy { if (it.look == Look.READING) 0 else if (it.look == Look.READ) 1 else 2 }
    val left = all.filter { it !in matched && it !in pending }.sortedBy { it.look }

    Scaffold(topBar = {
        TopAppBar({ Text(if (status.running) "Checking your sites" else "Latest check") }, navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } })
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (status.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(2.dp)) {
                Text("${all.size} headlines found, ${matched.size} matched", fontWeight = FontWeight.SemiBold)
                status.text?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                log.sites.values.filter { it.error != null }.forEach { Text("${it.name}: ${it.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (all.isEmpty() && !status.running) item { Empty("Nothing to show yet", "Tap Check now on the Briefing screen to see your agent at work.") }
                for ((title, list) in listOf("Matched" to matched, (if (status.running) "Still checking" else "Not finished") to pending, "Left out" to left)) {
                    if (list.isEmpty()) continue
                    item(key = title) { Text("$title (${list.size})", Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp).semantics { heading() }, MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium) }
                    items(list, key = { it.url }) { f -> FoundRow(f, { if (f.look in setOf(Look.NOT_READ, Look.WAITING, Look.READING)) web(f.url) else open(f.url) }, { web(f.url) }) }
                }
            }
        }
    }
}

@Composable
private fun FoundRow(f: Found, open: () -> Unit, web: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(3.dp)) {
        Text(f.publisher, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(f.title, style = MaterialTheme.typography.titleMedium)
        Text(
            f.url.removePrefix("https://").removePrefix("www."), Modifier.clickable(onClickLabel = "Open the original", onClick = web).padding(vertical = 4.dp),
            MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (f.look == Look.MATCHED) {
            Text("Matched: ${f.topic}" + if (f.strong) " (strong match)" else "", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Text(if (f.words.isNotEmpty()) "Your words in the article: ${f.words.joinToString()}" else f.why.orEmpty(), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium)
        } else Text(explain(f.look), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

private fun explain(look: Look) = when (look) {
    Look.WAITING -> "Waiting"
    Look.READING -> "Reading the article"
    Look.READ -> "Read, waiting to be matched"
    Look.MATCHED -> "Matched"
    Look.NOT_MATCHED -> "Not close to any of your interests"
    Look.EXCLUDED -> "Contains a word you never want to see"
    Look.OTHER_LANGUAGE -> "Not in English or Bangla, so it could not be matched"
    Look.DUPLICATE -> "Same story as another headline"
    Look.DISMISSED -> "You dismissed this earlier"
    Look.NOT_READ -> "Not read this time. The next check tries again"
    Look.NO_RESULT -> "Read, but not matched yet"
}
