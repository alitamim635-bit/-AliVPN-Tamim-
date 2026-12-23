package com.alitamim.alivpn.core

import org.json.JSONArray
import org.json.JSONObject

/** Builds an Xray-core JSON config (SOCKS inbound on 127.0.0.1:10808 -> vless / vmess / trojan / shadowsocks / socks / http outbound). */
object XrayConfigBuilder {
    const val SOCKS_PORT = 10808

    fun build(s: VlessServer): String {
        val outbound = when (s.proto) {
            "ss" -> shadowsocks(s)
            "trojan" -> trojan(s)
            "vmess" -> vmess(s)
            "socks", "http" -> plainProxy(s)
            else -> vless(s)
        }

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

        // Splits the TLS hello into small pieces. Many Iranian networks block by reading the
        // server name in the first packet, and this gets past that. Used only by TLS outbounds.
        val fragment = JSONObject()
            .put("tag", "fragment")
            .put("protocol", "freedom")
            .put(
                "settings", JSONObject().put(
                    "fragment", JSONObject()
                        .put("packets", "tlshello")
                        .put("length", "100-200")
                        .put("interval", "10-20")
                )
            )

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("inbounds", JSONArray().put(inbound))
            .put(
                "outbounds", JSONArray()
                    .put(outbound)
                    .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
                    .put(fragment)
            )
            .apply { if (s.proto == "socks" || s.proto == "http") dnsOverTcp(this) }
            .toString()
    }

    private fun plainProxy(s: VlessServer): JSONObject {
        val server = JSONObject().put("address", s.host).put("port", s.port)
        val user = s.params["user"].orEmpty()
        if (user.isNotEmpty()) {
            server.put("users", JSONArray().put(JSONObject().put("user", user).put("pass", s.uuid)))
        }
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", s.proto)
            .put("settings", JSONObject().put("servers", JSONArray().put(server)))
    }

    /** Many SOCKS/HTTP proxies carry no UDP, so DNS is asked over TCP through the proxy. */
    private fun dnsOverTcp(config: JSONObject) {
        config.put("dns", JSONObject().put("servers", JSONArray().put("tcp://1.1.1.1")))
        config.getJSONArray("outbounds").put(JSONObject().put("tag", "dns-out").put("protocol", "dns"))
        val rule = JSONObject().put("type", "field").put("port", "53").put("outboundTag", "dns-out")
        config.put("routing", JSONObject().put("rules", JSONArray().put(rule)))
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

    private fun vmess(s: VlessServer): JSONObject {
        val p = s.params
        val user = JSONObject()
            .put("id", s.uuid)
            .put("alterId", p["aid"]?.toIntOrNull() ?: 0)
            .put("security", p["scy"] ?: "auto")
        val vnext = JSONObject()
            .put("address", s.host)
            .put("port", s.port)
            .put("users", JSONArray().put(user))
        return JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vmess")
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
            "tls" -> {
                stream.put(
                    "tlsSettings", JSONObject()
                        .put("serverName", sni)
                        .put("fingerprint", p["fp"] ?: "chrome")
                        .apply {
                            p["alpn"]?.let { a -> put("alpn", JSONArray(a.split(","))) }
                        }
                )
                // Send the TLS hello in fragments (see the "fragment" outbound in build()).
                stream.put("sockopt", JSONObject().put("dialerProxy", "fragment"))
            }
            "reality" -> stream.put(
                "realitySettings", JSONObject()
                    .put("serverName", sni)
                    .put("fingerprint", p["fp"] ?: "chrome")
                    .put("publicKey", p["pbk"] ?: "")
                    .put("shortId", p["sid"] ?: "")
                    .put("spiderX", p["spx"] ?: "")
            )
        }

        val path = p["path"] ?: "/"
        val hostHeader = p["host"] ?: s.host
        if (network == "tcp" && p["headerType"] == "http") {
            val request = JSONObject()
                .put("path", JSONArray().put(path))
                .put("headers", JSONObject().put("Host", JSONArray().put(hostHeader)))
            stream.put(
                "tcpSettings", JSONObject()
                    .put("header", JSONObject().put("type", "http").put("request", request))
            )
        }

        when (network) {
            "httpupgrade" -> stream.put(
                "httpupgradeSettings", JSONObject().put("path", path).put("host", hostHeader)
            )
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
