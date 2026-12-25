package com.alitamim.alivpn

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alitamim.alivpn.core.SubscriptionFetcher
import kotlinx.coroutines.launch

private val Green = Color(0xFF22C58B)
private val Panel = Color(0xFF0B1620)
private val Muted = Color(0xFF8FA3B5)

/**
 * Floating "add subscription or config" button drawn above the home screen, plus the paste dialog.
 * Empty areas of this overlay do not take touches, so the screen underneath keeps working.
 */
@Composable
fun ManualConfigOverlay(vm: HomeViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val count by vm.manualCount.collectAsStateWithLifecycle()
    var show by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize()) {
        OutlinedButton(
            onClick = { show = true },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(end = 12.dp, top = 2.dp),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, Green),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Green)
        ) {
            Text(if (count > 0) "＋ اشتراک ($count)" else "＋ اشتراک", fontSize = 12.sp)
        }
    }

    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            containerColor = Panel,
            titleContentColor = Color.White,
            textContentColor = Muted,
            title = { Text("افزودن اشتراک یا کانفیگ") },
            text = {
                Box {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                        placeholder = {
                            Text("لینک اشتراک، کانال تلگرام یا vless:// و ss://", fontSize = 12.sp)
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val input = text
                    show = false
                    scope.launch {
                        val r = vm.addManual(SubscriptionFetcher.expand(input))
                        Toast.makeText(context, r, Toast.LENGTH_LONG).show()
                        if (!r.startsWith("لینک معتبر")) text = ""
                    }
                }) { Text("ذخیره", color = Green) }
            },
            dismissButton = {
                Box {
                    TextButton(onClick = {
                        val clip = clipboard.getText()?.text.orEmpty()
                        if (clip.isNotBlank()) text = if (text.isBlank()) clip else text + "\n" + clip
                    }) { Text("چسباندن", color = Muted) }
                }
            }
        )
    }
}
