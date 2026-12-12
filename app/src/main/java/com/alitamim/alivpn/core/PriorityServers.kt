package com.alitamim.alivpn.core

/**
 * Servers that are always tested first. This one is the strong Shadowsocks-2022 server from the
 * @prrofile_purple channel. If its owner rotates the password the app still falls back to the channels.
 */
object PriorityServers {
    fun list(): List<VlessServer> = listOf(
        VlessServer(
            uuid = "+Swuws7mvR4pbA6jXQMD2jNPg0A9xX/Ozu+aHYTMdvg=",
            host = "35.181.166.81",
            port = 443,
            name = "@prrofile_purple",
            params = mapOf("method" to "2022-blake3-chacha20-poly1305"),
            raw = "",
            proto = "ss"
        )
    )
}
