package com.alitamim.alivpn.core

import android.content.Context

interface VpnEngine {
    suspend fun start(server: VlessServer): Result<Unit>
    fun stop()
}

/**
 * Placeholder for the real engine. Next step: link libv2ray (Xray-core AAR) + a VpnService
 * with a tun2socks layer (hev-socks5-tunnel), feed it XrayConfigBuilder.build(server).
 */
class XrayVpnEngine(@Suppress("unused") private val context: Context) : VpnEngine {
    override suspend fun start(server: VlessServer): Result<Unit> {
        @Suppress("UNUSED_VARIABLE")
        val json = XrayConfigBuilder.build(server)
        return Result.failure(IllegalStateException("موتور Xray هنوز به برنامه متصل نشده است"))
    }

    override fun stop() {}
}
