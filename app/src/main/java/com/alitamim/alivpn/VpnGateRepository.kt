package com.alitamim.alivpn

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
                val servers = download(endpoint)
                if (servers.isNotEmpty()) return@withContext servers
                lastError = IllegalStateException("منبع $endpoint فهرست خالی برگرداند")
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
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) AliVPN/0.5.2")
            setRequestProperty("Accept", "text/csv,text/plain,*/*")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = connection.responseCode
            check(code in 200..299) { "HTTP $code از $endpoint" }
            val csv = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val servers = parse(csv)
                .filter { it.ip.isNotBlank() && it.pingMs >= 0 && it.speedBps > 0 }
                .distinctBy { it.ip }
                .sortedWith(compareBy<VpnGateServer> { it.pingMs }.thenByDescending { it.speedBps })
                .take(40)
            check(servers.isNotEmpty()) { "پاسخ دریافت شد اما هیچ سرور معتبر و دارای سرعتی در آن نبود" }
            return servers
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(csv: String): List<VpnGateServer> {
        val result = mutableListOf<VpnGateServer>()
        csv.lineSequence().forEach { raw ->
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("*")) return@forEach
            val cols = splitCsv(line)
            if (cols.size < 7) return@forEach
            val ip = cols[1].trim()
            val ping = cols[3].trim().toIntOrNull() ?: return@forEach
            val speed = cols[4].trim().toLongOrNull() ?: return@forEach
            if (ip.isBlank()) return@forEach
            result += VpnGateServer(
                hostName = cols[0].trim(),
                ip = ip,
                pingMs = ping,
                speedBps = speed,
                country = cols[5].trim(),
                countryCode = cols[6].trim()
            )
        }
        return result
    }

    private fun splitCsv(line: String): List<String> {
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> {
                    field.append('"')
                    i++
                }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> {
                    fields += field.toString()
                    field.setLength(0)
                }
                else -> field.append(ch)
            }
            i++
        }
        fields += field.toString()
        return fields
    }
}
