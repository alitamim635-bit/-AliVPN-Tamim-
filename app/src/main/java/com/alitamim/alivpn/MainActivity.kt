package com.alitamim.alivpn

import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.concurrent.Executors

private val Gold = Color(0xFFD4AF37)
private val Background = Color(0xFF090909)
private val Panel = Color(0xFF171717)
private val Muted = Color(0xFFAAAAAA)
private val Green = Color(0xFF39D98A)

class MainActivity : ComponentActivity() {
    private val configExecutor = Executors.newSingleThreadExecutor()

    override fun onDestroy() {
        configExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ConfigRefreshWorker.schedule(applicationContext)
        setContent {
            var permissionStatus by remember { mutableStateOf("برای اتصال، مجوز VPN اندروید لازم است") }
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                permissionStatus = if (result.resultCode == RESULT_OK) {
                    "مجوز صادر شد؛ موتور اتصال هنوز در حال تکمیل است"
                } else {
                    "مجوز VPN صادر نشد"
                }
            }
            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AliVpnHome(
                        permissionStatus = permissionStatus,
                        requestVpnPermission = {
                            val intent = VpnService.prepare(this@MainActivity)
                            if (intent == null) {
                                permissionStatus = "مجوز صادر است؛ موتور اتصال هنوز تکمیل نشده"
                            } else {
                                permissionLauncher.launch(intent)
                            }
                        },
                        refreshConfigs = { onComplete ->
                            configExecutor.execute {
                                val result = runCatching {
                                    TelegramConfigSource(applicationContext).refresh()
                                }
                                runOnUiThread { onComplete(result) }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AliVpnHome(
    permissionStatus: String,
    requestVpnPermission: () -> Unit,
    refreshConfigs: ((Result<List<CandidateProfile>>) -> Unit) -> Unit
) {
    var serverStatus by remember { mutableStateOf("در حال جست‌وجوی خودکار سرورها…") }
    var serverCount by remember { mutableStateOf("—") }
    var isRefreshing by remember { mutableStateOf(false) }

    fun refresh() {
        if (isRefreshing) return
        isRefreshing = true
        serverStatus = "در حال یافتن سرورهای در دسترس…"
        refreshConfigs { result ->
            isRefreshing = false
            result.onSuccess { profiles ->
                val usable = profiles.filter {
                    runCatching { SingBoxConfigBuilder.buildOutbound(it) }.isSuccess
                }
                serverCount = usable.size.toString()
                val tcpReachable = usable.count { it.latencyMs != null }
                serverStatus = when {
                    usable.isEmpty() -> "فعلاً سرور مناسبی پیدا نشد"
                    tcpReachable == 0 -> "سرورها پیدا شدند؛ بررسی اتصال ادامه دارد"
                    else -> "سرورها پیدا شدند؛ بررسی کیفیت ادامه دارد"
                }
            }.onFailure {
                serverStatus = "به‌روزرسانی سرورها ناموفق بود"
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Surface(modifier = Modifier.fillMaxSize(), color = Background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("ALI", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("AliVPN", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("اتصال ساده، انتخاب خودکار سرور", color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(52.dp))

            Box(
                modifier = Modifier.size(208.dp).background(Color(0xFF14231B), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier.size(174.dp).background(Color(0xFF1B3327), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier.size(138.dp).background(Green, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("⏻", color = Color(0xFF07130C), fontSize = 66.sp, fontWeight = FontWeight.Light)
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            Text("غیرمتصل", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text(permissionStatus, color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(26.dp))

            Button(
                onClick = requestVpnPermission,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.Black)
            ) {
                Text("آماده‌سازی مجوز اتصال", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(30.dp))
            Column(
                modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("انتخاب سرور", color = Muted, fontSize = 13.sp)
                    Text("خودکار", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("سرورهای پیدا شده", color = Muted, fontSize = 13.sp)
                    Text(serverCount, color = Color.White, fontSize = 13.sp)
                }
                Text(serverStatus, color = Muted, fontSize = 12.sp)
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { refresh() },
                enabled = !isRefreshing,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Panel, contentColor = Gold)
            ) {
                Text(if (isRefreshing) "در حال جست‌وجو…" else "جست‌وجوی دوباره سرورها")
            }

            Spacer(Modifier.weight(1f))
            Text("اتصال واقعی هنوز در دست توسعه است", color = Muted, fontSize = 11.sp)
            Text("ALI TAMIM  •  0.4.1", color = Muted, fontSize = 10.sp)
        }
    }
}
