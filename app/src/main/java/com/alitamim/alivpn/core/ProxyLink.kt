package com.alitamim.alivpn.core

import org.json.JSONArray
import org.json.JSONObject

/** A SOCKS5 or HTTP proxy typed in by the user; the whole phone is routed through it. */
object ProxyLink {
    fun handles(s: VlessServer): Boolean = s.proto == "socks" || s.proto == "httpproxy"

    /** socks://[user:pass@]host:port or httpproxy://[user:pass@]host:port */
    fun parse(link: String): VlessServer? {
        val proto = link.substringBefore("://").lowercase()
        if (proto != "socks" && proto != "httpproxy") return null
        val body = link.substringAfter("://").substringBefore('#').trimEnd('/')
        val user = body.substringBeforeLast('@', "")
        val address = body.substringAfterLast('@')
        val host = address.substringBeforeLast(':', "").trim('[', ']')
        val port = address.substringAfterLast(':').toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return VlessServer(user, host, port, "", emptyMap(), link, proto)
    }

    fun build(s: VlessServer): String {
        // Reuse the normal inbound and log settings, then swap the outbound.
        val placeholder = VlessServer("x", s.host, s.port, "", mapOf("method" to "aes-256-gcm"), "", "ss")
        val config = JSONObject(XrayConfigBuilder.build(placeholder))

        val server = JSONObject().put("address", s.host).put("port", s.port)
        if (s.uuid.contains(':')) {
            val account = JSONObject()
                .put("user", s.uuid.substringBefore(':'))
                .put("pass", s.uuid.substringAfter(':'))
            server.put("users", JSONArray().put(account))
        }
        val outbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", if (s.proto == "socks") "socks" else "http")
            .put("settings", JSONObject().put("servers", JSONArray().put(server)))

        config.put(
            "outbounds", JSONArray()
                .put(outbound)
                .put(JSONObject().put("tag", "dns-out").put("protocol", "dns"))
        )
        // Many proxies carry no UDP, so DNS is resolved over HTTPS through the proxy.
        config.put("dns", JSONObject().put("servers", JSONArray().put("https://1.1.1.1/dns-query")))
        val rule = JSONObject()
            .put("type", "field")
            .put("inboundTag", JSONArray().put("socks-in"))
            .put("port", "53")
            .put("outboundTag", "dns-out")
        config.put("routing", JSONObject().put("rules", JSONArray().put(rule)))
        return config.toString()
    }
}
