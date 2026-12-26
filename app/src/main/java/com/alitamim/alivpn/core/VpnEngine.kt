package com.alitamim.alivpn.core

import android.content.Context
import android.content.Intent
import com.alitamim.alivpn.vpn.AliVpnService
import com.alitamim.alivpn.vpn.VpnController
import com.alitamim.alivpn.vpn.VpnStatus
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.cancellation.CancellationException

interface VpnEngine {
    suspend fun start(server: VlessServer): Result<Unit>
    fun stop()
}

/** Starts [AliVpnService] (Xray-core + hev-socks5-tunnel) and waits until it is up or failed. */
class XrayVpnEngine(private val context: Context) : VpnEngine {
    override suspend fun start(server: VlessServer): Result<Unit> {
        val json = if (ProxyLink.handles(server)) ProxyLink.build(server) else XrayConfigBuilder.build(server)
        VpnController.status.value = VpnStatus.Starting
        val intent = Intent(context, AliVpnService::class.java)
            .setAction(AliVpnService.ACTION_START)
            .putExtra(AliVpnService.EXTRA_CONFIG, json)
        return try {
            context.startService(intent)
            val st = withTimeout(20_000) { VpnController.status.first { it !is VpnStatus.Starting } }
            when (st) {
                is VpnStatus.Running -> Result.success(Unit)
                is VpnStatus.Failed -> Result.failure(IllegalStateException(st.message))
                else -> Result.failure(IllegalStateException("سرویس VPN متوقف شد"))
            }
        } catch (e: TimeoutCancellationException) {
            stop()
            Result.failure(IllegalStateException("زمان اتصال تمام شد"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun stop() {
        VpnController.status.value = VpnStatus.Stopped
        runCatching {
            context.startService(
                Intent(context, AliVpnService::class.java).setAction(AliVpnService.ACTION_STOP)
            )
        }
    }
}
