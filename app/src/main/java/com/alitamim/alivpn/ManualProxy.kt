package com.alitamim.alivpn

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.net.URI

/** User-supplied proxy links applied to all apps through the sing-box TUN. */
object ManualProxy {
    /** How many pasted links are really tried, one after another. */
    private const val MAX_TRIES = 8
    private val LINK_START = Regex("(?:vless|vmess|trojan|ss|socks5|socks|http)://")

    private fun prefs(context: Context) = context.getSharedPreferences("manual_proxy", Context.MODE_PRIVATE)

    fun load(context: Context): String = prefs(context).getString("link", "").orEmpty()

    fun save(context: Context, link: String) = prefs(context).edit().putString("link", link.trim()).apply()

    /**
     * Every link inside a pasted text. The text may hold many links, emoji, notes, and even links glued
     * together; each link ends where whitespace or the next link starts.
     */
    fun extractLinks(text: String): List<String> {
        val starts = LINK_START.findAll(text).map { it.range.first }.toList()
        return starts.mapIndexed { i, start ->
            val end = if (i + 1 < starts.size) starts[i + 1] else text.length
            text.substring(start, end).trim().takeWhile { !it.isWhitespace() }.trimEnd('.', ',', ';')
        }.filter { it.length >= 12 }.distinct()
    }

    fun config(link: String): String {
        val scheme = link.substringBefore("://").lowercase()
        val direct = scheme == "socks" || scheme == "socks5" || scheme == "http"
        val source = if (direct) "vless://id@example.com:443" else link
        val profile = CandidateProfile("manual", source.substringBefore("://").lowercase(), "", 0, source)
        val json = SingBoxConfigBuilder.buildConfig(profile)
        val outbounds = json.getJSONArray("outbounds")
        if (direct) {
            val uri = URI(link.substringBefore('#'))
            require(!uri.host.isNullOrBlank() && uri.port in 1..65535) { "آدرس یا پورت پروکسی درست نیست" }
            val out = JSONObject()
                .put("type", if (scheme == "http") "http" else "socks")
                .put("tag", "proxy")
                .put("server", uri.host)
                .put("server_port", uri.port)
            uri.userInfo?.let {
                out.put("username", it.substringBefore(':')).put("password", it.substringAfter(':', ""))
            }
            outbounds.put(0, out)
        }
        outbounds.remove(2)
        json.getJSONObject("route").put("default_domain_resolver", "direct-dns")
        json.getJSONObject("dns").getJSONArray("servers").getJSONObject(0).put("detour", "proxy")
        return json.toString()
    }

    /** True if [text] holds at least one link this app can turn into a working config. */
    fun isValid(text: String): Boolean =
        extractLinks(text).ifEmpty { listOf(text.trim()) }.any { runCatching { config(it) }.isSuccess }

    /** Blocking; call from a worker thread. Tries every link found in [text] until one works. */
    fun connect(context: Context, text: String): Boolean {
        val links = extractLinks(text).ifEmpty { listOf(text.trim()) }.take(MAX_TRIES)
        for (link in links) {
            if (connectOne(context, link)) return true
        }
        return false
    }

    private fun connectOne(context: Context, link: String): Boolean {
        val config = runCatching { config(link) }.getOrNull() ?: return false
        val prefs = context.getSharedPreferences(AliVpnService.PREFS, Context.MODE_PRIVATE)
        prefs.edit().remove(AliVpnService.KEY_STATE).commit()
        AliVpnService.start(context.applicationContext, config)
        var state: String? = null
        var waited = 0
        while (waited < 15_000 && state != AliVpnService.STATE_CONNECTED && state != AliVpnService.STATE_ERROR) {
            Thread.sleep(500)
            waited += 500
            state = prefs.getString(AliVpnService.KEY_STATE, null)
        }
        var ok = false
        if (state == AliVpnService.STATE_CONNECTED) {
            Thread.sleep(1500)
            ok = runBlocking { AliSoftEtherConnector.verifyInternet() }
        }
        if (!ok) {
            VlessFallback.stop(context)
            Thread.sleep(1500)
        }
        return ok
    }
}

@Composable
fun ManualProxyDialog(initial: String, onDismiss: () -> Unit, onConnect: (String) -> Unit, onClear: () -> Unit) {
    var link by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("پروکسی دستی") },
        text = {
            Column {
                Text("یک یا چند لینک vless، vmess، trojan، ss، socks5 یا http را وارد کن. به ترتیب امتحان می‌شوند و روی همه برنامه‌ها اعمال می‌شود.")
                OutlinedTextField(value = link, onValueChange = { link = it; error = null }, maxLines = 5)
                error?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val value = link.trim()
                if (ManualProxy.isValid(value)) onConnect(value)
                else error = "لینک نامعتبر یا پشتیبانی‌نشده است"
            }) { Text("ذخیره و اتصال") }
        },
        dismissButton = { TextButton(onClick = onClear) { Text("حذف (حالت خودکار)") } }
    )
}
