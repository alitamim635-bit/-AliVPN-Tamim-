package com.alitamim.alivpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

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
