package com.alitamim.alivpn

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alitamim.alivpn.core.MasqueVpnEngine
import com.alitamim.alivpn.core.TorVpnEngine
import com.alitamim.alivpn.core.WarpVpnEngine
import com.alitamim.alivpn.core.XrayVpnEngine
import com.alitamim.alivpn.vpn.VpnController
import com.alitamim.alivpn.vpn.VpnStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Connects the home screen to the engines.
 * WireGuard (WARP), MASQUE (WARP over QUIC) and Tor run from here; Xray opens the config screen
 * (HomeScreen). The Psiphon page is still in the project but its chip is not enabled.
 */
class JabalViewModel(app: Application) : AndroidViewModel(app) {
    private val warp = WarpVpnEngine(app)
    private val masque = MasqueVpnEngine(app)
    private val tor = TorVpnEngine(app)
    private val xray = XrayVpnEngine(app)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val connected: StateFlow<Boolean> = VpnController.status
        .map { it is VpnStatus.Running }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val readyModes = setOf(JabalMode.WIREGUARD, JabalMode.MASQUE, JabalMode.TOR, JabalMode.XRAY)

    fun isActive(): Boolean {
        val s = VpnController.status.value
        return s is VpnStatus.Running || s is VpnStatus.Starting
    }

    /** True while a connection attempt is still searching (its messages start with "در حال"). */
    fun isSearching(): Boolean = _message.value?.startsWith("در حال") == true

    /** Null if the VPN permission is already granted, otherwise the system dialog intent. */
    fun permissionIntent(): Intent? = VpnService.prepare(getApplication())

    fun toggle(mode: JabalMode) {
        // Also covers "still searching": tapping again cancels it.
        if (isActive() || isSearching()) {
            warp.stop()
            masque.stop()
            tor.stop()
            _message.value = null
            return
        }
        viewModelScope.launch {
            _message.value = "در حال اتصال…"
            val result = when (mode) {
                JabalMode.MASQUE -> masque.start { _message.value = it }
                JabalMode.TOR -> tor.start { _message.value = it }
                else -> warp.start { n, total -> _message.value = "در حال امتحان مسیر $n از $total…" }
            }
            result
                .onSuccess { _message.value = null }
                .onFailure {
                    // An empty message means the user cancelled.
                    _message.value = it.message?.takeIf { m -> m.isNotBlank() }
                }
        }
    }

    /** Turns off every engine of this app (WireGuard, MASQUE, Tor and Xray). */
    fun stopAll() {
        try { warp.stop() } catch (e: Exception) { }
        try { masque.stop() } catch (e: Exception) { }
        try { tor.stop() } catch (e: Exception) { }
        try { xray.stop() } catch (e: Exception) { }
        _message.value = null
    }
}

/** The launch intent of the installed official Psiphon app, or null if it is not installed. */
private fun psiphonIntent(context: Context): Intent? {
    val pm = context.packageManager
    return listOf("com.psiphon3.subscription", "com.psiphon3")
        .firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
}

/** Turns off this app's VPN and opens Psiphon. Does nothing to our VPN if Psiphon is not installed. */
private fun switchToPsiphon(context: Context, vm: JabalViewModel) {
    val intent = psiphonIntent(context)
    if (intent == null) {
        Toast.makeText(context, "اپ Psiphon نصب نیست؛ ابتدا دانلود کنید", Toast.LENGTH_LONG).show()
        return
    }
    vm.stopAll()
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "باز کردن Psiphon ناموفق بود", Toast.LENGTH_LONG).show()
    }
}

private fun openPsiphonDownload(context: Context) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://psiphon.ca/en/download.html"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) {
        Toast.makeText(context, "مرورگری برای باز کردن لینک پیدا نشد", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun JabalApp(vm: JabalViewModel = viewModel()) {
    val context = LocalContext.current
    val connected by vm.connected.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var showXray by remember { mutableStateOf(false) }
    var showPsiphon by remember { mutableStateOf(false) }
    // The mode the user tapped before the system VPN permission dialog appeared.
    var pendingMode by remember { mutableStateOf(JabalMode.WIREGUARD) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.toggle(pendingMode)
    }

    if (showXray) {
        // Xray mode: the config screen with logs, plus the manual-config and Telegram-proxy buttons on top.
        BackHandler { showXray = false }
        val homeVm: HomeViewModel = viewModel()
        Box(Modifier.fillMaxSize()) {
            HomeScreen(homeVm)
            ManualConfigOverlay(homeVm)
            MtProxyOverlay()
        }
    } else if (showPsiphon) {
        BackHandler { showPsiphon = false }
        PsiphonScreen(
            onOpen = { switchToPsiphon(context, vm) },
            onDownload = { openPsiphonDownload(context) },
            onBack = { showPsiphon = false }
        )
    } else {
        JabalHomeScreen(
            readyModes = vm.readyModes,
            connected = connected,
            statusMessage = message,
            onConnectToggle = { mode ->
                when (mode) {
                    JabalMode.XRAY -> showXray = true
                    JabalMode.PSIPHON -> showPsiphon = true
                    else -> {
                        pendingMode = mode
                        val intent = if (vm.isActive() || vm.isSearching()) null else vm.permissionIntent()
                        if (intent != null) permissionLauncher.launch(intent) else vm.toggle(mode)
                    }
                }
            },
            quickActions = { mode -> QuickActions(mode) }
        )
    }
}
