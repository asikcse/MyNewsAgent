package com.mynewsagent.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed interface FetchResult {
    class Ok(val url: HttpUrl, val body: ByteArray, val contentType: String, val charset: String?) : FetchResult
    data class NeedsHost(val host: String) : FetchResult
    /** The publisher does not want this page read automatically: robots.txt, login, paywall or region block. */
    data class Restricted(val reason: String) : FetchResult
    data class Failed(val message: String) : FetchResult
}

/**
 * The only class in the app that contacts publishers.
 *
 * It follows redirects by hand so that every hop is checked against the hosts the user approved, obeys
 * robots.txt, spaces out requests to one host, and sends nothing that identifies the user: no cookies, no
 * referrer, no interest terms.
 */
class WebClient(
    base: OkHttpClient = OkHttpClient(),
    private val minDelayMs: Long = 1_000,
    /** Tests only. In the app every http address is upgraded to https. */
    private val allowHttp: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val client = base.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    private class HostState {
        val lock = Mutex()
        var lastRequest = 0L
        var robots: Robots? = null
        var robotsAt = 0L
        var backOffUntil = 0L
    }

    private val hosts = ConcurrentHashMap<String, HostState>()

    suspend fun get(url: String, approvedHosts: Set<String>): FetchResult {
        var current = url.toHttpUrlOrNull() ?: return FetchResult.Failed("That address is not valid")
        repeat(MAX_REDIRECTS + 1) {
            current = secure(current)
            if (!Urls.isApproved(current.host, approvedHosts)) return FetchResult.NeedsHost(current.host)
            when (val step = step(current)) {
                is Step.Done -> return step.result
                is Step.Redirect -> current = step.to
            }
        }
        return FetchResult.Failed("Too many redirects")
    }

    private sealed interface Step {
        class Done(val result: FetchResult) : Step
        class Redirect(val to: HttpUrl) : Step
    }

    private suspend fun step(url: HttpUrl): Step {
        val state = hosts.getOrPut("${url.host}:${url.port}") { HostState() }
        return state.lock.withLock {
            if (now() < state.backOffUntil) return@withLock done(FetchResult.Failed("The site asked us to wait before checking again"))
            try {
                val robots = robots(url, state)
                val path = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
                if (!robots.allows(path)) {
                    return@withLock done(FetchResult.Restricted("The publisher does not allow automatic reading of this page"))
                }
                pause(state, robots)
                read(url, state)
            } catch (e: IOException) {
                done(FetchResult.Failed("Could not reach ${url.host}"))
            }
        }
    }

    private fun done(r: FetchResult) = Step.Done(r)

    private suspend fun read(url: HttpUrl, state: HostState): Step = call(url) { response ->
        when (val code = response.code) {
            in 300..399 -> response.header("Location")?.let(url::resolve)?.let { Step.Redirect(it) }
                ?: done(FetchResult.Failed("${url.host} sent a redirect without a valid address"))
            401, 402, 403, 407, 451 -> done(FetchResult.Restricted("The publisher restricts access to this page"))
            404, 410 -> done(FetchResult.Failed("Page not found"))
            429, 503 -> {
                val wait = response.header("Retry-After")?.toLongOrNull()?.coerceIn(30, 86_400) ?: 900
                state.backOffUntil = now() + wait * 1000
                done(FetchResult.Failed("${url.host} is busy and asked us to try later"))
            }
            in 200..299 -> {
                val body = response.body
                val bytes = body?.let(::capped)
                if (bytes == null) done(FetchResult.Failed("The page is too large to read"))
                else done(FetchResult.Ok(url, bytes, body.contentType()?.let { "${it.type}/${it.subtype}" } ?: "", body.contentType()?.charset()?.name()))
            }
            else -> done(FetchResult.Failed("${url.host} answered with error $code"))
        }
    }

    private suspend fun robots(url: HttpUrl, state: HostState): Robots {
        state.robots?.let { if (now() - state.robotsAt < ROBOTS_TTL_MS) return it }
        var target: HttpUrl = url.newBuilder().encodedPath("/robots.txt").query(null).fragment(null).build()
        var result: Robots? = null
        var hops = 0
        while (result == null) {
            var next: HttpUrl? = null
            result = call(target) { r ->
                when (r.code) {
                    in 200..299 -> Robots.parse(r.body?.let(::capped)?.decodeToString().orEmpty(), AGENT)
                    in 300..399 -> {
                        // Stay with the same publisher, even for robots.txt.
                        next = r.header("Location")?.let(target::resolve)?.let(::secure)
                            ?.takeIf { Urls.hostKey(it.host) == Urls.hostKey(url.host) && hops < 3 }
                        if (next == null) Robots.ALLOW_ALL else null
                    }
                    in 500..599, 429 -> Robots.DENY_ALL
                    else -> Robots.ALLOW_ALL
                }
            }
            next?.let { target = it; hops++ }
        }
        state.lastRequest = now()
        // A server error is temporary, so do not remember "deny" for a whole day.
        state.robots = result
        state.robotsAt = if (result === Robots.DENY_ALL) now() - ROBOTS_TTL_MS + 600_000 else now()
        return result
    }

    private suspend fun pause(state: HostState, robots: Robots) {
        val wait = state.lastRequest + maxOf(minDelayMs, robots.crawlDelayMs) - now()
        if (wait > 0) delay(wait)
        state.lastRequest = now()
    }

    private suspend fun <T> call(url: HttpUrl, block: (Response) -> T): T {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (compatible; $AGENT/1.0; personal news reader)")
            .header("Accept", "application/rss+xml, application/atom+xml, application/xml;q=0.9, text/html;q=0.9, */*;q=0.5")
            .build()
        return runInterruptible(Dispatchers.IO) { client.newCall(request).execute().use(block) }
    }

    private fun secure(url: HttpUrl): HttpUrl =
        if (url.isHttps || allowHttp) url
        else url.newBuilder().scheme("https").apply { if (url.port == 80) port(443) }.build()

    private fun capped(body: okhttp3.ResponseBody): ByteArray? {
        val source = body.source()
        source.request(MAX_BYTES + 1)
        return if (source.buffer.size > MAX_BYTES) null else source.readByteArray()
    }

    companion object {
        const val AGENT = "MyNewsAgent"
        private const val MAX_REDIRECTS = 5
        private const val MAX_BYTES = 6L * 1024 * 1024
        private const val ROBOTS_TTL_MS = 24L * 3600 * 1000
    }
}
