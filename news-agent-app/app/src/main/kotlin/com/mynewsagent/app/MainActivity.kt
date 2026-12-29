package com.mynewsagent.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.mynewsagent.app.ui.AppUi
import com.mynewsagent.app.ui.NewsTheme

class MainActivity : ComponentActivity() {
    private val requested = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) requested.value = intent.getStringExtra(ARTICLE)
        setContent { NewsTheme { AppUi(NewsApp.of(this), requested.value) { requested.value = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(ARTICLE)?.let { requested.value = it }
    }

    companion object { const val ARTICLE = "article" }
}
