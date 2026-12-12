package com.alitamim.alivpn.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import libv2ray.Libv2ray
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

object ServerTester {
    const val TEST_URL = "https://www.gstatic.com/generate_204"

    /**
     * REAL test: Xray starts this server in memory and fetches [TEST_URL] through it.
     * Unlike a TCP ping this proves that the protocol, keys and the server's own internet all work.
     * Returns the delay in ms, or null when the server does not work.
     */
    suspend fun realDelay(ctx: Context, s: VlessServer): Int? = withContext(Dispatchers.IO) {
        try {
            CoreEnv.init(ctx)
            val ms = Libv2ray.measureOutboundDelay(XrayConfigBuilder.build(s), TEST_URL)
            if (ms >= 0) ms.toInt() else null
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * Tests up to [maxServers] servers in waves of [waveSize] (in the given order) and returns the working ones,
     * fastest first. Stops after the first wave that leaves at least [enough] working servers.
     * [onWave] gets (testedSoFar, total, aliveSoFar).
     */
    suspend fun rankReal(
        ctx: Context,
        servers: List<VlessServer>,
        maxServers: Int,
        waveSize: Int,
        enough: Int,
        onWave: (Int, Int, Int) -> Unit = { _, _, _ -> }
    ): List<Pair<VlessServer, Int>> {
        val sample = servers.take(maxServers)
        val alive = mutableListOf<Pair<VlessServer, Int>>()
        var tested = 0
        for (wave in sample.chunked(waveSize)) {
            val results = coroutineScope {
                wave.map { s -> async { s to realDelay(ctx, s) } }.awaitAll()
            }
            results.forEach { (s, ms) -> if (ms != null) alive.add(s to ms) }
            tested += wave.size
            onWave(tested, sample.size, alive.size)
            if (alive.size >= enough) break
        }
        return alive.sortedBy { it.second }
    }

    /**
     * Probe through the running tunnel: fetches [url] through the local Xray SOCKS inbound.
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
}
