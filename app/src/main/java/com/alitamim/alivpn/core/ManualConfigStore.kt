package com.alitamim.alivpn.core

import android.content.Context

/** Configs the user pasted by hand. Stored as one link per line in SharedPreferences. */
object ManualConfigStore {
    private const val PREFS = "manual_configs"
    private const val KEY = "links"
    private val TOKEN = Regex("(?i)(?:vless|vmess|trojan|socks|httpproxy|ss)://.*?(?=(?:vless|vmess|trojan|socks|httpproxy|ss)://|[\\s<>'\\u00A0\\uFFFC]|$)")

    data class AddResult(
        val added: List<VlessServer>,
        val duplicates: Int,
        val invalid: Int,
        val vmess: Int
    )

    private fun parse(link: String): VlessServer? = ProxyLink.parse(link) ?: VlessParser.parse(link)

    fun load(context: Context): List<VlessServer> =
        rawLinks(context).mapNotNull { parse(it) }

    /** Adds every supported link found in [text], including links pasted without line breaks. */
    fun add(context: Context, text: String): AddResult {
        val links = rawLinks(context).toMutableList()
        val keys = links.mapNotNull { parse(it)?.key }.toMutableSet()
        val added = ArrayList<VlessServer>()
        var duplicates = 0
        var invalid = 0
        var vmess = 0

        for (match in TOKEN.findAll(text)) {
            val link = match.value.trimEnd(',', ';', '"', '\'')
            val server = parse(link)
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
