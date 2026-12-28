package com.alitamim.alivpn

import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.Executors

private val Muted = Color(0xFF737987)
private val Green = Color(0xFF20C997)
private val Gold = Color(0xFFE0A52B)
private const val TELEGRAM_URL = "https://t.me/nitruStore"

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
    private val refreshing = mutableStateOf(false)
    private var manualPick = false
    private val listWorker = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var permissionMessage by remember { mutableStateOf("برای اتصال، مجوز VPN اندروید لازم است") }
            var settingsOpen by remember { mutableStateOf(false) }
            var proxyOpen by remember { mutableStateOf(false) }
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == RESULT_OK) beginConnection()
                else permissionMessage = "مجوز VPN صادر نشد"
            }
            fun requestConnection() {
                val consent = VpnService.prepare(this@MainActivity)
                if (consent == null) beginConnection() else permissionLauncher.launch(consent)
            }

            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AliVpnHome(
                        connectionStatus = status.value,
                        connectionMessage = message.value,
                        serverStatus = serverStatus.value,
                        serverCount = serverCount.value,
                        selectedServer = serverLabel.value,
                        openSettings = { settingsOpen = true },
                        openProxy = { proxyOpen = true },
                        permissionStatus = permissionMessage,
                        isBusy = busy.value,
                        toggleConnection = {
                            if (status.value == "connected") disconnectAll() else requestConnection()
                        },
                        refreshServers = { refreshServerList() }
                    )
                    if (proxyOpen) {
                        ManualProxyDialog(
                            initial = ManualProxy.load(this@MainActivity),
                            onDismiss = { proxyOpen = false },
                            onConnect = { link ->
                                proxyOpen = false
                                ManualProxy.save(this@MainActivity, link)
                                if (status.value == "connected") {
                                    disconnectAll()
                                    message.value = "پروکسی ذخیره شد؛ دکمه اتصال را دوباره بزن"
                                } else requestConnection()
                            },
                            onClear = {
                                proxyOpen = false
                                ManualProxy.save(this@MainActivity, "")
                                message.value = "حالت خودکار فعال شد"
                            }
                        )
                    }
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
                                                    manualPick = true
                                                    serverLabel.value = "${server.country} • ${server.ip}"
                                                    settingsOpen = false
                                                    message.value = "سرور انتخاب شد؛ برای اتصال دکمه را بزن"
                                                }.padding(vertical = 12.dp),
                                                color = if (selectedIp.value == server.ip) Green else Color.Unspecified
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

    private fun disconnectAll() {
        if (VlessFallback.isActive(this)) VlessFallback.stop(this)
        else AliSoftEtherConnector.disconnect(this)
        status.value = "stopped"
        message.value = "درخواست قطع اتصال ارسال شد"
    }

    private fun refreshServerList() {
        if (refreshing.value) return
        refreshing.value = true
        serverStatus.value = "در حال دریافت فهرست سرورهای VPN Gate…"
        listWorker.execute {
            val result = runCatching { kotlinx.coroutines.runBlocking { VpnGateRepository.refresh() } }
            runOnUiThread {
                refreshing.value = false
                result.onSuccess { list ->
                    candidates.value = list
                    serverCount.value = list.size.toString()
                    if (list.none { it.ip == selectedIp.value }) {
                        selectedIp.value = list.firstOrNull()?.ip.orEmpty()
                        manualPick = false
                    }
                    val chosen = list.firstOrNull { it.ip == selectedIp.value }
                    serverLabel.value = chosen?.let { "${it.country} • ${it.ip}" } ?: "—"
                    serverStatus.value = "فهرست به‌روز شد"
                    if (!busy.value && status.value != "connected") message.value = "آماده اتصال"
                }.onFailure {
                    serverStatus.value = "VPN Gate در این شبکه در دسترس نیست؛ اتصال با کانفیگ‌ها انجام می‌شود"
                    if (!busy.value && status.value != "connected") message.value = "آماده اتصال"
                }
            }
        }
    }

    private fun beginConnection() {
        if (busy.value) return
        busy.value = true
        status.value = "connecting"
        val available = candidates.value
        val preferred = available.firstOrNull { it.ip == selectedIp.value }
        val useVlessFirst = !manualPick || preferred == null
        val manualLink = ManualProxy.load(this)
        worker.execute {
            var success: String? = null
            var failure = "هیچ سروری اتصال کامل را برقرار نکرد"
            fun tryVless() {
                if (VlessFallback.connect(this) { text -> runOnUiThread { message.value = text } }) {
                    success = "اتصال VLESS برقرار و اینترنت آزمایش شد"
                }
            }
            fun trySoftEther() {
                val ordered = listOfNotNull(preferred) + available.filter { it.ip != preferred?.ip }
                for (server in ordered.take(8)) {
                    runOnUiThread {
                        serverLabel.value = "${server.country} • ${server.ip}"
                        message.value = "در حال آزمایش ${server.ip} و مذاکره SoftEther…"
                    }
                    try {
                        val port = kotlinx.coroutines.runBlocking {
                            AliSoftEtherConnector.connectToServer(this@MainActivity, server)
                        }
                        if (port == null) {
                            failure = kittoku.mvc.service.SoftEtherVpnService.lastError
                                ?: "سرورهای SoftEther پاسخ ندادند"
                        } else if (kotlinx.coroutines.runBlocking { AliSoftEtherConnector.verifyInternet() }) {
                            success = "اتصال SoftEther از پورت $port برقرار و اینترنت آزمایش شد"
                            return
                        } else {
                            failure = "تونل ساخته شد اما اینترنت کار نکرد"
                        }
                    } catch (e: Exception) {
                        failure = e.message ?: "خطای اتصال"
                    }
                    runCatching { AliSoftEtherConnector.disconnect(this) }
                    Thread.sleep(800)
                }
            }
            runCatching {
                if (manualLink.isNotBlank()) {
                    runOnUiThread { message.value = "در حال اتصال با پروکسی دستی…" }
                    if (ManualProxy.connect(this, manualLink)) success = "پروکسی دستی برای همه برنامه‌ها فعال شد"
                    else failure = "پروکسی دستی وصل نشد؛ لینک را بررسی یا حذف کن"
                } else {
                    if (useVlessFirst) tryVless() else trySoftEther()
                    if (success == null) {
                        if (useVlessFirst) trySoftEther() else tryVless()
                    }
                }
            }.onFailure { failure = it.message ?: "خطای اتصال" }
            runOnUiThread {
                busy.value = false
                status.value = if (success != null) "connected" else "error"
                message.value = success ?: failure
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (busy.value) return
        if (kittoku.mvc.service.SoftEtherVpnService.isConnected || VlessFallback.isActive(this)) {
            status.value = "connected"
            message.value = "تونل برقرار است"
        } else if (status.value == "connected") {
            status.value = "stopped"
            message.value = "اتصال VPN قطع شده است"
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        listWorker.shutdownNow()
        super.onDestroy()
    }
}

@Composable
private fun PowerIcon(connected: Boolean) {
    Canvas(Modifier.size(90.dp)) {
        val w = size.width
        val stroke = 6.dp.toPx()
        if (connected) {
            drawRoundRect(Green, Offset(w * 0.22f, w * 0.22f), Size(w * 0.56f, w * 0.56f), CornerRadius(8.dp.toPx()))
        } else {
            drawArc(
                Green, startAngle = -60f, sweepAngle = 300f, useCenter = false,
                topLeft = Offset(w * 0.12f, w * 0.14f), size = Size(w * 0.76f, w * 0.76f),
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
            drawLine(Green, Offset(w / 2f, w * 0.04f), Offset(w / 2f, w * 0.46f), stroke, StrokeCap.Round)
        }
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
    openProxy: () -> Unit,
    permissionStatus: String,
    isBusy: Boolean,
    toggleConnection: () -> Unit,
    refreshServers: () -> Unit
) {
    val connected = connectionStatus == "connected"
    val connecting = connectionStatus == "connecting"
    val uriHandler = LocalUriHandler.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenHeight = maxHeight
        Image(
            painter = painterResource(id = R.drawable.alivpn_background),
            contentDescription = "پس‌زمینه",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(Modifier.fillMaxSize().background(Color(0xD94A0620)))
        Column(
            modifier = Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = screenHeight)
                .padding(horizontal = 24.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "maram",
                style = TextStyle(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color(0xFFFF3D7F), Color(0xFFFF8A3D), Color(0xFFFFD23D),
                            Color(0xFF4CD964), Color(0xFF3D8BFF), Color(0xFFE04FD8)
                        )
                    ),
                    fontSize = 64.sp,
                    fontFamily = FontFamily.Cursive,
                    fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.ExtraBold
                )
            )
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
                    PowerIcon(connected)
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
                Spacer(Modifier.height(8.dp))
                Text(
                    "⚙ کانفیگ و پروکسی دستی",
                    color = Gold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .border(1.dp, Gold, RoundedCornerShape(20.dp))
                        .clickable(enabled = !isBusy) { openProxy() }
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text("تازه‌سازی فهرست سرورها", color = Green, fontSize = 13.sp, modifier = Modifier.clickable { refreshServers() })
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
                Spacer(Modifier.height(10.dp))
                Text(
                    "✈ کانال تلگرام @nitruStore",
                    color = Green,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { runCatching { uriHandler.openUri(TELEGRAM_URL) } }.padding(6.dp)
                )
                Spacer(Modifier.height(10.dp))
                Text("ALI TAMIM", color = Color(0xFF555D6B), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
