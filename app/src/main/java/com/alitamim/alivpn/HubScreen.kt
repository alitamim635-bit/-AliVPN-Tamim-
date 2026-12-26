package com.alitamim.alivpn

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alitamim.alivpn.vpn.VpnController
import com.alitamim.alivpn.vpn.VpnStatus

private val TabNames = listOf("جبل تمیمی", "ستایش", "ساجده", "علی VPN", "کلادفلر")

/** One app with the four earlier designs as tabs, plus the Cloudflare tab. */
@Composable
fun HubScreen() {
    val homeVm: HomeViewModel = viewModel()
    val jabalVm: JabalViewModel = viewModel()
    val cloudVm: CloudflareViewModel = viewModel()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(0) }

    Column(Modifier.fillMaxSize().background(Color(0xFF0A0A0A))) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> JabalApp(jabalVm)
                1 -> SetayeshScreen(homeVm)
                2 -> {
                    SetayeshScreen(homeVm)
                    ManualConfigOverlay(homeVm)
                    MtProxyOverlay()
                }
                3 -> {
                    HomeScreen(homeVm)
                    ManualConfigOverlay(homeVm)
                    MtProxyOverlay()
                }
                else -> CloudflareScreen(cloudVm)
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding()) {
            TabNames.forEachIndexed { index, name ->
                Text(
                    name,
                    color = if (index == tab) Color(0xFFD4AF37) else Color.White,
                    fontSize = 12.sp,
                    fontWeight = if (index == tab) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            // The tabs share one VPN service: switch only while disconnected.
                            val phase = homeVm.ui.value.phase
                            val status = VpnController.status.value
                            val busy = jabalVm.isActive() ||
                                cloudVm.isActive() ||
                                phase == Phase.Searching ||
                                phase == Phase.Connecting ||
                                phase == Phase.Connected ||
                                status is VpnStatus.Running ||
                                status is VpnStatus.Starting
                            if (busy && index != tab) {
                                Toast.makeText(context, "اول اتصال را قطع کنید", Toast.LENGTH_SHORT).show()
                            } else {
                                tab = index
                            }
                        }
                        .padding(vertical = 14.dp)
                )
            }
        }
    }
}
