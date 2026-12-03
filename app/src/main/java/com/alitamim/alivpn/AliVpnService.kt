package com.alitamim.alivpn

import android.app.Notification
import android.app.NotificationChannel
import androidx.core.app.NotificationCompat
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import android.system.OsConstants
import android.os.IBinder
import android.util.Log
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface
import io.nekohasekai.libbox.Notification as LibboxNotification
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface as JavaNetworkInterface

class AliVpnService : VpnService(), PlatformInterface, CommandServerHandler {
    private var commandServer: CommandServer? = null
    private var tunnelDescriptor: android.os.ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEngine()
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification("در حال راه‌اندازی تونل"))
        publishState(STATE_CONNECTING, "در حال راه‌اندازی موتور و تونل…")
        Thread {
            runCatching { startEngine() }
                .onFailure { error ->
                    Log.e(TAG, "sing-box start failed", error)
                    closeEngineResources()
                    publishState(STATE_ERROR, error.message ?: "خطای راه‌اندازی موتور")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
        }.start()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent): IBinder? = super.onBind(intent)

    override fun onRevoke() {
        stopEngine()
        publishState(STATE_STOPPED, "مجوز VPN لغو شد")
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        closeEngineResources()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun startEngine() {
        val config = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getString(KEY_CONFIG, null)?.takeIf { it.isNotBlank() }
            ?: error("هیچ کانفیگ معتبری انتخاب نشده است")

        (application as AliVpnApplication).ensureLibboxInitialized()
        closeEngineResources()
        Libbox.promoteOOMDraft()
        Libbox.discardPowerReportDraft()

        val server = CommandServer(this, this)
        commandServer = server
        server.start()
        // Starting the command server is asynchronous. Do not report CONNECTED here:
        // the Android TUN must first be successfully established in openTun().
        server.startOrReloadService(config, OverrideOptions())
    }

    private fun stopEngine() {
        closeEngineResources()
        publishState(STATE_STOPPED, "غیرمتصل")
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun closeEngineResources() {
        val server = commandServer
        commandServer = null
        if (server != null) {
            runCatching { server.closeService() }
                .onFailure { Log.w(TAG, "closeService failed", it) }
            runCatching { server.close() }
                .onFailure { Log.w(TAG, "CommandServer close failed", it) }
        }
        runCatching { tunnelDescriptor?.close() }
        tunnelDescriptor = null
    }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!protect(fd)) error("Android could not protect the proxy socket")
    }

    override fun openTun(options: TunOptions): Int {
        if (prepare(this) != null) error("مجوز VPN اندروید صادر نشده است")
        val builder = Builder().setSession("AliVPN").setMtu(options.mtu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)

        val ipv4 = options.inet4Address
        while (ipv4.hasNext()) {
            val item = ipv4.next()
            builder.addAddress(item.address(), item.prefix())
        }
        val ipv6 = options.inet6Address
        while (ipv6.hasNext()) {
            val item = ipv6.next()
            builder.addAddress(item.address(), item.prefix())
        }

        if (options.autoRoute) {
            if (options.dnsMode.value != Libbox.DNSModeDisabled) {
                val dns = options.dnsServerAddress
                while (dns.hasNext()) builder.addDnsServer(dns.next())
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val v4Routes = options.inet4RouteAddress
                if (v4Routes.hasNext()) {
                    while (v4Routes.hasNext()) {
                        val item = v4Routes.next()
                        builder.addRoute(InetAddress.getByName(item.address()), item.prefix())
                    }
                } else if (options.inet4Address.hasNext()) {
                    builder.addRoute(InetAddress.getByName("0.0.0.0"), 0)
                }
                val v6Routes = options.inet6RouteAddress
                if (v6Routes.hasNext()) {
                    while (v6Routes.hasNext()) {
                        val item = v6Routes.next()
                        builder.addRoute(InetAddress.getByName(item.address()), item.prefix())
                    }
                } else if (options.inet6Address.hasNext()) {
                    builder.addRoute(InetAddress.getByName("::"), 0)
                }
                val exclude4 = options.inet4RouteExcludeAddress
                while (exclude4.hasNext()) {
                    val item = exclude4.next()
                    builder.excludeRoute(android.net.IpPrefix(InetAddress.getByName(item.address()), item.prefix()))
                }
                val exclude6 = options.inet6RouteExcludeAddress
                while (exclude6.hasNext()) {
                    val item = exclude6.next()
                    builder.excludeRoute(android.net.IpPrefix(InetAddress.getByName(item.address()), item.prefix()))
                }
            } else {
                val v4Ranges = options.inet4RouteRange
                while (v4Ranges.hasNext()) {
                    val item = v4Ranges.next()
                    builder.addRoute(InetAddress.getByName(item.address()), item.prefix())
                }
                val v6Ranges = options.inet6RouteRange
                while (v6Ranges.hasNext()) {
                    val item = v6Ranges.next()
                    builder.addRoute(InetAddress.getByName(item.address()), item.prefix())
                }
            }
            val include = options.includePackage
            while (include.hasNext()) {
                runCatching { builder.addAllowedApplication(include.next()) }
                    .onFailure { Log.w(TAG, "Cannot include VPN package", it) }
            }
            val exclude = options.excludePackage
            while (exclude.hasNext()) {
                runCatching { builder.addDisallowedApplication(exclude.next()) }
                    .onFailure { Log.w(TAG, "Cannot exclude VPN package", it) }
            }
        }

        val established = builder.establish()
            ?: error("Android did not establish the VPN TUN interface")
        tunnelDescriptor?.close()
        tunnelDescriptor = established
        // Only publish connected after Android confirms that the TUN interface exists.
        publishState(STATE_CONNECTED, "تونل اندروید برقرار شد؛ در حال بررسی مسیر سرور")
        updateNotification("تونل اندروید برقرار شد")
        return established.fd
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): ConnectionOwner {
        val owner = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uid = getSystemService(ConnectivityManager::class.java).getConnectionOwnerUid(
                ipProtocol,
                InetSocketAddress(sourceAddress, sourcePort),
                InetSocketAddress(destinationAddress, destinationPort)
            )
            if (uid == Process.INVALID_UID) error("Connection owner was not found")
            ConnectionOwner().also { it.userId = uid }
        } else {
            Libbox.findConnectionOwner(
                ipProtocol, sourceAddress, sourcePort, destinationAddress, destinationPort
            )
        }
        val packages = packageManager.getPackagesForUid(owner.userId)
        owner.userName = packages?.firstOrNull() ?: ""
        owner.setAndroidPackageNames(StringArray(packages?.toList()?.iterator() ?: emptyList<String>().iterator()))
        return owner
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        runCatching {
            val manager = getSystemService(ConnectivityManager::class.java)
            val network = manager.activeNetwork ?: return
            val properties = manager.getLinkProperties(network) ?: return
            val capabilities = manager.getNetworkCapabilities(network) ?: return
            val name = properties.interfaceName ?: return
            val index = JavaNetworkInterface.getByName(name)?.index ?: 0
            val expensive = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            listener.updateDefaultInterface(name, index, expensive, false)
        }.onFailure { Log.w(TAG, "Initial network interface discovery failed", it) }
    }
    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) = Unit
    override fun getInterfaces(): NetworkInterfaceIterator {
        val manager = getSystemService(ConnectivityManager::class.java)
        val javaInterfaces = runCatching {
            JavaNetworkInterface.getNetworkInterfaces().toList()
        }.getOrDefault(emptyList())
        val result = mutableListOf<LibboxNetworkInterface>()
        manager.allNetworks.forEach { network ->
            val properties = manager.getLinkProperties(network) ?: return@forEach
            val capabilities = manager.getNetworkCapabilities(network) ?: return@forEach
            val name = properties.interfaceName ?: return@forEach
            val javaInterface = javaInterfaces.firstOrNull { it.name == name } ?: return@forEach
            val item = LibboxNetworkInterface().apply {
                this.name = name
                index = javaInterface.index
                mtu = runCatching { javaInterface.mtu }.getOrDefault(1500)
                var interfaceFlags = if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    OsConstants.IFF_UP or OsConstants.IFF_RUNNING
                } else {
                    0
                }
                if (javaInterface.isLoopback) interfaceFlags = interfaceFlags or OsConstants.IFF_LOOPBACK
                if (javaInterface.isPointToPoint) interfaceFlags = interfaceFlags or OsConstants.IFF_POINTOPOINT
                if (javaInterface.supportsMulticast()) interfaceFlags = interfaceFlags or OsConstants.IFF_MULTICAST
                flags = interfaceFlags
                addresses = StringArray(javaInterface.interfaceAddresses.map {
                    it.address.hostAddress + "/" + it.networkPrefixLength
                }.iterator())
                dnsServer = StringArray(properties.dnsServers.mapNotNull { it.hostAddress }.iterator())
                gateway = StringArray(properties.routes
                    .filter { it.destination.prefixLength == 0 }
                    .mapNotNull { it.gateway?.hostAddress }
                    .filter { it.isNotBlank() }.iterator())
                type = when {
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                    else -> Libbox.InterfaceTypeOther
                }
                metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
            result.add(item)
        }
        return NetworkInterfaceArray(result.iterator())
    }
    override fun underNetworkExtension(): Boolean = false
    override fun includeAllNetworks(): Boolean = false
    override fun readWIFIState(): WIFIState? = null
    override fun clearDNSCache() = Unit
    override fun sendNotification(notification: LibboxNotification) = Unit
    override fun cancelNotification(identifier: String, typeID: Int) = Unit
    override fun startNeighborMonitor(listener: NeighborUpdateListener?) = Unit
    override fun closeNeighborMonitor(listener: NeighborUpdateListener?) = Unit
    override fun registerMyInterface(name: String?) = Unit
    override fun localDNSTransport(): LocalDNSTransport? = null

    override fun usePlatformShell(): Boolean = false
    override fun checkPlatformShell() = Unit
    override fun openShellSession(
        user: PlatformUser?,
        command: String?,
        environ: StringIterator?,
        term: String?,
        rows: Int,
        cols: Int
    ): ShellSession = error("Shell access is not supported by AliVPN")
    override fun lookupUser(username: String?): PlatformUser =
        error("User lookup is not supported by AliVPN")
    override fun lookupSFTPServer(): String = error("SFTP is not supported by AliVPN")
    override fun readSystemSSHHostKey(): String = error("SSH is not supported by AliVPN")
    override fun tailscaleHostname(): String = Build.MANUFACTURER + " " + Build.MODEL

    override fun usePlatformBridge(): Boolean = false
    override fun createBridge(options: BridgeOptions?): BridgeSession =
        error("Bridge mode is not supported by AliVPN")
    override fun serviceStop() {
        stopEngine()
        stopSelf()
    }

    override fun serviceReload() {
        val config = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_CONFIG, null)
            ?: error("No active config")
        commandServer?.startOrReloadService(config, OverrideOptions())
    }

    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus()
    override fun setSystemProxyEnabled(isEnabled: Boolean) = Unit
    override fun triggerNativeCrash() {
        Log.w(TAG, "Native crash trigger ignored")
    }
    override fun writeDebugMessage(message: String?) {
        Log.d(TAG, message.orEmpty())
    }
    override fun connectSSHAgent(): Int = -1

    private fun buildNotification(message: String): Notification {
        val channelId = "alivpn_tunnel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channelId, "AliVPN connection", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("AliVPN")
            .setContentText(message)
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun publishState(state: String, message: String) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_STATE, state)
            .putString(KEY_STATE_MESSAGE, message)
            .apply()
        sendBroadcast(Intent(ACTION_STATE_CHANGED).setPackage(packageName))
    }

    private class NetworkInterfaceArray(
        private val iterator: Iterator<LibboxNetworkInterface>
    ) : NetworkInterfaceIterator {
        override fun hasNext(): Boolean = iterator.hasNext()
        override fun next(): LibboxNetworkInterface = iterator.next()
    }

    private class StringArray(private val iterator: Iterator<String>) : StringIterator {
        override fun len(): Int = 0
        override fun hasNext(): Boolean = iterator.hasNext()
        override fun next(): String = iterator.next()
    }

    companion object {
        const val ACTION_START = "com.alitamim.alivpn.START"
        const val ACTION_STOP = "com.alitamim.alivpn.STOP"
        const val ACTION_STATE_CHANGED = "com.alitamim.alivpn.STATE_CHANGED"
        const val PREFS = "vpn_runtime"
        const val KEY_CONFIG = "singbox_config"
        const val KEY_STATE = "vpn_state"
        const val KEY_STATE_MESSAGE = "vpn_state_message"
        const val STATE_STOPPED = "stopped"
        const val STATE_CONNECTING = "connecting"
        const val STATE_CONNECTED = "connected"
        const val STATE_ERROR = "error"
        private const val TAG = "AliVPN"
        private const val NOTIFICATION_ID = 4108

        fun start(context: Context, config: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_CONFIG, config)
                .apply()
            val intent = Intent(context, AliVpnService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, AliVpnService::class.java).setAction(ACTION_STOP))
        }
    }
}
