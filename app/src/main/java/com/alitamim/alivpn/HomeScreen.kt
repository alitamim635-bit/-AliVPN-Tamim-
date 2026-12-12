package com.alitamim.alivpn

import android.app.Activity
import android.graphics.BitmapFactory
import android.net.TrafficStats
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val Bg = Color(0xFF050B14)
private val CardBg = Color(0xE60B1620)
private val Green = Color(0xFF22C58B)
private val Idle = Color(0xFF3A4A5A)
private val Amber = Color(0xFFD4A017)
private val Red = Color(0xFFE5534B)
private val Muted = Color(0xFF8FA3B5)
private val Violet = Color(0xFF8E7CF3)
private val Gold = Color(0xFFE0A84B)
private val Cyan = Color(0xFF2EC4D6)
private const val APP_NAME = "Aligharib 65"

/** Channel buttons at the bottom (label, link). */
private val CHANNELS = listOf(
    "ConfigYab" to "https://t.me/ConfigYab_FREE",
    "Purple" to "https://t.me/prrofile_purple",
    "Alpha" to "https://t.me/V2ray_Alpha",
    "Mehxray" to "https://t.me/Mehxray"
)

private fun fmtBytes(b: Long): String = when {
    b < 1024L -> "$b B"
    b < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", b / 1024.0)
    b < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", b / 1048576.0)
    else -> String.format(Locale.US, "%.2f GB", b / 1073741824.0)
}

private fun fmtTime(total: Long): String =
    String.format(Locale.US, "%02d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60)

/** Country code ("US") to flag emoji. */
private fun flagOf(cc: String): String {
    if (cc.length != 2) return "\uD83C\uDF10"
    val up = cc.uppercase(Locale.US)
    val sb = StringBuilder()
    for (ch in up) sb.appendCodePoint(0x1F1E6 + (ch - 'A'))
    return sb.toString()
}

/** Asks a public service which IP and country the internet sees (through the VPN). */
private suspend fun fetchExitInfo(): Pair<String, String>? = withContext(Dispatchers.IO) {
    try {
        val c = URL("https://ipwho.is/").openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        val body = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        val j = JSONObject(body)
        if (j.optBoolean("success", true)) Pair(j.optString("ip"), j.optString("country_code")) else null
    } catch (e: Exception) {
        null
    }
}

/** Full-screen photo (assets/bg.b64, a base64 JPEG) under a dark veil. Silently skipped if it cannot be read. */
@Composable
private fun PhotoBackdrop() {
    val ctx = LocalContext.current
    val bmp = remember {
        try {
            val txt = ctx.assets.open("bg.b64").bufferedReader().use { it.readText() }.trim()
            val bytes = Base64.decode(txt, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        } catch (e: Throwable) {
            null
        }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.6f,
            modifier = Modifier.fillMaxSize()
        )
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Bg.copy(alpha = 0.45f), Bg.copy(alpha = 0.88f)))
        )
    )
}

