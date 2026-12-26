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
 * Tor mode. The `tor` program (libtor.so, from the Guardian Project tor-android library) runs as a
 * separate process with a SOCKS port on the same local port Xray uses; the existing tun2socks tunnel
 * (AliVpnService, socks-only mode with mapped DNS) then sends the phone's traffic into it.
 *
 * In Iran plain Tor is blocked, so bridges (obfs4 / snowflake / webtunnel lines) are needed. The user
 * adds them in the app; the bridge programs are built into the APK when Go was available at build time.
 * Exit nodes are limited to the USA when the geoip files are present.
 */
class TorVpnEngine(private val context: Context) {

    private companion object {
        const val BOOTSTRAP_TIMEOUT_MS = 150_000L
        val BOOTSTRAP = Regex("""Bootstrapped (\d+)%""")
    }

    @Volatile
    private var cancelled = false

    @Volatile
    private var process: Process? = null

    @Volatile
    private var bootstrap = 0

    private val tail = ArrayList<String>()

    private fun lib(name: String) = File(context.applicationInfo.nativeLibraryDir, name)

    /** [onProgress] gets short status lines (they start with the Persian word for "in progress"). */
    suspend fun start(onProgress: (String) -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        cancelled = false
        bootstrap = 0
        val tor = lib("libtor.so")
        if (!tor.exists()) {
            return@withContext Result.failure(
                IllegalStateException("هسته‌ی Tor در این بیلد نیست (فقط گوشی‌های arm64 و بیلدی که دانلود آن موفق بوده)")
            )
        }
        val bridges = TorBridgeStore.load(context)
        val torrc = try {
            writeTorrc(bridges)
        } catch (e: Exception) {
            return@withContext Result.failure(IllegalStateException("نوشتن تنظیمات Tor ناموفق بود: ${e.message}"))
        }

        onProgress("در حال راه‌اندازی Tor…")
        synchronized(tail) { tail.clear() }
        val p = try {
            launch(tor, torrc)
        } catch (e: Exception) {
            return@withContext Result.failure(IllegalStateException("اجرای Tor ناموفق بود: ${e.message}"))
        }
        process = p

        val deadline = System.currentTimeMillis() + BOOTSTRAP_TIMEOUT_MS
        var shown = -1
        while (System.currentTimeMillis() < deadline && !cancelled && alive(p) && bootstrap < 100) {
            if (bootstrap != shown) {
                shown = bootstrap
                onProgress("در حال راه‌اندازی Tor: ${bootstrap}٪")
            }
            delay(500)
        }
        if (cancelled) {
            stopProcess()
            return@withContext Result.failure(IllegalStateException(""))
        }
        if (bootstrap < 100) {
            val died = !alive(p)
            val last = lastLine()
            stopProcess()
            val msg = when {
                died -> "Tor متوقف شد" + (if (last.isNotEmpty()) ": $last" else "")
                bridges.isEmpty() -> "Tor بدون پل در شبکه‌ی شما وصل نشد (در ایران معمولاً بسته است)؛ از «＋ پل Tor» یک پل اضافه کنید"
                else -> "Tor با پل‌های فعلی وصل نشد (${bootstrap}٪)؛ پل دیگری امتحان کنید"
            }
            return@withContext Result.failure(IllegalStateException(msg))
        }

        onProgress("در حال بررسی اتصال Tor…")
        var ok = false
        for (i in 0 until 4) {
            if (cancelled) break
            if (reachesInternet()) { ok = true; break }
            delay(2_000)
        }
        if (cancelled) {
            stopProcess()
            return@withContext Result.failure(IllegalStateException(""))
        }
        if (!ok) {
            stopProcess()
            return@withContext Result.failure(IllegalStateException("Tor راه‌اندازی شد ولی ترافیک عبور نکرد"))
        }

        onProgress("در حال راه‌اندازی VPN…")
        VpnController.status.value = VpnStatus.Starting
        context.startService(
            Intent(context, AliVpnService::class.java)
                .setAction(AliVpnService.ACTION_START)
                .putExtra(AliVpnService.EXTRA_SOCKS_ONLY, true)
                // Tor cannot relay UDP DNS, so domain names are mapped and resolved by Tor itself.
                .putExtra(AliVpnService.EXTRA_MAPDNS, true)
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

    /** Copies the country database (if the build included it) next to tor's data. True if it is usable. */
    private fun prepareGeoip(dir: File): Boolean {
        for (name in listOf("geoip", "geoip6")) {
            val target = File(dir, name)
            if (target.exists()) continue
            try {
                context.assets.open("tor/$name").use { input -> target.outputStream().use { input.copyTo(it) } }
            } catch (e: Exception) {
                // Missing file: the US-only exit option is skipped.
            }
        }
        return File(dir, "geoip").exists() && File(dir, "geoip6").exists()
    }

    private fun writeTorrc(bridges: List<String>): File {
        val dir = File(context.filesDir, "tor").apply { mkdirs() }
        val sb = StringBuilder()
        sb.appendLine("DataDirectory ${dir.absolutePath}/data")
        sb.appendLine("SocksPort 127.0.0.1:${XrayConfigBuilder.SOCKS_PORT}")
        sb.appendLine("ClientOnly 1")
        sb.appendLine("AvoidDiskWrites 1")
        sb.appendLine("Log notice stdout")
        if (prepareGeoip(dir)) {
            sb.appendLine("GeoIPFile ${File(dir, "geoip").absolutePath}")
            sb.appendLine("GeoIPv6File ${File(dir, "geoip6").absolutePath}")
            // Exit through the USA.
            sb.appendLine("ExitNodes {us}")
            sb.appendLine("StrictNodes 1")
        }
        if (bridges.isNotEmpty()) {
            sb.appendLine("UseBridges 1")
            val lyrebird = lib("liblyrebird.so")
            if (lyrebird.exists()) sb.appendLine("ClientTransportPlugin obfs4,meek_lite exec ${lyrebird.absolutePath}")
            val snowflake = lib("libsnowflake.so")
            if (snowflake.exists()) sb.appendLine("ClientTransportPlugin snowflake exec ${snowflake.absolutePath}")
            val webtunnel = lib("libwebtunnel.so")
            if (webtunnel.exists()) sb.appendLine("ClientTransportPlugin webtunnel exec ${webtunnel.absolutePath}")
            bridges.forEach { sb.appendLine("Bridge $it") }
        }
        val file = File(dir, "torrc")
        file.writeText(sb.toString())
        return file
    }

    private fun launch(tor: File, torrc: File): Process {
        val p = ProcessBuilder(tor.absolutePath, "-f", torrc.absolutePath)
            .directory(context.filesDir)
            .redirectErrorStream(true)
            .start()
        val t = Thread {
            try {
                p.inputStream.bufferedReader().forEachLine { line ->
                    BOOTSTRAP.find(line)?.groupValues?.get(1)?.toIntOrNull()?.let { bootstrap = it }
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

    private fun lastLine(): String = synchronized(tail) {
        tail.lastOrNull { it.contains("[err]") || it.contains("[warn]") } ?: tail.lastOrNull { it.isNotBlank() }
    }.orEmpty().take(120)

    /** Process.isAlive needs API 26; the app supports API 24. */
    private fun alive(p: Process): Boolean = try {
        p.exitValue()
        false
    } catch (e: IllegalThreadStateException) {
        true
    }

    /** Real request through Tor's SOCKS port. HTTPS to a plain IP, so no DNS is needed. */
    private fun reachesInternet(): Boolean = runCatching {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfigBuilder.SOCKS_PORT))
        val c = URL("https://1.1.1.1/").openConnection(proxy) as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 15_000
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
        context.stopService(Intent(context, AliVpnService::class.java))
    }
}

/** Tor bridge lines the user added (one per line, without the word "Bridge"). */
object TorBridgeStore {
    private const val PREFS = "tor_bridges"
    private const val KEY = "lines"

    fun load(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** Replaces the saved bridges with the usable lines of [text]. Returns how many were saved. */
    fun save(context: Context, text: String): Int {
        val lines = text.lines()
            .map { it.trim().removePrefix("Bridge ").removePrefix("bridge ").trim() }
            .filter { line -> line.isNotEmpty() && !line.startsWith("#") && line.contains(' ') && line.none { c -> c.isISOControl() } }
            .distinct()
            .take(20)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, lines.joinToString("\n")).apply()
        return lines.size
    }
}
