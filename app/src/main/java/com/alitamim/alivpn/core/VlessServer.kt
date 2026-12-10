package com.alitamim.alivpn.core

import java.net.URLDecoder

data class VlessServer(
    val uuid: String,
    val host: String,
    val port: Int,
    val name: String,
    val params: Map<String, String>,
    val raw: String
) {
    val key: String get() = "$uuid@$host:$port"
    val label: String get() = "VLESS • $host:$port"
}

object VlessParser {
    fun parse(line: String): VlessServer? {
        val raw = line.trim()
        if (!raw.startsWith("vless://")) return null
        return try {
            val body = raw.removePrefix("vless://")
            val fragIdx = body.indexOf('#')
            val name = if (fragIdx >= 0) URLDecoder.decode(body.substring(fragIdx + 1), "UTF-8") else ""
            val main = if (fragIdx >= 0) body.substring(0, fragIdx) else body
            val at = main.indexOf('@')
            if (at < 0) return null
            val uuid = main.substring(0, at)
            val rest = main.substring(at + 1)
            val qIdx = rest.indexOf('?')
            val hostPort = if (qIdx >= 0) rest.substring(0, qIdx) else rest
            val query = if (qIdx >= 0) rest.substring(qIdx + 1) else ""
            val colon = hostPort.lastIndexOf(':')
            if (colon < 0) return null
            val host = hostPort.substring(0, colon).trim('[', ']')
            val port = hostPort.substring(colon + 1).trimEnd('/').toInt()
            val params = query.split('&')
                .filter { it.contains('=') }
                .associate {
                    val parts = it.split('=', limit = 2)
                    parts[0] to URLDecoder.decode(parts[1], "UTF-8")
                }
            VlessServer(uuid, host, port, name, params, raw)
        } catch (e: Exception) {
            null
        }
    }
}
