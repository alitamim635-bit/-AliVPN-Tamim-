package com.alitamim.alivpn.core

import org.json.JSONArray
import org.json.JSONObject

/** Builds an Xray-core JSON config (SOCKS inbound on 127.0.0.1:10808 -> vless / trojan / shadowsocks / wireguard outbound). */
object XrayConfigBuilder {
    const val SOCKS_PORT = 10808
    private const val WARP_ENDPOINT = "162.159.192.1:2408"

    fun build(s: VlessServer): String {
        val outbound = when (s.proto) {
            "ss" -> shadowsocks(s)
            "trojan" -> trojan(s)
            else -> vless(s)
        }
        return assemble(outbound)
    }

    /** Cloudflare WARP as a WireGuard outbound (with the 3 "reserved" bytes WARP requires). */
    fun buildWarp(a: WarpAccount): String {
        val addresses = JSONArray().put(a.addressV4 + "/32")
        if (a.addressV6.isNotEmpty()) addresses.put(a.addressV6 + "/128")
        val peer = JSONObject()
            .put("publicKey", a.peerPublicKey)
            .put("allowedIPs", JSONArray().put("0.0.0.0/0").put("::/0"))
            .put("endpoint", WARP_ENDPOINT)
        val settings = JSONObject()
            .put("secretKey", a.privateKey)
            .put("address", addresses)
            .put("peers", JSONArray().put(peer))
            .put("mtu", 1280)
        if (a.reserved.size == 3) settings.put("reserved", JSONArray(a.reserved))
        val outbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "wireguard")
            .put("settings", settings)
        return assemble(outbound)
    }

    private fun assemble(outbound: JSONObject): String {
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

    private fun vless(s: VlessServer): JSONObject {
        val p = s.params
        val user = JSONObject()
            .put("id", s.uuid)
            .put("encryption", p["encryption"] ?: "none")
        p["flow"]?.takeIf { it.isNotEmpty() }?.let { user.put("flow", it) }
        val vnext = JSONObject()
            .put("address", s.host)
            .put("port", s.port)
            .put("users", JSONArray().put(user))
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vless")
            .put("settings", JSONObject().put("vnext", JSONArray().put(vnext)))
            .put("streamSettings", stream(s, "none"))
    }

    private fun trojan(s: VlessServer): JSONObject {
        val server = JSONObject()
            .put("address", s.host)
            .put("port", s.port)
            .put("password", s.uuid)
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "trojan")
            .put("settings", JSONObject().put("servers", JSONArray().put(server)))
            .put("streamSettings", stream(s, "tls"))
    }

    private fun shadowsocks(s: VlessServer): JSONObject {
        val server = JSONObject()
            .put("address", s.host)
            .put("port", s.port)
            .put("method", s.params["method"] ?: "aes-256-gcm")
            .put("password", s.uuid)
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "shadowsocks")
            .put("settings", JSONObject().put("servers", JSONArray().put(server)))
    }

    private fun stream(s: VlessServer, defaultSecurity: String): JSONObject {
        val p = s.params
        val network = p["type"]?.takeIf { it.isNotEmpty() } ?: "tcp"
        val security = p["security"]?.takeIf { it.isNotEmpty() } ?: defaultSecurity
        val stream = JSONObject().put("network", network).put("security", security)
        val sni = p["sni"] ?: p["host"] ?: s.host

        when (security) {
            "tls" -> stream.put(
                "tlsSettings", JSONObject()
                    .put("serverName", sni)
                    .put("fingerprint", p["fp"] ?: "chrome")
                    .put("allowInsecure", p["allowInsecure"] == "1" || p["allowInsecure"] == "true")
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
        return stream
    }
}
