package com.mynewsagent.app

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner

class TestApp : NewsApp() {
    override val engine = FakeEngine()
}

class TestRunner : AndroidJUnitRunner() {
    override fun newApplication(loader: ClassLoader, name: String, context: Context): Application =
        super.newApplication(loader, TestApp::class.java.name, context)
}
