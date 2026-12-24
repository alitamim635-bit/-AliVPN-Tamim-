package com.alitamim.alivpn

import android.app.Application
import android.os.Build
import android.util.Log
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import org.json.JSONObject
import java.util.Locale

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
            debug = false
            appVersion = "5"
            appMarketingVersion = "0.5.0"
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
        CrashReport.install(this)

        // Prepare the native runtime once at process startup. A VPN service must
        // still establish its own TUN and start a CommandServer before reporting connected.
        runCatching { ensureLibboxInitialized() }
            .onFailure { Log.e("AliVPN", "libbox initialization failed", it) }
    }
}
