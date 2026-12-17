package pl.mati.carlauncher.ui

import androidx.compose.foundation.layout.widthIn

import androidx.compose.material.icons.rounded.Work

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Build
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import pl.mati.carlauncher.data.ServiceRepository
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pl.mati.carlauncher.data.AlertRepository
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.ui.graphics.asImageBitmap
import pl.mati.carlauncher.data.AutostartManager
import pl.mati.carlauncher.data.RouteRepository
import pl.mati.carlauncher.data.Prefs as P2
import pl.mati.carlauncher.data.NotificationRepository
import pl.mati.carlauncher.data.ObdManager
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.SystemControls
import pl.mati.carlauncher.data.WeatherRepository

/** Górny pasek systemu. Dotknij lub przeciągnij w dół → centrum sterowania. */
@Composable
fun StatusBar() {
    val now by rememberNow()
    val temp by WeatherRepository.temperature.collectAsState()
    val obd by ObdManager.status.collectAsState()
    val bt by SystemControls.bluetoothOn.collectAsState()
    val wifi by SystemControls.wifiOn.collectAsState()
    val vol by SystemControls.volume.collectAsState()
    val ntf by NotificationRepository.items.collectAsState()
    var drag by remember { mutableFloatStateOf(0f) }

    Box(
        Modifier
            .fillMaxWidth()
            .height(if (CarColors.theme.compactStatus) 46.dp else 52.dp)
            .pointerInput(Unit) { detectTapGestures { UiState.controlCenter.value = true } }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = { if (drag > 30f) UiState.controlCenter.value = true },
                ) { _, dy -> drag += dy }
            },
    ) {
        Box(
            Modifier.align(Alignment.TopCenter).padding(top = 6.dp).size(56.dp, 5.dp)
                .clip(RoundedCornerShape(3.dp)).background(CarColors.Switch),
        )
        // zima: lampki choinkowe wzdłuż paska
        ChristmasLights(Modifier.matchParentSize())
        Row(
            Modifier.fillMaxSize().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(formatTime(now), fontSize = if (CarColors.theme.compactStatus) 22.sp else 26.sp, fontWeight = if (CarColors.theme.compactStatus) FontWeight.Bold else FontWeight.SemiBold)
            // plakietka eventu (korona, flaga, znicz…)
            EventBadge()
            Spacer(Modifier.width(12.dp))
            Text(formatDate(now), fontSize = 18.sp, color = CarColors.Muted)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ntf.isNotEmpty()) BarIcon(Icons.Rounded.NotificationsNone, ntf.size.toString())
                if (obd != ObdManager.Status.OFF) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(obdColor(obd)))
                        Text("OBD", fontSize = 18.sp, color = CarColors.Muted)
                    }
                }
                ServiceBarIcon()
                // płatek śniegu przy ≤ 4 °C (możliwe oblodzenie), jak w zegarach VW
                val iceOn by Prefs.iceWarn.collectAsState()
                val outT = outsideTemp()
                if (iceOn && outT != null && outT <= 4) {
                    Icon(Icons.Rounded.AcUnit, "Uwaga, ślisko", tint = Color(0xFF7CC8FF), modifier = Modifier.size(22.dp))
                }
                temp?.let { BarIcon(Icons.Rounded.Thermostat, "$it°C") }
                BarIcon(if (bt) Icons.Rounded.Bluetooth else Icons.Rounded.BluetoothDisabled, null)
                BarIcon(if (wifi) Icons.Rounded.Wifi else Icons.Rounded.WifiOff, null)
                PhoneSignal()
                BarIcon(if (vol == 0) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, vol.toString())
            }
        }
    }
}

@Composable
private fun BarIcon(icon: ImageVector, text: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(icon, null, tint = CarColors.Muted, modifier = Modifier.size(21.dp))
        if (text != null) Text(text, fontSize = 18.sp, color = CarColors.Muted)
    }
}

