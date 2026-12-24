package com.alitamim.alivpn.core

import android.content.Context

/** Configs the user pasted by hand. Stored as one link per line in SharedPreferences. */
object ManualConfigStore {
    private const val PREFS = "manual_configs"
    private const val KEY = "links"
    private val TOKEN = Regex("(?i)(?:vless|vmess|trojan|ss)://.*?(?=(?:vless|vmess|trojan|ss)://|[\\s<>'\\u00A0\\uFFFC]|$)")

    data class AddResult(
        val added: List<VlessServer>,
        val duplicates: Int,
        val invalid: Int,
        val vmess: Int
    )

    fun load(context: Context): List<VlessServer> =
        rawLinks(context).mapNotNull { VlessParser.parse(it) }

    /** Adds every supported link found in [text], including links pasted without line breaks. */
    fun add(context: Context, text: String): AddResult {
        val links = rawLinks(context).toMutableList()
        val keys = links.mapNotNull { VlessParser.parse(it)?.key }.toMutableSet()
        val added = ArrayList<VlessServer>()
        var duplicates = 0
        var invalid = 0
        var vmess = 0

        for (match in TOKEN.findAll(text)) {
            val link = match.value.trimEnd(',', ';', '"', '\'')
            val server = VlessParser.parse(link)
            if (server == null) {
                invalid++
                continue
            }
            if (!keys.add(server.key)) {
                duplicates++
                continue
            }
            links.add(link)
            added.add(server)
        }

        if (added.isNotEmpty()) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, links.joinToString("\n")).apply()
        }
        return AddResult(added, duplicates, invalid, vmess)
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    private fun rawLinks(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
}
