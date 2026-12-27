package com.alitamim.alivpn

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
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

/** A user-supplied proxy link applied to all apps through the sing-box TUN. */
object ManualProxy {
    private fun prefs(context: Context) = context.getSharedPreferences("manual_proxy", Context.MODE_PRIVATE)

    fun load(context: Context): String = prefs(context).getString("link", "").orEmpty()

    fun save(context: Context, link: String) = prefs(context).edit().putString("link", link.trim()).apply()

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

    /** Blocking. If the manual proxy fails, the automatic servers are used instead of turning off. */
    fun connect(context: Context, link: String): Boolean {
        if (start(context, config(link))) return true
        Thread.sleep(1500)
        val ok = VlessFallback.connect(context) {}
        if (ok) {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(
                    context.applicationContext,
                    "پروکسی دستی وصل نشد؛ با سرور خودکار وصل شد",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        return ok
    }

    /** Blocking; starts the tunnel with [config] and stops it again if no traffic passes. */
    fun start(context: Context, config: String): Boolean {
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
            // A server group needs a moment to test its members.
            Thread.sleep(3000)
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
