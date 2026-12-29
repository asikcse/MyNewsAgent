package com.mynewsagent.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object Urls {
    private val tracking = setOf(
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "igshid",
        "mc_cid", "mc_eid", "cmpid", "ns_campaign", "ns_mchannel", "ns_source", "ns_linkname",
        "at_medium", "at_campaign", "at_custom1", "at_custom2", "at_custom3", "at_custom4",
        "ocid", "smid", "partner", "traffic_source", "ref_src", "ref_url", "_ga", "guccounter",
    )

    private fun isTracking(name: String) =
        name.lowercase().let { it.startsWith("utm_") || it in tracking }

    /** Turns what a person types ("example.com/news") into an https address. */
    fun fromInput(input: String): String? {
        val s = input.trim()
        if (s.isEmpty() || s.any(Char::isWhitespace)) return null
        val withScheme = if ("://" in s) s else "https://$s"
        val url = withScheme.toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        return if ('.' in url.host) url.toString() else null
    }

    /** One canonical form per article, so the same story is not stored twice. */
    fun normalize(raw: String): String? = raw.trim().toHttpUrlOrNull()?.let(::normalize)

    fun normalize(url: HttpUrl): String {
        val b = url.newBuilder().fragment(null).query(null)
        for (i in 0 until url.querySize) {
            val name = url.queryParameterName(i)
            if (!isTracking(name)) b.addQueryParameter(name, url.queryParameterValue(i))
        }
        val segments = url.pathSegments
        if (segments.size > 1 && segments.last().isEmpty()) b.removePathSegment(segments.size - 1)
        return b.build().toString()
    }

    fun host(url: String): String? = url.toHttpUrlOrNull()?.host

    /** "www.example.com" and "example.com" are the same publisher; any other subdomain is not assumed to be. */
    fun hostKey(host: String): String = host.lowercase().removePrefix("www.")

    fun isApproved(host: String, approved: Set<String>): Boolean =
        approved.any { hostKey(it) == hostKey(host) }

    /** True when [url] is below the path of [section]. A bare site address covers everything. */
    fun inSection(url: HttpUrl, section: HttpUrl): Boolean {
        val prefix = section.pathSegments.filter { it.isNotEmpty() }
            .let { if (it.lastOrNull()?.contains('.') == true) it.dropLast(1) else it }
        return url.pathSegments.filter { it.isNotEmpty() }.take(prefix.size) == prefix
    }
}
