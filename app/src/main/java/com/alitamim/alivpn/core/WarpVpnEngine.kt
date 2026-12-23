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
 * Jabal VPN "WireGuard / WARP" and "WoW" modes: free WARP account(s) -> Xray WireGuard -> AliVpnService.
 *
 * "Running" alone does not mean traffic flows (WireGuard is UDP and the default endpoint is often
 * blocked). So after each start we send a real request through the tunnel; if it fails we stop and
 * try the next endpoint IP/port (simple auto-connect).
 */
class WarpVpnEngine(private val context: Context) {

    private companion object {
        const val START_TIMEOUT_MS = 10_000L
        const val PROBE_TIMEOUT_MS = 5_000
    }

    @Volatile
    private var cancelled = false

    private val prefs = context.getSharedPreferences("warp_endpoint", Context.MODE_PRIVATE)

    /** [onProgress] gets (attempt number, total attempts) before each try. */
    suspend fun start(wow: Boolean = false, onProgress: (Int, Int) -> Unit = { _, _ -> }): Result<Unit> {
        cancelled = false
        val account = WarpRegistrar.getOrRegister(context).getOrElse { return Result.failure(it) }
        val inner = if (wow) {
            WarpRegistrar.getOrRegister(context, second = true).getOrElse { return Result.failure(it) }
        } else {
            null
        }

        val list = candidates()
        for ((n, c) in list.withIndex()) {
            val (ip, port) = c
            if (cancelled) return Result.failure(IllegalStateException(""))
            onProgress(n + 1, list.size)
            val r = tryEndpoint(account, inner, ip, port)
            if (r.isSuccess) {
                prefs.edit().putString("ip", ip).putInt("port", port).apply()
                return r
            }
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

    /** The last endpoint that worked first, then a random mix of all IPs and common ports. */
    private fun candidates(): List<Pair<String, Int>> {
        val last = prefs.getString("ip", null)?.let { it to prefs.getInt("port", 2408) }
        val mixed = WarpConfigBuilder.ENDPOINT_IPS
            .flatMap { ip -> listOf(2408, 500, 854, 4500).map { ip to it } }
            .shuffled()
        return (listOfNotNull(last) + mixed).distinct().take(12)
    }

    private suspend fun tryEndpoint(a: WarpAccount, inner: WarpAccount?, ip: String, port: Int): Result<Unit> {
        val json = WarpConfigBuilder.build(a, port, ip, inner)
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
        VpnController.status.value = VpnStatus.Stopped
        runCatching {
            context.startService(
                Intent(context, AliVpnService::class.java).setAction(AliVpnService.ACTION_STOP)
            )
        }
    }

    /** Called when the user turns the VPN off; also aborts an attempt that is still searching. */
    fun stop() {
        cancelled = true
        stopService()
    }
}
