package com.alitamim.alivpn.vpn

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.provider.Settings
import com.alitamim.alivpn.core.XrayConfigBuilder
import go.Seq
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.io.File

class AliVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.alitamim.alivpn.START"
        const val EXTRA_CONFIG = "config"
        private const val TUN_ADDRESS = "10.10.14.1"
        private const val MTU = 1500
    }

    private var tun: ParcelFileDescriptor? = null
    private var controller: CoreController? = null
    private var tunnelStarted = false

    private val callback = object : CoreCallbackHandler {
        override fun startup(): Long = 0
        override fun shutdown(): Long = 0
        override fun onEmitStatus(l: Long, s: String?): Long = 0
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val config = intent?.getStringExtra(EXTRA_CONFIG)
        if (intent?.action != ACTION_START || config == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        Thread { startEngine(config) }.start()
        return START_NOT_STICKY
    }

    @Synchronized
    private fun startEngine(config: String) {
        try {
            stopEngine()

            Seq.setContext(applicationContext)
            val deviceId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "alivpn"
            Libv2ray.initCoreEnv(filesDir.absolutePath, deviceId)

            val builder = Builder()
                .setSession("AliVPN")
                .setMtu(MTU)
                .addAddress(TUN_ADDRESS, 30)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                // The core's own sockets must not loop back into the tunnel.
                .addDisallowedApplication(packageName)
            val iface = builder.establish() ?: throw IllegalStateException("مجوز VPN داده نشده است")
            tun = iface

            val ctl = Libv2ray.newCoreController(callback)
            ctl.startLoop(config, 0)
            if (!ctl.isRunning) throw IllegalStateException("هسته Xray راه‌اندازی نشد")
            controller = ctl

            val yaml = File(filesDir, "hev-socks5-tunnel.yaml")
            yaml.writeText(
                """
                tunnel:
                  mtu: $MTU
                  ipv4: $TUN_ADDRESS
                socks5:
                  port: ${XrayConfigBuilder.SOCKS_PORT}
                  address: 127.0.0.1
                  udp: 'udp'
                misc:
                  tcp-read-write-timeout: 300000
                  udp-read-write-timeout: 60000
                  log-level: warn
                """.trimIndent() + "\n"
            )
            if (!TProxyService.TProxyStartService(yaml.absolutePath, iface.fd)) {
                throw IllegalStateException("تانل tun2socks راه‌اندازی نشد")
            }
            tunnelStarted = true
            VpnController.status.value = VpnStatus.Running
        } catch (e: Throwable) {
            stopEngine()
            VpnController.status.value =
                VpnStatus.Failed(e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
            stopSelf()
        }
    }

    @Synchronized
    private fun stopEngine() {
        try { if (tunnelStarted) TProxyService.TProxyStopService() } catch (_: Throwable) {}
        tunnelStarted = false
        try { controller?.stopLoop() } catch (_: Throwable) {}
        controller = null
        try { tun?.close() } catch (_: Throwable) {}
        tun = null
    }

    override fun onRevoke() {
        stopSelf()
    }

    override fun onDestroy() {
        stopEngine()
        if (VpnController.status.value !is VpnStatus.Failed) {
            VpnController.status.value = VpnStatus.Stopped
        }
        super.onDestroy()
    }
}
