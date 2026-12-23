package com.alitamim.alivpn.vpn

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.util.Base64
import com.alitamim.alivpn.core.XrayConfigBuilder
import go.Seq
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

class AliVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.alitamim.alivpn.START"
        const val ACTION_STOP = "com.alitamim.alivpn.STOP"
        const val EXTRA_CONFIG = "config"
        /** Another program (the MASQUE core) already listens on the SOCKS port, so do not start Xray. */
        const val EXTRA_SOCKS_ONLY = "socks_only"
        private const val TUN_ADDRESS = "10.10.14.1"
        private const val TUN_ADDRESS6 = "fc00::1"
        private const val MTU = 1500
    }

    private var tun: ParcelFileDescriptor? = null
    private var controller: CoreController? = null
    private var tunnelStarted = false

    // One worker thread, so start and stop requests run in the order they arrive.
    private val worker = Executors.newSingleThreadExecutor()

    private val callback = object : CoreCallbackHandler {
        override fun startup(): Long = 0
        override fun shutdown(): Long = 0
        override fun onEmitStatus(l: Long, s: String?): Long = 0
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // stopService() alone does not close an established VPN: close the TUN ourselves.
            worker.execute {
                stopEngine()
                // Do not overwrite Starting: a newer attempt may already be waiting.
                if (VpnController.status.value is VpnStatus.Running) {
                    VpnController.status.value = VpnStatus.Stopped
                }
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        val config = intent?.getStringExtra(EXTRA_CONFIG)
        val socksOnly = intent?.getBooleanExtra(EXTRA_SOCKS_ONLY, false) == true
        if (intent?.action != ACTION_START || (config == null && !socksOnly)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        worker.execute { startEngine(config.orEmpty(), socksOnly, startId) }
        return START_NOT_STICKY
    }

    /** Xray wants the XUDP base key as base64url (no padding) of exactly 32 bytes. */
    private fun xudpBaseKey(): String {
        val seed = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "alivpn"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    @Synchronized
    private fun startEngine(config: String, socksOnly: Boolean, startId: Int) {
        try {
            stopEngine()

            if (!socksOnly) {
                Seq.setContext(applicationContext)
                Libv2ray.initCoreEnv(filesDir.absolutePath, xudpBaseKey())
            }

            val builder = Builder()
                .setSession("AliVPN")
                .setMtu(MTU)
                .addAddress(TUN_ADDRESS, 30)
                .addRoute("0.0.0.0", 0)
                // IPv6 goes into the tunnel too. Without this, apps that use IPv6 bypass the VPN
                // and sites see the real (Iranian) address.
                .addAddress(TUN_ADDRESS6, 126)
                .addRoute("::", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                // The core's own sockets must not loop back into the tunnel.
                .addDisallowedApplication(packageName)
            val iface = builder.establish() ?: throw IllegalStateException("مجوز VPN داده نشده است")
            tun = iface

            if (!socksOnly) {
                val ctl = Libv2ray.newCoreController(callback)
                ctl.startLoop(config, 0)
                if (!ctl.isRunning) throw IllegalStateException("هسته Xray راه‌اندازی نشد")
                controller = ctl
            }

            val yaml = File(filesDir, "hev-socks5-tunnel.yaml")
            yaml.writeText(
                """
                tunnel:
                  mtu: $MTU
                  ipv4: $TUN_ADDRESS
                  ipv6: '$TUN_ADDRESS6'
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
            stopSelf(startId)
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
        stopEngine()
        stopSelf()
    }

    override fun onDestroy() {
        worker.shutdown()
        stopEngine()
        if (VpnController.status.value !is VpnStatus.Failed) {
            VpnController.status.value = VpnStatus.Stopped
        }
        super.onDestroy()
    }
}
