package com.alitamim.alivpn

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import java.io.File

/** Shows the reason of the last crash on the next launch, with a copy button. */
object CrashReport {
    private const val FILE = "last_crash.txt"

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { File(app.filesDir, FILE).writeText(error.stackTraceToString().take(3000)) }
            previous?.uncaughtException(thread, error)
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var checked = false
            override fun onActivityResumed(activity: Activity) {
                if (checked) return
                checked = true
                Thread {
                    val report = runCatching { collect(activity) }.getOrNull() ?: return@Thread
                    activity.runOnUiThread { runCatching { show(activity, report) } }
                }.start()
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = Unit
        })
    }

    private fun collect(context: Context): String? {
        val file = File(context.filesDir, FILE)
        val saved = if (file.exists()) file.readText().also { file.delete() } else null
        var exit: String? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val info = context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
            val prefs = context.getSharedPreferences("crash_report", Context.MODE_PRIVATE)
            val crashed = info != null && (info.reason == ApplicationExitInfo.REASON_CRASH ||
                info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE)
            if (info != null && crashed && prefs.getLong("seen", 0L) != info.timestamp) {
                prefs.edit().putLong("seen", info.timestamp).apply()
                exit = "reason=${info.reason} status=${info.status} ${info.description.orEmpty()}"
            }
        }
        if (saved == null && exit == null) return null
        val logs = runCatching {
            val words = listOf("AndroidRuntime", "panic", "fatal", "Fatal", "Exception", "Caused by", "signal", "AliVPN", " Go ")
            Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "600"))
                .inputStream.bufferedReader().readLines()
                .filter { line -> words.any { line.contains(it) } }
                .takeLast(60)
                .joinToString("\n")
        }.getOrDefault("")
        return listOfNotNull("version ${BuildConfig.VERSION_NAME} sdk ${Build.VERSION.SDK_INT}", exit, saved, logs)
            .joinToString("\n\n")
    }

    private fun show(activity: Activity, report: String) {
        AlertDialog.Builder(activity)
            .setTitle("گزارش خطای قبلی")
            .setMessage(report)
            .setPositiveButton("کپی") { _, _ ->
                activity.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("crash", report))
            }
            .setNegativeButton("بستن", null)
            .show()
    }
}
