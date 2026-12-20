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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Cyan = Color(0xFF3DE0D0)
private val Navy = Color(0xFF0A1420)

/**
 * Psiphon page (the "next step" after tapping the Psiphon chip, like the Xray page).
 * The Psiphon tunnel itself runs in the official Psiphon app. [onOpen] turns off this app's
 * own VPN (WireGuard / Xray) first and then opens Psiphon, because Android keeps only one VPN on.
 */
@Composable
fun PsiphonScreen(
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Navy)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Psiphon", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Text("اتصال با اپ رسمی Psiphon", color = Cyan, fontSize = 15.sp)

        Spacer(Modifier.weight(1f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("مراحل:", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text("۱. اگر Psiphon نصب نیست، «دانلود» را بزنید.", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
            Text("۲. «قطع بقیه و باز کردن Psiphon» را بزنید و آنجا وصل شوید.", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
            Text(
                "با زدن دکمهٔ زیر، WireGuard و Xray این اپ ابتدا خاموش می‌شوند تا Psiphon بتواند وصل شود.",
                color = Color(0xFFFFB74D),
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onOpen,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Navy)
        ) {
            Text("قطع بقیه و باز کردن Psiphon", fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onDownload,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("دانلود Psiphon", color = Cyan, fontSize = 15.sp)
        }
        TextButton(onClick = onBack) {
            Text("بازگشت", color = Color.White.copy(alpha = 0.7f))
        }
    }
}
