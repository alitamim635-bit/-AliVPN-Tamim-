package com.alitamim.alivpn.core

import android.content.Context
import android.text.Html
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.concurrent.TimeUnit

object ConfigRepository {
    /** Public Telegram channels that publish free configs (read through the t.me/s web preview). */
    val TELEGRAM_CHANNELS = listOf("prrofile_purple", "ConfigYab_FREE", "V2ray_Alpha", "Mehxray")

    /** Fallback: config list produced by the GitHub Actions aggregator. */
    private val GITHUB_SOURCES = listOf(
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub_plain.txt",
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub.txt"
    )

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36"
    private const val PAGES_PER_CHANNEL = 4
    private const val MIN_GOOD = 10
    private val LINK = Regex("(?<![A-Za-z0-9])(?:vless|trojan|ss)://[^\\s<>'\\u00A0\\uFFFC]+")
    private val POST_ID = Regex("data-post=.[^/]+/(\\d+)")

    private val SS_METHODS = setOf(
        "aes-128-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "chacha20-poly1305",
        "xchacha20-ietf-poly1305", "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm",
        "2022-blake3-chacha20-poly1305"
    )

    /** Servers that are tested first: the ones the user added by hand, the built-in strong one and the ones that worked last time. */
    fun ownServers(ctx: Context): List<VlessServer> {
        val out = LinkedHashMap<String, VlessServer>()
        ConfigStore.get(ctx, ConfigStore.MANUAL).forEach { line ->
            val s = VlessParser.parse(line)
            if (s != null) out.putIfAbsent(s.key, s)
        }
        PriorityServers.list().forEach { out.putIfAbsent(it.key, it) }
        ConfigStore.get(ctx, ConfigStore.GOOD).take(10).forEach { line ->
            val s = VlessParser.parse(line)
            if (s != null) out.putIfAbsent(s.key, s)
        }
        return out.values.toList()
    }

    /**
     * Collects configs from the Telegram channels (built-in + added by the user), the user's subscriptions,
     * and, if that is too little, from GitHub and the built-in list. With [proxy] set (the running VPN's
     * SOCKS port) everything is downloaded through the tunnel, so a filtered t.me works too.
     */
    suspend fun fetch(ctx: Context, proxy: Proxy? = null): List<VlessServer> = withContext(Dispatchers.IO) {
        val channels = (TELEGRAM_CHANNELS + ConfigStore.get(ctx, ConfigStore.CHANNELS)).distinct()
        val channelLists: List<List<String>> = coroutineScope {
            channels.map { ch ->
                async {
                    try { fetchChannel(ch, proxy) } catch (e: Exception) { emptyList<String>() }
                }
            }.awaitAll()
        }
        val subLists: List<List<String>> = coroutineScope {
            ConfigStore.get(ctx, ConfigStore.SUBS).map { u ->
                async {
                    try { decode(download(u, proxy)).lines() } catch (e: Exception) { emptyList<String>() }
                }
            }.awaitAll()
        }

        // Round robin so every channel contributes its newest configs first.
        val result = LinkedHashMap<String, VlessServer>()
        val lists = channelLists + subLists
        val longest = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) {
            for (l in lists) {
                if (i < l.size) addOne(result, l[i])
            }
        }

        if (result.size < MIN_GOOD) {
            for (url in GITHUB_SOURCES) {
                val text = try { download(url, proxy) } catch (e: Exception) { null } ?: continue
                decode(text).lines().forEach { addOne(result, it) }
                if (result.size >= MIN_GOOD) break
            }
        }

        if (result.size < MIN_GOOD) {
            (SeedConfigs.LINKS + SeedConfigsExtra.LINKS).forEach { addOne(result, it) }
        }

        result.values.toList()
    }

    private fun addOne(into: MutableMap<String, VlessServer>, line: String) {
        val s = VlessParser.parse(line) ?: return
        if (!supported(s)) return
        into.putIfAbsent(s.key, s)
    }

    /** Only configs our Xray config builder can express. */
    private fun supported(s: VlessServer): Boolean {
        val p = s.params
        return when (s.proto) {
            "json" -> true
            "ss" -> s.uuid.isNotEmpty() && p["method"] in SS_METHODS
            "trojan" -> s.uuid.isNotEmpty() && transportOk(p, "tls")
            else -> {
                if (s.uuid.length != 36) return false
                val enc = p["encryption"]
                if (enc != null && enc != "none") return false
                transportOk(p, "none")
            }
        }
    }

    /** tcp / ws / grpc with none / tls / reality. */
    private fun transportOk(p: Map<String, String>, defaultSecurity: String): Boolean {
        val net = p["type"]?.takeIf { it.isNotEmpty() } ?: "tcp"
        if (net != "tcp" && net != "ws" && net != "grpc") return false
        if (net == "tcp" && p["headerType"] == "http") return false
        val sec = p["security"]?.takeIf { it.isNotEmpty() } ?: defaultSecurity
        if (sec != "none" && sec != "tls" && sec != "reality") return false
        if (sec == "reality" && p["pbk"].isNullOrEmpty()) return false
        return true
    }

    /** Reads the newest posts of a public channel, going back a few pages (newest links first). */
    private fun fetchChannel(channel: String, proxy: Proxy?): List<String> {
        val out = ArrayList<String>()
        var before: Long? = null
        repeat(PAGES_PER_CHANNEL) {
            val url = "https://t.me/s/$channel" + (before?.let { "?before=$it" } ?: "")
            val html = try { download(url, proxy) } catch (e: Exception) { return out }
            val ids = POST_ID.findAll(html).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()
            val text = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString()
            val page = LINK.findAll(text).map { it.value }.toList()
            out.addAll(page.asReversed())
            val minId = ids.minOrNull() ?: return out
            val prev = before
            if (prev != null && minId >= prev) return out
            before = minId
        }
        return out
    }

    /** Plain download, or through a SOCKS proxy (OkHttp resolves the host name on the proxy side). */
    fun download(url: String, proxy: Proxy? = null): String {
        if (proxy != null) {
            val client = OkHttpClient.Builder()
                .proxy(proxy)
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url(url).header("User-Agent", UA).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw java.io.IOException("HTTP " + resp.code)
                return resp.body?.string() ?: ""
            }
        }
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", UA)
        return try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }

    fun decode(text: String): String {
        if (text.contains("vless://") || text.contains("trojan://") || text.contains("ss://")) return text
        return try {
            String(Base64.decode(text.trim(), Base64.DEFAULT))
        } catch (e: Exception) {
            text
        }
    }
}
