package com.alitamim.alivpn

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alitamim.alivpn.core.ConfigRepository
import com.alitamim.alivpn.core.ServerTester
import com.alitamim.alivpn.core.VlessServer
import com.alitamim.alivpn.core.VpnEngine
import com.alitamim.alivpn.core.XrayVpnEngine
import kotlinx.coroutines.Job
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
    val canSwitch: Boolean = false
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val engine: VpnEngine = XrayVpnEngine(app)
    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    private var ranked: List<Pair<VlessServer, Int>> = emptyList()
    private var index = 0
    private var job: Job? = null

    fun toggle() {
        if (_ui.value.phase == Phase.Idle || _ui.value.phase == Phase.Failed) connect() else disconnect()
    }

    fun nextServer() {
        if (ranked.isEmpty()) return
        index = (index + 1) % ranked.size
        engine.stop()
        launchConnect()
    }

    private fun connect() {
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
            if (ranked.isEmpty()) {
                _ui.update { it.copy(phase = Phase.Searching, title = "در حال جستجوی بهترین سرور...") }
                log("دریافت کانفیگ‌ها از مخزن...", LogKind.Info)
                val servers = ConfigRepository.fetch()
                if (servers.isEmpty()) {
                    fail("کانفیگی دریافت نشد؛ اینترنت را بررسی کنید")
                    return@launch
                }
                log("${servers.size} کانفیگ VLESS دریافت شد", LogKind.Ok)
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

            val (server, ping) = ranked[index]
            _ui.update { it.copy(phase = Phase.Connecting, title = "در حال اتصال...") }
            log("اتصال به ${server.label} (پینگ ${ping}ms)", LogKind.Info)
            engine.start(server).fold(
                onSuccess = {
                    _ui.update { it.copy(phase = Phase.Connected, title = "متصل • ${server.label} (${ping}ms)") }
                    log("متصل و تایید شد: ${server.label}", LogKind.Ok)
                },
                onFailure = { fail(it.message ?: "اتصال ناموفق بود") }
            )
        }
    }

    private fun fail(msg: String) {
        _ui.update { it.copy(phase = Phase.Failed, title = "ناموفق") }
        log(msg, LogKind.Error)
    }

    private fun log(text: String, kind: LogKind) {
        _ui.update { it.copy(logs = (it.logs + LogLine(text, kind)).takeLast(60)) }
    }
}
