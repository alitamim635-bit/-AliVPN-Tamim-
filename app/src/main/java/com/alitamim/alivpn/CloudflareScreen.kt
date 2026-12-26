package com.alitamim.alivpn

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alitamim.alivpn.core.CloudflareDeployer
import com.alitamim.alivpn.core.ServerTester
import com.alitamim.alivpn.core.VlessParser
import com.alitamim.alivpn.core.XrayVpnEngine
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class CloudflareViewModel(app: Application) : AndroidViewModel(app) {
    private val engine = XrayVpnEngine(app)
    private val prefs = app.getSharedPreferences("cloudflare", Context.MODE_PRIVATE)
    private var job: Job? = null

    var link by mutableStateOf(prefs.getString("link", null))
        private set
    var message by mutableStateOf("")
        private set
    var working by mutableStateOf(false)
        private set
    var connected by mutableStateOf(false)
        private set

    fun isActive(): Boolean = working || connected

    fun connect(email: String, apiKey: String) {
        if (working) return
        working = true
        job = viewModelScope.launch {
            try {
                val uri = link ?: run {
                    message = "در حال ساخت سرور در حساب کلادفلر شما…"
                    val created = CloudflareDeployer.deploy(email.trim(), apiKey.trim())
                    prefs.edit().putString("link", created).apply()
                    link = created
                    created
                }
                val server = VlessParser.parse(uri) ?: error("لینک سرور نامعتبر است")
                message = "در حال اتصال…"
                engine.start(server).getOrThrow()
                var ok = false
                for (attempt in 1..5) {
                    if (ServerTester.probeViaProxy("https://www.gstatic.com/generate_204") != null) {
                        ok = true
                        break
                    }
                    delay(3_000)
                }
                if (ok) {
                    connected = true
                    message = "متصل شد"
                } else {
                    engine.stop()
                    message = "سرور ساخته شد ولی پاسخ نداد. چند دقیقه بعد دوباره امتحان کنید."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                engine.stop()
                message = e.message ?: "خطا"
            } finally {
                working = false
            }
        }
    }

    fun disconnect() {
        job?.cancel()
        engine.stop()
        working = false
        connected = false
        message = ""
    }

    fun forget() {
        disconnect()
        prefs.edit().remove("link").apply()
        link = null
    }

    fun denied() {
        message = "اجازه‌ی VPN داده نشد"
    }
}

@Composable
fun CloudflareScreen(vm: CloudflareViewModel) {
    val context = LocalContext.current
    var email by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }

    fun start() {
        vm.connect(email, apiKey)
        apiKey = ""
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) start() else vm.denied()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A))
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("اتصال با کلادفلر", color = Color(0xFFD4AF37), fontSize = 24.sp)
        if (vm.link == null) {
            Field("ایمیل حساب کلادفلر", email, KeyboardType.Email, false) { email = it }
            Field("Global API Key", apiKey, KeyboardType.Password, true) { apiKey = it }
            Text(
                "کلید فقط برای ساخت سرور به کلادفلر فرستاده می‌شود و ذخیره نمی‌شود.",
                color = Color.Gray, fontSize = 12.sp, textAlign = TextAlign.Center
            )
        }
        Button(
            enabled = vm.isActive() || vm.link != null || (email.isNotBlank() && apiKey.isNotBlank()),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (vm.isActive()) {
                    vm.disconnect()
                } else {
                    val intent = VpnService.prepare(context)
                    if (intent != null) permission.launch(intent) else start()
                }
            }
        ) {
            Text(if (vm.isActive()) "قطع / لغو" else "اتصال")
        }
        Text(vm.message, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
        if (vm.link != null && !vm.isActive()) {
            TextButton(onClick = { vm.forget() }) { Text("حذف سرور ذخیره‌شده") }
        }
    }
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType, secret: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
