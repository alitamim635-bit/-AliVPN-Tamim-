package com.alitamim.alivpn

import android.content.Context
import android.util.Base64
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
import java.net.URLEncoder

/** A user-supplied proxy link applied to all apps through the sing-box TUN. */
object ManualProxy {
    private fun prefs(context: Context) = context.getSharedPreferences("manual_proxy", Context.MODE_PRIVATE)

    fun load(context: Context): String = prefs(context).getString("link", "").orEmpty()

    fun save(context: Context, link: String) = prefs(context).edit().putString("link", link.trim()).apply()

    /** Standard ss:// links carry base64(method:password); the config builder expects it decoded. */
    fun normalize(link: String): String {
        if (!link.startsWith("ss://")) return link
        val body = link.removePrefix("ss://")
        val at = body.substringBefore('#').lastIndexOf('@')
        if (at < 0) return link
        val user = body.substring(0, at)
        if (':' in user || '%' in user) return link
        val decoded = runCatching {
            val plain = user.replace('-', '+').replace('_', '/').trimEnd('=')
            String(Base64.decode(plain + "=".repeat((4 - plain.length % 4) % 4), Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull() ?: return link
        if (':' !in decoded) return link
        val method = decoded.substringBefore(':')
        val password = URLEncoder.encode(decoded.substringAfter(':'), "UTF-8")
        return "ss://$method:$password" + body.substring(at)
    }

    fun config(link: String): String {
        val scheme = link.substringBefore("://").lowercase()
        val direct = scheme == "socks" || scheme == "socks5" || scheme == "http"
        val source = if (direct) "vless://id@example.com:443" else normalize(link)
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

    /** Blocking; call from a worker thread. */
    fun connect(context: Context, link: String): Boolean {
        val config = config(link)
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
        if (!ok) VlessFallback.stop(context)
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
                Text("لینک vless، vmess، trojan، ss، socks5 یا http را وارد کن. روی همه برنامه‌ها اعمال می‌شود.")
                OutlinedTextField(value = link, onValueChange = { link = it; error = null }, maxLines = 5)
                error?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val value = link.trim()
                if (runCatching { ManualProxy.config(value) }.isSuccess) onConnect(value)
                else error = "لینک نامعتبر یا پشتیبانی‌نشده است"
            }) { Text("ذخیره و اتصال") }
        },
        dismissButton = { TextButton(onClick = onClear) { Text("حذف (حالت خودکار)") } }
    )
}
