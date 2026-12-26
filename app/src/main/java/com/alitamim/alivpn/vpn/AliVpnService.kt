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

class AliVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.alitamim.alivpn.START"
        const val EXTRA_CONFIG = "config"
        /** Another program (the MASQUE or Tor core) already listens on the SOCKS port, so do not start Xray. */
        const val EXTRA_SOCKS_ONLY = "socks_only"
        /** Resolve domain names at the SOCKS server (needed for Tor, which cannot relay UDP DNS). */
        const val EXTRA_MAPDNS = "mapdns"
        private const val TUN_ADDRESS = "10.10.14.1"
        private const val TUN_ADDRESS6 = "fc00::1"
        private const val MAPDNS_ADDRESS = "198.18.0.2"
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
        val socksOnly = intent?.getBooleanExtra(EXTRA_SOCKS_ONLY, false) == true
        val mapDns = intent?.getBooleanExtra(EXTRA_MAPDNS, false) == true
        if (intent?.action != ACTION_START || (config == null && !socksOnly)) {
            stopSelf()
            return START_NOT_STICKY
        }
        Thread { startEngine(config.orEmpty(), socksOnly, mapDns) }.start()
        return START_NOT_STICKY
    }

    /** Xray wants the XUDP base key as base64url (no padding) of exactly 32 bytes. */
    private fun xudpBaseKey(): String {
        val seed = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "alivpn"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    @Synchronized
    private fun startEngine(config: String, socksOnly: Boolean, mapDns: Boolean) {
        try {
            stopEngine()

            if (!socksOnly) {
                Seq.setContext(applicationContext)
                Libv2ray.initCoreEnv(filesDir.absolutePath, xudpBaseKey())
            }

            val builder = Builder()
                .setSession("Roghi")
                .setMtu(MTU)
                .addAddress(TUN_ADDRESS, 30)
                .addRoute("0.0.0.0", 0)
                // IPv6 goes into the tunnel too. Without this, apps that use IPv6 bypass the VPN
                // and sites see the real (Iranian) address.
                .addAddress(TUN_ADDRESS6, 126)
                .addRoute("::", 0)
            if (mapDns) {
                builder.addDnsServer(MAPDNS_ADDRESS)
            } else {
                builder.addDnsServer("1.1.1.1").addDnsServer("8.8.8.8")
            }
            // The core's own sockets must not loop back into the tunnel.
            builder.addDisallowedApplication(packageName)
            val iface = builder.establish() ?: throw IllegalStateException("مجوز VPN داده نشده است")
            tun = iface

            if (!socksOnly) {
                val ctl = Libv2ray.newCoreController(callback)
                ctl.startLoop(config, 0)
                if (!ctl.isRunning) throw IllegalStateException("هسته Xray راه‌اندازی نشد")
                controller = ctl
            }

            val yaml = File(filesDir, "hev-socks5-tunnel.yaml")
            val lines = mutableListOf(
                "tunnel:",
                "  mtu: $MTU",
                "  ipv4: $TUN_ADDRESS",
                "  ipv6: '$TUN_ADDRESS6'",
                "socks5:",
                "  port: ${XrayConfigBuilder.SOCKS_PORT}",
                "  address: 127.0.0.1",
                "  udp: 'udp'",
                "misc:",
                "  tcp-read-write-timeout: 300000",
                "  udp-read-write-timeout: 60000",
                "  log-level: warn"
            )
            if (mapDns) {
                lines.addAll(
                    listOf(
                        "mapdns:",
                        "  address: $MAPDNS_ADDRESS",
                        "  port: 53",
                        "  network: 100.64.0.0",
                        "  netmask: 255.192.0.0",
                        "  cache-size: 10000"
                    )
                )
            }
            yaml.writeText(lines.joinToString("\n") + "\n")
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
