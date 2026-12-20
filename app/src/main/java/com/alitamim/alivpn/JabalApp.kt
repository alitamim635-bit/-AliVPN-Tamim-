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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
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
 * Connects the Jabal VPN screen to the engines.
 * WireGuard (WARP) runs here; Xray opens the existing config screen (HomeScreen);
 * Psiphon opens its own page that turns this app's VPN off and launches the official Psiphon app
 * (the Psiphon tunnel core needs a config only Psiphon Inc. issues).
 */
class JabalViewModel(app: Application) : AndroidViewModel(app) {
    private val warp = WarpVpnEngine(app)
    private val xray = XrayVpnEngine(app)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val connected: StateFlow<Boolean> = VpnController.status
        .map { it is VpnStatus.Running }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val readyModes = setOf(JabalMode.WIREGUARD, JabalMode.XRAY, JabalMode.PSIPHON)

    fun isActive(): Boolean {
        val s = VpnController.status.value
        return s is VpnStatus.Running || s is VpnStatus.Starting
    }

    /** Null if the VPN permission is already granted, otherwise the system dialog intent. */
    fun permissionIntent(): Intent? = VpnService.prepare(getApplication())

    fun toggle() {
        if (isActive()) {
            warp.stop()
            _message.value = null
            return
        }
        viewModelScope.launch {
            _message.value = "در حال اتصال…"
            warp.start()
                .onSuccess { _message.value = null }
                .onFailure { _message.value = it.message ?: "اتصال ناموفق بود" }
        }
    }

    /** Turns off every engine of this app (WireGuard and Xray), for example before Psiphon takes over the VPN. */
    fun stopAll() {
        try { warp.stop() } catch (e: Exception) { }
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

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.toggle()
    }

    if (showXray) {
        // Xray mode: the existing screen with config list and delay tests,
        // plus the manual-config and Telegram-proxy buttons drawn on top of it.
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
        Box(Modifier.fillMaxSize()) {
            JabalHomeScreen(
                readyModes = vm.readyModes,
                connected = connected,
                onConnectToggle = { mode ->
                    when (mode) {
                        JabalMode.XRAY -> showXray = true
                        JabalMode.PSIPHON -> showPsiphon = true
                        else -> {
                            val intent = if (vm.isActive()) null else vm.permissionIntent()
                            if (intent != null) permissionLauncher.launch(intent) else vm.toggle()
                        }
                    }
                }
            )
            message?.let {
                Text(
                    text = it,
                    color = Color(0xFFFFB74D),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(24.dp)
                )
            }
        }
    }
}
