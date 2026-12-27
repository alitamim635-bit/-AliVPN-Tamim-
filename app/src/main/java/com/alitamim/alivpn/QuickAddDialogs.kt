package com.alitamim.alivpn

import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alitamim.alivpn.core.ManualConfigStore
import com.alitamim.alivpn.core.SubscriptionStore
import com.alitamim.alivpn.core.TorBridgeStore
import kotlinx.coroutines.launch

private val Mint = Color(0xFF7CFFCB)
private val Panel = Color(0xFF07344A)
private val Muted = Color(0xFFB8D8E2)

/**
 * The quick buttons under the connect button: manual config, manual proxy (works for every app on
 * the phone), subscription link, and (in Tor mode) Tor bridges.
 * Configs and proxies are used by the Xray mode, which also reads the Telegram channels.
 */
@Composable
fun QuickActions(mode: JabalMode) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickChip("＋ کانفیگ دستی", Modifier.weight(1f)) { dialog = "config" }
            QuickChip("＋ پروکسی دستی", Modifier.weight(1f)) { dialog = "proxy" }
            QuickChip("＋ اشتراک", Modifier.weight(1f)) { dialog = "sub" }
        }
        if (mode == JabalMode.TOR) {
            val count = TorBridgeStore.load(context).size
            QuickChip(if (count > 0) "＋ پل Tor ($count)" else "＋ پل Tor", Modifier.fillMaxWidth()) { dialog = "bridge" }
        }
    }

    when (dialog) {
        "config", "proxy" -> PasteDialog(
            title = if (dialog == "config") "افزودن کانفیگ دستی" else "پروکسی دستی (برای همه برنامه‌های گوشی)",
            hint = if (dialog == "config") {
                "vless:// ، vmess:// ، trojan:// یا ss://\nچند لینک را می‌توانید زیر هم بچسبانید"
            } else {
                "socks5://user:pass@host:port یا http://host:port\n(کانفیگ‌های دیگر هم پذیرفته می‌شود)"
            },
            initial = "",
            onSave = { text ->
                val r = ManualConfigStore.add(context, text)
                val parts = ArrayList<String>()
                if (r.added.isNotEmpty()) parts.add("${r.added.size} مورد ذخیره شد؛ حالت Xray را بزنید")
                if (r.duplicates > 0) parts.add("${r.duplicates} تکراری")
                if (r.invalid > 0) parts.add("${r.invalid} نامعتبر")
                Toast.makeText(context, if (parts.isEmpty()) "لینک معتبری پیدا نشد" else parts.joinToString(" • "), Toast.LENGTH_LONG).show()
                r.added.isNotEmpty()
            },
            onDismiss = { dialog = null }
        )
        "sub" -> PasteDialog(
            title = "افزودن اشتراک",
            hint = "https://... (لینک اشتراک)\nهر بار که Xray وصل می‌شود، اشتراک دوباره خوانده می‌شود",
            initial = "",
            onSave = { text ->
                val url = text.trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    Toast.makeText(context, "آدرس اشتراک باید با https شروع شود", Toast.LENGTH_LONG).show()
                    false
                } else {
                    SubscriptionStore.addUrl(context, url)
                    Toast.makeText(context, "در حال دریافت اشتراک…", Toast.LENGTH_SHORT).show()
                    scope.launch {
                        val result = runCatching { SubscriptionStore.importUrl(context, url) }
                        val message = result.fold(
                            { count -> "$count کانفیگ جدید از اشتراک اضافه شد" },
                            { "دریافت اشتراک ناموفق بود" }
                        )
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                    true
                }
            },
            onDismiss = { dialog = null }
        )
        "bridge" -> PasteDialog(
            title = "پل‌های Tor",
            hint = "هر خط یک پل (obfs4 / snowflake / webtunnel).\nپل را از ربات تلگرام @GetBridgesBot یا سایت bridges.torproject.org بگیرید.",
            initial = TorBridgeStore.load(context).joinToString("\n"),
            onSave = { text ->
                val n = TorBridgeStore.save(context, text)
                Toast.makeText(context, "$n پل ذخیره شد", Toast.LENGTH_LONG).show()
                true
            },
            onDismiss = { dialog = null }
        )
    }
}

@Composable
private fun QuickChip(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, Mint.copy(alpha = 0.8f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Mint, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

/** A dialog with a big text box and a paste button. [onSave] returns true when the dialog should close. */
@Composable
private fun PasteDialog(
    title: String,
    hint: String,
    initial: String,
    onSave: (String) -> Boolean,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        titleContentColor = Color.White,
        textContentColor = Muted,
        title = { Text(title) },
        text = {
            Column {
                Text(hint, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    minLines = 4,
                    maxLines = 8,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (onSave(text)) onDismiss() }) { Text("ذخیره", color = Mint) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    val clip = clipboard.getText()?.text.orEmpty()
                    if (clip.isNotBlank()) text = if (text.isBlank()) clip else text + "\n" + clip
                }) { Text("چسباندن", color = Muted) }
                TextButton(onClick = onDismiss) { Text("بستن", color = Muted) }
            }
        }
    )
}
