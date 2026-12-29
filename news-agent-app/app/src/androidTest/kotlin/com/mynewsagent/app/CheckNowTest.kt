package com.mynewsagent.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals

/** "Check now" through Android's real background work system. */
@RunWith(AndroidJUnit4::class)
class CheckNowTest {
    @Test fun runsAndReportsBack() = runBlocking<Unit> {
        val app = ApplicationProvider.getApplicationContext<TestApp>()
        app.db.clearAllTables()
        app.scheduler.checkNow()
        val status = withTimeout(120_000) { app.scheduler.status.first { !it.running && it.text != null } }
        assertEquals("Add a source first", status.text)
    }
}
