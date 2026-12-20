package com.alitamim.alivpn.core

import android.content.Context

/** Configs the user pasted by hand. Stored as one link per line in SharedPreferences. */
object ManualConfigStore {
    private const val PREFS = "manual_configs"
    private const val KEY = "links"
    private val TOKEN = Regex("(?:vless|vmess|trojan|ss)://[^\\s]+")

    data class AddResult(
        val added: List<VlessServer>,
        val duplicates: Int,
        val invalid: Int,
        val vmess: Int
    )

    fun load(context: Context): List<VlessServer> =
        rawLinks(context).mapNotNull { VlessParser.parse(it) }

    /** Adds every valid link found in [text] (one or many, any separator). */
    fun add(context: Context, text: String): AddResult {
        val links = rawLinks(context).toMutableList()
        val keys = links.mapNotNull { VlessParser.parse(it)?.key }.toMutableSet()
        val added = ArrayList<VlessServer>()
        var dup = 0
        var invalid = 0
        var vmess = 0
        for (m in TOKEN.findAll(text)) {
            val link = m.value.trimEnd(',', ';', '"', '\'')
            if (link.startsWith("vmess://")) { vmess++; continue }
            val s = VlessParser.parse(link)
            if (s == null) { invalid++; continue }
            if (!keys.add(s.key)) { dup++; continue }
            links.add(link)
            added.add(s)
        }
        if (added.isNotEmpty()) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, links.joinToString("\n")).apply()
        }
        return AddResult(added, dup, invalid, vmess)
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    private fun rawLinks(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
}
