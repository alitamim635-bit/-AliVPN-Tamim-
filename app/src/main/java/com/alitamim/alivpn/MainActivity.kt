package com.alitamim.alivpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

private val Background = Color(0xFF060912)
private val Muted = Color(0xFF737987)
private val Green = Color(0xFF20C997)
private val Gold = Color(0xFFE0A52B)

class MainActivity : ComponentActivity() {
    private val configExecutor = Executors.newSingleThreadExecutor()
    private val connectionStatus = mutableStateOf(AliVpnService.STATE_STOPPED)
    private val connectionMessage = mutableStateOf("برای شروع، سرور رایگان را دریافت می‌کنیم")
    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            readConnectionState()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ConfigRefreshWorker.schedule(applicationContext)
        ContextCompat.registerReceiver(
            this,
            statusReceiver,
            IntentFilter(AliVpnService.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        readConnectionState()

        setContent {
            var permissionStatus by remember { mutableStateOf("برای شروع، مجوز VPN اندروید لازم است") }
            var selectedServer by remember { mutableStateOf("در حال جست‌وجو…") }

            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == RESULT_OK) {
                    startSavedConfig { message -> permissionStatus = message }
                } else {
                    permissionStatus = "مجوز VPN صادر نشد"
                }
            }

            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AliVpnHome(
                        permissionStatus = permissionStatus,
                        selectedServer = selectedServer,
                        connectionStatus = connectionStatus.value,
                        connectionMessage = connectionMessage.value,
                        toggleConnection = {
                            if (connectionStatus.value == AliVpnService.STATE_CONNECTED ||
                                connectionStatus.value == "connecting"
                            ) {
                                connectionStatus.value = "stopping"
                                connectionMessage.value = "در حال قطع اتصال…"
                                AliVpnService.stop(this@MainActivity)
                            } else {
                                val config = getSharedPreferences(
                                    AliVpnService.PREFS, MODE_PRIVATE
                                ).getString(AliVpnService.KEY_CONFIG, null)
                                if (config.isNullOrBlank()) {
                                    permissionStatus = "هنوز سرور قابل استفاده‌ای پیدا نشده است"
                                } else {
                                    val intent = VpnService.prepare(this@MainActivity)
                                    if (intent == null) {
                                        startSavedConfig { message -> permissionStatus = message }
                                    } else {
                                        permissionLauncher.launch(intent)
                                    }
                                }
                            }
                        },
                        refreshConfigs = { onComplete ->
                            configExecutor.execute {
                                val result = runCatching {
                                    TelegramConfigSource(applicationContext).refresh()
                                }
                                runOnUiThread { onComplete(result) }
                            }
                        },
                        saveSelectedProfile = { profile ->
                            runCatching {
                                val config = SingBoxConfigBuilder.buildConfig(profile).toString()
                                getSharedPreferences(AliVpnService.PREFS, MODE_PRIVATE).edit()
                                    .putString(AliVpnService.KEY_CONFIG, config)
                                    .putString("selected_server", profile.server)
                                    .apply()
                                selectedServer = profile.server
                            }.isSuccess
                        }
                    )
                }
            }
        }
    }

    private fun startSavedConfig(onMessage: (String) -> Unit) {
        val config = getSharedPreferences(AliVpnService.PREFS, MODE_PRIVATE)
            .getString(AliVpnService.KEY_CONFIG, null)
        if (config.isNullOrBlank()) {
            onMessage("کانفیگ سرور آماده نیست؛ فهرست را تازه‌سازی کن")
            return
        }
        runCatching {
            connectionStatus.value = "connecting"
            connectionMessage.value = "در حال راه‌اندازی موتور و تونل…"
            AliVpnService.start(this, config)
            onMessage("درخواست اتصال ارسال شد")
        }.onFailure {
            connectionStatus.value = AliVpnService.STATE_ERROR
            connectionMessage.value = it.message ?: "شروع سرویس ناموفق بود"
            onMessage("شروع سرویس ناموفق بود")
        }
    }

    private fun readConnectionState() {
        val prefs = getSharedPreferences(AliVpnService.PREFS, MODE_PRIVATE)
        connectionStatus.value = prefs.getString(
            AliVpnService.KEY_STATE, AliVpnService.STATE_STOPPED
        ) ?: AliVpnService.STATE_STOPPED
        connectionMessage.value = prefs.getString(
            AliVpnService.KEY_STATE_MESSAGE, "غیرمتصل"
        ) ?: "غیرمتصل"
    }

    override fun onResume() {
        super.onResume()
        readConnectionState()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(statusReceiver) }
        configExecutor.shutdownNow()
        super.onDestroy()
    }
}

