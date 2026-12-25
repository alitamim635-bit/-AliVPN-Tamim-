package com.alitamim.alivpn.core

import android.text.Html
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Turns a subscription URL or a Telegram channel link into a few share links. */
object SubscriptionFetcher {
    // Kept small: manual configs are tried first, and only a few servers are tried per connect.
    private const val LIMIT = 4
    private val URL_PATTERN = Regex("https?://\\S+")
    private val LINK = Regex("(?i)(?:vless|vmess|trojan|ss)://[^\\s<>'\\u00A0]+")

    /** Returns [input] unchanged when it has no web address in it. */
    suspend fun expand(input: String): String = withContext(Dispatchers.IO) {
        if (LINK.containsMatchIn(input)) return@withContext input
        val urls = URL_PATTERN.findAll(input).map { it.value.trimEnd('.', ',') }.toList()
        if (urls.isEmpty()) return@withContext input
        urls.flatMap { url -> runCatching { fetch(url) }.getOrDefault(emptyList()) }
            .joinToString("\n")
    }

    private fun fetch(url: String): List<String> {
        val telegram = url.startsWith("https://t.me/")
        val address = if (telegram && !url.startsWith("https://t.me/s/")) {
            url.replace("https://t.me/", "https://t.me/s/")
        } else {
            url
        }
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        val body = try {
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
        val text = when {
            telegram -> Html.fromHtml(body, Html.FROM_HTML_MODE_LEGACY).toString()
            body.contains("://") -> body
            else -> String(Base64.decode(body.trim(), Base64.DEFAULT), Charsets.UTF_8)
        }
        val links = LINK.findAll(text).map { it.value }.filter { VlessParser.parse(it) != null }.toList()
        // A channel page lists the newest posts last.
        return if (telegram) links.takeLast(LIMIT) else links.take(LIMIT)
    }
}
