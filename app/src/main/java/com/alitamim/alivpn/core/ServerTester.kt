package com.alitamim.alivpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL

object ServerTester {
    suspend fun tcpPing(host: String, port: Int, timeoutMs: Int = 3000): Int? =
        withContext(Dispatchers.IO) {
            val start = System.nanoTime()
            try {
                Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
                ((System.nanoTime() - start) / 1_000_000).toInt()
            } catch (e: Exception) {
                null
            }
        }

    /**
     * Real end-to-end probe: fetches [url] through the local Xray SOCKS inbound.
     * Any HTTP response counts as reachable. Returns elapsed ms, or null on failure.
     */
    suspend fun probeViaProxy(url: String, timeoutMs: Int = 7000): Int? =
        withContext(Dispatchers.IO) {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfigBuilder.SOCKS_PORT))
            val start = System.nanoTime()
            var conn: HttpURLConnection? = null
            try {
                conn = URL(url).openConnection(proxy) as HttpURLConnection
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.instanceFollowRedirects = false
                val code = conn.responseCode
                if (code in 100..599) ((System.nanoTime() - start) / 1_000_000).toInt() else null
            } catch (e: Exception) {
                null
            } finally {
                conn?.disconnect()
            }
        }

    /** Two-letter country of the exit server (Cloudflare trace), or null if unknown. */
    suspend fun exitCountry(timeoutMs: Int = 7000): String? =
        withContext(Dispatchers.IO) {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfigBuilder.SOCKS_PORT))
            var conn: HttpURLConnection? = null
            try {
                conn = URL("https://www.cloudflare.com/cdn-cgi/trace").openConnection(proxy) as HttpURLConnection
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.inputStream.bufferedReader().use { it.readText() }
                    .lineSequence()
                    .firstOrNull { it.startsWith("loc=") }
                    ?.removePrefix("loc=")
                    ?.trim()
            } catch (e: Exception) {
                null
            } finally {
                conn?.disconnect()
            }
        }

    /**
     * Tests up to [maxServers] servers in waves and returns the reachable ones sorted by ping (fastest first).
     * [onWave] is called after every wave with (testedSoFar, total, aliveSoFar).
     */
    suspend fun rank(
        servers: List<VlessServer>,
        maxServers: Int = 20,
        waveSize: Int = 10,
        onWave: (Int, Int, Int) -> Unit = { _, _, _ -> }
    ): List<Pair<VlessServer, Int>> {
        val sample = servers.shuffled().take(maxServers)
        val alive = mutableListOf<Pair<VlessServer, Int>>()
        var tested = 0
        for (wave in sample.chunked(waveSize)) {
            val results = coroutineScope {
                wave.map { s -> async { s to tcpPing(s.host, s.port) } }.awaitAll()
            }
            results.forEach { (s, ms) -> if (ms != null) alive += s to ms }
            tested += wave.size
            onWave(tested, sample.size, alive.size)
        }
        return alive.sortedBy { it.second }
    }
}
