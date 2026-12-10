package com.alitamim.alivpn

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

private val Bg = Color(0xFF050B14)
private val Green = Color(0xFF22C58B)
private val Idle = Color(0xFF3A4A5A)
private val Amber = Color(0xFFD4A017)
private val Red = Color(0xFFE5534B)
private val Muted = Color(0xFF8FA3B5)
private const val TELEGRAM_CHANNEL_URL = "https://t.me/ConfigYab_FREE"

@Composable
fun HomeScreen(vm: HomeViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val busy = ui.phase == Phase.Searching || ui.phase == Phase.Connecting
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

    Column(
        modifier = Modifier.fillMaxSize().background(Bg).padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(40.dp))
        Box(
            modifier = Modifier.size(250.dp).background(ring.copy(alpha = 0.10f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(190.dp)
                    .clip(CircleShape)
                    .background(ring.copy(alpha = 0.08f))
                    .border(3.dp, ring, CircleShape)
                    .clickable { vm.toggle() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PowerSettingsNew, null, tint = ring, modifier = Modifier.size(72.dp))
            }
        }

        Spacer(Modifier.height(24.dp))
        OutlinedButton(
            onClick = { vm.nextServer() },
            enabled = ui.canSwitch && !busy,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, Muted.copy(alpha = 0.4f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
        ) {
            Icon(Icons.Default.History, null, tint = Green, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("سرور بعدی", fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.height(16.dp))
        Text(
            ui.title,
            color = if (ui.phase == Phase.Connected) Green else Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))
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
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            OutlinedButton(
                onClick = { uriHandler.openUri(TELEGRAM_CHANNEL_URL) },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Green),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Green)
            ) { Text("کانال تلگرام کانفیگ رایگان", fontWeight = FontWeight.Bold) }
        }
    }
}
