package kittoku.mvc.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.content.pm.PackageManager
import android.net.VpnService
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.preference.PreferenceManager
import com.alitamim.alivpn.R
import kittoku.mvc.SharedBridge
import kittoku.mvc.control.Controller
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob


internal const val ACTION_VPN_CONNECT = "kittoku.mvc.connect"
internal const val ACTION_VPN_DISCONNECT = "kittoku.mvc.disconnect"

internal const val NOTIFICATION_ERROR_CHANNEL = "ERROR"
internal const val NOTIFICATION_RECONNECT_CHANNEL = "RECONNECT"
internal const val NOTIFICATION_DISCONNECT_CHANNEL = "DISCONNECT"
internal const val NOTIFICATION_CERTIFICATE_CHANNEL = "CERTIFICATE"

internal const val NOTIFICATION_ERROR_ID = 1
internal const val NOTIFICATION_RECONNECT_ID = 2
internal const val NOTIFICATION_DISCONNECT_ID = 3
internal const val NOTIFICATION_CERTIFICATE_ID = 4


class SoftEtherVpnService : VpnService() {
    companion object {
        @Volatile var isConnected: Boolean = false
        @Volatile var lastError: String? = null
        @Volatile var isStopping: Boolean = false
    }

    private lateinit var notificationManager: NotificationManagerCompat
    private var client: Controller? = null

    override fun onCreate() {
        notificationManager = NotificationManagerCompat.from(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_VPN_CONNECT) {
            isConnected = false
            lastError = null
            isStopping = false
        } else {
            isStopping = true
            isConnected = false
        }
        return if (ACTION_VPN_CONNECT == intent?.action ?: false) {
            client?.kill(null)
            client = Controller(createBridge()).also {
                beForegrounded()
                it.run()
            }

            START_STICKY
        } else {
            client?.kill(null)
            client = null

            START_NOT_STICKY
        }
    }

    private fun createBridge(): SharedBridge {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

        val handler = CoroutineExceptionHandler { _, throwable ->
            client?.kill(throwable)
            client = null
        }

        val bridge = SharedBridge(scope, handler)

        bridge.service = this
        bridge.prepareParameters(PreferenceManager.getDefaultSharedPreferences(this))

        return bridge
    }

    private fun beForegrounded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            arrayOf(
                NOTIFICATION_ERROR_CHANNEL,
                NOTIFICATION_RECONNECT_CHANNEL,
                NOTIFICATION_DISCONNECT_CHANNEL,
                NOTIFICATION_CERTIFICATE_CHANNEL,
            ).map {
                NotificationChannel(it, it, NotificationManager.IMPORTANCE_DEFAULT)
            }.also {
                notificationManager.createNotificationChannels(it)
            }
        }

        val pendingIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, SoftEtherVpnService::class.java).setAction(ACTION_VPN_DISCONNECT),
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, NOTIFICATION_DISCONNECT_CHANNEL).also {
            it.priority = NotificationCompat.PRIORITY_DEFAULT
            it.setOngoing(true)
            it.setAutoCancel(true)
            it.setSmallIcon(R.drawable.ic_baseline_vpn_lock_24)
            it.addAction(R.drawable.ic_baseline_close_24, "DISCONNECT", pendingIntent)
        }

        startForeground(NOTIFICATION_DISCONNECT_ID, builder.build())
    }
    internal fun notifyMessage(message: String, id: Int, channel: String) {
        NotificationCompat.Builder(this, channel).also {
            it.setSmallIcon(R.drawable.ic_baseline_vpn_lock_24)
            it.setContentText(message)
            it.priority = NotificationCompat.PRIORITY_DEFAULT
            it.setAutoCancel(true)

            tryNotify(it.build(), id)
        }
    }

    internal fun notifyError(message: String) {
        lastError = message
        isConnected = false
        notifyMessage(message,
            NOTIFICATION_ERROR_ID,
            NOTIFICATION_ERROR_CHANNEL
        )
    }

    internal fun tryNotify(notification: Notification, id: Int) {
        if (ActivityCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            notificationManager.notify(id, notification)
        }
    }

    internal fun cancelNotification(id: Int) {
        notificationManager.cancel(id)
    }

    internal fun close() {
        stopForeground(true)
        stopSelf()
    }

    override fun onRevoke() {
        isStopping = true
        isConnected = false
        client?.kill(null)
        client = null
        stopForeground(true)
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        isConnected = false
        client?.kill(null)
        client = null
    }
}
