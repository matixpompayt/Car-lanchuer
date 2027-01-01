package pl.mati.carlauncher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.carlauncher.data.NetState
import pl.mati.carlauncher.data.SystemControls

/** Ikonka internetu na górnym pasku: hotspot telefonu, Wi-Fi, karta SIM albo brak internetu. */
@Composable
fun NetBarIcon() {
    val s by NetState.state.collectAsState()
    val offline by NetState.offline.collectAsState()
    val (icon, label, tint) = when {
        offline -> Triple(Icons.Rounded.WifiOff, "Brak internetu", CarColors.Orange)
        s.kind == NetState.Kind.HOTSPOT -> Triple(Icons.Rounded.WifiTethering, "Hotspot telefonu", if (s.ok) LocalAccent.current else CarColors.Muted)
        s.kind == NetState.Kind.SIM -> Triple(Icons.Rounded.SimCard, "Internet z karty SIM", CarColors.Muted)
        s.kind == NetState.Kind.WIFI -> Triple(Icons.Rounded.Wifi, "Wi-Fi", CarColors.Muted)
        else -> Triple(Icons.Rounded.WifiOff, "Brak internetu", CarColors.Muted)
    }
    Icon(icon, label, tint = tint, modifier = Modifier.size(if (s.kind == NetState.Kind.HOTSPOT || offline) 24.dp else 21.dp))
}

/** Wi-Fi w radiu wyłączone, więc hotspot z telefonu nic nie da. Android 10 nie pozwala włączyć go za kierowcę. */
@Composable
fun WifiOffBanner() {
    val ctx = LocalContext.current
    val show by NetState.askWifi.collectAsState()
    LaunchedEffect(show) { if (show) { kotlinx.coroutines.delay(30_000); NetState.askWifi.value = false } }
    Box(
        Modifier.fillMaxWidth().padding(start = CarColors.theme.insetStart + 12.dp, end = CarColors.theme.insetEnd + 12.dp, top = 58.dp + CarColors.theme.insetTop),
        contentAlignment = Alignment.TopEnd,
    ) {
        AnimatedVisibility(show, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            val shape = RoundedCornerShape(28.dp)
            Row(
                Modifier.widthIn(max = 860.dp).clip(shape).carSurface(shape, CarColors.Panel, heavy = true).border(2.dp, CarColors.Orange.copy(alpha = 0.55f), shape)
                    .clickable(enabled = false) {}.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Icon(Icons.Rounded.WifiOff, null, tint = CarColors.Orange, modifier = Modifier.size(42.dp))
                Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Wi-Fi w radiu jest wyłączone", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Włącz je, a radio połączy się z hotspotem telefonu", fontSize = 18.sp, color = CarColors.Text2)
                }
                PrimaryButton("Włącz", { NetState.askWifi.value = false; SystemControls.openWifiPanel(ctx) })
                RoundIconButton(Icons.Rounded.Close, "Zamknij", 48.dp, { NetState.askWifi.value = false })
            }
        }
    }
}
