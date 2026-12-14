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

/** Jabal VPN "WireGuard / WARP" mode: free WARP account -> Xray WireGuard outbound -> AliVpnService. */
class WarpVpnEngine(private val context: Context) {

    suspend fun start(port: Int = WarpConfigBuilder.PORTS.first()): Result<Unit> {
        val account = WarpRegistrar.getOrRegister(context).getOrElse { return Result.failure(it) }
        val json = WarpConfigBuilder.build(account, port)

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

    fun stop() {
        context.stopService(Intent(context, AliVpnService::class.java))
    }
}
