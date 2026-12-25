package com.alitamim.alivpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.util.Base64
import com.alitamim.alivpn.MainActivity
import com.alitamim.alivpn.core.XrayConfigBuilder
import go.Seq
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class AliVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.alitamim.alivpn.START"
        const val ACTION_STOP = "com.alitamim.alivpn.STOP"
        const val EXTRA_CONFIG = "config"
        private const val TUN_ADDRESS = "10.10.14.1"
        private const val MTU = 1500
        private const val CHANNEL_ID = "vpn_status"
        private const val NOTIFICATION_ID = 1
        private const val CHECK_SECONDS = 30L
        private const val MAX_FAILURES = 3
    }

    private var tun: ParcelFileDescriptor? = null
    private var controller: CoreController? = null
    private var tunnelStarted = false

    // One worker thread, so start and stop requests run in the order they arrive.
    private val worker = Executors.newSingleThreadExecutor()

    // Separate thread: a slow health check must not delay a stop request.
    private val monitor = Executors.newSingleThreadScheduledExecutor()
    private var healthTask: ScheduledFuture<*>? = null
    @Volatile private var generation = 0
    private var failures = 0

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
                leaveForeground()
                // Do not overwrite Starting: a newer attempt may already be waiting.
                if (VpnController.status.value is VpnStatus.Running) {
                    VpnController.status.value = VpnStatus.Stopped
                }
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        val config = intent?.getStringExtra(EXTRA_CONFIG)
        if (intent?.action != ACTION_START || config == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        worker.execute { startEngine(config, startId) }
        return START_NOT_STICKY
    }

    /** A foreground service is much less likely to be killed when the app is in the background. */
    private fun enterForeground() {
        runCatching {
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                getSystemService(NotificationManager::class.java).createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "VPN", NotificationManager.IMPORTANCE_LOW)
                )
                Notification.Builder(this, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }
            val open = PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val notification = builder
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle("VPN فعال است")
                .setContentIntent(open)
                .setOngoing(true)
                .build()
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun leaveForeground() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    /** Xray wants the XUDP base key as base64url (no padding) of exactly 32 bytes. */
    private fun xudpBaseKey(): String {
        val seed = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "alivpn"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    @Synchronized
    private fun startEngine(config: String, startId: Int) {
        try {
            stopEngine()

            Seq.setContext(applicationContext)
            Libv2ray.initCoreEnv(filesDir.absolutePath, xudpBaseKey())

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
            enterForeground()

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
            startWatchdog(config)
        } catch (e: Throwable) {
            stopEngine()
            leaveForeground()
            VpnController.status.value =
                VpnStatus.Failed(e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
            stopSelf(startId)
        }
    }

    /** If no traffic passes several times in a row, restart the Xray core (the TUN stays up). */
    private fun startWatchdog(config: String) {
        val current = generation
        failures = 0
        healthTask = monitor.scheduleWithFixedDelay({
            if (current != generation) return@scheduleWithFixedDelay
            if (isHealthy()) {
                failures = 0
            } else if (++failures >= MAX_FAILURES) {
                failures = 0
                runCatching { worker.execute { restartCore(config, current) } }
            }
        }, CHECK_SECONDS, CHECK_SECONDS, TimeUnit.SECONDS)
    }

    private fun isHealthy(): Boolean = runCatching {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfigBuilder.SOCKS_PORT))
        val c = URL("http://1.1.1.1/").openConnection(proxy) as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        c.instanceFollowRedirects = false
        try {
            c.responseCode > 0
        } finally {
            c.disconnect()
        }
    }.getOrDefault(false)

    @Synchronized
    private fun restartCore(config: String, expected: Int) {
        if (expected != generation) return
        runCatching { controller?.stopLoop() }
        runCatching {
            val ctl = Libv2ray.newCoreController(callback)
            ctl.startLoop(config, 0)
            controller = ctl
        }
    }

    @Synchronized
    private fun stopEngine() {
        generation++
        healthTask?.cancel(false)
        healthTask = null
        try { if (tunnelStarted) TProxyService.TProxyStopService() } catch (_: Throwable) {}
        tunnelStarted = false
        try { controller?.stopLoop() } catch (_: Throwable) {}
        controller = null
        try { tun?.close() } catch (_: Throwable) {}
        tun = null
    }

    override fun onRevoke() {
        stopEngine()
        leaveForeground()
        stopSelf()
    }

    override fun onDestroy() {
        monitor.shutdownNow()
        worker.shutdown()
        stopEngine()
        if (VpnController.status.value !is VpnStatus.Failed) {
            VpnController.status.value = VpnStatus.Stopped
        }
        super.onDestroy()
    }
}
