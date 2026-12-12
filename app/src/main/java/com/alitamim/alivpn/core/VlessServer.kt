package com.alitamim.alivpn.core

import android.util.Base64
import org.json.JSONObject
import java.net.URLDecoder

/**
 * One proxy server. Despite the name it holds vless, trojan, shadowsocks (ss) and "json" servers.
 * [uuid] is the VLESS id, the Trojan password or the Shadowsocks password.
 * For ss the cipher is in params["method"]. For "json" the whole Xray outbound is in [raw].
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
    val label: String
        get() {
            val p = if (proto == "json") (params["protocol"] ?: "json") else proto
            return "${p.uppercase()} • $host:$port"
        }
}

object VlessParser {
    private val JSON_PROTOCOLS = setOf("shadowsocks", "vless", "vmess", "trojan", "wireguard", "socks", "http")

    fun parse(line: String): VlessServer? {
        val raw = line.trim()
        return try {
            when {
                raw.startsWith("vless://") -> parseUri(raw, "vless")
                raw.startsWith("trojan://") -> parseUri(raw, "trojan")
                raw.startsWith("ss://") -> parseSs(raw)
                raw.startsWith("{") -> parseJson(raw)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** A full Xray config (or a single outbound): takes the proxy outbound and keeps it untouched. */
    private fun parseJson(raw: String): VlessServer? {
        val root = JSONObject(raw)
        val outs = root.optJSONArray("outbounds")
        val ob: JSONObject = if (outs != null) {
            val all = ArrayList<JSONObject>()
            for (i in 0 until outs.length()) {
                val o = outs.optJSONObject(i)
                if (o != null) all.add(o)
            }
            all.firstOrNull { it.optString("tag") == "proxy" && it.optString("protocol") in JSON_PROTOCOLS }
                ?: all.firstOrNull { it.optString("protocol") in JSON_PROTOCOLS }
                ?: return null
        } else if (root.has("protocol")) {
            root
        } else {
            return null
        }

        val st = ob.optJSONObject("settings") ?: JSONObject()
        var host = st.optString("address")
        var port = st.optInt("port", 0)
        if (host.isEmpty()) {
            val first = st.optJSONArray("vnext")?.optJSONObject(0)
                ?: st.optJSONArray("servers")?.optJSONObject(0)
            if (first != null) {
                host = first.optString("address")
                port = first.optInt("port", 0)
            }
        }
        if (host.isEmpty()) {
            val ep = st.optJSONArray("peers")?.optJSONObject(0)?.optString("endpoint") ?: ""
            val c = ep.lastIndexOf(':')
            if (c > 0) {
                host = ep.substring(0, c).trim('[', ']')
                port = ep.substring(c + 1).toIntOrNull() ?: 0
            }
        }
        if (host.isEmpty() || port == 0) return null
        val text = ob.toString()
        return VlessServer(
            text.hashCode().toString(), host, port, root.optString("remarks"),
            mapOf("protocol" to ob.optString("protocol")), text, "json"
        )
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
