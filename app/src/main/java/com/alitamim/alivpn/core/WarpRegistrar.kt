package com.alitamim.alivpn.core

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A free Cloudflare WARP (WireGuard) account created on this device. */
data class WarpAccount(
    val privateKey: String,
    val peerPublicKey: String,
    val addressV4: String,
    val addressV6: String,
    val reserved: List<Int>
)

/** Creates (once) and caches a free WARP account by calling Cloudflare's client registration API. */
object WarpRegistrar {
    private const val PREFS = "warp"
    private const val KEY_ACCOUNT = "account"
    private const val REG_URL = "https://api.cloudflareclient.com/v0a1922/reg"

    suspend fun getOrRegister(context: Context): Result<WarpAccount> = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.getString(KEY_ACCOUNT, null)?.let { saved ->
                runCatching { fromJson(JSONObject(saved)) }.getOrNull()?.let { return@withContext Result.success(it) }
            }
            val acc = register()
            prefs.edit().putString(KEY_ACCOUNT, toJson(acc).toString()).apply()
            Result.success(acc)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Drops the cached account so the next connect registers a new one. */
    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_ACCOUNT).apply()
    }

    private fun register(): WarpAccount {
        val priv = ByteArray(32).also { SecureRandom().nextBytes(it) }
        priv[0] = (priv[0].toInt() and 248).toByte()
        priv[31] = ((priv[31].toInt() and 127) or 64).toByte()
        val pub = X25519.publicKey(priv)

        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        val body = JSONObject()
            .put("key", b64(pub))
            .put("install_id", "")
            .put("fcm_token", "")
            .put("tos", iso)
            .put("type", "Android")
            .put("locale", "en_US")
            .toString()

        val c = URL(REG_URL).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.doOutput = true
            c.setRequestProperty("User-Agent", "okhttp/3.12.1")
            c.setRequestProperty("CF-Client-Version", "a-6.3-1922")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            if (code !in 200..299) throw IllegalStateException("پاسخ کلودفلر: $code")
            val resp = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val cfg = resp.getJSONObject("config")
            val peer = (cfg.getJSONArray("peers") as JSONArray).getJSONObject(0)
            val addrs = cfg.getJSONObject("interface").getJSONObject("addresses")
            val reservedBytes = Base64.decode(cfg.optString("client_id", ""), Base64.DEFAULT)
            return WarpAccount(
                privateKey = b64(priv),
                peerPublicKey = peer.getString("public_key"),
                addressV4 = addrs.getString("v4"),
                addressV6 = addrs.optString("v6", ""),
                reserved = reservedBytes.take(3).map { it.toInt() and 0xFF }
            )
        } finally {
            c.disconnect()
        }
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    private fun toJson(a: WarpAccount) = JSONObject()
        .put("priv", a.privateKey)
        .put("peer", a.peerPublicKey)
        .put("v4", a.addressV4)
        .put("v6", a.addressV6)
        .put("res", JSONArray(a.reserved))

    private fun fromJson(j: JSONObject): WarpAccount {
        val res = j.getJSONArray("res")
        return WarpAccount(
            j.getString("priv"), j.getString("peer"), j.getString("v4"), j.optString("v6", ""),
            (0 until res.length()).map { res.getInt(it) }
        )
    }
}

/** Curve25519 (RFC 7748) so we need no extra crypto library: only used to derive the WireGuard public key. */
private object X25519 {
    private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24 = BigInteger.valueOf(121665)

    private fun decodeLE(b: ByteArray) = BigInteger(1, b.reversedArray())

    private fun encodeLE(n: BigInteger): ByteArray {
        val be = n.toByteArray()
        val out = ByteArray(32)
        var i = 0
        var j = be.size - 1
        while (i < 32 && j >= 0) {
            out[i++] = be[j--]
        }
        return out
    }

    fun publicKey(priv: ByteArray): ByteArray {
        val base = ByteArray(32).also { it[0] = 9 }
        return scalarMult(priv, base)
    }

    private fun scalarMult(k: ByteArray, u: ByteArray): ByteArray {
        val kc = k.copyOf()
        kc[0] = (kc[0].toInt() and 248).toByte()
        kc[31] = ((kc[31].toInt() and 127) or 64).toByte()
        val scalar = decodeLE(kc)
        val uc = u.copyOf()
        uc[31] = (uc[31].toInt() and 127).toByte()
        val x1 = decodeLE(uc).mod(P)

        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = false
        for (t in 254 downTo 0) {
            val kt = scalar.testBit(t)
            if (swap != kt) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kt
            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)
            val s = da.add(cb).mod(P)
            val df = da.subtract(cb).mod(P)
            x3 = s.multiply(s).mod(P)
            z3 = x1.multiply(df.multiply(df).mod(P)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(P)).mod(P)
        }
        if (swap) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }
        return encodeLE(x2.multiply(z2.modPow(P.subtract(BigInteger.valueOf(2)), P)).mod(P))
    }
}