@Composable
fun ControlCenter() {
    val open by UiState.controlCenter.collectAsState()
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    LaunchedEffect(open) { if (open) SystemControls.refresh(ctx) }

    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x9E050608))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    UiState.controlCenter.value = false
                },
        )
    }
    AnimatedVisibility(open, enter = slideInVertically { -it }, exit = slideOutVertically { -it }) {
        var drag by remember { mutableFloatStateOf(0f) }
        Box(Modifier.fillMaxWidth().padding(start = CarColors.theme.insetStart, end = CarColors.theme.insetEnd)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                    .carSurface(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp), CarColors.Panel, heavy = true)
                    .border(1.dp, CarColors.Border, RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { drag = 0f },
                            onDragEnd = { if (drag < -40f) UiState.controlCenter.value = false },
                        ) { _, dy -> drag += dy }
                    }
                    .padding(start = 22.dp, end = 22.dp, top = 24.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                ControlsColumn(Modifier.weight(1f), activity)
                NotificationsColumn(Modifier.width(380.dp))
            }
        }
    }
}

@Composable
private fun ControlsColumn(modifier: Modifier, activity: Activity?) {
    val ctx = LocalContext.current
    val wifi by SystemControls.wifiOn.collectAsState()
    val bt by SystemControls.bluetoothOn.collectAsState()
    val light by pl.mati.carlauncher.data.ThemeManager.light.collectAsState()
    val manual by pl.mati.carlauncher.data.ThemeManager.override.collectAsState()
    val night = !light
    val obd by ObdManager.status.collectAsState()
    val mac by Prefs.obdMac.collectAsState()
    val bri by SystemControls.brightness.collectAsState()
    val vol by SystemControls.volume.collectAsState()
    val volMax by SystemControls.volumeMax.collectAsState()
    var askedWrite by remember { mutableStateOf(false) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            QuickTile(Icons.Rounded.Wifi, "Wi-Fi", if (wifi) "Włączone" else "Wyłączone", wifi, Modifier.weight(1f)) {
                SystemControls.openWifiPanel(ctx)
            }
            QuickTile(Icons.Rounded.Bluetooth, "Bluetooth", if (bt) "Włączony" else "Wyłączony", bt, Modifier.weight(1f)) {
                if (!SystemControls.toggleBluetooth(ctx)) {
                    Launch.start(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            QuickTile(
                Icons.Rounded.DarkMode, "Tryb nocny",
                (if (night) "Ciemny, przygaszony" else "Wyłączony – jasny") + (if (manual == null) " · auto" else ""),
                night, Modifier.weight(1f),
            ) { pl.mati.carlauncher.data.ThemeManager.toggleNight() }
            QuickTile(
                Icons.Rounded.Speed, "OBD2",
                when (obd) {
                    ObdManager.Status.CONNECTED -> "Połączony"
                    ObdManager.Status.CONNECTING -> "Łączenie…"
                    ObdManager.Status.ERROR -> "Błąd – ponawiam"
                    ObdManager.Status.OFF -> if (mac == null) "Nie skonfigurowano" else "Wyłączony"
                },
                obd == ObdManager.Status.CONNECTED || obd == ObdManager.Status.CONNECTING, Modifier.weight(1f),
            ) {
                val m = mac
                when {
                    m == null -> UiState.openSettings("car")
                    obd == ObdManager.Status.OFF -> ObdManager.start(m)
                    else -> ObdManager.stop()
                }
            }
        }
        // ADAS jednym dotknięciem: wyłączony = nie startuje, kamera i nagrywanie stoją, bez ostrzeżeń i widżetów
        val adasInst by pl.mati.carlauncher.data.Adas.installed.collectAsState()
        if (adasInst != null) {
            val adasEn by pl.mati.carlauncher.data.Prefs.adasEnabled.collectAsState()
            val adasSt by pl.mati.carlauncher.data.Adas.state.collectAsState()
            val adasLive = adasSt?.let { it.running && System.currentTimeMillis() - it.at < 3000 } == true
            QuickTile(
                Icons.Rounded.Videocam, "CAR OS ADAS",
                when {
                    !adasEn -> "Wyłączony całkowicie – dotknij, żeby włączyć"
                    adasLive -> "Działa – dotknij, żeby wyłączyć"
                    else -> "Włączony, czeka na jazdę – dotknij, żeby wyłączyć"
                },
                adasEn, Modifier.fillMaxWidth(),
            ) {
                if (adasEn) {
                    pl.mati.carlauncher.data.Prefs.setAdasEnabled(false)
                    pl.mati.carlauncher.data.Adas.stopNow()
                    Toaster.show("ADAS wyłączony – kamera, wykrywanie i nagrywanie stoją")
                } else {
                    pl.mati.carlauncher.data.Prefs.setAdasEnabled(true)
                    if (pl.mati.carlauncher.data.Prefs.adasMode.value == "always") pl.mati.carlauncher.data.Adas.startNow()
                    Toaster.show("ADAS włączony")
                }
            }
        }
        FillSlider(
            bri / 100f,
            {
                if (!SystemControls.canWriteSettings(ctx) && !askedWrite) {
                    askedWrite = true
                    Toaster.show("Zezwól CAR OS na zmianę ustawień systemu, żeby sterować jasnością")
                    SystemControls.requestWriteSettings(ctx)
                }
                SystemControls.setBrightness(activity, ctx, (it * 100).toInt())
            },
            Icons.Rounded.WbSunny, "Jasność", "$bri%",
        )
        FillSlider(
            if (volMax > 0) vol.toFloat() / volMax else 0f,
            { SystemControls.setVolume(ctx, Math.round(it * volMax)) },
            Icons.Rounded.VolumeUp, "Głośność", "$vol",
        )
    }
}

@Composable
private fun QuickTile(icon: ImageVector, title: String, sub: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Row(
        modifier
            .height(96.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (on) accent else CarColors.Raised)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val fg = if (on) CarColors.Bg else CarColors.Text
        Icon(icon, null, tint = fg, modifier = Modifier.size(30.dp))
        Column {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = fg)
            Text(sub, fontSize = 15.sp, color = if (on) CarColors.Bg.copy(alpha = 0.75f) else CarColors.Muted, maxLines = 1)
        }
    }
}

@Composable
private fun NotificationsColumn(modifier: Modifier) {
    val items by NotificationRepository.items.collectAsState()
    val accent = LocalAccent.current
    val now by rememberNow()
    Column(modifier.height(392.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Powiadomienia", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (items.isNotEmpty()) {
                Text(
                    "Wyczyść", fontSize = 16.sp, color = CarColors.Muted,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { NotificationRepository.clearAll() }.padding(10.dp),
                )
            }
        }
        if (items.isEmpty()) {
            Text("Brak powiadomień", fontSize = 17.sp, color = CarColors.Muted, modifier = Modifier.padding(vertical = 20.dp, horizontal = 4.dp))
        }
        items.take(4).forEach { n ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .carSurface(RoundedCornerShape(18.dp), CarColors.Raised)
                    .clickable {
                        UiState.controlCenter.value = false
                        when (n.action) {
                            "update" -> UiState.openSettings("update")
                            "obd" -> UiState.go(Screen.VEHICLE)
                            "service" -> UiState.go(Screen.SERVICE)
                            "fuel" -> UiState.go(Screen.FUEL)
                            else -> NotificationRepository.open(n)
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(CarColors.Track),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (n.action == "update") Icons.Rounded.SystemUpdate else Icons.Rounded.NotificationsNone, null, tint = accent, modifier = Modifier.size(24.dp))
                }
                Column(Modifier.weight(1f)) {
                    val mins = ((now - n.time) / 60000).coerceAtLeast(0)
                    Text("${n.app} · ${if (mins < 1) "teraz" else "$mins min"}", fontSize = 14.sp, color = CarColors.Muted, maxLines = 1)
                    Text(
                        listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString(" – "),
                        fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.align(Alignment.CenterHorizontally).size(56.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(CarColors.Switch)
                .clickable { UiState.controlCenter.value = false },
        )
    }
}

/** Pionowy wskaźnik głośności po zmianie suwakiem. */
@Composable
fun VolumeHud() {
    val at by SystemControls.volumeHudAt.collectAsState()
    val vol by SystemControls.volume.collectAsState()
    val max by SystemControls.volumeMax.collectAsState()
    var visible by remember { mutableStateOf(false) }
    val accent = LocalAccent.current
    LaunchedEffect(at) {
        if (at == 0L) return@LaunchedEffect
        visible = true
        delay(1300)
        visible = false
    }
    Box(Modifier.fillMaxSize().padding(end = 28.dp), contentAlignment = Alignment.CenterEnd) {
        AnimatedVisibility(visible && !UiState.controlCenter.value, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.size(64.dp, 300.dp).clip(RoundedCornerShape(32.dp)).background(CarColors.Panel.copy(alpha = 0.95f))
                    .border(1.dp, CarColors.Switch, RoundedCornerShape(32.dp)),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(if (max > 0) vol.toFloat() / max else 0f).background(accent.copy(alpha = 0.33f)))
                Column(Modifier.padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.VolumeUp, null, tint = CarColors.Text, modifier = Modifier.size(26.dp))
                    Text("$vol", fontSize = 16.sp)
                }
            }
        }
    }
}


