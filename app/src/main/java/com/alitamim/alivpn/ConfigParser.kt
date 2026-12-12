package com.alitamim.alivpn

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URLDecoder

data class ServerEntry(
    val link: String,
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val outbound: JSONObject,
)

/** Turns vless:// vmess:// ss:// trojan:// links into Xray outbound JSON. */
object ConfigParser {
    private val startRegex = Regex("(?<![A-Za-z])(vless|vmess|trojan|ss)://")

    fun extractLinks(text: String): List<String> {
        val starts = startRegex.findAll(text).map { it.range.first }.toList()
        val out = LinkedHashSet<String>()
        for (i in starts.indices) {
            val end = if (i + 1 < starts.size) starts[i + 1] else text.length
            val chunk = text.substring(starts[i], end)
            val token = chunk.trim().split(Regex("\\s+"))[0]
            if (token.length > 12) out.add(token)
        }
        return out.toList()
    }

    fun parse(link: String): ServerEntry? {
        return try {
            when {
                link.startsWith("vless://") -> parseUri(link, "vless")
                link.startsWith("trojan://") -> parseUri(link, "trojan")
                link.startsWith("vmess://") -> parseVmess(link)
                link.startsWith("ss://") -> parseSs(link)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    // ---------- helpers ----------

    private fun dec(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (e: Exception) {
        s
    }

    private fun b64(s: String): String? = try {
        var t = s.trim().replace('-', '+').replace('_', '/')
        while (t.length % 4 != 0) t += "="
        String(Base64.decode(t, Base64.DEFAULT), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }

    private fun parseQuery(q: String): Map<String, String> {
        val m = HashMap<String, String>()
        for (kv in q.split('&')) {
            if (kv.isEmpty()) continue
            val i = kv.indexOf('=')
            if (i < 0) m[kv] = "" else m[kv.substring(0, i)] = dec(kv.substring(i + 1))
        }
        return m
    }

    private fun hostPort(hp: String): Pair<String, Int> {
        if (hp.startsWith("[")) {
            val e = hp.indexOf(']')
            return Pair(hp.substring(1, e), hp.substring(e + 2).toInt())
        }
        val c = hp.lastIndexOf(':')
        return Pair(hp.substring(0, c), hp.substring(c + 1).toInt())
    }

    private fun display(name: String, host: String): String {
        val n = name.trim().ifBlank { host }
        return if (n.length > 36) n.take(36) + "…" else n
    }

    private class Parts(
        val userInfo: String,
        val host: String,
        val port: Int,
        val query: Map<String, String>,
        val name: String,
    )

    private fun splitLink(link: String): Parts {
        var rest = link.substring(link.indexOf("://") + 3)
        var name = ""
        val h = rest.indexOf('#')
        if (h >= 0) {
            name = dec(rest.substring(h + 1))
            rest = rest.substring(0, h)
        }
        var query: Map<String, String> = emptyMap()
        val q = rest.indexOf('?')
        if (q >= 0) {
            query = parseQuery(rest.substring(q + 1))
            rest = rest.substring(0, q)
        }
        rest = rest.trimEnd('/')
        val at = rest.lastIndexOf('@')
        val userInfo = if (at >= 0) rest.substring(0, at) else ""
        val hp = if (at >= 0) rest.substring(at + 1) else rest
        val (host, port) = hostPort(hp)
        return Parts(userInfo, host, port, query, name)
    }

    // ---------- transport / security ----------

    private fun stream(net0: String, sec: String, p: Map<String, String>, addr: String): JSONObject? {
        val net = when (net0.lowercase()) {
            "", "tcp", "raw" -> "tcp"
            "ws" -> "ws"
            "grpc", "gun" -> "grpc"
            "xhttp", "splithttp" -> "xhttp"
            "httpupgrade" -> "httpupgrade"
            else -> return null
        }
        val s = JSONObject().put("network", net)

        val hostParam = p["host"].orEmpty().trim()
        val host: String? =
            if (hostParam.isNotEmpty() && !hostParam.startsWith("/") && !hostParam.startsWith("@"))
                hostParam.substringBefore(',')
            else null
        val sni = p["sni"].orEmpty().ifBlank { host ?: addr }
        val path = p["path"].orEmpty()

        when (sec) {
            "tls" -> {
                s.put("security", "tls")
                val t = JSONObject().put("serverName", sni)
                val fp = p["fp"].orEmpty()
                if (fp.isNotBlank()) t.put("fingerprint", fp)
                val alpn = p["alpn"].orEmpty()
                if (alpn.isNotBlank()) t.put("alpn", JSONArray(alpn.split(',')))
                if (p["allowInsecure"] == "1" || p["insecure"] == "1") t.put("allowInsecure", true)
                s.put("tlsSettings", t)
            }
            "reality" -> {
                s.put("security", "reality")
                val r = JSONObject()
                    .put("serverName", sni)
                    .put("fingerprint", p["fp"].orEmpty().ifBlank { "chrome" })
                    .put("publicKey", p["pbk"].orEmpty())
                    .put("shortId", p["sid"].orEmpty())
                    .put("spiderX", p["spx"].orEmpty())
                s.put("realitySettings", r)
            }
            else -> s.put("security", "none")
        }

        when (net) {
            "tcp" -> {
                if (p["headerType"] == "http") {
                    val headers = JSONObject()
                        .put("Host", JSONArray().put(host ?: addr))
                        .put("User-Agent", JSONArray().put("Mozilla/5.0"))
                        .put("Accept-Encoding", JSONArray().put("gzip, deflate"))
                        .put("Connection", JSONArray().put("keep-alive"))
                    val req = JSONObject()
                        .put("version", "1.1")
                        .put("method", "GET")
                        .put("path", JSONArray().put(path.ifBlank { "/" }))
                        .put("headers", headers)
                    val header = JSONObject().put("type", "http").put("request", req)
                    s.put("tcpSettings", JSONObject().put("header", header))
                }
            }
            "ws" -> {
                val h = host ?: sni
                s.put(
                    "wsSettings",
                    JSONObject()
                        .put("path", path.ifBlank { "/" })
                        .put("host", h)
                        .put("headers", JSONObject().put("Host", h))
                )
            }
            "grpc" -> {
                val g = JSONObject()
                    .put("serviceName", p["serviceName"].orEmpty())
                    .put("multiMode", p["mode"] == "multi")
                val auth = p["authority"].orEmpty()
                if (auth.isNotBlank()) g.put("authority", auth)
                s.put("grpcSettings", g)
            }
            "xhttp" -> {
                val x = JSONObject()
                    .put("path", path.ifBlank { "/" })
                    .put("host", host ?: sni)
                val mode = p["mode"].orEmpty()
                if (mode.isNotBlank()) x.put("mode", mode)
                val extra = p["extra"].orEmpty()
                if (extra.isNotBlank()) {
                    try {
                        val e = JSONObject(extra)
                        e.remove("mode")
                        x.put("extra", e)
                    } catch (ex: Exception) {
                        // ignore broken extra
                    }
                }
                s.put("xhttpSettings", x)
            }
            "httpupgrade" -> {
                s.put(
                    "httpupgradeSettings",
                    JSONObject().put("path", path.ifBlank { "/" }).put("host", host ?: sni)
                )
            }
        }
        return s
    }

    // ---------- protocols ----------

    private fun parseUri(link: String, proto: String): ServerEntry? {
        val sp = splitLink(link)
        val p = sp.query
        val sec = p["security"].orEmpty().ifBlank { if (proto == "trojan") "tls" else "none" }
        val st = stream(p["type"].orEmpty(), sec, p, sp.host) ?: return null
        val ob = JSONObject().put("tag", "proxy").put("protocol", proto)
        if (proto == "vless") {
            val user = JSONObject()
                .put("id", sp.userInfo)
                .put("encryption", p["encryption"].orEmpty().ifBlank { "none" })
                .put("level", 8)
            val flow = p["flow"].orEmpty()
            if (flow.isNotBlank()) user.put("flow", flow)
            val vnext = JSONObject()
                .put("address", sp.host)
                .put("port", sp.port)
                .put("users", JSONArray().put(user))
            ob.put("settings", JSONObject().put("vnext", JSONArray().put(vnext)))
        } else {
            val server = JSONObject()
                .put("address", sp.host)
                .put("port", sp.port)
                .put("password", dec(sp.userInfo))
                .put("level", 8)
            ob.put("settings", JSONObject().put("servers", JSONArray().put(server)))
        }
        ob.put("streamSettings", st)
        return ServerEntry(link, display(sp.name, sp.host), proto, sp.host, sp.port, ob)
    }

    private fun parseVmess(link: String): ServerEntry? {
        val raw = b64(link.removePrefix("vmess://").substringBefore('#')) ?: return null
        val j = JSONObject(raw)
        val host = j.optString("add")
        val port = j.optString("port").toInt()
        val p = HashMap<String, String>()
        p["sni"] = j.optString("sni")
        p["host"] = j.optString("host")
        p["path"] = j.optString("path")
        p["fp"] = j.optString("fp")
        p["alpn"] = j.optString("alpn")
        p["headerType"] = j.optString("type")
        p["serviceName"] = j.optString("path")
        val sec = if (j.optString("tls") == "tls") "tls" else "none"
        val st = stream(j.optString("net"), sec, p, host) ?: return null
        val user = JSONObject()
            .put("id", j.optString("id"))
            .put("alterId", j.optString("aid").toIntOrNull() ?: 0)
            .put("security", j.optString("scy").ifBlank { "auto" })
            .put("level", 8)
        val vnext = JSONObject()
            .put("address", host)
            .put("port", port)
            .put("users", JSONArray().put(user))
        val ob = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vmess")
            .put("settings", JSONObject().put("vnext", JSONArray().put(vnext)))
            .put("streamSettings", st)
        return ServerEntry(link, display(j.optString("ps"), host), "vmess", host, port, ob)
    }

    private fun parseSs(link: String): ServerEntry? {
        var rest = link.removePrefix("ss://")
        var name = ""
        val h = rest.indexOf('#')
        if (h >= 0) {
            name = dec(rest.substring(h + 1))
            rest = rest.substring(0, h)
        }
        val q = rest.indexOf('?')
        if (q >= 0) {
            if (rest.substring(q + 1).contains("plugin")) return null
            rest = rest.substring(0, q)
        }
        rest = rest.trimEnd('/')
        val cred: String
        val hp: String
        val at = rest.lastIndexOf('@')
        if (at >= 0) {
            val u = rest.substring(0, at)
            val decoded = b64(u)
            cred = if (decoded != null && decoded.contains(':')) decoded else dec(u)
            hp = rest.substring(at + 1)
        } else {
            val d = b64(rest) ?: return null
            val a = d.lastIndexOf('@')
            if (a < 0) return null
            cred = d.substring(0, a)
            hp = d.substring(a + 1)
        }
        val c = cred.indexOf(':')
        if (c < 0) return null
        val method = cred.substring(0, c)
        val password = cred.substring(c + 1)
        val (host, port) = hostPort(hp)
        val server = JSONObject()
            .put("address", host)
            .put("port", port)
            .put("method", method)
            .put("password", password)
            .put("level", 8)
        val ob = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "shadowsocks")
            .put("settings", JSONObject().put("servers", JSONArray().put(server)))
        return ServerEntry(link, display(name, host), "ss", host, port, ob)
    }
}

/** Builds complete Xray JSON configs from a single outbound. */
object ConfigBuilder {
    private fun isIp(h: String): Boolean = h.contains(':') || h.matches(Regex("^[0-9.]+$"))

    /** Copy of the outbound where a domain address is replaced by an IP (Go resolver is unreliable on Android). */
    fun resolved(outbound: JSONObject): JSONObject {
        val copy = JSONObject(outbound.toString())
        val st = copy.optJSONObject("settings") ?: return copy
        val arr = st.optJSONArray("vnext") ?: st.optJSONArray("servers") ?: return copy
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val h = o.optString("address")
            if (h.isNotBlank() && !isIp(h)) {
                try {
                    val all = InetAddress.getAllByName(h)
                    val pick = all.firstOrNull { it is Inet4Address } ?: all.first()
                    o.put("address", pick.hostAddress)
                } catch (e: Exception) {
                    // keep the hostname
                }
            }
        }
        return copy
    }

    fun testConfig(outbound: JSONObject): String =
        JSONObject()
            .put("log", JSONObject().put("loglevel", "none"))
            .put("outbounds", JSONArray().put(outbound))
            .toString()

    fun runConfig(outbound: JSONObject): String {
        val sniffing = JSONObject()
            .put("enabled", true)
            .put("destOverride", JSONArray().put("http").put("tls").put("quic"))
        val tun = JSONObject()
            .put("tag", "tun")
            .put("protocol", "tun")
            .put("settings", JSONObject().put("name", "xray0").put("MTU", 1500).put("userLevel", 8))
            .put("sniffing", sniffing)
        val direct = JSONObject().put("tag", "direct").put("protocol", "freedom")
        val block = JSONObject().put("tag", "block").put("protocol", "blackhole")
        val lan = JSONArray()
            .put("10.0.0.0/8")
            .put("172.16.0.0/12")
            .put("192.168.0.0/16")
            .put("127.0.0.0/8")
            .put("169.254.0.0/16")
        val rule = JSONObject().put("type", "field").put("ip", lan).put("outboundTag", "direct")
        val level = JSONObject()
            .put("handshake", 4)
            .put("connIdle", 300)
            .put("uplinkOnly", 1)
            .put("downlinkOnly", 1)
        val policy = JSONObject()
            .put("levels", JSONObject().put("8", level))
            .put("system", JSONObject().put("statsOutboundUplink", true).put("statsOutboundDownlink", true))
        return JSONObject()
            .put("stats", JSONObject())
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("policy", policy)
            .put("inbounds", JSONArray().put(tun))
            .put("outbounds", JSONArray().put(outbound).put(direct).put(block))
            .put("routing", JSONObject().put("domainStrategy", "AsIs").put("rules", JSONArray().put(rule)))
            .toString()
    }
}
