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
import kotlin.concurrent.thread

/** Auto mode: fresh configs from the subscription and Telegram channels, US-labelled first, then lowest ping. Blocking. */
object VlessFallback {
    private const val BUILT_IN = "vless://d7512e67-7494-45a6-81c4-c22c8c27a198@snnsjsowowiwueieyeye.sobu.ir:61968?type=tcp&security=reality&pbk=htyVgciSMgmyB0b7ZQFBFI2CEI8FfoDJc-58F-l9yHU&fp=chrome&sni=www.action.com&sid=6fdfe813434bbca4#%40isubvpn"
    private val extra = listOf(
        "ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6OHlPM0FOV2VmdXVHczFsUktYRUNRQTFGRWh4bFdGVjJwcFFNY0JhWm81WT0@63.178.20.224:443",
        "ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6SlQySS9laFlUalNkeXV5NkZDWWVvR1N0WUNMbTlucFRRaGdUWm5wT3FSdz0@108.130.116.227:443",
        "ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6OHlPM0FOV2VmdXVHczFsUktYRUNRQTFGRWh4bFdGVjJwcFFNY0JhWm81WT0@8.209.84.200:443",
        "vless://10a6b923-e349-4594-92bb-d81a6245aaec@172.67.74.10:443?path=%2Fdownload.php&security=tls&encryption=none&host=sertraline.adaspoloandco.com&fp=chrome&type=ws&sni=sertraline.adaspoloandco.com",
        "vless://931729a8-3c20-4841-89a1-f18dc9ce0a6f@46.229.243.137:8443?security=tls&encryption=none&fp=chrome&type=tcp&sni=cdn7-09.vk-cdnvideo.com",
        "vless://b2bfb4f3-f4c3-4323-9810-a086fef2f25d@199.232.78.159:443?path=%2F&security=tls&encryption=none&host=pan1.global.ssl.fastly.net&type=ws&sni=default.ssl.fastly.net",
        "vless://cabbfe13-038b-4dbb-9c45-5079c829abfa@167.82.0.1:80?path=%2F&encryption=none&host=max-gb1.global.ssl.fastly.net&type=ws",
        "vless://cabbfe13-038b-4dbb-9c45-5079c829abfa@www.speedtest.org:8080?path=%2F&encryption=none&host=tr-cd.sublink-vip2.com&type=ws"
    )
    private const val SUBSCRIPTION = "https://vip.zyra.qzz.io/eoi267ee"
    private val channels = listOf(
        "persianvpnhub", "vpnsal", "V2ray_Alpha", "prrofile_purple",
        "nitruStore", "tik7net_vpn", "isubvpn", "Mehxray"
    )
    private val link = Regex("(vless|vmess|trojan|ss)://[^\\s<>\"']{20,2000}")
    private val usName = Regex("🇺🇸|\\bUSA?\\b|United States|America|آمریکا")

    fun connect(context: Context, onTry: (String) -> Unit): Boolean {
        onTry("در حال دریافت کانفیگ‌های تازه از تلگرام…")
        val links = remember(context, gather())

        onTry("در حال سنجش پینگ ${links.size} کانفیگ…")
        val pool = Executors.newFixedThreadPool(24)
        val ranked = try {
            pool.invokeAll(links.map { uri -> Callable { uri to ping(uri) } })
                .map { it.get() }
                .filter { it.second != null }
                .sortedWith(compareBy<Pair<String, Long?>> { !isUs(it.first) }.thenBy { it.second })
                .take(8)
        } finally {
            pool.shutdown()
        }

        ranked.forEachIndexed { i, (uri, ms) ->
            val country = if (isUs(uri)) "آمریکا، " else ""
            onTry("آزمایش کانفیگ ${i + 1} از ${ranked.size} ($country$ms ms)…")
            if (tryUri(context, uri)) return refreshThroughTunnel(context)
        }
        onTry("در حال آزمایش کانفیگ‌های ثابت…")
        return (extra + BUILT_IN).any { tryUri(context, it) } && refreshThroughTunnel(context)
    }

    /** Telegram is often blocked before connecting, so update the saved list again once the VPN is up. */
    private fun refreshThroughTunnel(context: Context): Boolean {
        val app = context.applicationContext
        thread { runCatching { remember(app, gather()) } }
        return true
    }

    /** Fetches all sources in parallel and keeps only links the engine can actually run. */
    private fun gather(): List<String> {
        val pool = Executors.newFixedThreadPool(channels.size + 1)
        return try {
            val tasks = listOf(Callable { subscription() }) + channels.map { name -> Callable { fetch(name) } }
            pool.invokeAll(tasks).flatMap { it.get() }.distinct()
                .filter { uri -> runCatching { ManualProxy.config(uri) }.isSuccess }
        } finally {
            pool.shutdown()
        }
    }

    /** Merges new links in front of the saved ones, so a partly failed update never wipes the list. */
    private fun remember(context: Context, fresh: List<String>): List<String> {
        val cache = context.getSharedPreferences("channel_cache", Context.MODE_PRIVATE)
        val saved = cache.getString("links", "").orEmpty().lines().filter { it.isNotBlank() }
        val merged = (fresh + saved).distinct().take(150)
        cache.edit().putString("links", merged.joinToString("\n")).apply()
        return merged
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
            val parsed = URI(ManualProxy.normalize(uri).substringBefore('#'))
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
            link.findAll(html).map { it.value }.toList().takeLast(20)
        } finally {
            c.disconnect()
        }
    }.getOrDefault(emptyList())

    /** Subscription links may be plain text or base64. */
    private fun subscription(): List<String> = runCatching {
        val c = URL(SUBSCRIPTION).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 8_000
        try {
            val body = c.inputStream.bufferedReader().use { it.readText() }.trim()
            val text = if ("://" in body) body else String(Base64.decode(body, Base64.DEFAULT))
            link.findAll(text).map { it.value }.toList().take(30)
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
