package com.alitamim.alivpn

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alitamim.alivpn.core.ConfigRepository
import com.alitamim.alivpn.core.ManualConfigStore
import com.alitamim.alivpn.core.ServerTester
import com.alitamim.alivpn.core.UserServers
import com.alitamim.alivpn.core.VlessServer
import com.alitamim.alivpn.core.VpnEngine
import com.alitamim.alivpn.core.XrayVpnEngine
import com.alitamim.alivpn.core.WarpVpnEngine
import com.alitamim.alivpn.vpn.VpnController
import com.alitamim.alivpn.vpn.VpnStatus
import kotlinx.coroutines.CancellationException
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
        const val PREFERRED_COUNTRY = "US"
        const val CONNECTIVITY_URL = "https://www.gstatic.com/generate_204"
        const val INSTAGRAM_URL = "https://www.instagram.com/"
        const val TWITTER_URL = "https://x.com/"
    }

    private val engine: VpnEngine = XrayVpnEngine(app)
    private val warpEngine = WarpVpnEngine(app)
    private val _warpMode = MutableStateFlow(false)
    val warpMode: StateFlow<Boolean> = _warpMode.asStateFlow()


    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    fun selectWarpMode(enabled: Boolean) {
        if (_ui.value.phase == Phase.Connected || _ui.value.phase == Phase.Connecting || _ui.value.phase == Phase.Searching) return
        _warpMode.value = enabled
        _ui.update { it.copy(canSwitch = !enabled && ranked.size > 1) }
    }

    private val _manualCount = MutableStateFlow(ManualConfigStore.load(app).size)
    val manualCount: StateFlow<Int> = _manualCount.asStateFlow()

    private var ranked: List<Pair<VlessServer, Int>> = emptyList()
    private var index = 0
    private var job: Job? = null

    init {
        viewModelScope.launch {
            VpnController.status.collect { status ->
                if (status is VpnStatus.Stopped && _ui.value.phase == Phase.Connected) {
                    _ui.update { it.copy(phase = Phase.Idle, title = "قطع است") }
                    log("اتصال VPN قطع شد", LogKind.Warn)
                }
            }
        }
    }

    fun addManual(text: String): String {
        val result = ManualConfigStore.add(getApplication(), text)
        _manualCount.value = ManualConfigStore.load(getApplication()).size
        if (result.added.isNotEmpty()) {
            if (ranked.isNotEmpty()) {
                ranked = result.added.map { it to 0 } +
                    ranked.filter { existing -> result.added.none { it.key == existing.first.key } }
                if (_ui.value.phase != Phase.Connected) index = 0
                _ui.update { it.copy(canSwitch = ranked.size > 1) }
            }
            log("${result.added.size} کانفیگ دستی اضافه شد", LogKind.Ok)
        }
        val messages = ArrayList<String>()
        if (result.added.isNotEmpty()) messages.add("${result.added.size} کانفیگ ذخیره شد")
        if (result.duplicates > 0) messages.add("${result.duplicates} تکراری")
        if (result.vmess > 0) messages.add("${result.vmess} لینک vmess پشتیبانی نمی‌شود")
        if (result.invalid > 0) messages.add("${result.invalid} لینک نامعتبر")
        return if (messages.isEmpty()) "لینک معتبر پیدا نشد" else messages.joinToString(" • ")
    }

    fun toggle() {
        if (_ui.value.phase == Phase.Idle || _ui.value.phase == Phase.Failed) connect() else disconnect()
    }

    fun nextServer() {
        if (ranked.isEmpty()) return
        index = (index + 1) % ranked.size
        // The user asked for a different server, so take the first one that works.
        launchConnect(preferCountry = false)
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
        warpEngine.stop()
        _ui.update { it.copy(phase = Phase.Idle, title = "قطع است") }
        log("اتصال قطع شد", LogKind.Info)
    }

    private fun launchConnect(preferCountry: Boolean = true) {
        job?.cancel()
        job = viewModelScope.launch {
            if (_warpMode.value) {
                engine.stop()
                _ui.update { it.copy(phase = Phase.Connecting, title = "در حال اتصال به WARP...") }
                log("راه‌اندازی تونل Cloudflare WARP...", LogKind.Info)
                val result = try {
                    warpEngine.start()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Result.failure(error)
                }
                if (result.isSuccess) {
                    _ui.update { it.copy(phase = Phase.Connected, title = "متصل • Cloudflare WARP", canSwitch = false) }
                    log("تونل WARP برقرار شد", LogKind.Ok)
                } else {
                    fail(result.exceptionOrNull()?.message ?: "اتصال WARP ناموفق بود")
                }
                return@launch
            }
            warpEngine.stop()
            engine.stop()
            if (ranked.isEmpty()) {
                val manual = ManualConfigStore.load(getApplication())
                _ui.update { it.copy(phase = Phase.Searching, title = "در حال جستجوی بهترین سرور...") }
                if (manual.isNotEmpty()) log("${manual.size} کانفیگ دستی در ابتدای فهرست", LogKind.Ok)
                val own = UserServers.reachable()
                log("${own.size} سرور داخلی پاسخ داد", LogKind.Info)
                log("دریافت کانفیگ‌ها از کانال‌های تلگرام...", LogKind.Info)

                val servers = try {
                    ConfigRepository.fetch()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    log("خطا در دریافت فهرست؛ کانفیگ‌های ذخیره‌شده بررسی می‌شوند", LogKind.Warn)
                    emptyList()
                }

                if (servers.isEmpty() && manual.isEmpty() && own.isEmpty()) {
                    fail("کانفیگی دریافت نشد؛ اینترنت یا دسترسی تلگرام را بررسی کنید")
                    return@launch
                }

                var automatic: List<Pair<VlessServer, Int>> = emptyList()
                if (servers.isNotEmpty()) {
                    val vless = servers.count { it.proto == "vless" }
                    val vmess = servers.count { it.proto == "vmess" }
                    val trojan = servers.count { it.proto == "trojan" }
                    val shadowsocks = servers.count { it.proto == "ss" }
                    log(
                        "${servers.size} کانفیگ دریافت شد (VLESS $vless • VMess $vmess • Trojan $trojan • SS $shadowsocks)",
                        LogKind.Ok
                    )
                    log("تست سرعت روی ۲۰ سرور (موج‌به‌موج)...", LogKind.Info)
                    automatic = try {
                        ServerTester.rank(servers) { done, total, alive ->
                            log("تست $done از $total • سالم: $alive", LogKind.Info)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        log("تست خودکار سرورها کامل نشد؛ کانفیگ‌های دستی حفظ شدند", LogKind.Warn)
                        emptyList()
                    }
                }

                ranked = (manual.map { it to 0 } + own + automatic).distinctBy { it.first.key }
                if (ranked.isEmpty()) {
                    fail("هیچ سرور سالمی پیدا نشد")
                    return@launch
                }
                _ui.update { it.copy(canSwitch = ranked.size > 1) }
            }

            var attempts = 0
            // A server that works but is not in the preferred country.
            var fallback: Int? = null
            while (attempts < MAX_ATTEMPTS) {
                val current = index % ranked.size
                val (server, ping) = ranked[current]
                val real = tryServer(server, ping)
                if (real != null) {
                    val country = ServerTester.exitCountry()
                    val keepLooking = preferCountry && country != null && country != PREFERRED_COUNTRY &&
                        attempts < MAX_ATTEMPTS - 1 && ranked.size > 1
                    if (!keepLooking) {
                        connected(server, real, country)
                        return@launch
                    }
                    if (fallback == null) fallback = current
                    log("خروجی این سرور $country است؛ جستجوی سرور آمریکا...", LogKind.Info)
                }
                engine.stop()
                delay(400)
                index++
                attempts++
            }
            fallback?.let {
                index = it
                val (server, ping) = ranked[it]
                val real = tryServer(server, ping)
                if (real != null) {
                    log("سرور آمریکا پیدا نشد؛ به سرور سالم قبلی وصل شدیم", LogKind.Warn)
                    connected(server, real, ServerTester.exitCountry())
                    return@launch
                }
                engine.stop()
            }
            fail("هیچ‌کدام از سرورهای امتحان‌شده وصل نشدند")
        }
    }

    /** Starts the tunnel on [server]; returns the real delay in ms, or null if no traffic passes. */
    private suspend fun tryServer(server: VlessServer, ping: Int): Int? {
        _ui.update { it.copy(phase = Phase.Connecting, title = "در حال اتصال...") }
        val pingText = if (ping == 0) "کانفیگ دستی" else "پینگ ${ping}ms"
        log("راه‌اندازی تونل روی ${server.label} ($pingText)", LogKind.Warn)

        val started = try {
            engine.start(server)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
        if (started.isFailure) {
            log(started.exceptionOrNull()?.message ?: "اتصال ناموفق بود", LogKind.Error)
            return null
        }
        val real = ServerTester.probeViaProxy(CONNECTIVITY_URL)
        if (real == null) log("اینترنت از این سرور عبور نکرد؛ سرور بعدی...", LogKind.Warn)
        return real
    }

    private suspend fun connected(server: VlessServer, real: Int, country: String?) {
        val where = country?.let { " • $it" } ?: ""
        _ui.update { it.copy(phase = Phase.Connected, title = "متصل • ${server.label}$where (${real}ms)") }
        log("متصل و تایید شد: ${server.label}$where • پینگ واقعی ${real}ms", LogKind.Ok)
        kotlinx.coroutines.coroutineScope {
            val instagram = async { ServerTester.probeViaProxy(INSTAGRAM_URL) }
            val twitter = async { ServerTester.probeViaProxy(TWITTER_URL) }
            log("تست مسیر زنده: اینستاگرام ${fmt(instagram.await())} • توییتر ${fmt(twitter.await())}", LogKind.Ok)
        }
    }

    private fun fmt(ms: Int?): String = if (ms == null) "✗" else "✓ ${ms}ms"

    private fun fail(message: String) {
        _ui.update { it.copy(phase = Phase.Failed, title = "ناموفق") }
        log(message, LogKind.Error)
    }

    private fun log(message: String, kind: LogKind) {
        _ui.update { it.copy(logs = (it.logs + LogLine(message, kind)).takeLast(60)) }
    }
}
