package com.alitamim.alivpn.core

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Public subscription lists of free servers that are labelled as US exits. */
object UsSubscriptions {
    private val SOURCES = listOf(
        "https://raw.githubusercontent.com/AmirVoid12/Free-Configs/main/countries/IPv4/US.txt",
        "https://raw.githubusercontent.com/Au1rxx/free-vpn-subscriptions/main/output/by-country/v2ray-base64-US.txt"
    )

    suspend fun fetch(): List<VlessServer> = withContext(Dispatchers.IO) {
        SOURCES.flatMap { url -> runCatching { parse(download(url)) }.getOrDefault(emptyList()) }
            .distinctBy { it.key }
    }

    private fun parse(text: String): List<VlessServer> {
        val plain = if (text.contains("://")) {
            text
        } else {
            String(Base64.decode(text.trim(), Base64.DEFAULT), Charsets.UTF_8)
        }
        return plain.lineSequence()
            .mapNotNull { VlessParser.parse(it) }
            .filter { supported(it) }
            .toList()
    }

    /** Only what XrayConfigBuilder can build. */
    private fun supported(s: VlessServer): Boolean {
        if (s.proto == "ss") return true
        val p = s.params
        val network = p["type"] ?: "tcp"
        if (network !in setOf("tcp", "ws", "grpc")) return false
        if (network == "tcp" && p["headerType"] == "http") return false
        return s.proto != "vless" || (p["encryption"] ?: "none") == "none"
    }

    private fun download(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        return try {
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
