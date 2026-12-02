package com.alitamim.alivpn

import android.os.Bundle
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.util.concurrent.Executors
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection

private val Gold = Color(0xFFD4AF37)
private val Background = Color(0xFF090909)
private val Panel = Color(0xFF171717)
private val Muted = Color(0xFFAAAAAA)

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
            var vpnPermissionStatus by remember { mutableStateOf("برای شروع، مجوز VPN اندروید لازم است") }
            val vpnPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                vpnPermissionStatus = if (result.resultCode == RESULT_OK) {
                    "مجوز VPN صادر شد؛ اتصال واقعی هنوز آماده نیست"
                } else {
                    "مجوز VPN صادر نشد"
                }
            }
            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AliVpnHome(
                        refreshConfigs = { onComplete ->
                            configExecutor.execute {
                                val result = runCatching { TelegramConfigSource(applicationContext).refresh() }
                                runOnUiThread { onComplete(result) }
                            }
                        },
                        permissionStatus = vpnPermissionStatus,
                        requestVpnPermission = {
                            val intent = VpnService.prepare(this@MainActivity)
                            if (intent == null) {
                                vpnPermissionStatus = "مجوز VPN صادر است؛ موتور اتصال هنوز آماده نیست"
                            } else {
                                vpnPermissionLauncher.launch(intent)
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
    refreshConfigs: ((Result<List<CandidateProfile>>) -> Unit) -> Unit,
    permissionStatus: String,
    requestVpnPermission: () -> Unit
) {
    var profileCount by remember { mutableStateOf(0) }
    var bestServer by remember { mutableStateOf("هنوز بررسی نشده") }
    var sourceStatus by remember { mutableStateOf("در حال دریافت فهرست سرورها…") }
    var isRefreshing by remember { mutableStateOf(false) }

    fun refresh() {
        if (isRefreshing) return
        isRefreshing = true
        sourceStatus = "در حال بررسی ۴ کانال تلگرام…"
        refreshConfigs { result ->
            isRefreshing = false
            result.onSuccess { profiles ->
                val convertibleProfiles = profiles.filter {
                    runCatching { SingBoxConfigBuilder.buildOutbound(it) }.isSuccess
                }
                profileCount = convertibleProfiles.size
                val best = convertibleProfiles.firstOrNull { it.latencyMs != null }
                bestServer = if (best != null) {
                    "${best.server}:${best.port}  •  ${best.latencyMs} ms  •  ${best.protocol.uppercase()} (TCP)"
                } else {
                    "هیچ مقصد TCP پاسخ نداد"
                }
                sourceStatus = if (profiles.isEmpty()) {
                    "پروفایل معتبری در آخرین بررسی پیدا نشد"
                } else if (best != null) {
                    "${convertibleProfiles.size} کانفیگ قابل تبدیل؛ کمترین پاسخ TCP ${best.latencyMs} ms؛ اتصال پروکسی تأیید نشده"
                } else {
                    "${convertibleProfiles.size} کانفیگ قابل تبدیل پیدا شد؛ اما هیچ‌کدام پاسخ TCP ندادند"
                }
            }.onFailure {
                sourceStatus = "دریافت ناموفق بود؛ اتصال اینترنت را بررسی کنید"
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("♛", color = Gold, fontSize = 42.sp)
            Text(
                "AliVPN",
                color = Gold,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold
            )
            Text("مدیریت سرورهای رایگان • اتصال در حال توسعه", color = Muted, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            Text(sourceStatus, color = Muted, fontSize = 11.sp)
            Spacer(Modifier.height(54.dp))

            Box(
                modifier = Modifier
                    .size(190.dp)
                    .background(Panel, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(156.dp)
                        .background(Color(0xFF242016), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("AV", color = Gold, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(28.dp))
            Text(
                "هنوز متصل نیستید",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                permissionStatus,
                color = Muted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(28.dp))

            Button(
                onClick = requestVpnPermission,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Gold,
                    contentColor = Color.Black
                )
            ) {
                Text(
                    "درخواست مجوز VPN (اتصال هنوز فعال نیست)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }

            Spacer(Modifier.height(24.dp))
            InfoRow("کانفیگ‌های قابل تبدیل", profileCount.toString())
            InfoRow("کمترین تأخیر TCP (آزمایشی)", bestServer)
            InfoRow("منابع", "۴ کانال تلگرام")
            InfoRow("پروتکل", "VLESS / VMess / SS / Trojan")
            Button(
                onClick = { refresh() },
                enabled = !isRefreshing,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Panel,
                    contentColor = Gold
                )
            ) {
                Text(if (isRefreshing) "در حال به‌روزرسانی…" else "به‌روزرسانی فهرست سرورها")
            }
            Spacer(Modifier.weight(1f))
            Text(
                "ALI TAMIM  •  VERSION 0.4.0",
                color = Muted,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp)
            .background(Panel, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Muted, fontSize = 13.sp)
        Text(value, color = Color.White, fontSize = 13.sp)
    }
}