@Composable
fun HomeScreen(vm: HomeViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    val busy = ui.phase == Phase.Searching || ui.phase == Phase.Connecting
    val connected = ui.phase == Phase.Connected
    val ring by animateColorAsState(
        when (ui.phase) {
            Phase.Connected -> Green
            Phase.Searching, Phase.Connecting -> Amber
            Phase.Failed -> Red
            Phase.Idle -> Idle
        },
        label = "ring"
    )
    val listState = rememberLazyListState()
    LaunchedEffect(ui.logs.size) {
        if (ui.logs.isNotEmpty()) listState.animateScrollToItem(ui.logs.lastIndex)
    }

    var showAdd by remember { mutableStateOf(false) }
    var addText by remember { mutableStateOf("") }

    // Session timer and live traffic numbers (device-wide counters, sampled every second).
    var seconds by remember { mutableStateOf(0L) }
    var downTotal by remember { mutableStateOf(0L) }
    var upTotal by remember { mutableStateOf(0L) }
    var speed by remember { mutableStateOf(0L) }
    LaunchedEffect(connected) {
        seconds = 0L; downTotal = 0L; upTotal = 0L; speed = 0L
        if (connected) {
            val baseRx = TrafficStats.getTotalRxBytes()
            val baseTx = TrafficStats.getTotalTxBytes()
            var lastRx = baseRx
            var lastTx = baseTx
            while (true) {
                delay(1000)
                seconds += 1
                val rx = TrafficStats.getTotalRxBytes()
                val tx = TrafficStats.getTotalTxBytes()
                downTotal = (rx - baseRx).coerceAtLeast(0L)
                upTotal = (tx - baseTx).coerceAtLeast(0L)
                speed = ((rx - lastRx) + (tx - lastTx)).coerceAtLeast(0L)
                lastRx = rx
                lastTx = tx
            }
        }
    }

    // Exit IP and country, fetched a few times after the tunnel is up.
    var exitIp by remember { mutableStateOf<String?>(null) }
    var exitCc by remember { mutableStateOf("") }
    LaunchedEffect(connected) {
        exitIp = null
        exitCc = ""
        if (connected) {
            var attempt = 0
            while (exitIp == null && attempt < 5) {
                delay(if (attempt == 0) 1500L else 3000L)
                val r = fetchExitInfo()
                if (r != null) {
                    exitIp = r.first
                    exitCc = r.second
                }
                attempt++
            }
        }
    }

    // System dialog asking the user to allow the VPN connection.
    val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.toggle() else vm.permissionDenied()
    }
    LaunchedEffect(ui.permissionRequest) {
        ui.permissionRequest?.let {
            vm.permissionConsumed()
            vpnPermission.launch(it)
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = Color(0xFF0B1620),
            title = { Text("افزودن کانفیگ دستی", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "لینک vless / trojan / ss، آدرس اشتراک (https://...)، لینک کانال تلگرام (t.me/...) یا کل کانفیگ JSON را بچسبانید. هر مورد در یک خط.",
                        color = Muted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = addText,
                        onValueChange = { addText = it },
                        modifier = Modifier.fillMaxWidth().height(170.dp),
                        textStyle = TextStyle(color = Color.White, fontSize = 12.sp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.addManual(addText)
                    addText = ""
                    showAdd = false
                }) { Text("افزودن", color = Green, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val clip = clipboard.getText()?.text
                        if (!clip.isNullOrEmpty()) addText = clip
                    }) { Text("چسباندن", color = Cyan) }
                    TextButton(onClick = { showAdd = false }) { Text("بستن", color = Muted) }
                }
            }
        )
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        PhotoBackdrop()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // App name with status dot
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(10.dp).background(if (connected) Green else Idle, CircleShape))
                Spacer(Modifier.size(8.dp))
                Text(APP_NAME, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(12.dp))
            TickRing(color = ring, active = if (connected) (seconds % 60).toInt() + 1 else 0, onClick = { vm.toggle() }) {
                if (connected) {
                    Text(fmtTime(seconds), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Light)
                    Text("زمان اتصال", color = Muted, fontSize = 12.sp)
                } else {
                    Icon(Icons.Default.PowerSettingsNew, null, tint = ring, modifier = Modifier.size(72.dp))
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                ui.title,
                color = if (connected) Green else Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("دانلود ↓", fmtBytes(downTotal), Green, Modifier.weight(1f))
                StatCard("آپلود ↑", fmtBytes(upTotal), Violet, Modifier.weight(1f))
                StatCard("سرعت", fmtBytes(speed) + "/s", Gold, Modifier.weight(1f))
            }

            // Exit node card: flag + IP
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CardBg)
                    .border(1.dp, Cyan.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (exitIp != null) flagOf(exitCc) else "\uD83C\uDF10", fontSize = 30.sp)
                Spacer(Modifier.size(12.dp))
                Column {
                    Text("نود خروجی", color = Muted, fontSize = 12.sp)
                    Text(
                        when {
                            !connected -> "—"
                            exitIp == null -> "در حال دریافت…"
                            else -> exitIp ?: "—"
                        },
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (connected && exitIp != null && exitCc.isNotEmpty()) {
                        Text(exitCc.uppercase(Locale.US), color = Muted, fontSize = 12.sp)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CardBg)
                    .border(1.dp, Muted.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ModeChip("Xray", selected = true, enabled = true, modifier = Modifier.weight(1f))
                ModeChip("سایفون", selected = false, enabled = false, modifier = Modifier.weight(1f))
                ModeChip("تور", selected = false, enabled = false, modifier = Modifier.weight(1f))
                ModeChip("وارپ", selected = false, enabled = false, modifier = Modifier.weight(1f))
            }

            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.nextServer() },
                    enabled = ui.canSwitch && !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Muted.copy(alpha = 0.4f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) {
                    Icon(Icons.Default.History, null, tint = Green, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("سرور بعدی", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { showAdd = true },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Green),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) {
                    Icon(Icons.Default.Add, null, tint = Green, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("افزودن کانفیگ", fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(6.dp))
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                items(ui.logs) { line ->
                    Text(
                        line.text,
                        color = when (line.kind) {
                            LogKind.Ok -> Green
                            LogKind.Warn -> Amber
                            LogKind.Error -> Red
                            LogKind.Info -> Muted
                        },
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CHANNELS.forEach { (label, url) ->
                    OutlinedButton(
                        onClick = { uriHandler.openUri(url) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        border = BorderStroke(1.dp, Green),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Green)
                    ) { Text(label, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun TickRing(
    color: Color,
    active: Int,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val size: Dp = 220.dp
    Box(
        modifier = Modifier.size(size).clip(CircleShape).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(size)) {
            val c = center
            val outer = this.size.minDimension / 2f - 6.dp.toPx()
            val inner = outer - 14.dp.toPx()
            for (i in 0 until 60) {
                val a = Math.toRadians((i * 6 - 90).toDouble())
                val on = i < active
                drawLine(
                    color = if (on) color else color.copy(alpha = 0.18f),
                    start = Offset(c.x + (inner * cos(a)).toFloat(), c.y + (inner * sin(a)).toFloat()),
                    end = Offset(c.x + (outer * cos(a)).toFloat(), c.y + (outer * sin(a)).toFloat()),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        Box(
            modifier = Modifier
                .size(156.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.08f))
                .border(2.dp, color.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, accent: Color, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(CardBg)
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Text(label, color = accent, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ModeChip(title: String, selected: Boolean, enabled: Boolean, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Green.copy(alpha = 0.18f) else Color.Transparent)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            title,
            color = if (selected) Color.White else Muted.copy(alpha = if (enabled) 1f else 0.5f),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontSize = 14.sp
        )
        if (!enabled) Text("به‌زودی", color = Muted.copy(alpha = 0.4f), fontSize = 10.sp)
    }
}
