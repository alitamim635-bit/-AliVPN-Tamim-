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
import androidx.compose.foundation.layout.navigationBarsPadding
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

/** Connection modes. LANTERN and the old PSIPHON page open the official apps of those VPNs. */
enum class JabalMode(val label: String) {
    WIREGUARD("WireGuard"),
    WOW("WoW"),
    MASQUE("MASQUE"),
    LANTERN("Lantern"),
    TOR("Tor"),
    XRAY("Xray")
}

private val Mint = Color(0xFF7CFFCB)
private val Deep = Color(0xFF06425F)

/** App name shown on the main screen. */
private const val APP_TITLE = "Roghi کوچولو"

/**
 * Home screen: sea-blue background, a big round photo as the connect button, quick buttons
 * (manual config, manual proxy, subscription) and the mode chips.
 *
 * The photo is read from res/drawable/roghi.jpg. Without that file the screen shows a plain power button,
 * so the build never breaks.
 *
 * [readyModes] lists modes whose engine is implemented. Tapping connect on another mode shows a message.
 * [statusMessage] (progress or an error) replaces the status line under the button.
 * [quickActions] is drawn under the status line and gets the selected mode.
 */
@Composable
fun JabalHomeScreen(
    readyModes: Set<JabalMode> = emptySet(),
    connected: Boolean = false,
    statusMessage: String? = null,
    onConnectToggle: (JabalMode) -> Unit = {},
    quickActions: @Composable (JabalMode) -> Unit = {}
) {
    var selected by remember { mutableStateOf(JabalMode.WIREGUARD) }
    var notice by remember { mutableStateOf<String?>(null) }
    // While a message is shown the tunnel is still being tested, so do not show "connected" yet.
    val live = connected && statusMessage == null

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF04364F), Color(0xFF0A6A8E), Color(0xFF12A3B5)))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(APP_TITLE, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text("فیلترشکن رایگان", color = Color(0xFFB8F1F5), fontSize = 14.sp)

            Spacer(Modifier.weight(1f))

            Hero(live = live) {
                if (selected in readyModes) {
                    notice = null
                    onConnectToggle(selected)
                } else {
                    notice = "حالت ${selected.label} هنوز آماده نیست"
                }
            }

            Spacer(Modifier.height(14.dp))
            val line = notice ?: statusMessage
            Text(
                text = line ?: if (live) "متصل شد" else "برای اتصال لمس کنید",
                color = if (line != null) Color(0xFFFFD27A) else Color.White,
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(18.dp))
            quickActions(selected)
            Spacer(Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Deep.copy(alpha = 0.55f))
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

/** The round photo that is also the connect button. */
@Composable
private fun Hero(live: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val resId = remember { context.resources.getIdentifier("roghi", "drawable", context.packageName) }
    val ring = if (live) Mint else Color.White.copy(alpha = 0.6f)

    Box(Modifier.size(236.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(224.dp)
                .clip(CircleShape)
                .background(Deep)
                .border(5.dp, ring, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (resId != 0) {
                Image(
                    painter = painterResource(resId),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    Icons.Filled.PowerSettingsNew,
                    contentDescription = "اتصال",
                    tint = ring,
                    modifier = Modifier.size(96.dp)
                )
            }
        }
        if (resId != 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Deep)
                    .border(3.dp, ring, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.PowerSettingsNew,
                    contentDescription = "اتصال",
                    tint = ring,
                    modifier = Modifier.size(34.dp)
                )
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
                if (isSelected) Mint else Color.White.copy(alpha = 0.25f),
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            mode.label,
            color = if (isSelected) Mint else Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            if (isReady) "آماده" else "به‌زودی",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 11.sp
        )
    }
}
