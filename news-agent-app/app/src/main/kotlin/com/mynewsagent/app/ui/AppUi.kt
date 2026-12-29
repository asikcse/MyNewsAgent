package com.mynewsagent.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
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
    Saved("Saved", Icons.Outlined.BookmarkBorder),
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

    LaunchedEffect(requested) { if (requested != null) { article = requested; onRequestHandled() } }
    article?.let { url ->
        BackHandler { article = null }
        ArticleScreen(app, url) { article = null }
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
                    Tab.Briefing -> BriefingScreen(app, snackbar, { article = it }, { tab = it })
                    Tab.Saved -> SavedScreen(app) { article = it }
                    Tab.Interests -> InterestsScreen(app)
                    Tab.Sources -> SourcesScreen(app, snackbar)
                    Tab.Settings -> SettingsScreen(app)
                }
            }
        }
    }
}
