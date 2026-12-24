package com.alitamim.alivpn

import android.util.Base64
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Converts supported share URIs into sing-box outbound JSON objects.
 * This only prepares configuration; a bundled libbox runtime is still required to connect.
 */
object SingBoxConfigBuilder {
    /**
     * Builds a complete sing-box configuration around a discovered outbound.
     * This is configuration assembly only; it does not start libbox or establish a TUN.
     */
    fun buildConfig(profile: CandidateProfile): JSONObject {
        val proxy = buildOutbound(profile)
        val outbounds = org.json.JSONArray()
            .put(proxy)
            .put(JSONObject().put("type", "direct").put("tag", "direct"))
            .put(JSONObject().put("type", "block").put("tag", "block"))

        val tun = JSONObject()
            .put("type", "tun")
            .put("tag", "tun-in")
            .put("address", org.json.JSONArray().put("172.19.0.1/30").put("fdfe:dcba:9876::1/126"))
            .put("mtu", 1400)
            .put("auto_route", true)
            .put("strict_route", true)
            .put("stack", "mixed")

        val dnsServers = org.json.JSONArray()
            .put(JSONObject().put("type", "tls").put("tag", "remote-dns").put("server", "1.1.1.1"))
            .put(JSONObject().put("type", "udp").put("tag", "direct-dns").put("server", "8.8.8.8"))

        val routeRules = org.json.JSONArray()
            .put(JSONObject().put("action", "sniff"))
            .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))

        return JSONObject()
            .put("log", JSONObject().put("level", "warn").put("timestamp", true))
            .put("dns", JSONObject()
                .put("servers", dnsServers)
                .put("final", "remote-dns")
                .put("strategy", "prefer_ipv4"))
            .put("inbounds", org.json.JSONArray().put(tun))
            .put("outbounds", outbounds)
            .put("route", JSONObject()
                .put("rules", routeRules)
                .put("final", "proxy")
                .put("auto_detect_interface", true))
    }

    fun buildOutbound(profile: CandidateProfile): JSONObject {
        val declaredProtocol = profile.protocol.lowercase()
        val uriProtocol = profile.rawUri.substringBefore("://").lowercase()
        require(declaredProtocol == uriProtocol) {
            "Profile protocol does not match its share URI"
        }
        return when (declaredProtocol) {
            "vless" -> buildVless(profile.rawUri)
            "vmess" -> buildVmess(profile.rawUri)
            "trojan" -> buildTrojan(profile.rawUri)
            "ss" -> buildShadowsocks(profile.rawUri)
            else -> error("Unsupported protocol: ${profile.protocol}")
        }
    }

    private fun buildVless(raw: String): JSONObject {
        val uri = URI(raw.substringBefore('#'))
        val query = queryMap(uri.rawQuery)
        val userId = decode(uri.rawUserInfo.orEmpty()).substringBefore(':')
        require(!uri.host.isNullOrBlank()) { "VLESS server host is missing" }
        require(uri.port in 1..65535) { "VLESS server port is invalid" }
        require(userId.isNotBlank()) { "VLESS UUID is missing" }
        val result = JSONObject()
            .put("type", "vless")
            .put("tag", "proxy")
            .put("server", uri.host)
            .put("server_port", uri.port)
            .put("uuid", userId)
        query["flow"]?.takeIf { it.isNotBlank() }?.let { result.put("flow", it) }
        val security = query["security"].orEmpty()
        if (security == "tls" || security == "reality" || query["tls"] == "1") {
            result.put("tls", tlsObject(query, security == "reality"))
        }
        transportObject(query)?.let { result.put("transport", it) }
        return result
    }

    private fun buildTrojan(raw: String): JSONObject {
        val uri = URI(raw.substringBefore('#'))
        val query = queryMap(uri.rawQuery)
        val password = decode(uri.rawUserInfo.orEmpty())
        require(!uri.host.isNullOrBlank()) { "Trojan server host is missing" }
        require(uri.port in 1..65535) { "Trojan server port is invalid" }
        require(password.isNotBlank()) { "Trojan password is missing" }
        val result = JSONObject()
            .put("type", "trojan")
            .put("tag", "proxy")
            .put("server", uri.host)
            .put("server_port", uri.port)
            .put("password", password)
        result.put("tls", tlsObject(query, false))
        transportObject(query)?.let { result.put("transport", it) }
        return result
    }

    private fun buildVmess(raw: String): JSONObject {
        val encoded = raw.substringAfter("://").substringBefore('#')
        val padded = encoded + "=".repeat((4 - encoded.length % 4) % 4)
        val bytes = runCatching {
            Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP)
        }.getOrElse { Base64.decode(padded, Base64.DEFAULT) }
        val source = JSONObject(String(bytes, StandardCharsets.UTF_8))
        val host = source.optString("add")
        val port = source.optInt("port")
        val uuid = source.optString("id")
        require(host.isNotBlank() && host.none { it.isWhitespace() } &&
            port in 1..65535 && uuid.isNotBlank()) {
            "VMess server, port or UUID is invalid"
        }
        val result = JSONObject()
            .put("type", "vmess")
            .put("tag", "proxy")
            .put("server", host)
            .put("server_port", port)
            .put("uuid", uuid)
            .put("security", source.optString("scy").ifBlank { "auto" })
            .put("alter_id", source.optInt("aid", 0))
        val tlsEnabled = source.optString("tls").equals("tls", true)
        if (tlsEnabled) {
            val tlsQuery = mutableMapOf<String, String>()
            source.optString("sni").takeIf { it.isNotBlank() }?.let { tlsQuery["sni"] = it }
            source.optString("fp").takeIf { it.isNotBlank() }?.let { tlsQuery["fp"] = it }
            result.put("tls", tlsObject(tlsQuery, false))
        }
        val network = source.optString("net").ifBlank { "tcp" }.lowercase()
        require(network in setOf("tcp", "ws", "grpc")) {
            "Unsupported VMess transport: $network"
        }
        if (network == "ws" || network == "grpc") {
            val transport = JSONObject().put("type", network)
            val path = source.optString("path")
            if (network == "ws" && path.isNotBlank()) transport.put("path", path)
            val hostHeader = source.optString("host")
            if (network == "ws" && hostHeader.isNotBlank()) {
                transport.put("headers", JSONObject().put("Host", hostHeader))
            }
            if (network == "grpc" && path.isNotBlank()) transport.put("service_name", path)
            result.put("transport", transport)
        }
        return result
    }

    private fun buildShadowsocks(raw: String): JSONObject {
        val payload = raw.substringAfter("://").substringBefore('#').substringBefore('?')
        val authority = if (payload.contains('@')) {
            payload
        } else {
            val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
            String(Base64.decode(padded, Base64.DEFAULT), StandardCharsets.UTF_8)
        }
        val userInfo = authority.substringBeforeLast('@', "")
        val endpoint = authority.substringAfterLast('@')
        var credentials = if (userInfo.isNotBlank()) {
            decode(userInfo)
        } else {
            val parsedUser = URI("ss://${authority}")
            decode(parsedUser.rawUserInfo.orEmpty())
        }
        // The most common share format (SIP002) stores "method:password" as base64 before the "@".
        // Without this step such links were rejected as "method or password is missing".
        if (!credentials.contains(':') && userInfo.isNotBlank()) {
            decodeBase64(userInfo)?.takeIf { it.contains(':') }?.let { credentials = it }
        }
        val method = credentials.substringBefore(':')
        val password = credentials.substringAfter(':', "")
        val parsedEndpoint = URI("ss://${endpoint}")
        require(method.isNotBlank() && password.isNotBlank()) {
            "Shadowsocks method or password is missing"
        }
        require(!parsedEndpoint.host.isNullOrBlank() &&
            parsedEndpoint.host.none { it.isWhitespace() } &&
            parsedEndpoint.port in 1..65535) {
            "Shadowsocks server or port is invalid"
        }
        return JSONObject()
            .put("type", "shadowsocks")
            .put("tag", "proxy")
            .put("server", parsedEndpoint.host)
            .put("server_port", parsedEndpoint.port)
            .put("method", method)
            .put("password", password)
    }

    /** Standard or URL-safe base64, with or without padding. Null if it is not base64. */
    private fun decodeBase64(value: String): String? {
        val clean = value.trim()
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        for (flags in intArrayOf(Base64.DEFAULT, Base64.URL_SAFE)) {
            val text = runCatching { String(Base64.decode(padded, flags), StandardCharsets.UTF_8) }.getOrNull()
            if (text != null) return text
        }
        return null
    }

    private fun tlsObject(query: Map<String, String>, reality: Boolean): JSONObject {
        val tls = JSONObject().put("enabled", true)
        query["sni"]?.takeIf { it.isNotBlank() }?.let { tls.put("server_name", it) }
        query["fp"]?.takeIf { it.isNotBlank() }?.let {
            tls.put("utls", JSONObject().put("enabled", true).put("fingerprint", it))
        }
        if (reality) {
            val publicKey = query["pbk"] ?: query["publicKey"]
            val shortId = query["sid"] ?: query["shortId"]
            require(!publicKey.isNullOrBlank()) { "Reality public key is missing" }
            tls.put("reality", JSONObject().put("enabled", true).put("public_key", publicKey)
                .put("short_id", shortId.orEmpty()))
        }
        return tls
    }

    private fun transportObject(query: Map<String, String>): JSONObject? {
        val type = (query["type"] ?: query["network"]).orEmpty().ifBlank { "tcp" }.lowercase()
        require(type in setOf("tcp", "ws", "grpc", "httpupgrade")) {
            "Unsupported transport: $type"
        }
        return when (type) {
            "ws" -> {
                val transport = JSONObject().put("type", "ws")
                query["path"]?.takeIf { it.isNotBlank() }?.let { transport.put("path", it) }
                query["host"]?.takeIf { it.isNotBlank() }?.let {
                    transport.put("headers", JSONObject().put("Host", it))
                }
                transport
            }
            "grpc" -> JSONObject().put("type", "grpc")
                .put("service_name", query["serviceName"] ?: query["service_name"] ?: "")
            "httpupgrade" -> JSONObject().put("type", "httpupgrade")
                .put("path", query["path"] ?: "/")
            else -> null
        }
    }

    private fun queryMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split('&').mapNotNull { item ->
            val key = item.substringBefore('=')
            if (key.isBlank()) null else key to decode(item.substringAfter('=', ""))
        }.toMap()
    }

    // URLDecoder follows HTML form rules and converts '+' to a space. Share URIs
    // use URI percent-encoding, where '+' is a literal plus unless encoded as %2B.
    private fun decode(value: String): String =
        URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
}
