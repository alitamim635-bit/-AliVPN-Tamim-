package com.alitamim.alivpn

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import kotlin.concurrent.thread

class AliVpnService : VpnService() {
    private val lock = Any()
    private var pfd: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            VpnManager.ACTION_START -> thread(name = "ali-vpn-start") { startTunnel() }
            VpnManager.ACTION_STOP -> thread(name = "ali-vpn-stop") { stopTunnel() }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startTunnel() {
        synchronized(lock) {
            val config = VpnManager.pendingConfig
            if (config == null) {
                VpnManager.onTunnelFailed("no config")
                return
            }
            closeTunnel()
            try {
                val b = Builder()
                    .setSession("AliVPN")
                    .setMtu(1500)
                    .addAddress("10.10.14.2", 30)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.8.8")
                try {
                    // keep our own sockets (tests, Xray outbound) outside the tunnel
                    b.addDisallowedApplication(packageName)
                } catch (e: Exception) {
                    // ignore
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) b.setMetered(false)
                val p = b.establish()
                if (p == null) {
                    VpnManager.onTunnelFailed("VPN permission missing")
                    return
                }
                pfd = p
                VpnManager.core.startLoop(config, p.fd)
                if (!VpnManager.core.isRunning) throw IllegalStateException("core not running")
                VpnManager.onTunnelStarted()
            } catch (e: Exception) {
                closeTunnel()
                VpnManager.onTunnelFailed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun closeTunnel() {
        VpnManager.stopCore()
        try {
            pfd?.close()
        } catch (e: Exception) {
            // ignore
        }
        pfd = null
    }

    private fun stopTunnel() {
        synchronized(lock) { closeTunnel() }
        stopSelf()
        VpnManager.onServiceStopped()
    }

    override fun onRevoke() {
        thread(name = "ali-vpn-revoke") { stopTunnel() }
    }

    override fun onDestroy() {
        synchronized(lock) { closeTunnel() }
        super.onDestroy()
    }
}
