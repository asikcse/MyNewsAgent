package com.mynewsagent.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Interests
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.mynewsagent.app.NewsApp

enum class Tab(val label: String, val icon: ImageVector) {
    Briefing("Briefing", Icons.Outlined.Newspaper),
    News("News", Icons.Outlined.Checklist),
    Interests("Interests", Icons.Outlined.Interests),
    Sources("Sources", Icons.Outlined.Public),
    Settings("Settings", Icons.Outlined.Settings),
}

@Composable
fun AppUi(app: NewsApp, requested: String?, onRequestHandled: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Briefing) }
    var article by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val screens = rememberSaveableStateHolder()

    var web by rememberSaveable { mutableStateOf<String?>(null) }
    var checking by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(requested) { if (requested != null) { web = null; article = requested; onRequestHandled() } }
    // Screens on top of the tabs, nearest first. Each keeps its scroll position while another covers it.
    web?.let { url -> WebScreen(url) { web = null }; return }
    article?.let { url ->
        val close = { article = null; screens.removeState(url) }
        BackHandler(onBack = close)
        screens.SaveableStateProvider(url) { ArticleScreen(app, url, { web = it }, close) }
        return
    }
    if (checking) {
        BackHandler { checking = false }
        screens.SaveableStateProvider("check") { CheckScreen(app, { article = it }, { web = it }) { checking = false } }
        return
    }
    BackHandler(tab != Tab.Briefing) { tab = Tab.Briefing }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(t == tab, { tab = t }, { Icon(t.icon, null) }, label = { Text(t.label, maxLines = 1) })
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            screens.SaveableStateProvider(tab) {
                when (tab) {
                    Tab.Briefing -> BriefingScreen(app, snackbar, { article = it }, { checking = true }, { tab = it })
                    Tab.News -> NewsScreen(app) { article = it }
                    Tab.Interests -> InterestsScreen(app)
                    Tab.Sources -> SourcesScreen(app, snackbar)
                    Tab.Settings -> SettingsScreen(app)
                }
            }
        }
    }
}
