package com.alitamim.alivpn

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Connection modes planned for Jabal VPN. See JABAL_VPN.md. */
enum class JabalMode(val label: String) {
    WIREGUARD("WireGuard"),
    WOW("WoW"),
    MASQUE("MASQUE"),
    PSIPHON("Psiphon"),
    TOR("Tor"),
    XRAY("Xray")
}

private val Cyan = Color(0xFF3DE0D0)
private val Navy = Color(0xFF0A1420)

/** App name shown on the main screen. */
private const val APP_TITLE = "jabaltamim"

/**
 * Jabal VPN home screen (UI only).
 *
 * The background image is read from res/drawable/bg_home.jpg. If the file is not
 * there yet the screen falls back to a plain dark background, so the build never breaks.
 *
 * [readyModes] lists modes whose engine is actually implemented. Tapping connect on a
 * mode that is not in this set shows a message instead of faking a connection.
 *
 * [statusMessage] (for example "trying route 3 of 16" or an error) replaces the status line
 * under the button, so it never covers the mode chips.
 */
@Composable
fun JabalHomeScreen(
    readyModes: Set<JabalMode> = emptySet(),
    connected: Boolean = false,
    statusMessage: String? = null,
    onConnectToggle: (JabalMode) -> Unit = {}
) {
    var selected by remember { mutableStateOf(JabalMode.WIREGUARD) }
    var notice by remember { mutableStateOf<String?>(null) }
    // While a message is shown the tunnel is still being tested, so do not show "connected" yet.
    val live = connected && statusMessage == null

    Box(Modifier.fillMaxSize().background(Navy)) {
        JabalBackground()

        Column(
            modifier = Modifier.fillMaxSize().statusBarsPadding().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(APP_TITLE, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("فیلترشکن رایگان و متن‌باز", color = Cyan, fontSize = 15.sp)

            Spacer(Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .size(120.dp)
                    .clip(CircleShape)
                    .background(Navy.copy(alpha = 0.7f))
                    .border(3.dp, if (live) Cyan else Color.White.copy(alpha = 0.5f), CircleShape)
                    .clickable {
                        if (selected in readyModes) {
                            notice = null
                            onConnectToggle(selected)
                        } else {
                            notice = "حالت ${selected.label} هنوز آماده نیست"
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.PowerSettingsNew,
                    contentDescription = "اتصال",
                    tint = if (live) Cyan else Color.White,
                    modifier = Modifier.size(56.dp)
                )
            }

            Spacer(Modifier.height(12.dp))
            val line = notice ?: statusMessage
            Text(
                text = line ?: if (live) "متصل شد" else "برای اتصال لمس کنید",
                color = if (line != null) Color(0xFFFFB74D) else Color.White,
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(24.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Navy.copy(alpha = 0.75f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                JabalMode.values().toList().chunked(3).forEach { rowModes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowModes.forEach { mode ->
                            ModeChip(
                                mode = mode,
                                isSelected = mode == selected,
                                isReady = mode in readyModes,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    selected = mode
                                    notice = null
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeChip(
    mode: JabalMode,
    isSelected: Boolean,
    isReady: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(
                1.5.dp,
                if (isSelected) Cyan else Color.White.copy(alpha = 0.2f),
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            mode.label,
            color = if (isSelected) Cyan else Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            if (isReady) "آماده" else "به‌زودی",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun JabalBackground() {
    val context = LocalContext.current
    val resId = remember {
        context.resources.getIdentifier("bg_home", "drawable", context.packageName)
    }
    if (resId != 0) {
        Image(
            painter = painterResource(resId),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alignment = Alignment.BottomCenter
        )
    }
    // Dark gradient: hides the "WOLF VPN" text at the top of the photo and keeps text readable.
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                listOf(Color(0xF20A1420), Color(0x330A1420), Color(0xCC0A1420))
            )
        )
    )
}
