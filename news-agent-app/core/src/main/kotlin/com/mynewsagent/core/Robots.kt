package com.mynewsagent.core

/** The parts of robots.txt (RFC 9309) that apply to this app. */
class Robots private constructor(private val rules: List<Rule>, val crawlDelayMs: Long) {
    private class Rule(val allow: Boolean, val pattern: String) {
        private val regex = Regex(
            pattern.removeSuffix("$").split("*").joinToString(".*") { Regex.escape(it) } +
                if (pattern.endsWith("$")) "$" else "",
        )
        fun matches(path: String) = regex.matchesAt(path, 0)
    }

    /** The longest matching rule wins; allow wins a tie. */
    fun allows(path: String): Boolean =
        rules.filter { it.matches(path) }
            .maxWithOrNull(compareBy({ it.pattern.length }, { it.allow }))?.allow ?: true

    companion object {
        val ALLOW_ALL = Robots(emptyList(), 0)
        val DENY_ALL = Robots(listOf(Rule(false, "/")), 0)

        fun parse(text: String, agent: String): Robots {
            class Group(val agents: MutableList<String> = mutableListOf(), val rules: MutableList<Rule> = mutableListOf(), var delay: Double = 0.0)
            val groups = mutableListOf<Group>()
            var readingAgents = false
            for (line in text.removePrefix("\uFEFF").lineSequence()) {
                val body = line.substringBefore('#')
                val key = body.substringBefore(':', "").trim().lowercase()
                val value = body.substringAfter(':', "").trim()
                when (key) {
                    "user-agent" -> {
                        if (!readingAgents) groups += Group()
                        groups.last().agents += value.lowercase()
                        readingAgents = true
                    }
                    "allow", "disallow" -> {
                        readingAgents = false
                        if (value.isNotEmpty()) groups.lastOrNull()?.rules?.add(Rule(key == "allow", value))
                    }
                    "crawl-delay" -> {
                        readingAgents = false
                        value.toDoubleOrNull()?.let { groups.lastOrNull()?.delay = it }
                    }
                }
            }
            val mine = groups.filter { agent.lowercase() in it.agents }.ifEmpty { groups.filter { "*" in it.agents } }
            return Robots(mine.flatMap { it.rules }, ((mine.maxOfOrNull { it.delay } ?: 0.0) * 1000).toLong().coerceIn(0, 30_000))
        }
    }
}
