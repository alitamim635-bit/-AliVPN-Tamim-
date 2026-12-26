package com.alitamim.alivpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/** A Telegram MTProto proxy. It only works inside Telegram, it does not tunnel the whole phone. */
data class MtProxy(val server: String, val port: Int, val secret: String) {
    val key: String get() = "$server:$port"
    val link: String get() = "tg://proxy?server=$server&port=$port&secret=$secret"
}

/** Collects MTProto proxy links from public proxy and config channels and checks which ones answer. */
object MtProxyRepository {
    private val PROXY_CHANNELS = listOf("iMTProxy_ir", "PinkProxy", "darkproxy", "TelMTProto")
    private const val PAGES = 3
    private const val MAX_CANDIDATES = 90
    private const val MAX_RESULTS = 30
    private val HREF = Regex("""(?:https://t\.me/proxy|tg://proxy)\?([^"'<>\s]+)""")
    private val POST_ID = Regex("""data-post=.[^/]+/(\d+)""")
    private val SERVER_OK = Regex("""[A-Za-z0-9.\-]+""")
    private val SECRET_OK = Regex("""[A-Za-z0-9_\-=%]+""")

    /** Proxies whose TCP port answered, fastest first. A TCP answer does not prove MTProto works, but it removes dead ones. */
    suspend fun fetchAlive(): List<Pair<MtProxy, Int>> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, MtProxy>()
        val lists = coroutineScope {
            (PROXY_CHANNELS + ConfigRepository.TELEGRAM_CHANNELS).map { ch ->
                async {
                    try { fetchChannel(ch) } catch (e: Exception) { emptyList<MtProxy>() }
                }
            }.awaitAll()
        }
        lists.forEach { l -> l.forEach { found.putIfAbsent(it.key, it) } }

        val alive = ArrayList<Pair<MtProxy, Int>>()
        for (chunk in found.values.take(MAX_CANDIDATES).chunked(20)) {
            val results = coroutineScope { chunk.map { p -> async { p to tcpPing(p) } }.awaitAll() }
            for ((p, ms) in results) if (ms != null) alive.add(p to ms)
        }
        alive.sortedBy { it.second }.take(MAX_RESULTS)
    }

    private fun fetchChannel(channel: String): List<MtProxy> {
        val out = ArrayList<MtProxy>()
        var before: Long? = null
        repeat(PAGES) {
            val url = "https://t.me/s/$channel" + (before?.let { "?before=$it" } ?: "")
            val html = try { download(url) } catch (e: Exception) { return out }
            HREF.findAll(html.replace("&amp;", "&")).forEach { m ->
                parse(m.groupValues[1])?.let { out.add(it) }
            }
            val ids = POST_ID.findAll(html).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()
            val minId = ids.minOrNull() ?: return out
            val prev = before
            if (prev != null && minId >= prev) return out
            before = minId
        }
        return out
    }

    private fun parse(query: String): MtProxy? {
        val p = query.split('&').filter { it.contains('=') }.associate {
            val kv = it.split('=', limit = 2)
            kv[0] to kv[1]
        }
        val server = p["server"]?.trim().orEmpty()
        val port = p["port"]?.toIntOrNull() ?: return null
        val secret = p["secret"].orEmpty()
        if (port !in 1..65535) return null
        // Only plain characters, so nothing extra can be smuggled into the tg:// link.
        if (!SERVER_OK.matches(server) || !SECRET_OK.matches(secret)) return null
        return MtProxy(server, port, secret)
    }

    private fun tcpPing(p: MtProxy): Int? = try {
        val t0 = System.nanoTime()
        Socket().use { it.connect(InetSocketAddress(p.server, p.port), 3000) }
        ((System.nanoTime() - t0) / 1_000_000).toInt()
    } catch (e: Exception) {
        null
    }

    private fun download(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36")
        return try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }
}
