package com.alitamim.alivpn.core

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object ConfigRepository {
    /** Config list produced by the GitHub Actions aggregator in the mlmvpn_android-ali repo. */
    val SOURCES = listOf(
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub_plain.txt",
        "https://raw.githubusercontent.com/alitamim635-bit/mlmvpn_android-ali/master/configs/sub.txt"
    )

    suspend fun fetch(): List<VlessServer> = withContext(Dispatchers.IO) {
        val result = LinkedHashMap<String, VlessServer>()
        for (url in SOURCES) {
            val text = try { download(url) } catch (e: Exception) { null } ?: continue
            decode(text).lineSequence()
                .mapNotNull { VlessParser.parse(it) }
                .forEach { result.putIfAbsent(it.key, it) }
            if (result.isNotEmpty()) break
        }
        result.values.toList()
    }

    private fun download(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        return try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }

    private fun decode(text: String): String {
        if (text.contains("vless://")) return text
        return try {
            String(Base64.decode(text.trim(), Base64.DEFAULT))
        } catch (e: Exception) {
            text
        }
    }
}