/** Ile map jest teraz na ekranie – na mapie ostrzeżenie CamSam jest częścią mapy (panel pod ograniczeniem). */
object CamSamUi {
    val maps = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Wywołać w mapie: dopóki mapa jest na ekranie, ostrzeżenie pokazuje panel w mapie, nie pasek u góry. */
    @Composable
    fun RegisterMap() {
        androidx.compose.runtime.DisposableEffect(Unit) {
            maps.value = maps.value + 1
            onDispose { maps.value = (maps.value - 1).coerceAtLeast(0) }
        }
    }
}

/** Automatyczne chowanie ostrzeżeń z radia (z telefonu znikają na sygnał końca / po 45 s ciszy). */
@Composable
private fun AlertAutoDismiss(alert: AlertRepository.Alert?) {
    LaunchedEffect(alert?.time) {
        val a = alert ?: return@LaunchedEffect
        if (a.fromPhone) return@LaunchedEffect
        delay(60_000)
        if (AlertRepository.current.value?.time == a.time) AlertRepository.dismiss()
    }
}

/**
 * Ostrzeżenie CamSam na ekranach bez mapy – karta pod paskiem stanu w stylu systemu
 * (na mapie pokazuje je panel CamSam, a ten pasek się nie pojawia).
 */
@Composable
fun RoadAlertBanner() {
    val alert by AlertRepository.current.collectAsState()
    val maps by CamSamUi.maps.collectAsState()
    AlertAutoDismiss(alert)
    val show = alert != null && maps == 0
    var last by remember { mutableStateOf<AlertRepository.Alert?>(null) }
    alert?.let { last = it }
    Box(Modifier.fillMaxWidth().padding(start = CarColors.theme.insetStart, end = CarColors.theme.insetEnd, top = 58.dp + CarColors.theme.insetTop), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(show, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            last?.let { CamSamAlertCard(it, Modifier.widthIn(max = 640.dp)) }
        }
    }
}

