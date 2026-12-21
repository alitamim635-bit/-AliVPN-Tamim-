package com.alitamim.alivpn.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds an Xray-core config with a WireGuard outbound to Cloudflare WARP.
 * Same SOCKS inbound as [XrayConfigBuilder], so the existing VPN service can run it unchanged.
 *
 * The endpoint is an IP (not a hostname) so no DNS lookup is needed while the tunnel starts.
 * [WarpVpnEngine] tries several IP/port pairs because many networks block the default one.
 * UDP noise (Xray finalmask) is sent before the data to disguise the start of the WireGuard flow.
 */
object WarpConfigBuilder {
    const val ENDPOINT_IP = "162.159.192.1"
    val ENDPOINT_IPS = listOf(
        "162.159.192.1", "162.159.193.1", "162.159.195.1",
        "188.114.96.1", "188.114.97.1", "188.114.98.1", "188.114.99.1"
    )
    val PORTS = listOf(2408, 500, 854, 859, 864, 878, 880, 890, 891, 894, 903, 908)

    fun build(a: WarpAccount, port: Int = PORTS.first(), ip: String = ENDPOINT_IP): String {
        val addresses = JSONArray().put("${a.addressV4}/32")
        if (a.addressV6.isNotEmpty()) addresses.put("${a.addressV6}/128")

        val peer = JSONObject()
            .put("publicKey", a.peerPublicKey)
            .put("endpoint", "$ip:$port")
            .put("allowedIPs", JSONArray().put("0.0.0.0/0").put("::/0"))

        val outbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "wireguard")
            .put(
                "settings", JSONObject()
                    .put("secretKey", a.privateKey)
                    .put("address", addresses)
                    .put("peers", JSONArray().put(peer))
                    .put("mtu", 1280)
                    .put("reserved", JSONArray(a.reserved))
            )
            .put("streamSettings", JSONObject().put("finalmask", noiseMask()))

        val inbound = JSONObject()
            .put("tag", "socks-in")
            .put("port", XrayConfigBuilder.SOCKS_PORT)
            .put("listen", "127.0.0.1")
            .put("protocol", "socks")
            .put("settings", JSONObject().put("udp", true))

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("inbounds", JSONArray().put(inbound))
            .put(
                "outbounds", JSONArray()
                    .put(outbound)
                    .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
            )
            .toString()
    }

    /** A few random packets with short pauses, sent again after a while. */
    private fun noiseMask(): JSONObject {
        val noise = JSONArray()
        repeat(3) {
            noise.put(JSONObject().put("rand", "10-50").put("delay", "5-10"))
        }
        val mask = JSONObject()
            .put("type", "noise")
            .put("settings", JSONObject().put("reset", "30-60").put("noise", noise))
        return JSONObject().put("udp", JSONArray().put(mask))
    }
}