@Composable
private fun AliVpnHome(
    permissionStatus: String,
    selectedServer: String,
    connectionStatus: String,
    connectionMessage: String,
    toggleConnection: () -> Unit,
    refreshConfigs: ((Result<List<CandidateProfile>>) -> Unit) -> Unit,
    saveSelectedProfile: (CandidateProfile) -> Boolean
) {
    var serverStatus by remember { mutableStateOf("در حال جست‌وجوی خودکار سرورها…") }
    var serverCount by remember { mutableStateOf("—") }
    var isRefreshing by remember { mutableStateOf(false) }

    fun refresh() {
        if (isRefreshing) return
        isRefreshing = true
        serverStatus = "در حال یافتن سرورهای رایگان…"
        refreshConfigs { result ->
            isRefreshing = false
            result.onSuccess { profiles ->
                // A failed TCP probe is not proof that a proxy configuration is invalid.
                // Keep parseable candidates as a fallback and rank reachable ones first.
                val usable = profiles.filter {
                    runCatching { SingBoxConfigBuilder.buildConfig(it) }.isSuccess
                }
                serverCount = usable.size.toString()
                val selected = usable.firstOrNull()
                serverStatus = when {
                    selected == null -> "سرور پاسخ‌گو و قابل تبدیل پیدا نشد"
                    saveSelectedProfile(selected) ->
                        if (selected.latencyMs != null) "سرور انتخاب شد؛ پینگ TCP تقریبی ${selected.latencyMs} ms"
                        else "سرور انتخاب شد؛ پینگ TCP نامشخص است، اتصال واقعی بررسی می‌شود"
                    else -> "ذخیره تنظیمات سرور ناموفق بود"
                }
            }.onFailure { error ->
                serverStatus = error.message?.take(150) ?: "دریافت سرورها ناموفق بود"
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val connected = connectionStatus == AliVpnService.STATE_CONNECTED
    val connecting = connectionStatus == "connecting" || connectionStatus == "stopping"

    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(id = R.drawable.alivpn_background),
            contentDescription = "پس‌زمینهٔ برفی AliVPN",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC050812))
        )
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .border(1.dp, Gold, RoundedCornerShape(40.dp))
                    .background(Color(0xFF101522), RoundedCornerShape(40.dp))
                    .padding(horizontal = 22.dp, vertical = 13.dp)
            ) {
                Text("AliVPN  •  0.4.3", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.weight(1.05f))
            Box(
                modifier = Modifier
                    .size(250.dp)
                    .background(Color(0xFF073A32).copy(alpha = 0.48f), CircleShape)
                    .border(2.dp, Color(0xFF0D5A4A), CircleShape)
                    .padding(17.dp)
                    .border(3.dp, if (connected) Green else Gold, CircleShape)
                    .clickable(enabled = !connecting) { toggleConnection() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (connected) "■" else "⏻",
                    color = Green,
                    fontSize = 100.sp,
                    fontWeight = FontWeight.Light
                )
            }

            Spacer(Modifier.height(30.dp))
            Text(
                when {
                    connected -> "متصل"
                    connecting -> "در حال اتصال…"
                    else -> "غیرمتصل"
                },
                color = if (connected) Green else Color.White,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold
            )
            Text("●", color = if (connected) Green else Muted, fontSize = 15.sp)
            Spacer(Modifier.height(20.dp))
            Text(connectionMessage, color = Muted, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Text(serverStatus, color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            Text("سرورهای پیدا شده: $serverCount", color = Muted, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            Text("سرور خودکار: $selectedServer", color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            Text(permissionStatus, color = Color(0xFFB5BAC5), fontSize = 12.sp)

            Spacer(Modifier.weight(1f))
            Text(
                if (connected) "برای قطع اتصال، دکمه را لمس کن"
                else if (isRefreshing) "در حال جست‌وجوی سرورها…" else "برای اتصال، دکمه سبز را لمس کن",
                color = Muted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "پینگ فقط دسترسی TCP سرور را می‌سنجد؛ تضمین کیفیت یا حریم خصوصی نیست",
                color = Color(0xFF8A6570),
                fontSize = 10.sp
            )
            Spacer(Modifier.height(12.dp))
            Text("ALI TAMIM", color = Color(0xFF555D6B), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}