/** Kolor ostrzeżenia: czerwony, gdy pasek CamSam ma czerwone segmenty albo jest blisko. */
private fun alertTone(a: AlertRepository.Alert): Color =
    if (a.bar.contains('R') || (a.distM ?: Int.MAX_VALUE) < 300) Color(0xFFFF4D4D) else Color(0xFFFF9F2E)

/** Treść ostrzeżenia: ikona, odliczana odległość, nazwa, ulica, pasek – w kolorach interfejsu. */
@Composable
private fun CamSamAlertCard(a: AlertRepository.Alert, modifier: Modifier = Modifier, compact: Boolean = false) {
    val ctx = LocalContext.current
    val tone = alertTone(a)
    val t = rememberInfiniteTransition(label = "cs")
    val glow by t.animateFloat(0.55f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "csg")
    val shape = RoundedCornerShape(CarColors.theme.radius(20.dp))
    Column(
        modifier
            .clip(shape)
            .carSurface(shape, CarColors.Panel, heavy = true)
            .border(2.dp, tone.copy(alpha = glow), shape)
            .clickable { if (a.fromPhone || a.source == "t") AlertRepository.dismiss() else Launch.pkg(ctx, a.pkg) }
            .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val ic = a.icon
            Box(
                Modifier.size(if (compact) 52.dp else 58.dp).clip(RoundedCornerShape(14.dp)).background(tone.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                if (ic != null) {
                    // ta sama ikona co w okienku CamSam na telefonie
                    val img = remember(ic) { ic.asImageBitmap() }
                    androidx.compose.foundation.Image(img, null, Modifier.size(if (compact) 44.dp else 50.dp).clip(RoundedCornerShape(10.dp)))
                } else {
                    Icon(Icons.Rounded.Warning, null, tint = tone, modifier = Modifier.size(32.dp))
                }
            }
            Column(Modifier.weight(1f, fill = false)) {
                a.distM?.let { AlertCountdown(it, a.distAt, tone, if (compact) 26.sp else 30.sp) }
                Text(
                    a.title, fontSize = if (compact) 17.sp else 20.sp, fontWeight = FontWeight.Bold, color = CarColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (a.text.isNotBlank()) Text(
                    a.text, fontSize = if (compact) 14.sp else 16.sp, color = CarColors.Text2,
                    maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { AlertRepository.dismiss() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Ukryj", tint = CarColors.Muted, modifier = Modifier.size(20.dp)) }
        }
        if (a.bar.isNotEmpty()) HudBar(a.bar, Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(tone))
            Text(a.app, fontSize = 12.sp, color = CarColors.Muted, maxLines = 1)
        }
    }
}

/** Pasek odległości z okienka CamSam (te same kolory segmentów co na telefonie). */
@Composable
private fun HudBar(bar: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        bar.forEach { c ->
            Box(
                Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(3.dp)).background(
                    when (c) {
                        'R' -> Color(0xFFE53935)
                        'Y' -> Color(0xFFFFD600)
                        'G' -> Color(0xFF2EC27E)
                        else -> CarColors.Raised
                    },
                ),
            )
        }
    }
}

/**
 * Panel CamSam na mapie (pod ograniczeniem prędkości): gdy CamSam działa – mała karta „CamSam · bez zagrożeń”,
 * przy ostrzeżeniu rozwija się w kartę z ikoną, odległością i paskiem. Gdy CamSam jest wyłączony – nic.
 */
@Composable
fun CamSamPanel(modifier: Modifier = Modifier) {
    CamSamUi.RegisterMap()
    val alert by AlertRepository.current.collectAsState()
    val at by AlertRepository.phoneCamsamAt.collectAsState()
    val app by AlertRepository.phoneCamsamApp.collectAsState()
    val on by Prefs.phoneAlerts.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(at) {
        while (true) {
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }
    val running = on && AlertRepository.phoneCamsamOn(now)
    val a = alert
    androidx.compose.animation.AnimatedContent(
        targetState = when {
            a != null -> 2
            running -> 1
            else -> 0
        },
        transitionSpec = {
            (fadeIn(tween(220)) + androidx.compose.animation.scaleIn(initialScale = 0.92f))
                .togetherWith(fadeOut(tween(150)))
                .using(androidx.compose.animation.SizeTransform(clip = false))
        },
        label = "camsam",
        modifier = modifier,
    ) { st ->
        when (st) {
            2 -> {
                var shown by remember { mutableStateOf(a) }
                AlertRepository.current.collectAsState().value?.let { shown = it }
                shown?.let { CamSamAlertCard(it, Modifier.width(300.dp), compact = true) }
            }
            1 -> {
                val shape = RoundedCornerShape(CarColors.theme.radius(16.dp))
                Row(
                    Modifier
                        .clip(shape)
                        .carSurface(shape, CarColors.Overlay, heavy = true)
                        .clickable { Toaster.show("$app działa na telefonie – ostrzeżenia pokażą się tutaj") }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFF2EC27E)))
                    Column {
                        Text(app, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text, maxLines = 1)
                        Text("bez zagrożeń", fontSize = 12.sp, color = CarColors.Muted, maxLines = 1)
                    }
                }
            }
            else -> Box(Modifier.size(0.dp))
        }
    }
}

