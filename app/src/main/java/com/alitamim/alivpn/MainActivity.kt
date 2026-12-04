package com.alitamim.alivpn

import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.concurrent.Executors

private val Muted = Color(0xFF737987)
private val Green = Color(0xFF20C997)
private val Gold = Color(0xFFE0A52B)

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val status = mutableStateOf("stopped")
    private val message = mutableStateOf("در حال آماده‌سازی فهرست VPN Gate…")
    private val serverLabel = mutableStateOf("در حال جست‌وجو…")
    private val serverCount = mutableStateOf("—")
    private val serverStatus = mutableStateOf("دریافت سرورهای رایگان VPN Gate")
    private val candidates = mutableStateOf<List<VpnGateServer>>(emptyList())
    private val selectedIp = mutableStateOf("")
    private val busy = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var permissionMessage by remember { mutableStateOf("برای اتصال، مجوز VPN اندروید لازم است") }
            var settingsOpen by remember { mutableStateOf(false) }
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == RESULT_OK) {
                    beginConnection { permissionMessage = it }
                } else {
                    permissionMessage = "مجوز VPN صادر نشد"
                }
            }

            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AliVpnHome(
                        connectionStatus = status.value,
                        connectionMessage = message.value,
                        serverStatus = serverStatus.value,
                        serverCount = serverCount.value,
                        selectedServer = serverLabel.value,
                        servers = candidates.value,
                        selectedServerIp = selectedIp.value,
                        openSettings = { settingsOpen = true },
                        chooseServer = { server ->
                            selectedIp.value = server.ip
                            serverLabel.value = "${server.country} • ${server.ip}"
                            settingsOpen = false
                            message.value = "سرور انتخاب شد؛ برای اتصال دکمه را بزن"
                        },
                        permissionStatus = permissionMessage,
                        isBusy = busy.value,
                        toggleConnection = {
                            if (status.value == "connected" || status.value == "connecting") {
                                AliSoftEtherConnector.disconnect(this@MainActivity)
                                status.value = "stopped"
                                message.value = "درخواست قطع اتصال ارسال شد"
                            } else {
                                val consent = VpnService.prepare(this@MainActivity)
                                if (consent == null) beginConnection { permissionMessage = it }
                                else permissionLauncher.launch(consent)
                            }
                        },
                        refreshServers = { refreshServerList() }
                    )
                    if (settingsOpen) {
                        AlertDialog(
                            onDismissRequest = { settingsOpen = false },
                            title = { Text("تنظیمات و انتخاب سرور") },
                            text = {
                                Column {
                                    Text("سرور موردنظر را انتخاب کن. سرورهای با پینگ کمتر بالاتر نمایش داده می‌شوند.")
                                    Spacer(Modifier.height(10.dp))
                                    LazyColumn(modifier = Modifier.height(320.dp)) {
                                        items(candidates.value, key = { it.ip }) { server ->
                                            Text(
                                                text = "${server.country} • ${server.ip}  |  ${server.pingMs} ms",
                                                modifier = Modifier.fillMaxWidth().clickable {
                                                    selectedIp.value = server.ip
                                                    serverLabel.value = "${server.country} • ${server.ip}"
                                                    settingsOpen = false
                                                    message.value = "سرور انتخاب شد؛ برای اتصال دکمه را بزن"
                                                }.padding(vertical = 12.dp),
                                                color = if (selectedIp.value == server.ip) Green else Color.White
                                            )
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { settingsOpen = false }) { Text("بستن") }
                            },
                            dismissButton = {
                                TextButton(onClick = { refreshServerList() }) { Text("تازه‌سازی") }
                            }
                        )
                    }
                }
            }
        }
        refreshServerList()
    }

    private fun refreshServerList() {
        if (busy.value) return
        busy.value = true
        serverStatus.value = "در حال دریافت فهرست سرورهای VPN Gate…"
        worker.execute {
            val result = runCatching { kotlinx.coroutines.runBlocking { VpnGateRepository.refresh() } }
            runOnUiThread {
                busy.value = false
                result.onSuccess { list ->
                    candidates.value = list
                    serverCount.value = list.size.toString()
                    if (selectedIp.value.isBlank() || list.none { it.ip == selectedIp.value }) selectedIp.value = list.firstOrNull()?.ip.orEmpty()
                    val chosen = list.firstOrNull { it.ip == selectedIp.value } ?: list.firstOrNull()
                    serverLabel.value = chosen?.let { "${it.country} • ${it.ip}" } ?: "—"
                    serverStatus.value = "فهرست به‌روز شد؛ اتصال واقعی هنگام انتخاب سرور بررسی می‌شود"
                    message.value = "آماده اتصال از طریق SoftEther"
                }.onFailure { e ->
                    serverStatus.value = e.message ?: "دریافت فهرست سرورها ناموفق بود"
                    message.value = "دریافت فهرست ناموفق بود؛ جزئیات خطا در وضعیت سرورها نمایش داده شده است"
                }
            }
        }
    }

    private fun beginConnection(onMessage: (String) -> Unit) {
        if (busy.value) return
        if (candidates.value.isEmpty()) {
            onMessage("ابتدا فهرست سرورها را تازه‌سازی کن")
            refreshServerList()
            return
        }
        busy.value = true
        status.value = "connecting"
        message.value = "در حال آزمایش و اتصال به سرورهای SoftEther…"
        worker.execute {
            var connected: VpnGateServer? = null
            var failure = "هیچ سروری اتصال کامل را برقرار نکرد"
            val available = candidates.value
            val preferred = available.firstOrNull { it.ip == selectedIp.value }
            val ordered = listOfNotNull(preferred) + available.filter { it.ip != preferred?.ip }
            for (server in ordered.take(12)) {
                runOnUiThread {
                    serverLabel.value = "${server.country} • ${server.ip}"
                    message.value = "در حال آزمایش ${server.ip} و مذاکره SoftEther…"
                }
                try {
                    AliSoftEtherConnector.connect(this, server)
                    val tunnel = kotlinx.coroutines.runBlocking {
                        AliSoftEtherConnector.awaitTunnel(100_000L)
                    }
                    if (!tunnel) {
                        failure = kittoku.mvc.service.SoftEtherVpnService.lastError
                            ?: "مذاکره SoftEther یا راه‌اندازی تونل ناموفق بود"
                        AliSoftEtherConnector.disconnect(this)
                        Thread.sleep(800)
                        continue
                    }
                    val internet = kotlinx.coroutines.runBlocking {
                        AliSoftEtherConnector.verifyInternet()
                    }
                    if (internet) {
                        connected = server
                        break
                    }
                    failure = "تونل ساخته شد اما آزمایش ترافیک اینترنت موفق نبود"
                    AliSoftEtherConnector.disconnect(this)
                    Thread.sleep(800)
                } catch (e: Exception) {
                    failure = e.message ?: "خطای اتصال"
                    runCatching { AliSoftEtherConnector.disconnect(this) }
                    Thread.sleep(800)
                }
            }
            runOnUiThread {
                busy.value = false
                if (connected != null) {
                    status.value = "connected"
                    serverLabel.value = "${connected!!.country} • ${connected!!.ip}"
                    message.value = "اتصال SoftEther برقرار و ترافیک اینترنت آزمایش شد"
                } else {
                    status.value = "error"
                    message.value = failure
                    serverStatus.value = "سرورهای بررسی‌شده پاسخ اتصال کامل ندادند؛ دوباره فهرست را تازه‌سازی کن"
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (kittoku.mvc.service.SoftEtherVpnService.isConnected) {
            status.value = "connected"
            message.value = "تونل SoftEther برقرار است"
        } else if (status.value == "connected") {
            status.value = "stopped"
            message.value = "اتصال VPN قطع شده است"
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}

@Composable
private fun AliVpnHome(
    connectionStatus: String,
    connectionMessage: String,
    serverStatus: String,
    serverCount: String,
    selectedServer: String,
    openSettings: () -> Unit,
    permissionStatus: String,
    isBusy: Boolean,
    toggleConnection: () -> Unit,
    refreshServers: () -> Unit
) {
    val connected = connectionStatus == "connected"
    val connecting = connectionStatus == "connecting"
    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(id = R.drawable.alivpn_background),
            contentDescription = "پس‌زمینه AliVPN",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(Modifier.fillMaxSize().background(Color(0xCC050812)))
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .border(1.dp, Gold, RoundedCornerShape(40.dp))
                        .background(Color(0xFF101522), RoundedCornerShape(40.dp))
                        .padding(horizontal = 22.dp, vertical = 13.dp)
                ) {
                    Text("AliVPN • ${BuildConfig.VERSION_NAME}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(250.dp)
                        .background(Color(0xFF073A32).copy(alpha = 0.48f), CircleShape)
                        .border(2.dp, Color(0xFF0D5A4A), CircleShape)
                        .padding(17.dp)
                        .border(3.dp, if (connected) Green else Gold, CircleShape)
                        .clickable(enabled = !isBusy) { toggleConnection() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (connected) "■" else "⏻", color = Green, fontSize = 100.sp, fontWeight = FontWeight.Light)
                }
                Spacer(Modifier.height(26.dp))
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
                Spacer(Modifier.height(12.dp))
                Text(connectionMessage, color = Muted, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Text(serverStatus, color = Muted, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Text("سرورهای دریافت‌شده: $serverCount", color = Muted, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Text("⚙ تنظیمات و انتخاب سرور", color = Gold, fontSize = 14.sp, modifier = Modifier.clickable(enabled = !isBusy) { openSettings() })
                Spacer(Modifier.height(6.dp))
                Text("تازه‌سازی فهرست سرورها", color = Green, fontSize = 13.sp, modifier = Modifier.clickable(enabled = !isBusy) { refreshServers() })
                Spacer(Modifier.height(8.dp))
                Text("سرور انتخابی: $selectedServer", color = Muted, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Text(permissionStatus, color = Color(0xFFB5BAC5), fontSize = 12.sp)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (connected) "برای قطع اتصال، دکمه را لمس کن"
                    else if (isBusy) "در حال بررسی سرورها و اتصال…" else "برای اتصال، دکمه را لمس کن",
                    color = Muted,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "اتصال فقط پس از مذاکره SoftEther و بررسی دسترسی اینترنت تأیید می‌شود",
                    color = Color(0xFF8A6570),
                    fontSize = 10.sp
                )
                Spacer(Modifier.height(10.dp))
                Text("ALI TAMIM", color = Color(0xFF555D6B), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
