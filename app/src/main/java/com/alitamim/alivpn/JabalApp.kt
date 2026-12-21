package com.alitamim.alivpn

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.VpnService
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alitamim.alivpn.core.WarpVpnEngine
import com.alitamim.alivpn.vpn.VpnController
import com.alitamim.alivpn.vpn.VpnStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Connects the Jabal VPN screen to the engines.
 * WireGuard (WARP) and WoW run here; Xray opens the existing config screen (HomeScreen).
 */
class JabalViewModel(app: Application) : AndroidViewModel(app) {
    private val warp = WarpVpnEngine(app)
    private var job: Job? = null

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val connected: StateFlow<Boolean> = VpnController.status
        .map { it is VpnStatus.Running }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val readyModes = setOf(JabalMode.WIREGUARD, JabalMode.WOW, JabalMode.XRAY)

    fun isActive(): Boolean {
        val s = VpnController.status.value
        return job?.isActive == true || s is VpnStatus.Running || s is VpnStatus.Starting
    }

    /** Null if the VPN permission is already granted, otherwise the system dialog intent. */
    fun permissionIntent(): Intent? = VpnService.prepare(getApplication())

    fun toggle(mode: JabalMode) {
        if (isActive()) {
            job?.cancel()
            warp.stop()
            _message.value = null
            return
        }
        job = viewModelScope.launch {
            _message.value = "در حال اتصال…"
            warp.start(wow = mode == JabalMode.WOW)
                .onSuccess { _message.value = null }
                .onFailure { _message.value = it.message ?: "اتصال ناموفق بود" }
        }
    }
}

@Composable
fun JabalApp(vm: JabalViewModel = viewModel()) {
    val connected by vm.connected.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var showXray by remember { mutableStateOf(false) }
    var pendingMode by remember { mutableStateOf(JabalMode.WIREGUARD) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.toggle(pendingMode)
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
    } else {
        Box(Modifier.fillMaxSize()) {
            JabalHomeScreen(
                readyModes = vm.readyModes,
                connected = connected,
                onConnectToggle = { mode ->
                    if (mode == JabalMode.XRAY) {
                        showXray = true
                    } else {
                        pendingMode = mode
                        val intent = if (vm.isActive()) null else vm.permissionIntent()
                        if (intent != null) permissionLauncher.launch(intent) else vm.toggle(mode)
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
