package com.alitamim.alivpn

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val Black = Color(0xFF0A0A0A)
private val Card = Color(0xFF181818)
private val Gold = Color(0xFFD4AF37)
private val Grey = Color(0xFFA8A8A8)

@Composable
fun SetayeshScreen(vm: HomeViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()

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
    val configCount = ui.logs.lastOrNull { it.text.contains("کانفیگ دریافت شد") }
        ?.text?.substringBefore(' ') ?: "0"
    val ping = ui.logs.lastOrNull { it.text.contains("پینگ واقعی") }
        ?.text?.substringAfterLast(' ') ?: "هنوز بررسی نشده"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("♛", color = Gold, fontSize = 48.sp)
        Text("tamimi", color = Gold, fontSize = 36.sp, fontWeight = FontWeight.Bold)
        Text("اتصال امن، ساده و سریع", color = Grey, fontSize = 15.sp)
        Spacer(Modifier.height(20.dp))
        Text(
            ui.logs.lastOrNull()?.text ?: "آماده اتصال",
            color = Grey, fontSize = 12.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(32.dp))
        Box(
            modifier = Modifier
                .size(190.dp)
                .clip(CircleShape)
                .background(Card)
                .clickable { vm.toggle() }
                .padding(17.dp)
                .background(Gold.copy(alpha = if (connected) 0.28f else 0.08f), CircleShape)
                .border(2.dp, if (connected) Gold else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text("T", color = Gold, fontSize = 64.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(32.dp))
        Text(
            if (ui.phase == Phase.Idle) "هنوز متصل نیستید" else ui.title,
            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Gold)
                .clickable { vm.toggle() }
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                when {
                    connected -> "قطع اتصال"
                    busy -> "لغو"
                    else -> "اتصال"
                },
                color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Bold
            )
        }
        if (ui.canSwitch) {
            Spacer(Modifier.height(12.dp))
            Text(
                "سرور بعدی", color = Gold, fontSize = 15.sp,
                modifier = Modifier.clickable { vm.nextServer() }.padding(8.dp)
            )
        }
        Spacer(Modifier.height(20.dp))
        InfoRow("کانفیگ‌های دریافت‌شده", configCount)
        Spacer(Modifier.height(12.dp))
        InfoRow("پینگ اتصال", ping)
        Spacer(Modifier.height(20.dp))
        Text(
            "سازنده: علی تمیمی غریب (میان آب)",
            color = Gold, fontSize = 13.sp, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Card)
            .padding(18.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Grey, fontSize = 14.sp)
        Text(value, color = Color.White, fontSize = 14.sp)
    }
}
