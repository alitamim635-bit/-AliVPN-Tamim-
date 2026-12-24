package com.alitamim.alivpn.core

import android.text.Html
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object ConfigRepository {
    /** Public Telegram channels read through the t.me/s web preview. */
    val TELEGRAM_CHANNELS = listOf(
        "ConfigYab_FREE", "prrofile_purple", "V2ray_Alpha", "Alpha_V2ray_Group",
        "ProxyMtAlpha", "isubvpn", "Mehxray", "persianvpnhub"
    )

    private val GITHUB_SOURCES = listOf(
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub_plain.txt",
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub.txt"
    )

    private const val PAGES_PER_CHANNEL = 4
    private const val MIN_GOOD = 10
    // Non-greedy match stops before the next URI scheme, even when links were pasted together.
    private val LINK = Regex("(?i)(?:vless|vmess|trojan|ss)://[^\\s<>'\\u00A0\\uFFFC]*?(?=(?:vless|vmess|trojan|ss)://|[\\s<>'\\u00A0\\uFFFC]|$)")
    private val POST_ID = Regex("data-post=.[^/]+/(\\d+)")
    private val SS_METHODS = setOf(
        "aes-128-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "chacha20-poly1305",
        "xchacha20-ietf-poly1305", "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm",
        "2022-blake3-chacha20-poly1305"
    )

    suspend fun fetch(): List<VlessServer> = withContext(Dispatchers.IO) {
        val result = LinkedHashMap<String, VlessServer>()
        val fromTelegram = coroutineScope {
            TELEGRAM_CHANNELS.map { channel ->
                async {
                    try {
                        fetchChannel(channel)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll()
        }
        fromTelegram.forEach { addAll(result, it) }

        if (result.size < MIN_GOOD) {
            for (source in GITHUB_SOURCES) {
                val content = try {
                    download(source)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                } ?: continue
                addAll(result, extractLinks(decode(content)))
                if (result.size >= MIN_GOOD) break
            }
        }

        if (result.size < MIN_GOOD) addAll(result, SeedConfigs.LINKS + SeedConfigsExtra.LINKS)
        result.values.toList()
    }

    private fun addAll(into: MutableMap<String, VlessServer>, lines: List<String>) {
        lines.forEach { line ->
            try {
                val server = VlessParser.parse(line) ?: return@forEach
                if (supported(server)) into.putIfAbsent(server.key, server)
            } catch (_: Exception) {
                // Ignore a single malformed server; keep processing the rest of the list.
            }
        }
    }

    private fun supported(s: VlessServer): Boolean {
        val p = s.params
        return when (s.proto) {
            "ss" -> s.uuid.isNotEmpty() && p["method"] in SS_METHODS
            "trojan" -> s.uuid.isNotEmpty() && transportOk(p, "tls")
            "vmess" -> s.uuid.isNotEmpty() &&
                (p["cipher"] ?: "auto") in setOf("auto", "none", "zero", "aes-128-gcm", "chacha20-poly1305") &&
                (p["alterId"]?.toIntOrNull() ?: 0) >= 0 && vmessTransportOk(p)
            "vless" -> s.uuid.length == 36 &&
                (p["encryption"] == null || p["encryption"] == "none") &&
                transportOk(p, "none")
            else -> false
        }
    }

    private fun vmessTransportOk(p: Map<String, String>): Boolean {
        val net = p["type"]?.takeIf { it.isNotBlank() } ?: "tcp"
        if (net != "tcp" && net != "ws" && net != "grpc") return false
        val tls = p["tls"]?.lowercase()
        if (tls != null && tls !in setOf("", "none", "tls")) return false
        return true
    }

    private fun transportOk(p: Map<String, String>, defaultSecurity: String): Boolean {
        val net = p["type"]?.takeIf { it.isNotEmpty() } ?: "tcp"
        if (net != "tcp" && net != "ws" && net != "grpc") return false
        if (net == "tcp" && p["headerType"] == "http") return false
        val sec = p["security"]?.takeIf { it.isNotEmpty() } ?: defaultSecurity
        if (sec != "none" && sec != "tls" && sec != "reality") return false
        if (sec == "reality" && p["pbk"].isNullOrEmpty()) return false
        return true
    }

    private fun fetchChannel(channel: String): List<String> {
        val out = ArrayList<String>()
        var before: Long? = null
        repeat(PAGES_PER_CHANNEL) {
            val url = "https://t.me/s/$channel" + (before?.let { "?before=$it" } ?: "")
            val html = try {
                download(url)
            } catch (_: Exception) {
                return out
            }
            val ids = POST_ID.findAll(html).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()
            val text = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString()
            out.addAll(extractLinks(text))
            val minId = ids.minOrNull() ?: return out
            if (before != null && minId >= before!!) return out
            before = minId
        }
        return out
    }

    private fun extractLinks(text: String): List<String> =
        LINK.findAll(text).map { it.value.trim().trimEnd(',', ';', '"', '\'') }
            .filter { it.length > 12 }.toList()

    private fun download(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 10000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36")
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun decode(text: String): String {
        if (text.contains("://")) return text
        return try {
            String(Base64.decode(text.trim(), Base64.DEFAULT), Charsets.UTF_8)
        } catch (_: Exception) {
            text
        }
    }
}
