package com.alitamim.alivpn.core

import android.content.Context
import android.provider.Settings
import android.util.Base64
import go.Seq
import libv2ray.Libv2ray
import java.security.MessageDigest

/** One-time Xray core environment setup, shared by the real-delay tests and the VPN service. */
object CoreEnv {
    private var ready = false

    @Synchronized
    fun init(ctx: Context) {
        if (ready) return
        val app = ctx.applicationContext
        Seq.setContext(app)
        val seed = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID) ?: "alivpn"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        val key = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        Libv2ray.initCoreEnv(app.filesDir.absolutePath, key)
        ready = true
    }
}
