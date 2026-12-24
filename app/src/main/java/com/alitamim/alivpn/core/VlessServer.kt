package com.alitamim.alivpn.core

import android.util.Base64
import org.json.JSONObject
import java.net.URLDecoder

/**
 * One proxy server. Holds VLESS, VMess, Trojan and Shadowsocks configurations.
 * [uuid] is the user ID, Trojan password or Shadowsocks password.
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
                raw.startsWith("vmess://") -> parseVmess(raw)
                raw.startsWith("trojan://") -> parseUri(raw, "trojan")
                raw.startsWith("ss://") -> parseSs(raw)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseVmess(raw: String): VlessServer? {
        val encoded = raw.removePrefix("vmess://").substringBefore('#').trim()
        val jsonText = decodeBase64(encoded) ?: return null
        val j = JSONObject(jsonText)
        val id = j.optString("id")
        val host = j.optString("add").ifBlank { j.optString("address") }
        val port = j.optString("port").toIntOrNull() ?: return null
        if (id.isBlank() || host.isBlank() || port !in 1..65535) return null

        val params = linkedMapOf<String, String>()
        fun put(key: String, vararg aliases: String) {
            for (alias in aliases) {
                val value = j.optString(alias)
                if (value.isNotBlank() && value != "null") {
                    params[key] = value
                    return
                }
            }
        }
        put("alterId", "aid")
        put("cipher", "scy", "security")
        put("type", "net")
        put("host", "host")
        put("path", "path")
        put("tls", "tls")
        put("sni", "sni")
        put("fp", "fp")
        put("serviceName", "serviceName")
        val name = j.optString("ps")
        return VlessServer(id, host, port, name, params, raw, "vmess")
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
        if (port !in 1..65535) return null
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

    /** ss://BASE64(method:password)@host:port, SIP002 or legacy whole-link base64. */
    private fun parseSs(raw: String): VlessServer? {
        var body = raw.removePrefix("ss://")
        val fragIdx = body.indexOf('#')
        val name = if (fragIdx >= 0) safeDecode(body.substring(fragIdx + 1)) else ""
        if (fragIdx >= 0) body = body.substring(0, fragIdx)
        val qIdx = body.indexOf('?')
        val query = if (qIdx >= 0) body.substring(qIdx + 1) else ""
        if (qIdx >= 0) body = body.substring(0, qIdx)
        if (query.contains("plugin")) return null
        body = body.trimEnd('/')

        val userInfo: String
        val hostPort: String
        val at = body.lastIndexOf('@')
        if (at >= 0) {
            val u = body.substring(0, at)
            userInfo = if (u.contains(':')) plusSafeDecode(u) else (decodeBase64(u) ?: return null)
            hostPort = body.substring(at + 1)
        } else {
            val decoded = decodeBase64(body) ?: return null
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
        if (port !in 1..65535 || password.isEmpty() || host.isEmpty()) return null
        return VlessServer(password, host, port, name, mapOf("method" to method), raw, "ss")
    }

    private fun safeDecode(s: String): String =
        try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }

    private fun plusSafeDecode(s: String): String =
        try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (_: Exception) { s }

    private fun decodeBase64(value: String): String? = try {
        var t = value.replace('-', '+').replace('_', '/').filterNot { it.isWhitespace() }
        while (t.length % 4 != 0) t += "="
        String(Base64.decode(t, Base64.DEFAULT), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }
}
