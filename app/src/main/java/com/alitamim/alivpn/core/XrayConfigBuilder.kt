package com.alitamim.alivpn.core

import org.json.JSONArray
import org.json.JSONObject

/** Builds an Xray-core JSON config (SOCKS inbound on 127.0.0.1:10808 -> vless / vmess / trojan / shadowsocks outbound). */
object XrayConfigBuilder {
    const val SOCKS_PORT = 10808

    fun build(s: VlessServer): String {
        val outbound = when (s.proto) {
            "ss" -> shadowsocks(s)
            "trojan" -> trojan(s)
            "vmess" -> vmess(s)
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

    private fun vmess(s: VlessServer): JSONObject {
        val p = s.params
        val user = JSONObject()
            .put("id", s.uuid)
            .put("alterId", p["aid"]?.toIntOrNull() ?: 0)
            .put("security", p["scy"]?.takeIf { it.isNotEmpty() } ?: "auto")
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
        val sni = p["sni"]?.takeIf { it.isNotEmpty() } ?: p["host"]?.takeIf { it.isNotEmpty() } ?: s.host

        when (security) {
            "tls" -> {
                val tls = JSONObject()
                    .put("serverName", sni)
                    .put("fingerprint", p["fp"]?.takeIf { it.isNotEmpty() } ?: "chrome")
                    .put("allowInsecure", p["allowInsecure"] == "1" || p["allowInsecure"] == "true")
                val alpn = p["alpn"]
                if (!alpn.isNullOrEmpty()) {
                    val arr = JSONArray()
                    alpn.split(",").forEach { a -> if (a.isNotBlank()) arr.put(a.trim()) }
                    tls.put("alpn", arr)
                }
                stream.put("tlsSettings", tls)
            }
            "reality" -> stream.put(
                "realitySettings", JSONObject()
                    .put("serverName", sni)
                    .put("fingerprint", p["fp"]?.takeIf { it.isNotEmpty() } ?: "chrome")
                    .put("publicKey", p["pbk"] ?: "")
                    .put("shortId", p["sid"] ?: "")
                    .put("spiderX", p["spx"] ?: "")
            )
        }

        when (network) {
            "tcp" -> if (p["headerType"] == "http") {
                val paths = JSONArray()
                (p["path"]?.takeIf { it.isNotEmpty() } ?: "/").split(",").forEach { paths.put(it) }
                val hostHeader = p["host"]?.takeIf { it.isNotEmpty() } ?: s.host
                val request = JSONObject()
                    .put("path", paths)
                    .put("headers", JSONObject().put("Host", JSONArray().put(hostHeader)))
                stream.put(
                    "tcpSettings",
                    JSONObject().put(
                        "header", JSONObject().put("type", "http").put("request", request)
                    )
                )
            }
            "ws" -> stream.put(
                "wsSettings", JSONObject()
                    .put("path", p["path"]?.takeIf { it.isNotEmpty() } ?: "/")
                    .put("headers", JSONObject().put("Host", p["host"]?.takeIf { it.isNotEmpty() } ?: s.host))
            )
            "grpc" -> stream.put(
                "grpcSettings", JSONObject()
                    .put("serviceName", p["serviceName"] ?: "")
                    .put("multiMode", p["mode"] == "multi")
            )
            "xhttp" -> {
                val x = JSONObject()
                    .put("path", p["path"]?.takeIf { it.isNotEmpty() } ?: "/")
                    .put("mode", p["mode"]?.takeIf { it.isNotEmpty() } ?: "auto")
                p["host"]?.takeIf { it.isNotEmpty() }?.let { x.put("host", it) }
                p["extra"]?.takeIf { it.isNotEmpty() }?.let { e ->
                    try { x.put("extra", JSONObject(e)) } catch (_: Exception) { }
                }
                stream.put("xhttpSettings", x)
            }
        }
        return stream
    }
}
