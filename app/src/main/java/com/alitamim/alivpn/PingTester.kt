package com.alitamim.alivpn

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import libv2ray.Libv2ray
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

data class PingResult(val server: ServerEntry, val delayMs: Long)

/**
 * Two-stage server ranking:
 * 1) fast TCP reachability check for every server,
 * 2) real delay test (HTTP 204 through the server's own Xray outbound) for the best candidates.
 */
object PingTester {
    private const val TEST_URL = "https://www.gstatic.com/generate_204"

    private fun tcpPing(s: ServerEntry): Long {
        val t0 = System.nanoTime()
        return try {
            Socket().use { it.connect(InetSocketAddress(s.host, s.port), 3000) }
            (System.nanoTime() - t0) / 1_000_000L
        } catch (e: Exception) {
            -1L
        }
    }

    suspend fun rank(servers: List<ServerEntry>, onProgress: (String) -> Unit): List<PingResult> {
        if (servers.isEmpty()) return emptyList()

        onProgress("بررسی دسترسی ${servers.size} سرور…")
        val tcpSem = Semaphore(24)
        val checked = coroutineScope {
            servers.map { s ->
                async(Dispatchers.IO) { tcpSem.withPermit { Pair(s, tcpPing(s)) } }
            }.awaitAll()
        }
        val candidates = checked
            .filter { it.second >= 0 }
            .sortedBy { it.second }
            .take(14)
            .map { it.first }
        if (candidates.isEmpty()) return emptyList()

        onProgress("تست پینگ ${candidates.size} سرور…")
        val results = Collections.synchronizedList(mutableListOf<PingResult>())
        val enough = CompletableDeferred<Unit>()
        val left = AtomicInteger(candidates.size)
        val sem = Semaphore(4)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        for (s in candidates) {
            scope.launch {
                try {
                    sem.withPermit {
                        val d: Long = try {
                            val cfg = ConfigBuilder.testConfig(ConfigBuilder.resolved(s.outbound))
                            Libv2ray.measureOutboundDelay(cfg, TEST_URL)
                        } catch (e: Throwable) {
                            -1L
                        }
                        if (d >= 0) results.add(PingResult(s, d))
                    }
                } finally {
                    if (left.decrementAndGet() == 0 || results.size >= 3) enough.complete(Unit)
                }
            }
        }
        withTimeoutOrNull(45_000L) { enough.await() }
        val snapshot = synchronized(results) { results.toList() }
        return snapshot.sortedBy { it.delayMs }
    }
}
