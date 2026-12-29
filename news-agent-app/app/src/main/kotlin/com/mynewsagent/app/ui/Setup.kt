package com.mynewsagent.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mynewsagent.app.NewsApp
import com.mynewsagent.app.data.SourceRow
import com.mynewsagent.app.data.TopicRow
import com.mynewsagent.app.data.asLines
import com.mynewsagent.app.data.toLines
import com.mynewsagent.core.Lang
import com.mynewsagent.core.PreviewResult
import com.mynewsagent.core.SiteIdea
import com.mynewsagent.core.SourceKind
import com.mynewsagent.core.SourcePreview
import com.mynewsagent.core.Suggestions
import com.mynewsagent.core.Urls
import com.mynewsagent.core.Text as CleanText
import kotlinx.coroutines.launch

@Composable
fun InterestsScreen(app: NewsApp) {
    val topics by remember { app.dao.topics() }.collectAsState(null)
    val settings by app.settings.state.collectAsState()
    var editing by rememberSaveable { mutableStateOf<Long?>(null) } // 0 is a new interest
    val list = topics ?: return
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) { InterestPicker(app, list, { picking = false }) { picking = false; editing = 0 }; return }
    editing?.let { id -> TopicEditor(app, list.firstOrNull { it.id == id }) { editing = null }; return }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Interests") { Button({ picking = true }) { Text("Add") } }
        LazyColumn {
            if (list.isEmpty()) item { Empty("What do you want to follow?", "Choose from 20 common interests, or describe one in your own words.") { Button({ picking = true }) { Text("Choose interests") } } }
            items(list, key = { it.id }) { t ->
                Column(Modifier.fillMaxWidth().clickable { editing = t.id }.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(4.dp)) {
                    Row { Text(t.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text("Priority ${t.priority}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
                    Text(t.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (t.keywordList.isNotEmpty()) Text(t.keywordList.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
            item {
                Column(Modifier.padding(20.dp), Arrangement.spacedBy(8.dp)) {
                    Text("Never show", style = MaterialTheme.typography.titleMedium)
                    PhraseField("Word or phrase to exclude", "Articles containing any of these are always left out.", settings.excluded, Suggestions.excluded(preferredLanguage(*list.map { it.name }.toTypedArray())), { lang -> listOf("" to Suggestions.excluded(lang)) }) { new ->
                        app.settings.update { it.copy(excluded = new) }; app.preferencesChanged()
                    }
                }
            }
        }
    }
}

@Composable
private fun TopicEditor(app: NewsApp, topic: TopicRow?, close: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(topic?.name.orEmpty()) }
    var about by rememberSaveable { mutableStateOf(topic?.description.orEmpty()) }
    var words by rememberSaveable { mutableStateOf(topic?.keywords.orEmpty()) }
    var priority by rememberSaveable { mutableIntStateOf(topic?.priority ?: 3) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = close)

    fun finish(action: suspend () -> Unit) { scope.launch { action(); app.preferencesChanged(); close() } }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        ScreenTitle(if (topic == null) "New interest" else "Edit interest") { TextButton(close) { Text("Cancel") } }
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            OutlinedTextField(about, { about = it }, Modifier.fillMaxWidth(), label = { Text("What matters to you") }, minLines = 3, supportingText = { Text("A full sentence works best. This is what articles are compared with. For Bangla sites, describe it in Bangla for the best matches.") })
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PhraseField(
                    "Keyword or phrase", "Optional. An exact match raises an article's rank.", words.toLines(), Suggestions.keywordsFor(name, about),
                    { lang -> Suggestions.interests(lang).map { it.name to it.keywords } }, preferredLanguage(name + about),
                ) { words = it.asLines() }
            }
            Text("Priority", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                (1..5).forEach { p -> SegmentedButton(p == priority, { priority = p }, SegmentedButtonDefaults.itemShape(p - 1, 5), icon = {}) { Text("$p") } }
            }
            Text("1 is lowest, 5 is highest", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Button(
                {
                    val row = TopicRow(topic?.id ?: 0, CleanText.clean(name), CleanText.clean(about), words, priority)
                    finish { if (topic == null) app.dao.insert(row) else app.dao.update(row) }
                },
                Modifier.fillMaxWidth(), enabled = name.isNotBlank() && about.isNotBlank(),
            ) { Text("Save interest") }
            if (topic != null) TextButton({ finish { app.dao.deleteTopic(topic.id) } }, Modifier.fillMaxWidth()) { Text("Delete interest", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhraseField(
    label: String, help: String, phrases: List<String>, suggested: List<String>, more: (Lang) -> List<Pair<String, List<String>>>,
    lang: Lang = Suggestions.languageOf(suggested.firstOrNull().orEmpty()) ?: preferredLanguage(), onChange: (List<String>) -> Unit,
) {
    var sheet by rememberSaveable { mutableStateOf(false) }
    // Read through state: Compose treats two ::has references as equal even when they hold different lists.
    val now by rememberUpdatedState(phrases)
    fun has(p: String) = now.any { it.equals(p, true) }
    fun toggle(p: String) = onChange(if (has(p)) now.filterNot { it.equals(p, true) } else now + p)
    var text by rememberSaveable { mutableStateOf("") }
    fun add() {
        val new = text.split(',', '،', '\n').map(CleanText::clean).filter { it.isNotEmpty() }
        if (new.isNotEmpty()) onChange((now + new).distinctBy { it.lowercase() })
        text = ""
    }
    OutlinedTextField(
        text, { text = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, supportingText = { Text(help) },
        trailingIcon = { TextButton(::add, enabled = text.isNotBlank()) { Text("Add") } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
    )
    if (phrases.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        phrases.forEach { p -> InputChip(true, { onChange(phrases - p) }, { Text(p) }, trailingIcon = { Icon(Icons.Outlined.Close, "Remove") }) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        suggested.filterNot(::has).take(FIRST).forEach { p -> SuggestionChip({ toggle(p) }, { Text(p) }, icon = { Icon(Icons.Outlined.Add, null) }) }
        TextButton({ sheet = true }) { Text(if (suggested.isEmpty()) "Choose from a list" else "View more") }
    }
    if (sheet) ChoiceSheet(label, lang, more, ::has, ::toggle) { sheet = false }
}

@Composable
fun SourcesScreen(app: NewsApp, snackbar: SnackbarHostState) {
    val sources by remember { app.dao.sources() }.collectAsState(null)
    val scope = rememberCoroutineScope()
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val list = sources ?: return
    if (adding) { AddSource(app, list, { adding = false }) { scope.launch { snackbar.showSnackbar(it) } }; return }
    list.firstOrNull { it.id == editing }?.let { EditSource(app, it) { editing = null } }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Sources") { Button({ adding = true }) { Text("Add") } }
        LazyColumn {
            if (list.isEmpty()) item { Empty("Where should your agent look?", "Choose from 20 top sites, or add any website, section page or RSS feed. The app only visits sites you approve.") { Button({ adding = true }) { Text("Choose sites") } } }
            items(list, key = { it.id }) { s ->
                Column(Modifier.fillMaxWidth().clickable { editing = s.id }.padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.publisher, style = MaterialTheme.typography.titleMedium)
                            Text(s.url, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                        Switch(s.enabled, { on -> scope.launch { app.dao.setEnabled(s.id, on) } })
                    }
                    Text(
                        when { !s.enabled -> "Paused"; s.lastSuccessAt != null -> "Last successful check ${ago(s.lastSuccessAt)}"; else -> "Not checked yet" },
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    )
                    if (s.lastError != null) Text(s.lastError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    if (s.pendingHostList.isNotEmpty()) {
                        Text("Some articles are on ${s.pendingHostList.joinToString()}. Allow reading them there?", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
                        Row { TextButton({ scope.launch { app.agent.approveHosts(s.id) } }) { Text("Allow") }; TextButton({ scope.launch { app.dao.clearPending(s.id) } }) { Text("Not now") } }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun EditSource(app: NewsApp, s: SourceRow, close: () -> Unit) {
    var name by rememberSaveable(s.id) { mutableStateOf(s.publisher) }
    var section by rememberSaveable(s.id) { mutableStateOf(s.sectionOnly) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        close, title = { Text("Edit source") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                if (s.kind == SourceKind.PAGE) SwitchRow("Only this section", "Skip links to other parts of the site", section) { section = it }
                Text("To change the address, remove this source and add the new one.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton({ scope.launch { app.dao.editSource(s.id, name.trim(), section); close() } }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton({ scope.launch { app.dao.deleteSource(s.id); close() } }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
    )
}

@Composable
private fun AddSource(app: NewsApp, existing: List<SourceRow>, close: () -> Unit, tell: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<String?>(null) }
    var approved by remember { mutableStateOf(emptySet<String>()) }
    var preview by remember { mutableStateOf<SourcePreview?>(null) }
    var picked by remember { mutableStateOf<SiteIdea?>(null) }
    var section by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = close)

    var lang by rememberSaveable { mutableStateOf(preferredLanguage(*existing.map { it.publisher }.toTypedArray())) }
    var all by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()

    fun look() {
        val url = Urls.fromInput(input)
        if (url == null) { error = "Enter a website or feed address, such as example.com/news"; return }
        scope.launch {
            busy = true; error = null; preview = null; ask = null
            when (val r = app.reader.preview(url, approved)) {
                is PreviewResult.Ok -> {
                    // A suggested site keeps its clear name; section pages often call themselves only by the site name.
                    preview = picked?.takeIf { it.url == url }?.let { r.preview.copy(publisher = it.name.substringBefore(" (")) } ?: r.preview
                    section = r.preview.outsideSection > 0 && r.preview.headlines.size >= 3
                }
                is PreviewResult.NeedsHost -> ask = r.host
                is PreviewResult.Failed -> error = r.message
            }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(scroll)) {
        ScreenTitle("Add a source") { TextButton(close) { Text("Done") } }
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), Arrangement.spacedBy(14.dp)) {
            OutlinedTextField(
                input, { input = it; preview = null; error = null; ask = null; approved = emptySet() }, Modifier.fillMaxWidth(), label = { Text("Website or feed address") }, singleLine = true, isError = error != null,
                supportingText = { Text(error ?: "For example, example.com/business") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { look() }),
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (preview == null && ask == null) Button(::look, Modifier.fillMaxWidth(), enabled = input.isNotBlank() && !busy) { Text("Preview") }
            ask?.let { host ->
                Text("This address leads to $host. Allow the app to read it there?")
                Button({ approved = approved + host; look() }, Modifier.fillMaxWidth()) { Text("Allow $host") }
            }
            preview?.let { p ->
                Text(p.publisher, style = MaterialTheme.typography.titleLarge)
                Text(if (p.kind == SourceKind.FEED) "News feed found. Latest headlines:" else "Headlines found on this page:", color = MaterialTheme.colorScheme.onSurfaceVariant)
                p.headlines.take(5).forEach { Text("•  ${it.title}") }
                if (p.outsideSection > 0) SwitchRow("Only this section", "${p.outsideSection} more links on the page lead to other parts of the site", section) { section = it }
                Text("Your agent will read from", fontWeight = FontWeight.Medium)
                Text(p.hosts.joinToString("\n"))
                Button(
                    {
                        scope.launch {
                            val id = app.dao.insert(SourceRow(url = p.url, publisher = p.publisher, kind = p.kind, approvedHosts = p.hosts.asLines(), sectionOnly = section))
                            tell(if (id == -1L) "You already follow this address" else "${p.publisher} added")
                            input = ""; preview = null; approved = emptySet()
                        }
                    },
                    Modifier.fillMaxWidth(),
                ) { Text("Allow and add") }
            }
            if (preview == null && ask == null) {
                val row = @Composable { site: SiteIdea ->
                    SiteRow(site, existing.any { Urls.normalize(it.url) == Urls.normalize(site.url) }, !busy) {
                        picked = site; input = site.url; approved = emptySet(); look(); scope.launch { scroll.animateScrollTo(0) }
                    }
                }
                Text("Or choose from the top 20", style = MaterialTheme.typography.titleLarge)
                Suggestions.topSites.groupBy { it.group }.forEach { (group, list) -> GroupTitle("$group (${list.size})"); list.forEach { row(it) } }
                GroupTitle(Suggestions.refusedSites.first().group)
                Text("These may still work from your phone.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Suggestions.refusedSites.forEach { row(it) }

                Text("Or follow one section", style = MaterialTheme.typography.titleLarge)
                LanguageChoice(lang) { lang = it }
                val top = Suggestions.topSites.map { it.url }
                val sites = Suggestions.sites(lang).filter { it.url !in top }
                if (all) sites.groupBy { it.group }.forEach { (group, list) -> GroupTitle(group); list.forEach { row(it) } }
                else { sites.take(FIRST).forEach { row(it) }; TextButton({ all = true }) { Text("View more") } }
            }
        }
    }
}

@Composable
private fun GroupTitle(text: String) = Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)

@Composable
private fun SiteRow(site: SiteIdea, has: Boolean, enabled: Boolean, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = !has && enabled, onClick = choose).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(site.name, style = MaterialTheme.typography.titleMedium)
            Text(site.url.removePrefix("https://").removePrefix("www.").removeSuffix("/"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (site.note != null) Text(site.note!!, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
        }
        if (has) Text("Added", color = MaterialTheme.colorScheme.onSurfaceVariant) else Icon(Icons.Outlined.Add, "Add ${site.name}", tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun SwitchRow(title: String, body: String?, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title); if (body != null) Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        Switch(on, change)
    }
}
