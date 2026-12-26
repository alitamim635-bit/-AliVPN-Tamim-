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
    /** Public Telegram channels that publish free configs (read through the t.me/s web preview). */
    val TELEGRAM_CHANNELS = listOf(
        "ConfigYab_FREE",
        "prrofile_purple",
        "V2ray_Alpha",
        "Alpha_V2ray_Group",
        "ProxyMtAlpha",
        "isubvpn",
        "Mehxray",
        "persianvpnhub",
        "Napsternetvirani",
        "Alpha_V2ray_Iran",
        "vaslshoo_vpn",
        "mtpproxyirani",
        "proxymtprotoir",
        "TProxyRU"
    )

    private val GITHUB_SOURCES = listOf(
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub_plain.txt",
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub.txt"
    )

    private const val PAGES_PER_CHANNEL = 4
    private const val MIN_GOOD = 10
    // Stop at the next URI scheme as well as whitespace: Telegram posts sometimes concatenate links.
    private val LINK = Regex("(?i)(?:vless|vmess|trojan|ss)://.*?(?=(?:vless|vmess|trojan|ss)://|[\\s<>'\\u00A0\\uFFFC]|$)")
    private val POST_ID = Regex("data-post=.[^/]+/(\\d+)")

    private val SS_METHODS = setOf(
        "aes-128-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "chacha20-poly1305",
        "xchacha20-ietf-poly1305", "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm",
        "2022-blake3-chacha20-poly1305"
    )

    suspend fun fetch(): List<VlessServer> = withContext(Dispatchers.IO) {
        val result = LinkedHashMap<String, VlessServer>()

        // Isolate every channel so a failed page or a single bad channel cannot cancel the batch.
        val fromTelegram = coroutineScope {
            TELEGRAM_CHANNELS.map { channel ->
                async {
                    try {
                        fetchChannel(channel)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll()
        }
        fromTelegram.forEach { addAll(result, it) }

        if (result.size < MIN_GOOD) {
            for (url in GITHUB_SOURCES) {
                val text = try {
                    download(url)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                } ?: continue
                addAll(result, decode(text).let { LINK.findAll(it).map { m -> m.value }.toList() })
                if (result.size >= MIN_GOOD) break
            }
        }

        if (result.size < MIN_GOOD) addAll(result, SeedConfigs.LINKS + SeedConfigsExtra.LINKS)
        result.values.toList()
    }

    private fun addAll(into: MutableMap<String, VlessServer>, links: List<String>) {
        for (link in links) {
            try {
                val server = VlessParser.parse(link) ?: continue
                if (!supported(server)) continue
                into.putIfAbsent(server.key, server)
            } catch (_: Exception) {
                // Ignore one malformed share link and continue parsing the remaining links.
            }
        }
    }

    /** Keep only protocols and transports that XrayConfigBuilder can actually build. */
    private fun supported(server: VlessServer): Boolean {
        val p = server.params
        return when (server.proto) {
            "ss" -> server.uuid.isNotEmpty() && p["method"] in SS_METHODS
            "trojan" -> server.uuid.isNotEmpty() && transportOk(p, "tls")
            "vmess" -> {
                val alterId = p["alterId"]?.toIntOrNull() ?: return false
                server.uuid.isNotBlank() && alterId >= 0 &&
                    (p["cipher"] ?: "auto") in setOf("auto", "none", "zero", "aes-128-gcm", "chacha20-poly1305") &&
                    transportOk(p, "none")
            }
            "vless" -> {
                if (server.uuid.length != 36) return false
                val enc = p["encryption"]
                if (enc != null && enc != "none") return false
                transportOk(p, "none")
            }
            else -> false
        }
    }

    /** Supported Xray transports: tcp / ws / grpc with none / tls / reality. */
    private fun transportOk(p: Map<String, String>, defaultSecurity: String): Boolean {
        val network = p["type"]?.takeIf { it.isNotEmpty() } ?: "tcp"
        if (network !in setOf("tcp", "ws", "grpc")) return false
        if (network == "tcp" && p["headerType"] == "http") return false
        val security = p["security"]?.takeIf { it.isNotEmpty() } ?: defaultSecurity
        if (security !in setOf("none", "tls", "reality")) return false
        if (security == "reality" && p["pbk"].isNullOrEmpty()) return false
        if (p["alpn"]?.contains(',') == true && p["alpn"]!!.split(',').any { it.isBlank() }) return false
        return true
    }

    private fun fetchChannel(channel: String): List<String> {
        val out = ArrayList<String>()
        var before: Long? = null
        repeat(PAGES_PER_CHANNEL) {
            val url = "https://t.me/s/$channel" + (before?.let { "?before=$it" } ?: "")
            val html = try {
                download(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return out
            }
            val ids = POST_ID.findAll(html).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()
            val plainText = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString()
            LINK.findAll(plainText).forEach { out.add(it.value) }
            val minId = ids.minOrNull() ?: return out
            val previous = before
            if (previous != null && minId >= previous) return out
            before = minId
        }
        return out
    }

    private fun download(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 10000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36"
        )
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun decode(text: String): String {
        if (LINK.containsMatchIn(text)) return text
        return try {
            String(Base64.decode(text.trim(), Base64.DEFAULT), Charsets.UTF_8)
        } catch (_: Exception) {
            text
        }
    }
}
