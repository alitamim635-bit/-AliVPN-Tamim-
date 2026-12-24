package com.alitamim.alivpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Connects through the bundled sing-box service with ready-made share links.
 * Order: the built-in VLESS Reality link, then the extra built-in links and the newest links from the
 * Telegram channels (VLESS, VMess, Trojan and Shadowsocks). Links whose server does not answer on its
 * TCP port are dropped first, then the fastest few are really tried. Call connect() from a worker thread.
 */
object VlessFallback {
    private const val BUILT_IN = "vless://d7512e67-7494-45a6-81c4-c22c8c27a198@snnsjsowowiwueieyeye.sobu.ir:61968?type=tcp&security=reality&pbk=htyVgciSMgmyB0b7ZQFBFI2CEI8FfoDJc-58F-l9yHU&fp=chrome&sni=www.action.com&sid=6fdfe813434bbca4#%40isubvpn"

    /** Free links from the @prrofile_purple channel. They expire, so the channels below are read too. */
    private val EXTRA = listOf(
        "vmess://eyJhZGQiOiIxODUuMTIyLjEzMC4xNSIsImFpZCI6IjAiLCJhbHBuIjoiIiwiZnAiOiIiLCJob3N0IjoiIiwiaWQiOiI1YzA0MGYxZC00NWRiLTQzYmQtOGQ0Ni1lNDk1MGU0MzM3MzUiLCJpbnNlY3VyZSI6IjAiLCJuZXQiOiJ0Y3AiLCJwYXRoIjoiIiwicGNzIjoiIiwicG9ydCI6IjExMzcxIiwicHMiOiLwn5SwIEBwcnJvZmlsZV9wdXJwbGUgKNiq2YTar9ix2KfZhSkiLCJzY3kiOiJhdXRvIiwic25pIjoieG1maGxweS5jb20iLCJ0bHMiOiJ0bHMiLCJ0eXBlIjoibm9uZSIsInYiOiIyIiwidmNuIjoiIn0=",
        "ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@151.247.88.63:19999#prrofile_purple",
        "ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@151.242.31.126:19999#prrofile_purple",
        "ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@178.83.209.171:19999#prrofile_purple",
        "ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@148.72.132.154:19999#prrofile_purple",
        "ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@140.150.199.26:19999#prrofile_purple",
        "ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@38.91.101.201:19999#prrofile_purple",
        "ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@185.204.92.9:19999#prrofile_purple",
        "ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@185.116.172.9:19999#prrofile_purple",
        "ss://aes-256-gcm:ZRpgaBeGxtENIXgvhpkZBKz9GnWRS2dYcx9O+a2iwN4=@38.114.121.182:19999#prrofile_purple",
        "ss://aes-256-gcm:ZRpgaBeGxtENIXgvhpkZBKz9GnWRS2dYcx9O+a2iwN4=@216.106.178.79:19999#prrofile_purple",
        "ss://2022-blake3-chacha20-poly1305:Ox0HdAq19TfZ/1hQnclFSTgdhtx96ymweZRlx08PvVE=@108.129.85.38:443#prrofile_purple",
        "ss://2022-blake3-chacha20-poly1305:pOAzEk4URiHocY7dhJOysYe5E/yH936q32YTZmdJiMw=@34.240.16.13:443#prrofile_purple",
        "ss://2022-blake3-chacha20-poly1305:xABcQeRGi1VBr4zSNwLCcKIH11t4zUhFGGQ8+D06Y6Q=@108.129.210.130:443#prrofile_purple",
        "ss://2022-blake3-chacha20-poly1305:C1x3Ctb6zh3a8Q4XdzzysSfljLpV53eIEn4MKj71CoQ=@108.129.235.95:443#prrofile_purple",
        "vless://0715d43a-cead-ee8a-6b5e-e9a3541e2645@inch.crossnet.ir:443?security=tls&sni=dsu74qvl1a52h.cloudfront.net&fp=chrome&type=ws&host=dsu74qvl1a52h.cloudfront.net&path=%2Fv2ray-my-custom-path-999#prrofile_purple"
    )

    private val channels = listOf(
        "https://t.me/s/isubvpn",
        "https://t.me/s/Mehxray",
        "https://t.me/s/prrofile_purple",
        "https://t.me/s/Alpha_V2ray_Iran"
    )
    private val link = Regex("""(?:vless|vmess|trojan|ss)://[^\s<>"']{20,2000}""")

    /** How many reachable links are really tried (each try can take up to ~17 seconds). */
    private const val MAX_TRIES = 6

    fun connect(context: Context, onTry: (String) -> Unit): Boolean {
        onTry("در حال اتصال با کانفیگ VLESS…")
        if (tryUri(context, BUILT_IN)) return true
        onTry("در حال دریافت کانفیگ از کانال‌های تلگرام…")
        val pool = (EXTRA + channels.flatMap { fetch(it) }).distinct().filter { it != BUILT_IN }
        onTry("در حال بررسی ${pool.size} کانفیگ…")
        val ranked = rank(pool).take(MAX_TRIES)
        ranked.forEachIndexed { i, uri ->
            onTry("آزمایش کانفیگ ${i + 1} از ${ranked.size}…")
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
            link.findAll(html).map { it.value }.toList().takeLast(10).reversed()
        } finally {
            c.disconnect()
        }
    }.getOrDefault(emptyList())

    /** Server and port of a share link, or null if the link is not supported. */
    private fun endpoint(uri: String): Pair<String, Int>? = runCatching {
        val profile = CandidateProfile("fallback", uri.substringBefore("://").lowercase(), "", 0, uri)
        val outbound = SingBoxConfigBuilder.buildOutbound(profile)
        outbound.getString("server") to outbound.getInt("server_port")
    }.getOrNull()

    /** Keeps only links whose server answers on its TCP port, fastest first. */
    private fun rank(uris: List<String>): List<String> {
        val parsed = uris.mapNotNull { u -> endpoint(u)?.let { u to it } }
        if (parsed.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(8)
        return try {
            val tasks = parsed.map { item ->
                Callable {
                    val started = System.nanoTime()
                    val ok = runCatching {
                        Socket().use { it.connect(InetSocketAddress(item.second.first, item.second.second), 2_500) }
                    }.isSuccess
                    Triple(item.first, ok, (System.nanoTime() - started) / 1_000_000)
                }
            }
            pool.invokeAll(tasks).map { it.get() }
                .filter { it.second }
                .sortedBy { it.third }
                .map { it.first }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun config(uri: String): String {
        val profile = CandidateProfile("fallback", uri.substringBefore("://").lowercase(), "", 0, uri)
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
