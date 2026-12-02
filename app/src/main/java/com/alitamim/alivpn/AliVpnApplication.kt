package com.alitamim.alivpn

import android.app.Application
import android.os.Build
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

class AliVpnApplication : Application() {
    @Volatile
    private var libboxReady = false

    @Synchronized
    fun ensureLibboxInitialized() {
        if (libboxReady) return

        val workingDir = getExternalFilesDir(null) ?: filesDir
        if (!filesDir.exists() && !filesDir.mkdirs()) {
            error("AliVPN cannot create its private data directory")
        }
        if (!workingDir.exists() && !workingDir.mkdirs()) {
            error("AliVPN cannot create its runtime directory")
        }
        if (!cacheDir.exists() && !cacheDir.mkdirs()) {
            error("AliVPN cannot create its cache directory")
        }

        Libbox.setLocale(Locale.getDefault().toLanguageTag())
        val options = SetupOptions().apply {
            basePath = filesDir.absolutePath
            workingPath = workingDir.absolutePath
            tempPath = cacheDir.absolutePath
            fixAndroidStack = true
            logMaxLines = 1000
            debug = BuildConfig.DEBUG
            appVersion = BuildConfig.VERSION_CODE.toString()
            appMarketingVersion = BuildConfig.VERSION_NAME
            platformMetadata = JSONObject().apply {
                put("os", "Android")
                put("sdk", Build.VERSION.SDK_INT)
                put("manufacturer", Build.MANUFACTURER)
                put("model", Build.MODEL)
            }.toString()
        }
        Libbox.setup(options)
        libboxReady = true
    }

    override fun onCreate() {
        super.onCreate()

        // Prepare the native runtime once at process startup. A VPN service must
        // still establish its own TUN and start a CommandServer before reporting connected.
        runCatching { ensureLibboxInitialized() }
            .onFailure { Log.e("AliVPN", "libbox initialization failed", it) }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<TelegramRefreshWorker>(
            6, TimeUnit.HOURS
        ).setConstraints(constraints).build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "alivpn-telegram-refresh",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
