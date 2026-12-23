package com.alitamim.alivpn.core

import android.util.Base64
import org.json.JSONObject
import java.net.URLDecoder

/**
 * One proxy server. Despite the name it holds vless, vmess, trojan, shadowsocks (ss), socks and http servers.
 * [uuid] is the VLESS/VMess id, the Trojan password, the Shadowsocks password or the SOCKS/HTTP password.
 * For ss the cipher is in params["method"]; for socks/http the user name is in params["user"].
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
                else -> parseProxy(raw)
            }
        } catch (e: Exception) {
            null
        }
    }

    /** socks5://user:pass@host:port, http://host:port or a Telegram t.me/socks link. MTProto is not supported. */
    private fun parseProxy(raw: String): VlessServer? {
        val tg = Regex("^(?:https://t\\.me/|tg://)socks\\?(.+)$").find(raw)
        if (tg != null) {
            val q = tg.groupValues[1].split('&').filter { it.contains('=') }
                .associate { it.substringBefore('=') to safeDecode(it.substringAfter('=')) }
            val host = q["server"].orEmpty()
            val port = q["port"]?.toIntOrNull() ?: return null
            if (host.isEmpty()) return null
            val params = mapOf("user" to q["user"].orEmpty())
            return VlessServer(q["pass"].orEmpty(), host, port, "", params, raw, "socks")
        }
        // No path allowed, so ordinary web addresses are not taken for proxies.
        val m = Regex("^(socks5?|http)://(?:([^@/]+)@)?([^/:@?#]+):(\\d{1,5})/?(?:#(.*))?$")
            .find(raw) ?: return null
        val (scheme, rawAuth, host, port, name) = m.destructured
        // Many links carry "user:pass" as one base64 block.
        val auth = if (rawAuth.isNotEmpty() && !rawAuth.contains(':')) {
            b64(rawAuth)?.takeIf { it.contains(':') } ?: rawAuth
        } else {
            rawAuth
        }
        val params = mapOf("user" to plusSafeDecode(auth.substringBefore(':')))
        val pass = if (auth.contains(':')) plusSafeDecode(auth.substringAfter(':')) else ""
        val proto = if (scheme == "http") "http" else "socks"
        return VlessServer(pass, host, port.toInt(), safeDecode(name), params, raw, proto)
    }

    /** vmess://BASE64(JSON) as written by v2rayN / v2rayNG. */
    private fun parseVmess(raw: String): VlessServer? {
        var body = raw.removePrefix("vmess://").trim()
        val hash = body.indexOf('#')
        if (hash >= 0) body = body.substring(0, hash)
        val json = JSONObject(b64(body) ?: return null)
        val id = json.optString("id")
        val host = json.optString("add")
        val port = json.optString("port").toIntOrNull() ?: return null
        if (id.isEmpty() || host.isEmpty()) return null

        val net = json.optString("net").ifEmpty { "tcp" }
        val params = HashMap<String, String>()
        params["type"] = net
        params["security"] = if (json.optString("tls") == "tls") "tls" else "none"
        json.optString("sni").takeIf { it.isNotEmpty() }?.let { params["sni"] = it }
        json.optString("host").takeIf { it.isNotEmpty() }?.let { params["host"] = it }
        json.optString("fp").takeIf { it.isNotEmpty() }?.let { params["fp"] = it }
        json.optString("alpn").takeIf { it.isNotEmpty() }?.let { params["alpn"] = it }
        val path = json.optString("path")
        if (path.isNotEmpty()) params["path"] = path
        if (net == "grpc") params["serviceName"] = path
        // In vmess JSON, "type" is the tcp header type (none / http).
        if (net == "tcp") params["headerType"] = json.optString("type").ifEmpty { "none" }
        params["aid"] = json.optString("aid").ifEmpty { "0" }
        params["scy"] = json.optString("scy").ifEmpty { "auto" }
        return VlessServer(id, host, port, json.optString("ps"), params, raw, "vmess")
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
        val id = plusSafeDecode(user)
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
