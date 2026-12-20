package com.alitamim.alivpn

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alitamim.alivpn.core.MtProxy
import com.alitamim.alivpn.core.MtProxyRepository
import kotlinx.coroutines.launch

private val Violet = Color(0xFF8E7CF3)
private val Panel = Color(0xFF0B1620)
private val Muted = Color(0xFF8FA3B5)
private val Ok = Color(0xFF22C58B)

/**
 * "Telegram proxy" button (below the manual-config button) and a list of working MTProto proxies.
 * Tapping a proxy opens Telegram's own "connect proxy" screen. These proxies only help Telegram.
 */
@Composable
fun MtProxyOverlay() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<Pair<MtProxy, Int>>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load() {
        if (loading) return
        scope.launch {
            loading = true
            error = null
            list = try { MtProxyRepository.fetchAlive() } catch (e: Exception) { emptyList() }
            if (list.isEmpty()) error = "پروکسی سالمی پیدا نشد؛ بعداً دوباره امتحان کنید"
            loading = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        OutlinedButton(
            onClick = {
                show = true
                if (list.isEmpty()) load()
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(end = 12.dp, top = 46.dp),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, Violet),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Violet)
        ) {
            Text("پروکسی تلگرام", fontSize = 12.sp)
        }
    }

    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            containerColor = Panel,
            titleContentColor = Color.White,
            textContentColor = Muted,
            title = { Text("پروکسی تلگرام") },
            text = {
                Column {
                    Text(
                        "روی یکی بزنید تا در تلگرام باز شود. این پروکسی‌ها فقط برای خود تلگرام است، نه کل گوشی.",
                        fontSize = 12.sp
                    )
                    Box(Modifier.height(10.dp))
                    when {
                        loading -> Text("در حال جستجو و تست...", color = Color.White, fontSize = 13.sp)
                        error != null -> Text(error ?: "", color = Color(0xFFFFB74D), fontSize = 13.sp)
                        else -> LazyColumn(Modifier.fillMaxWidth().height(320.dp)) {
                            items(list) { item ->
                                val p = item.first
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { openInTelegram(context, p) }
                                        .padding(vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("${p.server}:${p.port}", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    Text("${item.second}ms", color = Ok, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { load() }, enabled = !loading) { Text("تازه‌سازی", color = Violet) }
            },
            dismissButton = {
                TextButton(onClick = { show = false }) { Text("بستن", color = Muted) }
            }
        )
    }
}

private fun openInTelegram(context: android.content.Context, p: MtProxy) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(p.link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) {
        Toast.makeText(context, "تلگرام نصب نیست", Toast.LENGTH_LONG).show()
    }
}
