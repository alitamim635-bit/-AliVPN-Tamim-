package com.alitamim.alivpn.core

import android.content.Context
import android.content.Intent
import com.alitamim.alivpn.vpn.AliVpnService
import com.alitamim.alivpn.vpn.VpnController
import com.alitamim.alivpn.vpn.VpnStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import kotlin.coroutines.cancellation.CancellationException

/**
 * Jabal VPN "WireGuard / WARP" mode: free WARP account -> Xray WireGuard outbound -> AliVpnService.
 *
 * "Running" alone does not mean traffic flows (WireGuard is UDP and the default endpoint is often
 * blocked). So after each start we send a real request through the tunnel; if it fails we stop and
 * try the next endpoint IP/port (simple auto-connect). Many Iranian networks block port 2408 but
 * leave some of Cloudflare's other WARP ports open, so we spread attempts over IPs and ports.
 */
class WarpVpnEngine(private val context: Context) {

    private companion object {
        /** Ports Cloudflare WARP answers on, most likely first. */
        val TRY_PORTS = listOf(
            2408, 500, 4500, 854, 1701, 8886, 880, 890,
            903, 934, 987, 2371, 3138, 5279, 7152, 8742
        )
        const val START_TIMEOUT_MS = 10_000L
        const val PROBE_TIMEOUT_MS = 5_000
    }

    @Volatile
    private var cancelled = false

    /** [onProgress] gets (attempt number, total attempts) before each try. */
    suspend fun start(onProgress: (Int, Int) -> Unit = { _, _ -> }): Result<Unit> {
        cancelled = false
        val account = WarpRegistrar.getOrRegister(context).getOrElse { return Result.failure(it) }

        val ips = WarpConfigBuilder.ENDPOINT_IPS
        // Same port with a different IP range each time, so one blocked range does not sink everything.
        val candidates = TRY_PORTS.mapIndexed { i, port -> ips[i % ips.size] to port }

        for ((n, c) in candidates.withIndex()) {
            if (cancelled) return Result.failure(IllegalStateException(""))
            onProgress(n + 1, candidates.size)
            val r = tryEndpoint(account, c.first, c.second)
            if (r.isSuccess) return r
            stopService()
            delay(600)
        }
        VpnController.status.value = VpnStatus.Stopped
        return if (cancelled) {
            Result.failure(IllegalStateException(""))
        } else {
            Result.failure(IllegalStateException("هیچ‌کدام از سرورهای WARP در شبکه‌ی شما جواب نداد"))
        }
    }

    private suspend fun tryEndpoint(a: WarpAccount, ip: String, port: Int): Result<Unit> {
        val json = WarpConfigBuilder.build(a, port, ip)
        VpnController.status.value = VpnStatus.Starting
        val intent = Intent(context, AliVpnService::class.java)
            .setAction(AliVpnService.ACTION_START)
            .putExtra(AliVpnService.EXTRA_CONFIG, json)
        return try {
            context.startService(intent)
            val st = withTimeout(START_TIMEOUT_MS) { VpnController.status.first { it !is VpnStatus.Starting } }
            when (st) {
                is VpnStatus.Running ->
                    if (!cancelled && reachesInternet()) Result.success(Unit)
                    else Result.failure(IllegalStateException("بدون ترافیک"))
                is VpnStatus.Failed -> Result.failure(IllegalStateException(st.message))
                else -> Result.failure(IllegalStateException("سرویس VPN متوقف شد"))
            }
        } catch (e: TimeoutCancellationException) {
            Result.failure(IllegalStateException("زمان اتصال تمام شد"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Real request through the local SOCKS port (no DNS needed: plain IP). */
    private suspend fun reachesInternet(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfigBuilder.SOCKS_PORT))
            val c = URL("http://1.1.1.1/").openConnection(proxy) as HttpURLConnection
            c.connectTimeout = PROBE_TIMEOUT_MS
            c.readTimeout = PROBE_TIMEOUT_MS
            c.instanceFollowRedirects = false
            try {
                c.responseCode in 200..399
            } finally {
                c.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun stopService() {
        context.stopService(Intent(context, AliVpnService::class.java))
    }

    /** Called when the user turns the VPN off; also aborts an attempt that is still searching. */
    fun stop() {
        cancelled = true
        stopService()
    }
}
