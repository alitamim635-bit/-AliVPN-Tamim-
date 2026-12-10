package com.alitamim.alivpn.core

import org.json.JSONArray
import org.json.JSONObject

/** Builds an Xray-core JSON config (SOCKS inbound on 127.0.0.1:10808 -> VLESS outbound). */
object XrayConfigBuilder {
    const val SOCKS_PORT = 10808

    fun build(s: VlessServer): String {
        val p = s.params
        val network = p["type"] ?: "tcp"
        val security = p["security"] ?: "none"

        val user = JSONObject()
            .put("id", s.uuid)
            .put("encryption", p["encryption"] ?: "none")
        p["flow"]?.takeIf { it.isNotEmpty() }?.let { user.put("flow", it) }

        val vnext = JSONObject()
            .put("address", s.host)
            .put("port", s.port)
            .put("users", JSONArray().put(user))

        val stream = JSONObject().put("network", network).put("security", security)
        val sni = p["sni"] ?: p["host"] ?: s.host

        when (security) {
            "tls" -> stream.put(
                "tlsSettings", JSONObject()
                    .put("serverName", sni)
                    .put("fingerprint", p["fp"] ?: "chrome")
                    .put("allowInsecure", p["allowInsecure"] == "1")
                    .apply {
                        p["alpn"]?.let { a -> put("alpn", JSONArray(a.split(","))) }
                    }
            )
            "reality" -> stream.put(
                "realitySettings", JSONObject()
                    .put("serverName", sni)
                    .put("fingerprint", p["fp"] ?: "chrome")
                    .put("publicKey", p["pbk"] ?: "")
                    .put("shortId", p["sid"] ?: "")
                    .put("spiderX", p["spx"] ?: "")
            )
        }

        when (network) {
            "ws" -> stream.put(
                "wsSettings", JSONObject()
                    .put("path", p["path"] ?: "/")
                    .put("headers", JSONObject().put("Host", p["host"] ?: s.host))
            )
            "grpc" -> stream.put(
                "grpcSettings", JSONObject().put("serviceName", p["serviceName"] ?: "")
            )
        }

        val outbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vless")
            .put("settings", JSONObject().put("vnext", JSONArray().put(vnext)))
            .put("streamSettings", stream)

        val inbound = JSONObject()
            .put("tag", "socks-in")
            .put("port", SOCKS_PORT)
            .put("listen", "127.0.0.1")
            .put("protocol", "socks")
            .put("settings", JSONObject().put("udp", true))
            .put(
                "sniffing", JSONObject()
                    .put("enabled", true)
                    .put("destOverride", JSONArray().put("http").put("tls"))
            )

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("inbounds", JSONArray().put(inbound))
            .put(
                "outbounds", JSONArray()
                    .put(outbound)
                    .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
            )
            .toString()
    }
}
