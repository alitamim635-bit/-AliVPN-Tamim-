package com.alitamim.alivpn.core

import android.content.Context
import android.content.Intent
import com.alitamim.alivpn.vpn.AliVpnService
import com.alitamim.alivpn.vpn.VpnController
import com.alitamim.alivpn.vpn.VpnStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/**
 * Jabal VPN "MASQUE" mode.
 *
 * MASQUE is Cloudflare WARP over QUIC (UDP 443), an alternative to WireGuard when WireGuard's
 * ports are blocked. The tunnel itself is run by the open-source `usque` program (MIT license),
 * which the Gradle build compiles into libusque.so. We start it as a separate process in SOCKS
 * mode on the same local port Xray uses, then the existing tun2socks tunnel (AliVpnService in
 * socks-only mode) sends the phone's traffic into it.
 */
class MasqueVpnEngine(private val context: Context) {

    @Volatile
    private var cancelled = false

    @Volatile
    private var process: Process? = null

    private val tail = ArrayList<String>()

    private fun binary() = File(context.applicationInfo.nativeLibraryDir, "libusque.so")
    private fun configFile() = File(context.filesDir, "masque.json")

    /** [onProgress] gets short status lines (they start with the Persian word for "in progress"). */
    suspend fun start(onProgress: (String) -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        cancelled = false
        val bin = binary()
        if (!bin.exists()) {
            return@withContext Result.failure(
                IllegalStateException("هستهٔ MASQUE در این بیلد نیست (فقط گوشی‌های arm64 و بیلدی که Go داشته باشد)")
            )
        }

        // 1) One-time free WARP account for the MASQUE protocol.
        if (!configFile().exists()) {
            onProgress("در حال ثبت حساب MASQUE…")
            val err = register(bin)
            if (err != null) return@withContext Result.failure(IllegalStateException(err))
        }
        if (cancelled) return@withContext Result.failure(IllegalStateException(""))

        // 2) Start the tunnel program and wait until a real request passes through it.
        onProgress("در حال راه‌اندازی تونل MASQUE…")
        synchronized(tail) { tail.clear() }
        val p = try {
            launchSocks(bin)
        } catch (e: Exception) {
            return@withContext Result.failure(IllegalStateException("اجرای هستهٔ MASQUE ناموفق بود: ${e.message}"))
        }
        process = p

        val deadline = System.currentTimeMillis() + 25_000
        var ok = false
        while (System.currentTimeMillis() < deadline && !cancelled && alive(p)) {
            if (reachesInternet()) { ok = true; break }
            delay(1_500)
        }
        if (cancelled) {
            stopProcess()
            return@withContext Result.failure(IllegalStateException(""))
        }
        if (!ok) {
            val died = !alive(p)
            val last = lastLine()
            stopProcess()
            val msg = if (died) {
                "هستهٔ MASQUE متوقف شد" + (if (last.isNotEmpty()) ": $last" else "")
            } else {
                "MASQUE وصل نشد؛ احتمالاً UDP و پورت 443 در شبکهٔ شما بسته است"
            }
            return@withContext Result.failure(IllegalStateException(msg))
        }

        // 3) Send the whole phone through it.
        onProgress("در حال راه‌اندازی VPN…")
        VpnController.status.value = VpnStatus.Starting
        context.startService(
            Intent(context, AliVpnService::class.java)
                .setAction(AliVpnService.ACTION_START)
                .putExtra(AliVpnService.EXTRA_SOCKS_ONLY, true)
        )
        val st = try {
            withTimeout(10_000) { VpnController.status.first { it !is VpnStatus.Starting } }
        } catch (e: TimeoutCancellationException) {
            null
        }
        if (st is VpnStatus.Running) {
            Result.success(Unit)
        } else {
            stop()
            val detail = (st as? VpnStatus.Failed)?.message
            Result.failure(IllegalStateException("راه‌اندازی VPN ناموفق بود" + (if (!detail.isNullOrBlank()) ": $detail" else "")))
        }
    }

    /** Runs `usque register` once. Returns an error text, or null on success. */
    private suspend fun register(bin: File): String? {
        val cfg = configFile()
        val p = try {
            ProcessBuilder(bin.absolutePath, "register", "-c", cfg.absolutePath)
                .directory(context.filesDir)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            return "اجرای هستهٔ MASQUE ناموفق بود: ${e.message}"
        }
        // The program may ask to accept Cloudflare's terms; answer yes.
        try { p.outputStream.use { it.write("y\ny\n".toByteArray()) } } catch (_: Exception) {}
        val out = ArrayList<String>()
        val reader = Thread {
            try { p.inputStream.bufferedReader().forEachLine { synchronized(out) { out.add(it) } } } catch (_: Exception) {}
        }
        reader.isDaemon = true
        reader.start()

        val finished = waitDone(p, 45_000)
        if (!finished) {
            p.destroy()
            cfg.delete()
            return "ثبت‌نام MASQUE زمان‌بر شد؛ اینترنت را بررسی کنید"
        }
        reader.join(1_000)
        if (p.exitValue() != 0 || !cfg.exists()) {
            cfg.delete()
            val last = synchronized(out) { out.lastOrNull { it.isNotBlank() } }.orEmpty()
            return "ثبت‌نام MASQUE ناموفق بود" + (if (last.isNotEmpty()) ": $last" else "")
        }
        return null
    }

    private fun launchSocks(bin: File): Process {
        val p = ProcessBuilder(
            bin.absolutePath, "socks",
            "-c", configFile().absolutePath,
            "-b", "127.0.0.1",
            "-p", XrayConfigBuilder.SOCKS_PORT.toString()
        )
            .directory(context.filesDir)
            .redirectErrorStream(true)
            .start()
        val t = Thread {
            try {
                p.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(tail) {
                        tail.add(line)
                        while (tail.size > 8) tail.removeAt(0)
                    }
                }
            } catch (_: Exception) {}
        }
        t.isDaemon = true
        t.start()
        return p
    }

    private fun lastLine(): String = synchronized(tail) { tail.lastOrNull { it.isNotBlank() } }.orEmpty().take(120)

    /** Process.isAlive needs API 26; the app supports API 24. */
    private fun alive(p: Process): Boolean = try {
        p.exitValue()
        false
    } catch (e: IllegalThreadStateException) {
        true
    }

    private suspend fun waitDone(p: Process, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (!alive(p)) return true
            delay(200)
        }
        return !alive(p)
    }

    /** Real request through the local SOCKS port (plain IP, so no DNS is needed). */
    private fun reachesInternet(): Boolean = runCatching {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfigBuilder.SOCKS_PORT))
        val c = URL("http://1.1.1.1/").openConnection(proxy) as HttpURLConnection
        c.connectTimeout = 4_000
        c.readTimeout = 4_000
        c.instanceFollowRedirects = false
        try {
            c.responseCode in 200..399
        } finally {
            c.disconnect()
        }
    }.getOrDefault(false)

    private fun stopProcess() {
        try { process?.destroy() } catch (_: Exception) {}
        process = null
    }

    /** Turns the tunnel off and aborts a connection attempt that is still running. */
    fun stop() {
        cancelled = true
        stopProcess()
        context.startService(Intent(context, AliVpnService::class.java).setAction(AliVpnService.ACTION_STOP))
    }
}
