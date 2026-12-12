package com.alitamim.alivpn

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alitamim.alivpn.core.ConfigRepository
import com.alitamim.alivpn.core.ConfigStore
import com.alitamim.alivpn.core.ManualImport
import com.alitamim.alivpn.core.ServerTester
import com.alitamim.alivpn.core.VlessServer
import com.alitamim.alivpn.core.VpnEngine
import com.alitamim.alivpn.core.XrayConfigBuilder
import com.alitamim.alivpn.core.XrayVpnEngine
import com.alitamim.alivpn.vpn.VpnController
import com.alitamim.alivpn.vpn.VpnStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Proxy
import kotlin.coroutines.cancellation.CancellationException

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

class HomeViewModel(private val app: Application) : AndroidViewModel(app) {
    private companion object {
        const val MAX_ATTEMPTS = 8
        const val CONNECTIVITY_URL = "https://www.gstatic.com/generate_204"
        const val CONNECTIVITY_URL_2 = "https://cp.cloudflare.com/generate_204"
        const val INSTAGRAM_URL = "https://www.instagram.com/"
        const val TWITTER_URL = "https://x.com/"
    }

    private val engine: VpnEngine = XrayVpnEngine(app)
    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    private var ranked: List<Pair<VlessServer, Int>> = emptyList()
    private var index = 0
    private var job: Job? = null
    private var bgJob: Job? = null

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

    /** The "add config" dialog: links, subscription URLs, channels or a whole Xray JSON. */
    fun addManual(text: String) {
        viewModelScope.launch {
            val proxy = if (_ui.value.phase == Phase.Connected) socksProxy() else null
            val r = ManualImport.process(app, text, proxy)
            log(r.message, if (r.ok) LogKind.Ok else LogKind.Warn)
            val fresh = r.servers.filter { s -> ranked.none { it.first.key == s.key } }.take(50)
            if (fresh.isEmpty()) return@launch
            log("تست واقعی ${fresh.size} کانفیگ اضافه‌شده...", LogKind.Info)
            val good = ServerTester.rankReal(app, fresh, fresh.size, 10, Int.MAX_VALUE)
            if (good.isEmpty()) {
                log("هیچ‌کدام از کانفیگ‌های اضافه‌شده کار نکرد", LogKind.Warn)
                return@launch
            }
            ranked = good + ranked
            if (_ui.value.phase == Phase.Connected) index += good.size else index = 0
            _ui.update { it.copy(canSwitch = ranked.size > 1) }
            log("${good.size} کانفیگ سالم به لیست اضافه شد ✓", LogKind.Ok)
        }
    }

