package com.alitamim.alivpn

import android.net.VpnService

/**
 * Android VPN service entry point.
 * The sing-box runtime and TUN packet loop are not wired yet; do not start a tunnel here.
 */
class AliVpnService : VpnService()
