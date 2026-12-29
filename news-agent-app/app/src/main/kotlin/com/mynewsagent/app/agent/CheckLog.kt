package com.mynewsagent.app.agent

import com.mynewsagent.core.Candidate

/** How far one headline has come in the latest check. */
enum class Look { WAITING, READING, READ, MATCHED, NOT_MATCHED, EXCLUDED, OTHER_LANGUAGE, DUPLICATE, DISMISSED, NOT_READ, NO_RESULT }

data class Found(
    val url: String,
    val title: String,
    val publisher: String,
    val look: Look = Look.WAITING,
    val topic: String? = null,
    /** The user's own keywords that appear in the article. Empty when it matched by meaning. */
    val words: List<String> = emptyList(),
    val why: String? = null,
    val score: Double = 0.0,
    val strong: Boolean = false,
)

data class SiteLook(val name: String, val done: Boolean = false, val headlines: Int = 0, val error: String? = null)

/** What the latest check looked at and decided. Kept in memory only, for the screen that shows a check at work. */
data class CheckLog(val sites: Map<Long, SiteLook> = emptyMap(), val found: Map<String, Found> = emptyMap()) {
    fun listed(sourceId: Long, publisher: String, headlines: List<Candidate>) = copy(
        sites = sites + (sourceId to SiteLook(publisher, headlines = headlines.size)),
        found = found + headlines.filter { it.url !in found }.associate { it.url to Found(it.url, it.title, publisher) },
    )

    fun with(url: String, change: (Found) -> Found): CheckLog = found[url]?.let { copy(found = found + (url to change(it))) } ?: this

    fun with(changes: Map<String, (Found) -> Found>): CheckLog =
        copy(found = found.mapValues { (url, f) -> changes[url]?.invoke(f) ?: f })
}
