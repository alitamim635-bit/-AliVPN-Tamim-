package com.alitamim.alivpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** VLESS Reality through the bundled sing-box service. Call connect() from a worker thread. */
object VlessFallback {
    private const val BUILT_IN = "vless://d7512e67-7494-45a6-81c4-c22c8c27a198@snnsjsowowiwueieyeye.sobu.ir:61968?type=tcp&security=reality&pbk=htyVgciSMgmyB0b7ZQFBFI2CEI8FfoDJc-58F-l9yHU&fp=chrome&sni=www.action.com&sid=6fdfe813434bbca4#%40isubvpn"
    private val channels = listOf("https://t.me/s/isubvpn", "https://t.me/s/Mehxray")
    private val link = Regex("vless://[^\\s<>\"']{20,2000}")

    fun connect(context: Context, onTry: (String) -> Unit): Boolean {
        onTry("در حال اتصال با کانفیگ VLESS…")
        if (tryUri(context, BUILT_IN)) return true
        onTry("در حال دریافت کانفیگ از کانال‌های تلگرام…")
        val found = channels.flatMap { fetch(it) }.distinct().filter { it != BUILT_IN }.take(4)
        found.forEachIndexed { i, uri ->
            onTry("آزمایش کانفیگ کانال ${i + 1} از ${found.size}…")
            if (tryUri(context, uri)) return true
        }
        return false
    }

    private fun fetch(address: String): List<String> = runCatching {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 8_000
        try {
            val html = c.inputStream.bufferedReader().use { it.readText() }.replace("&amp;", "&")
            link.findAll(html).map { it.value }.toList().takeLast(4).reversed()
        } finally {
            c.disconnect()
        }
    }.getOrDefault(emptyList())

    private fun config(uri: String): String {
        val parsed = URI(uri.substringBefore('#'))
        val profile = CandidateProfile("fallback", "vless", parsed.host, parsed.port, uri)
        val json: JSONObject = SingBoxConfigBuilder.buildConfig(profile)
        // sing-box 1.13+ rejects the "block" outbound and needs an explicit domain resolver.
        json.getJSONArray("outbounds").remove(2)
        json.getJSONObject("route").put("default_domain_resolver", "direct-dns")
        json.getJSONObject("dns").getJSONArray("servers").getJSONObject(0).put("detour", "proxy")
        return json.toString()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(AliVpnService.PREFS, Context.MODE_PRIVATE)

    private fun tryUri(context: Context, uri: String): Boolean {
        val ok = runCatching {
            val config = config(uri)
            prefs(context).edit().remove(AliVpnService.KEY_STATE).commit()
            AliVpnService.start(context.applicationContext, config)
            var state: String? = null
            var waited = 0
            while (waited < 15_000 && state != AliVpnService.STATE_CONNECTED && state != AliVpnService.STATE_ERROR) {
                Thread.sleep(500)
                waited += 500
                state = prefs(context).getString(AliVpnService.KEY_STATE, null)
            }
            if (state != AliVpnService.STATE_CONNECTED) false else {
                Thread.sleep(1500)
                runBlocking { AliSoftEtherConnector.verifyInternet() }
            }
        }.getOrDefault(false)
        if (!ok) {
            runCatching { stop(context) }
            Thread.sleep(1500)
        }
        return ok
    }

    fun stop(context: Context) = AliVpnService.stop(context.applicationContext)

    fun isActive(context: Context): Boolean {
        if (prefs(context).getString(AliVpnService.KEY_STATE, null) != AliVpnService.STATE_CONNECTED) return false
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val caps = manager.getNetworkCapabilities(manager.activeNetwork ?: return false) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }
}
