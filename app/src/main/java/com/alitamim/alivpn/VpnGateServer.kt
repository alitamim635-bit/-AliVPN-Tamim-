package com.alitamim.alivpn

data class VpnGateServer(
    val hostName: String,
    val ip: String,
    val pingMs: Int,
    val speedBps: Long,
    val country: String,
    val countryCode: String
) {
    val id: String get() = "vpngate_$hostName"
}
