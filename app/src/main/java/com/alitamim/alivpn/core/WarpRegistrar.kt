package com.alitamim.alivpn.core

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.subtle.X25519
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A free Cloudflare WARP account (WireGuard keys + addresses). */
data class WarpAccount(
    val privateKey: String,
    val peerPublicKey: String,
    val addressV4: String,
    val addressV6: String,
    val reserved: List<Int>
)

/**
 * Registers a free WARP account once (same flow as the open-source wgcf tool) and keeps it
 * in SharedPreferences. The registration call needs internet access to api.cloudflareclient.com;
 * if that host is blocked, pass the SOCKS proxy of a running config.
 * WoW mode needs a second account, stored separately.
 */
object WarpRegistrar {
    private const val PREFS = "jabal_warp"
    private const val PREFS_SECOND = "jabal_warp_second"
    private const val API = "https://api.cloudflareclient.com/v0a1922/reg"
    private const val DEFAULT_PEER = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="

    private fun load(context: Context, prefsName: String): WarpAccount? {
        val p = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val priv = p.getString("priv", null) ?: return null
        val v4 = p.getString("v4", null) ?: return null
        return WarpAccount(
            privateKey = priv,
            peerPublicKey = p.getString("peer", DEFAULT_PEER) ?: DEFAULT_PEER,
            addressV4 = v4,
            addressV6 = p.getString("v6", "") ?: "",
            reserved = (p.getString("reserved", "0,0,0") ?: "0,0,0")
                .split(",").mapNotNull { it.trim().toIntOrNull() }
        )
    }

    private fun save(context: Context, prefsName: String, a: WarpAccount) {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
            .putString("priv", a.privateKey)
            .putString("peer", a.peerPublicKey)
            .putString("v4", a.addressV4)
            .putString("v6", a.addressV6)
            .putString("reserved", a.reserved.joinToString(","))
            .apply()
    }

    suspend fun getOrRegister(
        context: Context,
        second: Boolean = false,
        proxy: Proxy = Proxy.NO_PROXY
    ): Result<WarpAccount> =
        withContext(Dispatchers.IO) {
            val name = if (second) PREFS_SECOND else PREFS
            val saved = load(context, name)
            if (saved != null) return@withContext Result.success(saved)
            runCatching { register(proxy).also { save(context, name, it) } }
        }

    private fun register(proxy: Proxy): WarpAccount {
        val priv = X25519.generatePrivateKey()
        val pub = X25519.publicFromPrivate(priv)
        val privB64 = Base64.encodeToString(priv, Base64.NO_WRAP)
        val pubB64 = Base64.encodeToString(pub, Base64.NO_WRAP)

        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        val body = JSONObject()
            .put("key", pubB64)
            .put("install_id", "")
            .put("fcm_token", "")
            .put("tos", fmt.format(Date()))
            .put("type", "Android")
            .put("model", "PC")
            .put("locale", "en_US")

        val conn = (URL(API).openConnection(proxy) as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("CF-Client-Version", "a-6.3-1922")
            setRequestProperty("User-Agent", "okhttp/3.12.1")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (code !in 200..299) error("ثبت WARP ناموفق بود (کد $code)")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val config = JSONObject(text).getJSONObject("config")
            val peer = config.getJSONArray("peers").getJSONObject(0).getString("public_key")
            val addrs = config.getJSONObject("interface").getJSONObject("addresses")
            val clientId = config.optString("client_id", "")
            val reserved = if (clientId.isNotEmpty()) {
                Base64.decode(clientId, Base64.DEFAULT).map { it.toInt() and 0xFF }
            } else {
                listOf(0, 0, 0)
            }
            return WarpAccount(
                privateKey = privB64,
                peerPublicKey = peer,
                addressV4 = addrs.getString("v4"),
                addressV6 = addrs.optString("v6", ""),
                reserved = reserved
            )
        } finally {
            conn.disconnect()
        }
    }
}
