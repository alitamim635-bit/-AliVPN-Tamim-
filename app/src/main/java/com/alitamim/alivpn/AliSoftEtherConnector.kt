package com.alitamim.alivpn

import android.content.Context
import android.content.Intent
import androidx.preference.PreferenceManager
import androidx.core.content.ContextCompat
import kittoku.mvc.preference.MvcPreference
import kittoku.mvc.service.ACTION_VPN_CONNECT
import kittoku.mvc.service.ACTION_VPN_DISCONNECT
import kittoku.mvc.service.SoftEtherVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object AliSoftEtherConnector {
    fun connect(context: Context, server: VpnGateServer) {
        val app = context.applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val saved = prefs.edit()
            .putString(MvcPreference.HOME_HOSTNAME.name, server.ip)
            .putString(MvcPreference.SSL_PORT.name, "443")
            .putString(MvcPreference.HOME_HUB.name, "VPNGATE")
            .putString(MvcPreference.HOME_USERNAME.name, "vpn")
            .putString(MvcPreference.HOME_PASSWORD.name, "vpn")
            .putString(MvcPreference.SSL_VERSION.name, "DEFAULT")
            .putBoolean(MvcPreference.SSL_DO_SELECT_SUITES.name, false)
            .putBoolean(MvcPreference.UDP_ENABLE_ACCELERATION.name, false)
            .putBoolean(MvcPreference.LOG_DO_SAVE_LOG.name, false)
            .commit()
        check(saved) { "تنظیمات اتصال ذخیره نشد" }
        SoftEtherVpnService.isConnected = false
        SoftEtherVpnService.lastError = null
        SoftEtherVpnService.isStopping = false
        ContextCompat.startForegroundService(
            app,
            Intent(app, SoftEtherVpnService::class.java).setAction(ACTION_VPN_CONNECT)
        )
    }

    fun disconnect(context: Context) {
        val app = context.applicationContext
        ContextCompat.startForegroundService(
            app,
            Intent(app, SoftEtherVpnService::class.java).setAction(ACTION_VPN_DISCONNECT)
        )
    }

    suspend fun awaitTunnel(timeoutMs: Long = 100_000L): Boolean {
        var elapsed = 0L
        while (elapsed < timeoutMs) {
            if (SoftEtherVpnService.isConnected) return true
            if (SoftEtherVpnService.lastError != null) return false
            delay(400)
            elapsed += 400
        }
        return false
    }

    suspend fun verifyInternet(): Boolean = withContext(Dispatchers.IO) {
        val urls = listOf(
            "https://www.google.com/generate_204",
            "https://connectivitycheck.gstatic.com/generate_204",
            "https://cp.cloudflare.com/generate_204"
        )
        urls.any { address ->
            runCatching {
                val c = URL(address).openConnection() as HttpURLConnection
                c.connectTimeout = 7_000
                c.readTimeout = 7_000
                c.instanceFollowRedirects = false
                try { c.responseCode in 200..399 } finally { c.disconnect() }
            }.getOrDefault(false)
        }
    }
}
