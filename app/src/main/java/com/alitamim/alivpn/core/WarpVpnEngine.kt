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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import kotlin.coroutines.cancellation.CancellationException

/**
 * Jabal VPN "WireGuard / WARP" and "WoW" modes: free WARP account(s) -> Xray WireGuard -> AliVpnService.
 *
 * WARP is first chained through a proxy config, then tried directly. "Running" alone does not mean
 * traffic flows, so after each start we send a real request through the tunnel; if it fails we stop
 * and try the next one.
 */
class WarpVpnEngine(private val context: Context) {

    private companion object {
        const val MAX_PROXIES = 3
    }

    @Volatile
    private var cancelled = false

    private val prefs = context.getSharedPreferences("warp_endpoint", Context.MODE_PRIVATE)

    /** First through a proxy config (manual and built-in ones), then directly. */
    suspend fun start(wow: Boolean = false): Result<Unit> {
        cancelled = false

        for (via in ManualConfigStore.load(context).take(MAX_PROXIES)) {
            if (cancelled) return cancelledResult()
            val (account, inner) = accountsVia(via, wow) ?: continue
            for (port in listOf(2408, 500)) {
                if (cancelled) return cancelledResult()
                val r = tryEndpoint(account, inner, WarpConfigBuilder.ENDPOINT_IP, port, via)
                if (r.isSuccess) return r
                stopService()
                delay(800)
            }
        }

        val account = WarpRegistrar.getOrRegister(context).getOrElse { return Result.failure(it) }
        val inner = if (wow) {
            WarpRegistrar.getOrRegister(context, second = true).getOrElse { return Result.failure(it) }
        } else {
            null
        }

        for ((ip, port) in candidates()) {
            if (cancelled) return cancelledResult()
            val r = tryEndpoint(account, inner, ip, port)
            if (r.isSuccess) {
                prefs.edit().putString("ip", ip).putInt("port", port).apply()
                return r
            }
            stopService()
            delay(800)
        }
        return if (cancelled) {
            cancelledResult()
        } else {
            Result.failure(IllegalStateException("هیچ‌کدام از سرورهای WARP در شبکه‌ی شما جواب نداد"))
        }
    }

    private fun cancelledResult(): Result<Unit> = Result.failure(IllegalStateException(""))

    /**
     * Loads the WARP account(s). A missing account is registered through [via],
     * because the registration host is often blocked on a direct connection.
     */
    private suspend fun accountsVia(via: VlessServer, wow: Boolean): Pair<WarpAccount, WarpAccount?>? {
        val socks = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfigBuilder.SOCKS_PORT))
        if (!startService(XrayConfigBuilder.build(via))) {
            stopService()
            return null
        }
        val account = WarpRegistrar.getOrRegister(context, proxy = socks).getOrNull()
        val inner = if (wow) {
            WarpRegistrar.getOrRegister(context, second = true, proxy = socks).getOrNull()
        } else {
            null
        }
        stopService()
        delay(800)
        if (account == null || (wow && inner == null)) return null
        return account to inner
    }

    private suspend fun startService(json: String): Boolean {
        if (cancelled) return false
        VpnController.status.value = VpnStatus.Starting
        val intent = Intent(context, AliVpnService::class.java)
            .setAction(AliVpnService.ACTION_START)
            .putExtra(AliVpnService.EXTRA_CONFIG, json)
        return try {
            context.startService(intent)
            withTimeout(15_000) { VpnController.status.first { it !is VpnStatus.Starting } } is VpnStatus.Running
        } catch (e: TimeoutCancellationException) {
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** Sends the outer WireGuard tunnel through the proxy outbound instead of directly. */
    private fun chain(warpJson: String, via: VlessServer): String {
        val root = JSONObject(warpJson)
        val outbounds = root.getJSONArray("outbounds")
        for (i in 0 until outbounds.length()) {
            val o = outbounds.getJSONObject(i)
            // Only the outer tunnel carries the UDP noise; replace it with the chain.
            if (o.optJSONObject("streamSettings")?.has("finalmask") == true) {
                o.put("streamSettings", JSONObject().put("sockopt", JSONObject().put("dialerProxy", "via")))
            }
        }
        val proxy = JSONObject(XrayConfigBuilder.build(via)).getJSONArray("outbounds").getJSONObject(0)
        outbounds.put(proxy.put("tag", "via"))
        return root.toString()
    }

    /** The last endpoint that worked first, then a random mix of all IPs and common ports. */
    private fun candidates(): List<Pair<String, Int>> {
        val last = prefs.getString("ip", null)?.let { it to prefs.getInt("port", 2408) }
        val mixed = WarpConfigBuilder.ENDPOINT_IPS
            .flatMap { ip -> listOf(2408, 500, 854, 4500).map { ip to it } }
            .shuffled()
        return (listOfNotNull(last) + mixed).distinct().take(12)
    }

    private suspend fun tryEndpoint(
        a: WarpAccount,
        inner: WarpAccount?,
        ip: String,
        port: Int,
        via: VlessServer? = null
    ): Result<Unit> {
        val direct = WarpConfigBuilder.build(a, port, ip, inner)
        val json = if (via == null) direct else chain(direct, via)
        return if (startService(json) && !cancelled && reachesInternet()) Result.success(Unit)
        else Result.failure(IllegalStateException("بدون ترافیک"))
    }

    /** Real HTTPS request through the local SOCKS port (no DNS needed: plain IP). */
    private suspend fun reachesInternet(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfigBuilder.SOCKS_PORT))
            val c = URL("https://1.1.1.1/cdn-cgi/trace").openConnection(proxy) as HttpURLConnection
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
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
