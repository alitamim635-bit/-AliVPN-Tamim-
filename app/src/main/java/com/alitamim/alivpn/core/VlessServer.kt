package com.alitamim.alivpn.core

import android.util.Base64
import org.json.JSONObject
import java.net.URLDecoder

/**
 * One proxy server. Despite the name it holds vless, vmess, trojan and shadowsocks (ss) servers.
 * [uuid] is the VLESS/VMess id, the Trojan password or the Shadowsocks password.
 * For ss the cipher is in params["method"].
 * For vmess the JSON fields are mapped to the same keys a vless URI uses (type, security, sni, host, path, ...).
 */
data class VlessServer(
    val uuid: String,
    val host: String,
    val port: Int,
    val name: String,
    val params: Map<String, String>,
    val raw: String,
    val proto: String = "vless"
) {
    val key: String get() = "$proto:$uuid@$host:$port"
    val label: String get() = "${proto.uppercase()} • $host:$port"
}

object VlessParser {
    fun parse(line: String): VlessServer? {
        val raw = line.trim()
        return try {
            when {
                raw.startsWith("vless://") -> parseUri(raw, "vless")
                raw.startsWith("trojan://") -> parseUri(raw, "trojan")
                raw.startsWith("vmess://") -> parseVmess(raw)
                raw.startsWith("ss://") -> parseSs(raw)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseUri(raw: String, scheme: String): VlessServer? {
        val body = raw.removePrefix("$scheme://")
        val fragIdx = body.indexOf('#')
        val name = if (fragIdx >= 0) safeDecode(body.substring(fragIdx + 1)) else ""
        val main = if (fragIdx >= 0) body.substring(0, fragIdx) else body
        val qIdx = main.indexOf('?')
        val head = if (qIdx >= 0) main.substring(0, qIdx) else main
        val query = if (qIdx >= 0) main.substring(qIdx + 1) else ""
        val at = head.lastIndexOf('@')
        if (at < 0) return null
        val user = head.substring(0, at)
        val hostPort = head.substring(at + 1)
        val colon = hostPort.lastIndexOf(':')
        if (colon < 0) return null
        val host = hostPort.substring(0, colon).trim('[', ']')
        val port = hostPort.substring(colon + 1).trimEnd('/').toInt()
        val params = query.split('&')
            .filter { it.contains('=') }
            .associate {
                val parts = it.split('=', limit = 2)
                parts[0] to safeDecode(parts[1])
            }
        val id = if (scheme == "trojan") plusSafeDecode(user) else user
        if (id.isEmpty() || host.isEmpty()) return null
        return VlessServer(id, host, port, name, params, raw, scheme)
    }

    /** vmess://BASE64(JSON) as exported by v2rayN / v2rayNG. */
    private fun parseVmess(raw: String): VlessServer? {
        val body = raw.removePrefix("vmess://").substringBefore('#').trim()
        val json = JSONObject(b64(body) ?: return null)
        val host = json.optString("add").trim()
        val port = json.optString("port").trim().toIntOrNull() ?: return null
        val id = json.optString("id").trim()
        if (host.isEmpty() || id.isEmpty()) return null

        val params = HashMap<String, String>()
        fun put(key: String, value: String) {
            if (value.isNotEmpty()) params[key] = value
        }
        put("type", json.optString("net").ifEmpty { "tcp" })
        put("security", if (json.optString("tls") == "tls") "tls" else "none")
        put("sni", json.optString("sni"))
        put("host", json.optString("host"))
        put("path", json.optString("path"))
        put("fp", json.optString("fp"))
        put("alpn", json.optString("alpn"))
        put("scy", json.optString("scy"))
        put("aid", json.optString("aid"))
        put("headerType", json.optString("type"))
        return VlessServer(id, host, port, json.optString("ps"), params, raw, "vmess")
    }

    /** ss://BASE64(method:password)@host:port, ss://method:password@host:port or the old all-base64 form. */
    private fun parseSs(raw: String): VlessServer? {
        var body = raw.removePrefix("ss://")
        val fragIdx = body.indexOf('#')
        val name = if (fragIdx >= 0) safeDecode(body.substring(fragIdx + 1)) else ""
        if (fragIdx >= 0) body = body.substring(0, fragIdx)
        var query = ""
        val qIdx = body.indexOf('?')
        if (qIdx >= 0) {
            query = body.substring(qIdx + 1)
            body = body.substring(0, qIdx)
        }
        if (query.contains("plugin")) return null
        body = body.trimEnd('/')

        val userInfo: String
        val hostPort: String
        val at = body.lastIndexOf('@')
        if (at >= 0) {
            val u = body.substring(0, at)
            userInfo = if (u.contains(':')) plusSafeDecode(u) else (b64(u) ?: return null)
            hostPort = body.substring(at + 1)
        } else {
            val decoded = b64(body) ?: return null
            val a = decoded.lastIndexOf('@')
            if (a < 0) return null
            userInfo = decoded.substring(0, a)
            hostPort = decoded.substring(a + 1)
        }
        val c = userInfo.indexOf(':')
        if (c <= 0) return null
        val method = userInfo.substring(0, c).lowercase()
        val password = userInfo.substring(c + 1)
        val colon = hostPort.lastIndexOf(':')
        if (colon < 0) return null
        val host = hostPort.substring(0, colon).trim('[', ']')
        val port = hostPort.substring(colon + 1).toInt()
        if (password.isEmpty() || host.isEmpty()) return null
        return VlessServer(password, host, port, name, mapOf("method" to method), raw, "ss")
    }

    private fun safeDecode(s: String): String =
        try { URLDecoder.decode(s, "UTF-8") } catch (e: Exception) { s }

    /** Percent-decoding that keeps '+' (base64 passwords contain it). */
    private fun plusSafeDecode(s: String): String =
        try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { s }

    private fun b64(s: String): String? = try {
        var t = s.replace('-', '+').replace('_', '/').trimEnd('=')
        while (t.length % 4 != 0) t += "="
        String(Base64.decode(t, Base64.DEFAULT), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }
}
