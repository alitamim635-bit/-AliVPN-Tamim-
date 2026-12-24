package com.alitamim.alivpn

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object VpnGateRepository {
    private val endpoints = listOf(
        "https://www.vpngate.net/api/iphone/",
        "https://vpngate.net/api/iphone/"
    )

    suspend fun refresh(): List<VpnGateServer> = withContext(Dispatchers.IO) {
        var lastError: Exception? = null
        for (endpoint in endpoints) {
            try {
                return@withContext download(endpoint)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException(
            "دریافت فهرست از هر دو نشانی VPN Gate ناموفق بود: ${lastError?.message ?: "خطای ناشناخته"}"
        )
    }

    private fun download(endpoint: String): List<VpnGateServer> {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 35_000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) AliVPN/0.5.6")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = connection.responseCode
            check(code in 200..299) { "HTTP $code از $endpoint" }
            val csv = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val servers = parse(csv)
                .filter { it.ip.isNotBlank() && it.pingMs >= 0 && it.speedBps > 0 }
                .distinctBy { it.ip }
                .sortedWith(
                    compareBy<VpnGateServer> { it.tcpPort == null }
                        .thenBy { it.pingMs }
                        .thenByDescending { it.speedBps }
                )
                .take(40)
            check(servers.isNotEmpty()) { "هیچ سرور معتبری در پاسخ نبود" }
            return servers
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(csv: String): List<VpnGateServer> = csv.lineSequence().mapNotNull { raw ->
        val line = raw.trim().removePrefix("\uFEFF")
        if (line.isEmpty() || line.startsWith("#") || line.startsWith("*")) return@mapNotNull null
        val cols = splitCsv(line)
        if (cols.size < 7) return@mapNotNull null
        val ping = cols[3].trim().toIntOrNull() ?: return@mapNotNull null
        val speed = cols[4].trim().toLongOrNull() ?: return@mapNotNull null
        VpnGateServer(
            hostName = cols[0].trim(),
            ip = cols[1].trim(),
            pingMs = ping,
            speedBps = speed,
            country = cols[5].trim(),
            countryCode = cols[6].trim(),
            tcpPort = cols.getOrNull(14)?.let { tcpPort(it) }
        )
    }.toList()

    /** The last CSV column is a base64 OpenVPN profile; its TCP port is served by the same SoftEther server. */
    private fun tcpPort(encoded: String): Int? = runCatching {
        val lines = String(Base64.decode(encoded.trim(), Base64.DEFAULT)).lines().map { it.trim() }
        if (lines.none { it.startsWith("proto tcp") }) null
        else lines.firstOrNull { it.startsWith("remote ") }
            ?.split(Regex("\\s+"))?.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..65535 }
    }.getOrNull()

    private fun splitCsv(line: String): List<String> {
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        for (ch in line) {
            when {
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> {
                    fields += field.toString()
                    field.setLength(0)
                }
                else -> field.append(ch)
            }
        }
        fields += field.toString()
        return fields
    }
}
