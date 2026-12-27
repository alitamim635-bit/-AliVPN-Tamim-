package com.alitamim.alivpn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Mint = Color(0xFF7CFFCB)
private val Deep = Color(0xFF06425F)

/**
 * Page for a VPN that runs in its own official app (Lantern). The tunnel itself lives in that app;
 * [onOpen] turns this app's own VPN off first (Android keeps only one VPN on) and then opens it.
 */
@Composable
fun ExternalAppScreen(
    appName: String,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF04364F), Color(0xFF0A6A8E), Color(0xFF12A3B5))))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(appName, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Text("اتصال با اپ رسمی $appName", color = Color(0xFFB8F1F5), fontSize = 15.sp)

        Spacer(Modifier.weight(1f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                .background(Deep.copy(alpha = 0.55f))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("مراحل:", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text("۱. اگر $appName نصب نیست، «دانلود» را بزنید.", color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp)
            Text("۲. «قطع بقیه و باز کردن $appName» را بزنید و آن‌جا وصل شوید.", color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp)
            Text(
                "با زدن دکمه‌ی زیر، WireGuard، MASQUE، Tor و Xray این اپ ابتدا خاموش می‌شوند، چون اندروید هم‌زمان فقط یک VPN را نگه می‌دارد. کشور خروجی را در خود $appName انتخاب کنید.",
                color = Color(0xFFFFD27A),
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onOpen,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Deep)
        ) {
            Text("قطع بقیه و باز کردن $appName", fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onDownload,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("دانلود $appName", color = Mint, fontSize = 15.sp)
        }
        TextButton(onClick = onBack) {
            Text("بازگشت", color = Color.White.copy(alpha = 0.8f))
        }
    }
}
