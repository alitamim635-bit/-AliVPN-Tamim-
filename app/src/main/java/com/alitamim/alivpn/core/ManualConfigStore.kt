package com.alitamim.alivpn.core

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Configs and proxies the user pasted by hand (or got from a subscription). One link per line. */
object ManualConfigStore {
    private const val PREFS = "manual_configs"
    private const val KEY = "links"
    private val START = Regex("(?:vless|vmess|trojan|ss|socks5|socks|http)://")

    data class AddResult(
        val added: List<VlessServer>,
        val duplicates: Int,
        val invalid: Int,
        val vmess: Int = 0
    )

    /**
     * Every link inside a pasted text. The text may hold many links, emoji, notes and even links glued
     * together; each link ends where whitespace or the next link starts.
     */
    fun extractLinks(text: String): List<String> {
        val starts = START.findAll(text).map { it.range.first }.toList()
        return starts.mapIndexed { i, start ->
            val end = if (i + 1 < starts.size) starts[i + 1] else text.length
            text.substring(start, end).trim().takeWhile { !it.isWhitespace() }.trimEnd('.', ',', ';')
        }.filter { it.length >= 12 }.distinct()
    }

    fun load(context: Context): List<VlessServer> =
        rawLinks(context).mapNotNull { VlessParser.parse(it) }

    /** Adds every valid link found in [text] (one or many, any separator). */
    fun add(context: Context, text: String): AddResult {
        val links = rawLinks(context).toMutableList()
        val keys = links.mapNotNull { VlessParser.parse(it)?.key }.toMutableSet()
        val added = ArrayList<VlessServer>()
        var dup = 0
        var invalid = 0
        for (link in extractLinks(text)) {
            val s = VlessParser.parse(link)
            if (s == null) { invalid++; continue }
            if (!keys.add(s.key)) { dup++; continue }
            links.add(link)
            added.add(s)
        }
        if (added.isNotEmpty()) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, links.joinToString("\n")).apply()
        }
        return AddResult(added, dup, invalid)
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    private fun rawLinks(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
}

/** Subscription links: a web address that returns a list of configs (plain text or base64). */
object SubscriptionStore {
    private const val PREFS = "subscriptions"
    private const val KEY = "urls"

    fun urls(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun addUrl(context: Context, url: String) {
        val all = urls(context).toMutableList()
        if (url !in all) all.add(url)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, all.joinToString("\n")).apply()
    }

    /** Downloads one subscription and saves its configs. Returns how many new configs were added. */
    suspend fun importUrl(context: Context, url: String): Int = withContext(Dispatchers.IO) {
        importBlocking(context, url)
    }

    /** Refreshes every saved subscription. Failures of single subscriptions are ignored. */
    suspend fun refreshAll(context: Context): Int = withContext(Dispatchers.IO) {
        var added = 0
        for (u in urls(context)) added += runCatching { importBlocking(context, u) }.getOrDefault(0)
        added
    }

    private fun importBlocking(context: Context, url: String): Int =
        ManualConfigStore.add(context, decode(download(url))).added.size

    private fun download(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "v2rayNG/1.9.0")
        return try {
            require(c.responseCode in 200..299) { "HTTP ${c.responseCode}" }
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= 2_000_000) { "Subscription is too large" }
                    out.write(buffer, 0, n)
                }
            }
            String(out.toByteArray(), Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    /** Subscriptions are plain text with links, or the same text as base64. */
    private fun decode(text: String): String {
        val t = text.trim()
        if (t.contains("://")) return t
        val compact = t.filterNot { it.isWhitespace() }
        val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
        for (flags in intArrayOf(Base64.DEFAULT, Base64.URL_SAFE)) {
            val s = runCatching { String(Base64.decode(padded, flags), Charsets.UTF_8) }.getOrNull()
            if (s != null && s.contains("://")) return s
        }
        return t
    }
}