/** Odległość z ostrzeżenia odliczana z prędkości auta między kolejnymi wiadomościami. */
@Composable
private fun AlertCountdown(dist: Int, at: Long, color: Color, size: androidx.compose.ui.unit.TextUnit) {
    val left by androidx.compose.runtime.produceState(dist, dist, at) {
        var d = dist.toDouble()
        var last = android.os.SystemClock.elapsedRealtime()
        // odległość mogła się zmniejszyć, zanim ostrzeżenie się pokazało
        d -= ((last - at).coerceIn(0, 10_000) / 1000.0) * ((pl.mati.carlauncher.data.LocationRepository.gpsSpeed.value ?: 0) / 3.6)
        while (true) {
            value = d.coerceAtLeast(0.0).toInt()
            delay(500)
            val now = android.os.SystemClock.elapsedRealtime()
            val v = (pl.mati.carlauncher.data.LocationRepository.gpsSpeed.value ?: 0) / 3.6
            d -= v * (now - last) / 1000.0
            last = now
        }
    }
    Text(
        if (left >= 1000) String.format(java.util.Locale("pl"), "%.1f km", left / 1000.0) else "${(left / 10) * 10} m",
        fontSize = size, fontWeight = FontWeight.Bold, color = color,
    )
}

/** „Jedziesz do domu?” – po zapłonie w ustawionych godzinach. */
@Composable
fun HomeSuggestionBanner() {
    val sug by AutostartManager.suggestion.collectAsState()
    val ctx = LocalContext.current
    val accent = LocalAccent.current
    var last by remember { mutableStateOf<pl.mati.carlauncher.data.WorkSchedule.Suggestion?>(null) }
    sug?.let { last = it }
    Box(Modifier.fillMaxSize().padding(start = CarColors.theme.insetStart, end = CarColors.theme.insetEnd, bottom = CarColors.theme.insetBottom), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(sug != null, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
            val s = last ?: return@AnimatedVisibility
            Row(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .carSurface(RoundedCornerShape(24.dp), CarColors.Panel, heavy = true)
                    .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                IconBadge(if (s.work) Icons.Rounded.Work else Icons.Rounded.Home, 56.dp)
                Column(Modifier.widthIn(max = 520.dp)) {
                    Text(s.title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Zmiana ${s.shift.name.lowercase()} ${s.shift.hours} · ${s.address}",
                        fontSize = 16.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                PrimaryButton("Jedź", {
                    AutostartManager.suggestion.value = null
                    RouteRepository.quickStart(ctx, s.address, s.target)
                    Toaster.show(if (s.work) "Wyznaczam trasę do pracy…" else "Wyznaczam trasę do domu…")
                })
                SecondaryButton("Nie", { AutostartManager.suggestion.value = null })
            }
        }
    }
}


/** Ikona serwisu na pasku: czerwona mrugająca = po terminie, pomarańczowa = wkrótce. */
@Composable
private fun ServiceBarIcon() {
    val items by ServiceRepository.items.collectAsState()
    val odo by ServiceRepository.odometerKm.collectAsState()
    val now by rememberNow()
    val state = remember(items, odo.toInt(), now / 60_000) {
        val list = ServiceRepository.dueList()
        when {
            list.any { it.overdue } -> 2
            list.any { it.soon } -> 1
            else -> 0
        }
    }
    if (state == 0) return
    val t = rememberInfiniteTransition(label = "svc")
    val a by t.animateFloat(1f, 0.15f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "a")
    Box(
        Modifier.size(40.dp).clip(CircleShape)
            .background(if (state == 2) CarColors.Red.copy(alpha = 0.18f) else Color.Transparent)
            .clickable { UiState.go(Screen.SERVICE) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Build, "Serwis",
            tint = if (state == 2) CarColors.Red else CarColors.Orange,
            modifier = Modifier.size(22.dp).alpha(if (state == 2) a else 1f),
        )
    }
}

/** Prawie pełnoekranowy alert serwisowy – znika dopiero po X. */
@Composable
fun ServiceAlertOverlay() {
    val show by AutostartManager.serviceAlert.collectAsState()
    AnimatedVisibility(show, enter = fadeIn(), exit = fadeOut()) {
        val list = remember(show) { ServiceRepository.overdue() }
        val light = CarColors.isLight
        val scrim = if (light) CarColors.Bg.copy(alpha = 0.88f) else Color(0xE6050608)
        val cardBg = if (light) androidx.compose.ui.graphics.lerp(CarColors.Card, CarColors.Red, 0.07f) else Color(0xFF1A0B0C)
        val rowBg = if (light) androidx.compose.ui.graphics.lerp(CarColors.Card, CarColors.Red, 0.14f) else Color(0xFF2A1214)
        val dueText = if (light) CarColors.Red else Color(0xFFFF8A8E)
        val t = rememberInfiniteTransition(label = "alert")
        val a by t.animateFloat(1f, 0.35f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
        Box(
            Modifier
                .fillMaxSize()
                .background(scrim)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .padding(horizontal = 70.dp, vertical = 40.dp)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(32.dp))
                    .background(cardBg)
                    .border(3.dp, CarColors.Red.copy(alpha = a), RoundedCornerShape(32.dp))
                    .padding(horizontal = 44.dp, vertical = 30.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Box(Modifier.size(84.dp).clip(CircleShape).background(CarColors.Red.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Warning, null, tint = CarColors.Red, modifier = Modifier.size(52.dp).alpha(a))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Przekroczony termin serwisu", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = CarColors.Text)
                        Text("Zaplanuj wizytę w warsztacie albo zaktualizuj dane w Serwisie.", fontSize = 20.sp, color = CarColors.Text2)
                    }
                    Box(
                        Modifier.size(72.dp).clip(CircleShape).carSurface(CircleShape, CarColors.Raised).clickable { AutostartManager.serviceAlert.value = false },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Close, "Zamknij alert", tint = CarColors.Text, modifier = Modifier.size(40.dp)) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    list.take(5).forEach { d ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(rowBg).padding(horizontal = 22.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Icon(Icons.Rounded.Build, null, tint = CarColors.Red, modifier = Modifier.size(28.dp))
                            Text(d.item.name, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text, modifier = Modifier.weight(1f))
                            Text(ServiceRepository.describe(d), fontSize = 20.sp, color = dueText)
                        }
                    }
                    if (list.size > 5) Text("i jeszcze ${list.size - 5}…", fontSize = 18.sp, color = CarColors.Muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PrimaryButton("Przejdź do serwisu", {
                        AutostartManager.serviceAlert.value = false
                        UiState.go(Screen.SERVICE)
                    })
                    SecondaryButton("Zamknij", { AutostartManager.serviceAlert.value = false })
                }
            }
        }
    }
}


/** Operator, zasięg i bateria telefonu połączonego przez Bluetooth (HFP). */
@Composable
private fun PhoneSignal() {
    val st by pl.mati.carlauncher.data.PhoneStatusRepository.status.collectAsState()
    val sig = st.signal
    if (sig == null) {
        BarIcon(Icons.Rounded.SignalCellularAlt, null)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        st.operator?.let { Text(it, fontSize = 18.sp, color = CarColors.Muted, maxLines = 1) }
        androidx.compose.foundation.Canvas(Modifier.size(22.dp, 18.dp)) {
            val bars = 5
            val w = size.width / (bars * 1.6f)
            for (i in 0 until bars) {
                val h = size.height * (i + 1) / bars
                drawRect(
                    color = if (i < sig) CarColors.Muted else CarColors.Muted.copy(alpha = 0.25f),
                    topLeft = androidx.compose.ui.geometry.Offset(i * w * 1.6f, size.height - h),
                    size = androidx.compose.ui.geometry.Size(w, h),
                )
            }
        }
        st.battery?.let { b ->
            Text("${(b.coerceIn(0, 5) * 20)}%", fontSize = 16.sp, color = if (b <= 1) CarColors.Red else CarColors.Muted)
        }
    }
}
