package com.alitamim.alivpn.vpn

import kotlinx.coroutines.flow.MutableStateFlow

sealed interface VpnStatus {
    object Stopped : VpnStatus
    object Starting : VpnStatus
    object Running : VpnStatus
    class Failed(val message: String) : VpnStatus
}

/** Shared state between the UI and [AliVpnService] (same process). */
object VpnController {
    val status = MutableStateFlow<VpnStatus>(VpnStatus.Stopped)
}
