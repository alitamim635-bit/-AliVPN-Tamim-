package com.alitamim.alivpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Auto mode: newest Telegram configs plus US lists and the subscription. Blocking. */
object VlessFallback {
    private const val BUILT_IN = "vless://d7512e67-7494-45a6-81c4-c22c8c27a198@snnsjsowowiwueieyeye.sobu.ir:61968?type=tcp&security=reality&pbk=htyVgciSMgmyB0b7ZQFBFI2CEI8FfoDJc-58F-l9yHU&fp=chrome&sni=www.action.com&sid=6fdfe813434bbca4#%40isubvpn"
    private val extra = listOf(
        "vless://10a6b923-e349-4594-92bb-d81a6245aaec@172.67.74.10:443?path=%2Fdownload.php&security=tls&encryption=none&host=sertraline.adaspoloandco.com&fp=chrome&type=ws&sni=sertraline.adaspoloandco.com",
        "vless://931729a8-3c20-4841-89a1-f18dc9ce0a6f@46.229.243.137:8443?security=tls&encryption=none&fp=chrome&type=tcp&sni=cdn7-09.vk-cdnvideo.com",
        "vless://b2bfb4f3-f4c3-4323-9810-a086fef2f25d@199.232.78.159:443?path=%2F&security=tls&encryption=none&host=pan1.global.ssl.fastly.net&type=ws&sni=default.ssl.fastly.net",
        "vless://cabbfe13-038b-4dbb-9c45-5079c829abfa@167.82.0.1:80?path=%2F&encryption=none&host=max-gb1.global.ssl.fastly.net&type=ws",
        "vless://cabbfe13-038b-4dbb-9c45-5079c829abfa@www.speedtest.org:8080?path=%2F&encryption=none&host=tr-cd.sublink-vip2.com&type=ws"
    )
    private const val SUBSCRIPTION = "https://vip.zyra.qzz.io/eoi267ee"
    private val usSubscriptions = listOf(
        "https://raw.githubusercontent.com/AmirVoid12/Free-Configs/main/countries/IPv4/US.txt",
        "https://raw.githubusercontent.com/Au1rxx/free-vpn-subscriptions/main/output/by-country/v2ray-base64-US.txt"
    )
    private val channels = listOf(
        "persianvpnhub", "vpnsal", "V2ray_Alpha", "prrofile_purple",
        "nitruStore", "tik7net_vpn", "isubvpn", "Mehxray", "Napsternetvirani"
    )
    private val link = Regex("(vless|vmess|trojan|ss)://[^\\s<>\"']{20,2000}")
    private val usName = Regex("🇺🇸|\\bUSA?\\b|United States|America|آمریکا")
    private val ssMethods = setOf(
        "aes-128-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "xchacha20-ietf-poly1305",
        "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305"
    )

    fun connect(context: Context, onTry: (String) -> Unit): Boolean {
        onTry("در حال دریافت تازه‌ترین کانفیگ‌ها از تلگرام…")
        val cache = context.getSharedPreferences("channel_cache", Context.MODE_PRIVATE)
        val us = usSubscriptions.flatMap { subscription(it) }.toSet()
        val telegram = channels.flatMap { fetch(it) }.toSet()
        var links = (telegram + us + subscription(SUBSCRIPTION)).toList()
        if (links.isEmpty()) {
            links = cache.getString("links", "").orEmpty().lines().filter { it.isNotBlank() }
        } else {
            cache.edit().putString("links", links.joinToString("\n")).apply()
        }

        onTry("در حال سنجش پینگ ${links.size} کانفیگ…")
        val pool = Executors.newFixedThreadPool(8)
        val alive = try {
            pool.invokeAll(links.map { uri -> Callable { uri to ping(uri) } })
                .map { it.get() }
                .filter { it.second != null }
                .sortedBy { it.second }
        } finally {
            pool.shutdown()
        }

        // A group of servers: sing-box keeps testing them and moves off a dead one by itself.
        // Half US-labelled, half newest from Telegram.
        val usable = alive.map { it.first }.filter { usable(it) }
        val fromUs = usable.filter { it in us || isUs(it) }.take(4)
        val fromTelegram = usable.filter { it in telegram && it !in fromUs }.take(8 - fromUs.size)
        val members = (fromUs + fromTelegram + usable).distinct().take(8)
        if (members.size > 1) {
            onTry("اتصال به گروهی از ${members.size} سرور…")
            val ok = runCatching { ManualProxy.start(context, groupConfig(members)) }.getOrDefault(false)
            if (ok) return true
            Thread.sleep(1500)
        }

        val ranked = alive.sortedBy { !(it.first in us || isUs(it.first)) }.take(8)
        ranked.forEachIndexed { i, (uri, ms) ->
            val country = if (uri in us || isUs(uri)) "آمریکا، " else ""
            onTry("آزمایش کانفیگ ${i + 1} از ${ranked.size} ($country$ms ms)…")
            if (tryUri(context, uri)) return true
        }
        onTry("در حال آزمایش کانفیگ‌های ثابت…")
        return (listOf(BUILT_IN) + extra).any { tryUri(context, it) }
    }

    private fun outbound(uri: String): JSONObject =
        SingBoxConfigBuilder.buildOutbound(
            CandidateProfile("manual", uri.substringBefore("://").lowercase(), "", 0, uri)
        )

    /** One bad outbound would break the whole group, so leave out anything doubtful. */
    private fun usable(uri: String): Boolean = runCatching {
        val out = outbound(uri)
        out.optString("type") != "shadowsocks" || out.getString("method") in ssMethods
    }.getOrDefault(false)

    private fun groupConfig(members: List<String>): String {
        val json = JSONObject(ManualProxy.config(members.first()))
        val tags = JSONArray()
        val outbounds = JSONArray()
        members.forEachIndexed { i, uri ->
            tags.put("server-$i")
            outbounds.put(outbound(uri).put("tag", "server-$i"))
        }
        outbounds.put(
            JSONObject()
                .put("type", "urltest")
                .put("tag", "proxy")
                .put("outbounds", tags)
                .put("url", "https://www.gstatic.com/generate_204")
                .put("interval", "1m")
                .put("tolerance", 150)
        )
        outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        return json.put("outbounds", outbounds).toString()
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

    /** Subscription links may be plain text or base64. */
    private fun subscription(url: String): List<String> = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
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
        val ok = runCatching { ManualProxy.start(context, ManualProxy.config(uri)) }.getOrDefault(false)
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
