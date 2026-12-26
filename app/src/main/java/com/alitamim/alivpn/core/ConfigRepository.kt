package com.alitamim.alivpn.core

import android.text.Html
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object ConfigRepository {
    /**
     * Public Telegram channels read through the t.me/s web preview. Configs come from every channel;
     * Telegram (MTProto) proxies are read from the same list by MtProxyRepository.
     */
    val TELEGRAM_CHANNELS = listOf(
        "ConfigYab_FREE",
        "prrofile_purple",
        "V2ray_Alpha",
        "vaslshoo_vpn",
        "Alpha_V2ray_Group",
        "Alpha_V2ray_Iran",
        "ProxyMtAlpha",
        "mtpproxyirani",
        "proxymtprotoir",
        "TProxyRU",
        "isubvpn",
        "Mehxray",
        "persianvpnhub"
    )

    /** Fallback: config list produced by the GitHub Actions aggregator. */
    private val GITHUB_SOURCES = listOf(
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub_plain.txt",
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub.txt"
    )

    private const val PAGES_PER_CHANNEL = 4
    private const val MIN_GOOD = 10
    private val LINK = Regex("""(?<![A-Za-z0-9])(?:vless|vmess|trojan|ss)://[^\s<>'\u00A0\uFFFC]+""")
    private val POST_ID = Regex("""data-post=.[^/]+/(\d+)""")

    private val SS_METHODS = setOf(
        "aes-128-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "chacha20-poly1305",
        "xchacha20-ietf-poly1305", "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm",
        "2022-blake3-chacha20-poly1305"
    )

    suspend fun fetch(): List<VlessServer> = withContext(Dispatchers.IO) {
        val result = LinkedHashMap<String, VlessServer>()

        // 1) Telegram channels (all channels in parallel)
        val fromTelegram = coroutineScope {
            TELEGRAM_CHANNELS.map { ch ->
                async {
                    try { fetchChannel(ch) } catch (e: Exception) { emptyList<String>() }
                }
            }.awaitAll()
        }
        fromTelegram.forEach { addAll(result, it) }

        // 2) GitHub list when Telegram gave too little (for example t.me is blocked)
        if (result.size < MIN_GOOD) {
            for (url in GITHUB_SOURCES) {
                val text = try { download(url) } catch (e: Exception) { null } ?: continue
                addAll(result, decode(text).lines())
                if (result.size >= MIN_GOOD) break
            }
        }

        // 3) Built-in list as the last resort
        if (result.size < MIN_GOOD) addAll(result, SeedConfigs.LINKS + SeedConfigsExtra.LINKS)

        result.values.toList()
    }

    private fun addAll(into: MutableMap<String, VlessServer>, lines: List<String>) {
        for (line in lines) {
            val s = VlessParser.parse(line) ?: continue
            if (!supported(s)) continue
            into.putIfAbsent(s.key, s)
        }
    }

    /** Only configs our Xray config builder can express. */
    private fun supported(s: VlessServer): Boolean {
        val p = s.params
        return when (s.proto) {
            "ss" -> s.uuid.isNotEmpty() && p["method"] in SS_METHODS
            "trojan" -> s.uuid.isNotEmpty() && transportOk(p, "tls")
            "vmess" -> s.uuid.length == 36 && transportOk(p, "none")
            "vless" -> {
                if (s.uuid.length != 36) return false
                val enc = p["encryption"]
                if (enc != null && enc != "none") return false
                transportOk(p, "none")
            }
            else -> false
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

    /** Reads the newest posts of a public channel, going back a few pages. */
    private fun fetchChannel(channel: String): List<String> {
        val out = ArrayList<String>()
        var before: Long? = null
        repeat(PAGES_PER_CHANNEL) {
            val url = "https://t.me/s/$channel" + (before?.let { "?before=$it" } ?: "")
            val html = try { download(url) } catch (e: Exception) { return out }
            val ids = POST_ID.findAll(html).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()
            val text = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString()
            LINK.findAll(text).forEach { out.add(it.value) }
            val minId = ids.minOrNull() ?: return out
            val prev = before
            if (prev != null && minId >= prev) return out
            before = minId
        }
        return out
    }

    private fun download(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36")
        return try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }

    private fun decode(text: String): String {
        if (text.contains("vless://") || text.contains("vmess://") || text.contains("trojan://") || text.contains("ss://")) return text
        return try {
            String(Base64.decode(text.trim(), Base64.DEFAULT))
        } catch (e: Exception) {
            text
        }
    }
}
