package com.alitamim.alivpn

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alitamim.alivpn.core.ConfigRepository
import com.alitamim.alivpn.core.GeoIp
import com.alitamim.alivpn.core.ManualConfigStore
import com.alitamim.alivpn.core.ServerTester
import com.alitamim.alivpn.core.SubscriptionStore
import com.alitamim.alivpn.core.VlessServer
import com.alitamim.alivpn.core.VpnEngine
import com.alitamim.alivpn.core.XrayVpnEngine
import com.alitamim.alivpn.vpn.VpnController
import com.alitamim.alivpn.vpn.VpnStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Phase { Idle, Searching, Connecting, Connected, Failed }
enum class LogKind { Info, Ok, Warn, Error }

data class LogLine(val text: String, val kind: LogKind)

data class HomeUiState(
    val phase: Phase = Phase.Idle,
    val title: String = "قطع است",
    val logs: List<LogLine> = emptyList(),
    val canSwitch: Boolean = false,
    val permissionRequest: Intent? = null
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private companion object {
        const val MAX_ATTEMPTS = 6
        const val CONNECTIVITY_URL = "https://www.gstatic.com/generate_204"
        const val INSTAGRAM_URL = "https://www.instagram.com/"
        const val TWITTER_URL = "https://x.com/"
    }

    private val engine: VpnEngine = XrayVpnEngine(app)
    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    private val _manualCount = MutableStateFlow(ManualConfigStore.load(app).size)
    /** How many hand-pasted configs are saved. */
    val manualCount: StateFlow<Int> = _manualCount.asStateFlow()

    private var ranked: List<Pair<VlessServer, Int>> = emptyList()
    private var index = 0
    private var job: Job? = null

    init {
        // If the VPN dies by itself (revoked, killed), reflect it in the UI.
        viewModelScope.launch {
            VpnController.status.collect { st ->
                if (st is VpnStatus.Stopped && _ui.value.phase == Phase.Connected) {
                    _ui.update { it.copy(phase = Phase.Idle, title = "قطع است") }
                    log("اتصال VPN قطع شد", LogKind.Warn)
                }
            }
        }
    }

    /** Saves configs pasted by the user and returns a short message for a toast. */
    fun addManual(text: String): String {
        val r = ManualConfigStore.add(getApplication(), text)
        _manualCount.value = ManualConfigStore.load(getApplication()).size
        if (r.added.isNotEmpty()) {
            // Put them first in the current list so "next server" and the next connect use them.
            if (ranked.isNotEmpty()) {
                ranked = r.added.map { it to 0 } +
                    ranked.filter { p -> r.added.none { it.key == p.first.key } }
                if (_ui.value.phase != Phase.Connected) index = 0
                _ui.update { it.copy(canSwitch = ranked.size > 1) }
            }
            log("${r.added.size} کانفیگ دستی اضافه شد", LogKind.Ok)
        }
        val parts = ArrayList<String>()
        if (r.added.isNotEmpty()) parts.add("${r.added.size} کانفیگ ذخیره شد")
        if (r.duplicates > 0) parts.add("${r.duplicates} تکراری")
        if (r.invalid > 0) parts.add("${r.invalid} لینک نامعتبر")
        return if (parts.isEmpty()) "لینک معتبر پیدا نشد" else parts.joinToString(" • ")
    }

    fun toggle() {
        if (_ui.value.phase == Phase.Idle || _ui.value.phase == Phase.Failed) connect() else disconnect()
    }

    fun nextServer() {
        if (ranked.isEmpty()) return
        index = (index + 1) % ranked.size
        launchConnect()
    }

    fun permissionConsumed() {
        _ui.update { it.copy(permissionRequest = null) }
    }

    fun permissionDenied() {
        _ui.update { it.copy(phase = Phase.Failed, title = "ناموفق") }
        log("مجوز VPN داده نشد", LogKind.Error)
    }

    private fun connect() {
        val permission = VpnService.prepare(getApplication())
        if (permission != null) {
            _ui.update { it.copy(permissionRequest = permission) }
            return
        }
        index = 0
        launchConnect()
    }

    private fun disconnect() {
        job?.cancel()
        engine.stop()
        _ui.update { it.copy(phase = Phase.Idle, title = "قطع است") }
        log("اتصال قطع شد", LogKind.Info)
    }

    private fun launchConnect() {
        job?.cancel()
        job = viewModelScope.launch {
            engine.stop()
            if (ranked.isEmpty()) {
                _ui.update { it.copy(phase = Phase.Searching, title = "در حال جستجوی بهترین سرور...") }
                // Subscriptions are read again every time, so new configs arrive automatically.
                if (SubscriptionStore.urls(getApplication()).isNotEmpty()) {
                    log("در حال به‌روزرسانی اشتراک‌ها...", LogKind.Info)
                    val fresh = SubscriptionStore.refreshAll(getApplication())
                    if (fresh > 0) log("$fresh کانفیگ جدید از اشتراک اضافه شد", LogKind.Ok)
                }
                val manual = ManualConfigStore.load(getApplication())
                if (manual.isNotEmpty()) log("${manual.size} کانفیگ دستی در ابتدای فهرست", LogKind.Ok)
                log("دریافت کانفیگ‌ها از کانال‌های تلگرام...", LogKind.Info)
                val servers = ConfigRepository.fetch()
                if (servers.isEmpty() && manual.isEmpty()) {
                    fail("کانفیگی دریافت نشد؛ اینترنت را بررسی کنید")
                    return@launch
                }
                var auto: List<Pair<VlessServer, Int>> = emptyList()
                if (servers.isNotEmpty()) {
                    val vless = servers.count { it.proto == "vless" }
                    val trojan = servers.count { it.proto == "trojan" }
                    val ss = servers.count { it.proto == "ss" }
                    log("${servers.size} کانفیگ دریافت شد (VLESS $vless • Trojan $trojan • SS $ss)", LogKind.Ok)
                    log("تست سرعت روی ۲۰ سرور (موج‌به‌موج)...", LogKind.Info)
                    auto = ServerTester.rank(servers) { done, total, alive ->
                        log("تست $done از $total • سالم: $alive", LogKind.Info)
                    }
                }
                // Exit through the USA when possible: servers in the US go first (best ping first inside each group).
                if (auto.isNotEmpty()) {
                    val countries = GeoIp.countries(auto.map { it.first.host })
                    val usFirst = auto.partition { countries[it.first.host] == "US" }
                    if (usFirst.first.isNotEmpty()) {
                        log("${usFirst.first.size} سرور آمریکا پیدا شد؛ اول آن‌ها امتحان می‌شوند", LogKind.Ok)
                        auto = usFirst.first + usFirst.second
                    } else {
                        log("سرور آمریکایی پیدا نشد؛ سریع‌ترین سرور انتخاب می‌شود", LogKind.Warn)
                    }
                }
                // Manual configs go first (ping 0 = not tested), then the tested automatic ones.
                ranked = manual.map { it to 0 } +
                    auto.filter { a -> manual.none { it.key == a.first.key } }
                if (ranked.isEmpty()) {
                    fail("هیچ سرور سالمی پیدا نشد")
                    return@launch
                }
                _ui.update { it.copy(canSwitch = ranked.size > 1) }
            }

            var attempts = 0
            while (attempts < MAX_ATTEMPTS) {
                val (server, ping) = ranked[index % ranked.size]
                _ui.update { it.copy(phase = Phase.Connecting, title = "در حال اتصال...") }
                val pingText = if (ping == 0) "کانفیگ دستی" else "پینگ ${ping}ms"
                log("راه‌اندازی تونل روی ${server.label} ($pingText)", LogKind.Warn)

                val started = engine.start(server)
                if (started.isSuccess) {
                    val real = ServerTester.probeViaProxy(CONNECTIVITY_URL)
                    if (real != null) {
                        _ui.update { it.copy(phase = Phase.Connected, title = "متصل • ${server.label} (${real}ms)") }
                        log("متصل و تایید شد: ${server.label} • پینگ واقعی ${real}ms", LogKind.Ok)
                        val ig = async { ServerTester.probeViaProxy(INSTAGRAM_URL) }
                        val tw = async { ServerTester.probeViaProxy(TWITTER_URL) }
                        log("تست مسیر زنده: اینستاگرام ${fmt(ig.await())} • توییتر ${fmt(tw.await())}", LogKind.Ok)
                        return@launch
                    }
                    log("اینترنت از این سرور عبور نکرد؛ سرور بعدی...", LogKind.Warn)
                } else {
                    log(started.exceptionOrNull()?.message ?: "اتصال ناموفق بود", LogKind.Error)
                }
                engine.stop()
                delay(400)
                index++
                attempts++
            }
            fail("هیچ‌کدام از سرورهای امتحان‌شده وصل نشدند")
        }
    }

    private fun fmt(ms: Int?): String = if (ms == null) "✗" else "✓ ${ms}ms"

    private fun fail(msg: String) {
        _ui.update { it.copy(phase = Phase.Failed, title = "ناموفق") }
        log(msg, LogKind.Error)
    }

    private fun log(text: String, kind: LogKind) {
        _ui.update { it.copy(logs = (it.logs + LogLine(text, kind)).takeLast(60)) }
    }
}
