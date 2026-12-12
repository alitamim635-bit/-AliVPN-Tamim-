package com.alitamim.alivpn.core

import android.content.Context
import org.json.JSONArray

/** Small persistent store: manual configs, extra channels, subscription URLs and servers that worked before. */
object ConfigStore {
    const val MANUAL = "manual"
    const val CHANNELS = "channels"
    const val SUBS = "subs"
    const val GOOD = "good"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("alivpn_configs", Context.MODE_PRIVATE)

    fun get(ctx: Context, key: String): List<String> {
        val s = prefs(ctx).getString(key, null) ?: return emptyList()
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { a.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun set(ctx: Context, key: String, list: List<String>) {
        val a = JSONArray()
        list.forEach { a.put(it) }
        prefs(ctx).edit().putString(key, a.toString()).apply()
    }

    /** Adds [value] at the front (no duplicates) and keeps at most [max] entries. */
    fun add(ctx: Context, key: String, value: String, max: Int = 200) {
        val list = ArrayList<String>()
        list.add(value)
        get(ctx, key).forEach { if (it != value) list.add(it) }
        set(ctx, key, list.take(max))
    }
}
