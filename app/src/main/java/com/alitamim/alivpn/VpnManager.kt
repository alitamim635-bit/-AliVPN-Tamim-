package com.alitamim.alivpn

import android.content.Context
import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray

enum class Phase { IDLE, TESTING, CONNECTING, CONNECTED, FAILED }

data class UiState(
    val phase: Phase = Phase.IDLE,
    val message: String = "",
    val error: String = "",
    val serverName: String = "",
    val pingMs: Long = -1L,
    val up: Long = 0L,
    val down: Long = 0L,
    val speed: Long = 0L,
)

/** Process-wide controller: ranking, auto best-ping selection, and the Xray core. */
object VpnManager {
    const val ACTION_START = "com.alitamim.alivpn.START"
    const val ACTION_STOP = "com.alitamim.alivpn.STOP"

    private lateinit var app: Context
    private lateinit var store: ServerStore
    private var inited = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var connectJob: Job? = null
    private var statsJob: Job? = null

    val state = MutableStateFlow(UiState())

    @Volatile
    var pendingConfig: String? = null

    private var ranking: List<PingResult> = emptyList()
    private var index = 0
    private var failures = 0

    val core: CoreController by lazy {
        Libv2ray.newCoreController(object : CoreCallbackHandler {
            override fun startup(): Long = 0L
            override fun shutdown(): Long = 0L
            override fun onEmitStatus(l: Long, s: String?): Long = 0L
        })
    }

    @Synchronized
    fun init(context: Context) {
        if (inited) return
        app = context.applicationContext
        store = ServerStore(app)
        Libv2ray.initCoreEnv(app.filesDir.absolutePath, java.util.UUID.randomUUID().toString())
        inited = true
    }

    // ---------- public API used by the UI ----------

    fun connect() {
        if (connectJob?.isActive == true) return
        connectJob = scope.launch { runConnect() }
    }

    fun disconnect() {
        val before = state.value.phase
        connectJob?.cancel()
        statsJob?.cancel()
        state.value = UiState()
        if (before == Phase.CONNECTED || before == Phase.CONNECTING) {
            try {
                app.startService(Intent(app, AliVpnService::class.java).setAction(ACTION_STOP))
            } catch (e: Exception) {
                // service not running
            }
        }
    }

    /** Switch to the next best server (re-tests everything if no ranking exists). */
    fun next() {
        if (ranking.size > 1 && state.value.phase != Phase.TESTING) {
            index = (index + 1) % ranking.size
            failures = 0
            launchTunnel()
        } else {
            connect()
        }
    }

    fun importText(text: String): Int = store.add(ConfigParser.extractLinks(text))

    fun refreshFromChannels() {
        scope.launch {
            toast("در حال دریافت کانفیگ از کانال‌ها…")
            val n = fetchAndStore()
            toast(if (n > 0) "$n کانفیگ جدید اضافه شد" else "کانفیگ جدیدی دریافت نشد")
        }
    }

    // ---------- callbacks from AliVpnService ----------

    fun onTunnelStarted() {
        failures = 0
        state.update { it.copy(phase = Phase.CONNECTED, message = "متصل", error = "", up = 0L, down = 0L, speed = 0L) }
        startStats()
    }

    fun onTunnelFailed(reason: String) {
        statsJob?.cancel()
        failures++
        if (failures < 3 && index + 1 < ranking.size) {
            index++
            launchTunnel()
        } else {
            fail("هیچ‌کدام از سرورهای امتحان‌شده وصل نشدند")
        }
    }

    fun onServiceStopped() {
        statsJob?.cancel()
        state.update { if (it.phase == Phase.CONNECTED || it.phase == Phase.CONNECTING) UiState() else it }
    }

    fun stopCore() {
        try {
            if (core.isRunning) core.stopLoop()
        } catch (e: Exception) {
            // already stopped
        }
    }

    // ---------- internals ----------

    private fun loadEntries(): List<ServerEntry> =
        store.links().mapNotNull { ConfigParser.parse(it) }.take(120)

    private suspend fun fetchAndStore(): Int =
        withContext(Dispatchers.IO) { store.add(ChannelFetcher.fetchAll()) }

    private suspend fun toast(m: String) {
        withContext(Dispatchers.Main) { Toast.makeText(app, m, Toast.LENGTH_LONG).show() }
    }

    private suspend fun runConnect() {
        failures = 0
        state.value = UiState(phase = Phase.TESTING, message = "در حال آماده‌سازی…")
        var fetched = false
        while (true) {
            var entries = loadEntries()
            if (entries.isEmpty() && !fetched) {
                fetched = true
                state.update { it.copy(message = "دریافت کانفیگ از کانال‌ها…") }
                fetchAndStore()
                entries = loadEntries()
            }
            if (entries.isEmpty()) {
                fail("کانفیگی وجود ندارد؛ با دکمه + کانفیگ اضافه کنید")
                return
            }
            val r = PingTester.rank(entries) { m -> state.update { it.copy(message = m) } }
            if (r.isNotEmpty()) {
                ranking = r
                index = 0
                launchTunnel()
                return
            }
            if (!fetched) {
                fetched = true
                state.update { it.copy(message = "دریافت کانفیگ تازه…") }
                fetchAndStore()
                continue
            }
            fail("هیچ‌کدام از سرورهای امتحان‌شده وصل نشدند")
            return
        }
    }

    private fun launchTunnel() {
        val r = ranking.getOrNull(index)
        if (r == null) {
            fail("سروری برای اتصال نیست")
            return
        }
        state.update {
            it.copy(
                phase = Phase.CONNECTING,
                message = "در حال اتصال…",
                error = "",
                serverName = r.server.protocol.uppercase() + " • " + r.server.host,
                pingMs = r.delayMs,
            )
        }
        scope.launch(Dispatchers.IO) {
            try {
                pendingConfig = ConfigBuilder.runConfig(ConfigBuilder.resolved(r.server.outbound))
                app.startService(Intent(app, AliVpnService::class.java).setAction(ACTION_START))
            } catch (e: Exception) {
                fail("شروع سرویس ممکن نشد")
            }
        }
    }

    private fun fail(msg: String) {
        statsJob?.cancel()
        state.value = UiState(phase = Phase.FAILED, message = "ناموفق", error = msg)
    }

    private fun startStats() {
        statsJob?.cancel()
        statsJob = scope.launch {
            try {
                core.queryAllOutboundTrafficStats()
            } catch (e: Exception) {
                // ignore
            }
            while (isActive) {
                delay(1000L)
                if (!core.isRunning) continue
                var du = 0L
                var dd = 0L
                try {
                    for (e in core.queryAllOutboundTrafficStats().split(';')) {
                        val p = e.split(',')
                        if (p.size == 3 && p[0] == "proxy") {
                            val v = p[2].toLongOrNull() ?: 0L
                            if (p[1] == "uplink") du += v else if (p[1] == "downlink") dd += v
                        }
                    }
                } catch (e: Exception) {
                    // ignore
                }
                state.update {
                    if (it.phase == Phase.CONNECTED) it.copy(up = it.up + du, down = it.down + dd, speed = du + dd) else it
                }
            }
        }
    }
}
