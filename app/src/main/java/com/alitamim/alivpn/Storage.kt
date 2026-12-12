package com.alitamim.alivpn

import android.content.Context
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/** Keeps the imported config links in app-private storage (never in the repo). */
class ServerStore(context: Context) {
    private val prefs = context.getSharedPreferences("alivpn", Context.MODE_PRIVATE)

    @Synchronized
    fun links(): List<String> {
        val raw = prefs.getString("links", null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Adds links (newest first). Returns how many were new. */
    @Synchronized
    fun add(newLinks: List<String>): Int {
        val old = links()
        val merged = LinkedHashSet<String>()
        merged.addAll(newLinks)
        merged.addAll(old)
        val added = merged.size - old.size
        val limited = merged.take(300)
        prefs.edit().putString("links", JSONArray(limited).toString()).apply()
        return if (added > 0) added else 0
    }
}

/** Reads the latest configs published on the public Telegram channels (t.me/s/<channel>). */
object ChannelFetcher {
    val channels = listOf("prrofile_purple", "V2ray_Alpha", "ConfigYab_FREE")

    fun fetchAll(): List<String> {
        val out = LinkedHashSet<String>()
        for (ch in channels) {
            try {
                val html = get("https://t.me/s/$ch")
                out.addAll(ConfigParser.extractLinks(clean(html)).reversed())
            } catch (e: Exception) {
                // channel not reachable, try the next one
            }
        }
        return out.toList()
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
        try {
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun clean(html: String): String = html
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "\n")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
}
