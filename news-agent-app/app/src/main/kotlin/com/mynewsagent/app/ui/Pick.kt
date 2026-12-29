package com.mynewsagent.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mynewsagent.app.NewsApp
import com.mynewsagent.app.data.TopicRow
import com.mynewsagent.app.data.asLines
import com.mynewsagent.app.data.toLines
import com.mynewsagent.core.Lang
import com.mynewsagent.core.Suggestions
import kotlinx.coroutines.launch
import java.util.Locale

/** Bangla first for people whose phone or existing choices are in Bangla. */
fun preferredLanguage(vararg clues: String): Lang =
    clues.firstNotNullOfOrNull { Suggestions.languageOf(it) } ?: if (Locale.getDefault().language == "bn") Lang.BN else Lang.EN

@Composable
fun LanguageChoice(lang: Lang, change: (Lang) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(Lang.EN to "English", Lang.BN to "বাংলা").forEachIndexed { i, (value, label) ->
            SegmentedButton(value == lang, { change(value) }, SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(label) }
        }
    }
}

/** The full list behind "View more". Taps apply at once; the caller owns the selection. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChoiceSheet(title: String, start: Lang, groups: (Lang) -> List<Pair<String, List<String>>>, isSelected: (String) -> Boolean, toggle: (String) -> Unit, close: () -> Unit) {
    var lang by rememberSaveable { mutableStateOf(start) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(close) { Text("Done") }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { LanguageChoice(lang) { lang = it } }
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            items(groups(lang), key = { "$lang ${it.first}" }) { (name, options) ->
                if (name.isNotEmpty()) Text(name, Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { o -> FilterChip(isSelected(o), { toggle(o) }, { Text(o) }) }
                }
            }
        }
    }
}

/** Choose any number of ready-made interests, or go on to write one. */
@Composable
fun InterestPicker(app: NewsApp, existing: List<TopicRow>, close: () -> Unit, write: () -> Unit) {
    var lang by rememberSaveable { mutableStateOf(preferredLanguage(*existing.map { it.name }.toTypedArray())) }
    var all by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val names = chosen.toLines()
    val followed = existing.map { it.name.lowercase() }
    BackHandler(onBack = close)

    fun add() {
        val ideas = Lang.entries.flatMap(Suggestions::interests).filter { it.name in chosen.toLines() }
        scope.launch {
            ideas.forEach { app.dao.insert(TopicRow(name = it.name, description = it.description, keywords = it.keywords.asLines(), priority = 3)) }
            app.preferencesChanged()
            close()
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Add interests") { TextButton(close) { Text("Cancel") } }
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
            OutlinedButton(write, Modifier.fillMaxWidth()) { Text("Write my own") }
            LanguageChoice(lang) { lang = it }
            Text("Choose the language of the sites you read.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        val ideas = Suggestions.interests(lang)
        val sections = if (all) ideas.groupBy { it.group }.toList() else listOf("" to ideas.take(Suggestions.COMMON))
        LazyColumn(Modifier.weight(1f)) {
            sections.forEach { (group, list) ->
                if (group.isNotEmpty()) item(key = "group $group") { Text(group, Modifier.padding(start = 20.dp, top = 16.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall) }
                items(list, key = { it.name }) { idea ->
                    val has = idea.name.lowercase() in followed
                    val on = idea.name in names
                    Row(
                        Modifier.fillMaxWidth().toggleable(on || has, enabled = !has, role = Role.Checkbox) {
                            chosen = (if (on) names - idea.name else names + idea.name).asLines()
                        }.padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(idea.name, style = MaterialTheme.typography.titleMedium)
                            Text(if (has) "Already added" else idea.description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                        Checkbox(on || has, null, enabled = !has)
                    }
                }
            }
            if (!all) item(key = "more") { TextButton({ all = true }, Modifier.padding(horizontal = 8.dp)) { Text("View more") } }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Button(::add, Modifier.fillMaxWidth(), enabled = names.isNotEmpty()) {
                Text(when (names.size) { 0 -> "Add"; 1 -> "Add 1 interest"; else -> "Add ${names.size} interests" })
            }
        }
    }
}

const val FIRST = 6
