package com.alitamim.alivpn

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alitamim.alivpn.core.ConfigRepository
import com.alitamim.alivpn.core.ServerTester
import com.alitamim.alivpn.core.VlessServer
import com.alitamim.alivpn.core.VpnEngine
import com.alitamim.alivpn.core.WarpRegistrar
import com.alitamim.alivpn.core.XrayConfigBuilder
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
enum class Mode { Xray, Warp }

data class LogLine(val text: String, val kind: LogKind)

data class HomeUiState(
    val phase: Phase = Phase.Idle,
    val mode: Mode = Mode.Xray,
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

    /** Pick the connection mode. Only allowed while disconnected. */
    fun selectMode(mode: Mode) {
        val phase = _ui.value.phase
        if (phase != Phase.Idle && phase != Phase.Failed) return
        _ui.update { it.copy(mode = mode, canSwitch = mode == Mode.Xray && ranked.size > 1) }
    }

    fun toggle() {
        if (_ui.value.phase == Phase.Idle || _ui.value.phase == Phase.Failed) connect() else disconnect()
    }

    fun nextServer() {
        if (_ui.value.mode != Mode.Xray || ranked.isEmpty()) return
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
            if (_ui.value.mode == Mode.Warp) {
                connectWarp()
                return@launch
            }
            if (ranked.isEmpty()) {
                _ui.update { it.copy(phase = Phase.Searching, title = "در حال جستجوی بهترین سرور...") }
                log("دریافت کانفیگ‌ها از کانال‌های تلگرام...", LogKind.Info)
                val servers = ConfigRepository.fetch()
                if (servers.isEmpty()) {
                    fail("کانفیگی دریافت نشد؛ اینترنت را بررسی کنید")
                    return@launch
                }
                val vless = servers.count { it.proto == "vless" }
                val trojan = servers.count { it.proto == "trojan" }
                val ss = servers.count { it.proto == "ss" }
                log("${servers.size} کانفیگ دریافت شد (VLESS $vless • Trojan $trojan • SS $ss)", LogKind.Ok)
                log("تست سرعت روی ۲۰ سرور (موج‌به‌موج)...", LogKind.Info)
                ranked = ServerTester.rank(servers) { done, total, alive ->
                    log("تست $done از $total • سالم: $alive", LogKind.Info)
                }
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
                log("راه‌اندازی تونل روی ${server.label} (پینگ ${ping}ms)", LogKind.Warn)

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

    /** Cloudflare WARP: register a free account once, then tunnel through WireGuard. */
    private suspend fun connectWarp() {
        _ui.update { it.copy(phase = Phase.Searching, title = "در حال آماده‌سازی وارپ...", canSwitch = false) }
        log("دریافت حساب WARP...", LogKind.Info)
        val account = WarpRegistrar.getOrRegister(getApplication())
        if (account.isFailure) {
            fail("ساخت حساب WARP ناموفق: ${account.exceptionOrNull()?.message ?: "خطای شبکه"}")
            return
        }
        _ui.update { it.copy(phase = Phase.Connecting, title = "در حال اتصال...") }
        log("راه‌اندازی تونل WARP", LogKind.Warn)
        val started = engine.startConfig(XrayConfigBuilder.buildWarp(account.getOrThrow()))
        if (started.isFailure) {
            engine.stop()
            fail(started.exceptionOrNull()?.message ?: "اتصال WARP ناموفق بود")
            return
        }
        val real = ServerTester.probeViaProxy(CONNECTIVITY_URL)
        if (real == null) {
            engine.stop()
            fail("اینترنت از WARP عبور نکرد (احتمالاً مسدود است)")
            return
        }
        _ui.update { it.copy(phase = Phase.Connected, title = "متصل • WARP (${real}ms)") }
        log("متصل و تایید شد: WARP • پینگ واقعی ${real}ms", LogKind.Ok)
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