    private fun socksProxy() =
        Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", XrayConfigBuilder.SOCKS_PORT))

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
        bgJob?.cancel()
        engine.stop()
        _ui.update { it.copy(phase = Phase.Idle, title = "قطع است") }
        log("اتصال قطع شد", LogKind.Info)
    }

    private fun launchConnect() {
        job?.cancel()
        bgJob?.cancel()
        job = viewModelScope.launch {
            engine.stop()
            if (ranked.isEmpty()) {
                _ui.update { it.copy(phase = Phase.Searching, title = "در حال جستجوی بهترین سرور...") }
                if (!findServers()) return@launch
            }
            connectLoop()
        }
    }

    /**
     * Step 1: really test the user's own configs + the built-in strong server + last working ones.
     * Step 2 (only if none works): fetch the channels and really test the newest configs.
     */
    private suspend fun findServers(): Boolean {
        val tested = HashSet<String>()
        val own = ConfigRepository.ownServers(app)
        own.forEach { tested.add(it.key) }
        log("تست واقعی ${own.size} کانفیگ اختصاصی...", LogKind.Info)
        var found = ServerTester.rankReal(app, own, own.size, 10, 1) { done, total, alive ->
            log("تست $done از $total • سالم: $alive", LogKind.Info)
        }

        if (found.isEmpty()) {
            log("دریافت کانفیگ‌ها از کانال‌های تلگرام...", LogKind.Info)
            val fetched = ConfigRepository.fetch(app, null).filter { it.key !in tested }
            if (fetched.isEmpty()) {
                fail("کانفیگی دریافت نشد؛ شاید تلگرام و گیت‌هاب فیلتر است. با دکمه «افزودن کانفیگ» یک کانفیگ دستی بدهید")
                return false
            }
            val vless = fetched.count { it.proto == "vless" }
            val trojan = fetched.count { it.proto == "trojan" }
            val ss = fetched.count { it.proto == "ss" }
            log("${fetched.size} کانفیگ دریافت شد (VLESS $vless • Trojan $trojan • SS $ss)", LogKind.Ok)
            log("تست واقعی روی ${minOf(40, fetched.size)} سرور (موج‌به‌موج)...", LogKind.Info)
            found = ServerTester.rankReal(app, fetched, 40, 10, 3) { done, total, alive ->
                log("تست $done از $total • سالم: $alive", LogKind.Info)
            }
        }

        if (found.isEmpty()) {
            fail("هیچ سرور سالمی پیدا نشد؛ یک کانفیگ دستی اضافه کنید")
            return false
        }
        ranked = found
        _ui.update { it.copy(canSwitch = ranked.size > 1) }
        return true
    }

    private suspend fun connectLoop() {
        var attempts = 0
        val maxAttempts = minOf(MAX_ATTEMPTS, ranked.size)
        while (attempts < maxAttempts) {
            val (server, ping) = ranked[index % ranked.size]
            _ui.update { it.copy(phase = Phase.Connecting, title = "در حال اتصال...") }
            log("راه‌اندازی تونل روی ${server.label} (پینگ ${ping}ms)", LogKind.Warn)

            val started = engine.start(server)
            if (started.isSuccess) {
                val real = ServerTester.probeViaProxy(CONNECTIVITY_URL)
                    ?: ServerTester.probeViaProxy(CONNECTIVITY_URL_2)
                if (real != null) {
                    _ui.update { it.copy(phase = Phase.Connected, title = "متصل • ${server.label} (${real}ms)") }
                    log("متصل و تایید شد: ${server.label} • پینگ واقعی ${real}ms", LogKind.Ok)
                    if (server.raw.isNotEmpty()) ConfigStore.add(app, ConfigStore.GOOD, server.raw, 30)
                    val (ig, tw) = coroutineScope {
                        val a = async { ServerTester.probeViaProxy(INSTAGRAM_URL) }
                        val b = async { ServerTester.probeViaProxy(TWITTER_URL) }
                        Pair(a.await(), b.await())
                    }
                    log("تست مسیر زنده: اینستاگرام ${fmt(ig)} • توییتر ${fmt(tw)}", LogKind.Ok)
                    refreshInBackground()
                    return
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
        ranked = emptyList()
        _ui.update { it.copy(canSwitch = false) }
    }

    /**
     * After connecting: downloads the channels THROUGH the tunnel (so a filtered t.me works),
     * really tests the new configs and appends the working ones to the "next server" list.
     */
    private fun refreshInBackground() {
        bgJob?.cancel()
        bgJob = viewModelScope.launch {
            try {
                log("دریافت کانفیگ‌های تازه از کانال‌ها (از مسیر VPN)...", LogKind.Info)
                val fresh = ConfigRepository.fetch(app, socksProxy())
                val known = ranked.map { it.first.key }.toSet()
                val candidates = fresh.filter { it.key !in known }
                if (candidates.isEmpty()) {
                    log("کانفیگ تازه‌ای پیدا نشد", LogKind.Info)
                    return@launch
                }
                log("${candidates.size} کانفیگ تازه؛ تست واقعی...", LogKind.Info)
                val good = ServerTester.rankReal(app, candidates, 40, 10, 12)
                if (good.isEmpty()) {
                    log("کانفیگ تازه‌ی سالمی پیدا نشد", LogKind.Info)
                    return@launch
                }
                ranked = ranked + good
                _ui.update { it.copy(canSwitch = ranked.size > 1) }
                val raws = ranked.map { it.first.raw }.filter { it.isNotEmpty() }.take(30)
                ConfigStore.set(app, ConfigStore.GOOD, raws)
                log("${good.size} سرور سریع و سالم خودکار اضافه شد (کل: ${ranked.size})", LogKind.Ok)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // background work only; ignore
            }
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
