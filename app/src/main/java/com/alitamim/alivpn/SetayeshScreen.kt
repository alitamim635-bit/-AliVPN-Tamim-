package com.alitamim.alivpn

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alitamim.alivpn.core.SubscriptionFetcher
import kotlinx.coroutines.launch

private val Sky = Brush.verticalGradient(listOf(Color(0xFF1B1147), Color(0xFF0B1E3F), Color(0xFF06121F)))
private val Aqua = Color(0xFF2EE6D6)
private val Pink = Color(0xFFFF5FA2)
private val Sun = Color(0xFFFFC857)
private val Soft = Color(0xFFB7C3E0)
private val Glass = Color(0x1AFFFFFF)

@Composable
fun SetayeshScreen(vm: HomeViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var proxyDialog by remember { mutableStateOf(false) }
    var proxy by remember { mutableStateOf("") }

    fun saveProxy(scheme: String) {
        val address = proxy.trim().substringAfter("://")
        proxyDialog = false
        Toast.makeText(context, vm.addManual("$scheme://$address"), Toast.LENGTH_LONG).show()
    }

    val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.toggle() else vm.permissionDenied()
    }
    LaunchedEffect(ui.permissionRequest) {
        ui.permissionRequest?.let {
            vm.permissionConsumed()
            vpnPermission.launch(it)
        }
    }

    val connected = ui.phase == Phase.Connected
    val busy = ui.phase == Phase.Searching || ui.phase == Phase.Connecting
    val ring = Brush.linearGradient(if (connected) listOf(Aqua, Color(0xFF39FF88)) else listOf(Pink, Aqua))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Sky)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, top = 96.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Setayesh", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
        Text("خروجی ترجیحی: آمریکا 🇺🇸", color = Aqua, fontSize = 13.sp)
        Spacer(Modifier.height(30.dp))
        Box(
            modifier = Modifier
                .size(210.dp)
                .clip(CircleShape)
                .background(ring)
                .clickable { vm.toggle() }
                .padding(8.dp)
                .clip(CircleShape)
                .background(Color(0xFF10173A)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("⏻", color = if (connected) Aqua else Color.White, fontSize = 62.sp)
                Text(
                    if (connected) "قطع اتصال" else if (busy) "لغو" else "وصل کن",
                    color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(22.dp))
        Text(
            if (ui.phase == Phase.Idle) "آماده اتصال" else ui.title,
            color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(ui.logs.lastOrNull()?.text ?: "", color = Soft, fontSize = 12.sp, textAlign = TextAlign.Center)
        if (ui.canSwitch) {
            Text(
                "سرور بعدی ›", color = Pink, fontSize = 15.sp,
                modifier = Modifier.clickable { vm.nextServer() }.padding(10.dp)
            )
        }
        Spacer(Modifier.height(24.dp))
        Tile("＋ افزودن کانفیگ دستی", Aqua) { dialog = "افزودن کانفیگ دستی" }
        Spacer(Modifier.height(12.dp))
        Tile("＋ پروکسی دستی (همه برنامه‌ها)", Sun) { proxyDialog = true }
        Spacer(Modifier.height(12.dp))
        Tile("＋ افزودن اشتراک", Pink) { dialog = "افزودن اشتراک" }
    }

    dialog?.let { title ->
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    placeholder = { Text("vless:// ، vmess:// ، ss:// ، trojan:// یا لینک اشتراک") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val value = input
                    dialog = null
                    scope.launch {
                        val message = vm.addManual(SubscriptionFetcher.expand(value))
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        input = ""
                    }
                }) { Text("ذخیره") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("بستن") } }
        )
    }

    if (proxyDialog) {
        AlertDialog(
            onDismissRequest = { proxyDialog = false },
            title = { Text("پروکسی دستی") },
            text = {
                OutlinedTextField(
                    value = proxy,
                    onValueChange = { proxy = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("host:port یا user:pass@host:port") }
                )
            },
            confirmButton = { TextButton(onClick = { saveProxy("socks") }) { Text("ذخیره SOCKS5") } },
            dismissButton = { TextButton(onClick = { saveProxy("httpproxy") }) { Text("ذخیره HTTP") } }
        )
    }
}

@Composable
private fun Tile(label: String, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Glass)
            .border(1.dp, accent, RoundedCornerShape(28.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
