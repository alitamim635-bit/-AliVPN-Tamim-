package com.alitamim.alivpn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object VpnGateRepository {
    private const val API = "https://www.vpngate.net/api/iphone/"

    suspend fun refresh(): List<VpnGateServer> = withContext(Dispatchers.IO) {
        val connection = (URL(API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 25_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "AliVPN/0.5")
        }
        try {
            check(connection.responseCode in 200..299) {
                "دریافت فهرست VPN Gate ناموفق بود: HTTP ${connection.responseCode}"
            }
            val csv = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parse(csv)
                .filter { it.ip.isNotBlank() && it.pingMs >= 0 && it.speedBps > 0 }
                .distinctBy { it.ip }
                .sortedWith(compareBy<VpnGateServer> { it.pingMs }.thenByDescending { it.speedBps })
                .take(40)
                .also { check(it.isNotEmpty()) { "در فهرست VPN Gate سرور قابل استفاده‌ای پیدا نشد" } }
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(csv: String): List<VpnGateServer> {
        val result = mutableListOf<VpnGateServer>()
        csv.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("*")) return@forEach
            val cols = line.split(',')
            if (cols.size < 15) return@forEach
            val ip = cols[1].trim()
            if (ip.isBlank()) return@forEach
            val ping = cols[3].trim().toIntOrNull() ?: return@forEach
            val speed = cols[4].trim().toLongOrNull() ?: 0L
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
}
