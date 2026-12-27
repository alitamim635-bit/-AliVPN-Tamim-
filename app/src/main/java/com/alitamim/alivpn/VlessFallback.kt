package com.alitamim.alivpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Auto mode: fresh configs from Telegram channels, US-labelled first, then lowest ping. Blocking. */
object VlessFallback {
    private const val BUILT_IN = "vless://d7512e67-7494-45a6-81c4-c22c8c27a198@snnsjsowowiwueieyeye.sobu.ir:61968?type=tcp&security=reality&pbk=htyVgciSMgmyB0b7ZQFBFI2CEI8FfoDJc-58F-l9yHU&fp=chrome&sni=www.action.com&sid=6fdfe813434bbca4#%40isubvpn"
    private val channels = listOf("persianvpnhub", "tik7net_vpn", "isubvpn", "Mehxray")
    private val link = Regex("(vless|vmess|trojan|ss)://[^\\s<>\"']{20,2000}")
    private val usName = Regex("🇺🇸|\\bUSA?\\b|United States|America|آمریکا")

    fun connect(context: Context, onTry: (String) -> Unit): Boolean {
        onTry("در حال دریافت کانفیگ‌های تازه از تلگرام…")
        val cache = context.getSharedPreferences("channel_cache", Context.MODE_PRIVATE)
        var links = channels.flatMap { fetch(it) }.distinct()
        if (links.isEmpty()) {
            links = cache.getString("links", "").orEmpty().lines().filter { it.isNotBlank() }
        } else {
            cache.edit().putString("links", links.joinToString("\n")).apply()
        }

        onTry("در حال سنجش پینگ ${links.size} کانفیگ…")
        val pool = Executors.newFixedThreadPool(8)
        val ranked = try {
            pool.invokeAll(links.map { uri -> Callable { uri to ping(uri) } })
                .map { it.get() }
                .filter { it.second != null }
                .sortedWith(compareBy<Pair<String, Long?>> { !isUs(it.first) }.thenBy { it.second })
                .take(5)
        } finally {
            pool.shutdown()
        }

        ranked.forEachIndexed { i, (uri, ms) ->
            val country = if (isUs(uri)) "آمریکا، " else ""
            onTry("آزمایش کانفیگ ${i + 1} از ${ranked.size} ($country$ms ms)…")
            if (tryUri(context, uri)) return true
        }
        onTry("در حال آزمایش کانفیگ ثابت…")
        return tryUri(context, BUILT_IN)
    }

    private fun isUs(uri: String): Boolean {
        val name = runCatching { URLDecoder.decode(uri.substringAfter('#', ""), "UTF-8") }.getOrDefault("")
        val vmessName = if (uri.startsWith("vmess://")) vmess(uri)?.optString("ps").orEmpty() else ""
        return usName.containsMatchIn("$name $vmessName")
    }

    private fun vmess(uri: String): JSONObject? = runCatching {
        val encoded = uri.removePrefix("vmess://").substringBefore('#')
        JSONObject(String(Base64.decode(encoded, Base64.DEFAULT)))
    }.getOrNull()

    private fun ping(uri: String): Long? = runCatching {
        val (host, port) = if (uri.startsWith("vmess://")) {
            val json = vmess(uri)!!
            json.getString("add") to json.getString("port").toInt()
        } else {
            val parsed = URI(uri.substringBefore('#'))
            parsed.host!! to parsed.port
        }
        val start = System.currentTimeMillis()
        Socket().use { it.connect(InetSocketAddress(host, port), 2_500) }
        System.currentTimeMillis() - start
    }.getOrNull()

    private fun fetch(channel: String): List<String> = runCatching {
        val c = URL("https://t.me/s/$channel").openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 8_000
        try {
            val html = c.inputStream.bufferedReader().use { it.readText() }.replace("&amp;", "&")
            link.findAll(html).map { it.value }.toList().takeLast(12)
        } finally {
            c.disconnect()
        }
    }.getOrDefault(emptyList())

    private fun tryUri(context: Context, uri: String): Boolean {
        val ok = runCatching { ManualProxy.connect(context, uri) }.getOrDefault(false)
        if (!ok) Thread.sleep(1500)
        return ok
    }

    fun stop(context: Context) = AliVpnService.stop(context.applicationContext)

    fun isActive(context: Context): Boolean {
        val prefs = context.getSharedPreferences(AliVpnService.PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(AliVpnService.KEY_STATE, null) != AliVpnService.STATE_CONNECTED) return false
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val caps = manager.getNetworkCapabilities(manager.activeNetwork ?: return false) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }
}
