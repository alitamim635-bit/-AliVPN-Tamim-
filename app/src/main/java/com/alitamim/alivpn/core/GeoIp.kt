package com.alitamim.alivpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/**
 * Country of each server, looked up with the free ip-api.com batch service (no key needed).
 * A failed lookup just returns less information; it never breaks a connection.
 */
object GeoIp {
    /** Maps each host to its two-letter country code (for example "US"). Hosts that failed are missing. */
    suspend fun countries(hosts: List<String>): Map<String, String> = withContext(Dispatchers.IO) {
        val result = HashMap<String, String>()
        for (chunk in hosts.distinct().chunked(100)) {
            runCatching {
                val c = URL("http://ip-api.com/batch?fields=countryCode").openConnection() as HttpURLConnection
                try {
                    c.requestMethod = "POST"
                    c.connectTimeout = 6_000
                    c.readTimeout = 8_000
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    val body = JSONArray().also { a -> chunk.forEach { a.put(it) } }.toString()
                    c.outputStream.use { it.write(body.toByteArray()) }
                    val answer = JSONArray(c.inputStream.bufferedReader().readText())
                    // The answer comes in the same order as the question.
                    for (i in 0 until minOf(answer.length(), chunk.size)) {
                        val code = answer.getJSONObject(i).optString("countryCode")
                        if (code.isNotEmpty()) result[chunk[i]] = code
                    }
                } finally {
                    c.disconnect()
                }
            }
        }
        result
    }
}
