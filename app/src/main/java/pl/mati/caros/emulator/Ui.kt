package pl.mati.caros.emulator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

private val Bg = Color(0xFF0A0C0F); private val Panel = Color(0xFF14181E); private val Line = Color(0xFF2A313B)
private val Ink = Color(0xFFEEF1F4); private val Dim = Color(0xFF9AA3AE); private val Blue = Color(0xFF6CC4FF); private val BlueBg = Color(0xFF15324A)
private val Green = Color(0xFF7CF06B); private val Red = Color(0xFFE5484D)

private enum class Tab(val label: String) { BOTH("Oba"), RADIO("Radio"), PHONE("Telefon") }

@Composable
fun Ui(a: MainActivity) {
    MaterialTheme(darkColorScheme(primary = Blue, background = Bg, surface = Panel, onSurface = Ink)) {
        var tab by remember { mutableStateOf(Tab.BOTH) }
        var panel by remember { mutableStateOf(true) }
        val ctx = LocalContext.current
        val miss = remember(Setup.tick) { if (a.pc) emptyList() else Setup.missing(ctx) }
        Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().imePadding()) {
            if (miss.isNotEmpty()) { Install(a, miss); return@Column }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tab.entries.forEach { Chip(it.label, tab == it) { tab = it } }
                Spacer(Modifier.weight(1f))
                Chip("Sterowanie", panel) { panel = !panel }
            }
            Setup.update?.let { u ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(10.dp)).background(BlueBg).clickable { Setup.download(a) }.padding(12.dp)) {
                    T(Setup.progress?.let { "Pobieranie: $it%" } ?: (Regex("W środku: (.+)").find(u.notes)?.groupValues?.get(1)?.let { "Nowa wersja: $it. Dotknij, żeby zainstalować" } ?: "Jest nowa wersja emulatora. Dotknij, żeby zainstalować"), color = Blue)
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp).padding(bottom = 8.dp)) {
                val w = maxWidth; val h = maxHeight; val wide = w > h; val g = 8.dp
                val r = a.radio; val p = a.phone; val ra = r.w.toFloat() / r.h; val pa = p.w.toFloat() / p.h
                val zero = Slot(0.dp, 0.dp, 0.dp, 0.dp)
                var rs = zero; var ps = zero; var cs = zero
                if (wide) {
                    val cw = if (panel) min(360.dp, w * .32f) else 0.dp
                    val room = w - cw - (if (panel) g else 0.dp)
                    cs = Slot(w - cw, 0.dp, cw, h)
                    when (tab) {
                        Tab.BOTH -> { val pw = min(h * pa, room * .34f); ps = fit(room - pw, 0.dp, pw, h, pa); rs = fit(0.dp, 0.dp, room - pw - g, h, ra).mid(h) }
                        Tab.RADIO -> rs = fit(0.dp, 0.dp, room, h, ra).mid(h)
                        Tab.PHONE -> ps = fit(0.dp, 0.dp, room, h, pa)
                    }
                } else {
                    when (tab) {
                        Tab.BOTH -> {
                            rs = fit(0.dp, 0.dp, w, h * .4f, ra); val y = rs.h + g; val left = h - y
                            val pw = if (panel) min(left * pa, w * .46f) else w
                            ps = fit(0.dp, y, pw, left, pa); if (panel) cs = Slot(ps.x + ps.w + g, y, w - ps.x - ps.w - g, left)
                        }
                        Tab.RADIO -> { rs = fit(0.dp, 0.dp, w, h, ra); if (panel) cs = Slot(0.dp, rs.h + g, w, h - rs.h - g) }
                        Tab.PHONE -> { ps = fit(0.dp, 0.dp, w, if (panel) h * .66f else h, pa); if (panel) cs = Slot(0.dp, h * .66f + g, w, h * .34f - g) }
                    }
                }
                Screen(a, r, rs); Screen(a, p, ps)
                if (cs.w > 0.dp) Box(Modifier.offset(cs.x, cs.y).size(cs.w, cs.h)) { Controls(a) }
            }
        }
        listOf(a.radio, a.phone).forEach { d ->
            d.crash?.let { c ->
                AlertDialog(
                    onDismissRequest = { d.crash = null }, containerColor = Panel,
                    title = { T("${if (d === a.radio) "CAR OS" else "CAR OS Connect"}: awaria", 18, bold = true) },
                    text = { Text(c, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), color = Dim, fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                    confirmButton = { TextButton({ a.share("${d.title} ${d.version}\n$c") }) { Text("Wyślij") } },
                    dismissButton = { TextButton({ d.crash = null }) { Text("Zamknij") } },
                )
            }
        }
    }
}

private class Slot(val x: Dp, val y: Dp, val w: Dp, val h: Dp) { fun mid(all: Dp) = Slot(x, (all - h) / 2, w, h) }

private fun fit(x: Dp, y: Dp, w: Dp, h: Dp, aspect: Float): Slot {
    val fw = min(w, h * aspect); val fh = fw / aspect
    return Slot(x + (w - fw) / 2, y, fw, fh)
}

@Composable
private fun Screen(a: MainActivity, d: Device, s: Slot) {
    // ukryty ekran zostaje poza widokiem, żeby aplikacja działała dalej
    val hidden = s.w <= 0.dp
    val m = if (hidden) Modifier.offset(x = (-3000).dp).size(200.dp, 200.dp) else Modifier.offset(s.x, s.y).size(s.w, s.h)
    Box(m.clip(RoundedCornerShape(10.dp)).background(Color.Black).border(1.dp, Line, RoundedCornerShape(10.dp))) {
        AndroidView({ d.view }, Modifier.fillMaxSize())
        if (!d.running) Column(Modifier.fillMaxSize().background(Bg).clickable { if (d.on) d.relaunch() else d.start() }.padding(10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            T(d.title, 18, bold = true)
            T(if (d.on) d.status else "Dotknij, żeby włączyć", 13, Dim, center = true)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Controls(a: MainActivity) {
    Column(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Panel).verticalScroll(rememberScrollState()).padding(12.dp), Arrangement.spacedBy(8.dp)) {
        T(a.line, 12, Green)
        Big(if (a.driving) "Zatrzymaj auto" else if (a.routeName != null) "Jedź" else "Jedź (Warszawa)", a.driving) {
            if (!a.driving && a.routeName == null) a.choose("Miasto") { Engine.plan("Miasto", Engine.PRESETS[0].second) } else a.setDrive(!a.driving)
        }
        Head("Trasa" + (a.busy?.let { ": liczę $it" } ?: a.routeName?.let { ": $it" } ?: ""))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Engine.PRESETS.forEach { (n, p) -> Chip(n, a.routeName == n) { a.choose(n) { Engine.plan(n, p) } } }
            Chip("Nawigacja z radia", a.routeName == "Trasa z CAR OS") { a.navRoute() }
            Chip("Bez internetu", a.routeName == "Bez internetu") { a.choose("Bez internetu") { Engine.offline() } }
        }
        var from by remember { mutableStateOf("") }; var to by remember { mutableStateOf("") }
        Field("Skąd (miasto, ulica)", from) { from = it }
        Field("Dokąd", to) { to = it }
        if (from.isNotBlank() && to.isNotBlank()) Chip("Wyznacz i jedź", false) {
            a.choose("Własna") { val x = Engine.find(from); Thread.sleep(1100); val y = Engine.find(to); Engine.plan("Własna", x + y) }
        }
        Switch("Własna prędkość", a.manual) { a.manual = it; a.engine.manual = it }
        if (a.manual) Slide("${a.wanted.toInt()} km/h", a.wanted, 0f..200f) { a.wanted = it; a.engine.wanted = it.toDouble() }

        Head("Połączenia")
        Big("Sparuj radio z telefonem", false) { a.pair() }
        Switch("Internet", a.net) { a.net = it }
        Switch("GPS", a.gps) { a.gps = it }
        Switch("Adapter OBD", a.obd) { a.setObdOn(it) }
        Chip(if (a.tunnel > 0) "Tunel: ${a.tunnel} s" else "Tunel 30 s (bez GPS i internetu)", a.tunnel > 0) { a.startTunnel() }

        Head("Auto")
        Switch("Zapłon", a.ignition) { a.setPower(it) }
        Switch("Telefon odchodzi od auta", a.walking) { a.setWalk(it) }
        Slide("Paliwo ${a.fuel.toInt()}%", a.fuel, 0f..100f) { a.fuel = it; a.engine.fuel = it.toDouble() }
        Slide("Na dworze ${a.outside.toInt()} °C", a.outside, -25f..40f) { a.outside = it; a.engine.outside = it.toDouble() }

        Head("Usterki")
        Switch("Brak doładowania (P0299)", a.fault) { a.fault = it; a.engine.fault = it }
        Switch("Przegrzewanie silnika", a.overheat) { a.overheat = it; a.engine.overheat = it }
        Switch("Brak ładowania", a.alternator) { a.alternator = it; a.engine.badAlternator = it }

        DeviceBox(a, a.radio); DeviceBox(a, a.phone)
        Head("Ekran radia")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Triple(1280, 720, 160), Triple(1024, 600, 160), Triple(1920, 1080, 240), Triple(2000, 1200, 240)).forEach { (w, h, d) ->
                Chip("$w×$h", a.radio.w == w) { a.radio.size(w, h, d) }
            }
        }
        Head("Aktualizacje")
        val inside = remember { if (a.pc) emptyList() else Setup.parts(a) }
        inside.forEach { T("${it.name} ${it.version}", 13) }
        T("Emulator ${BuildConfig.VERSION_NAME}", 13)
        if (a.pc) T("Nowe wersje pobiera program na Windows przy uruchomieniu", 12, Dim)
        else Chip(Setup.checking ?: "Sprawdź aktualizacje", false) { Setup.check(true) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceBox(a: MainActivity, d: Device) {
    var text by remember { mutableStateOf("") }
    var wipe by remember { mutableStateOf(false) }
    Head(d.title + (if (d.version.isNotEmpty()) " ${d.version}" else ""))
    if (d.on) T(d.status, 12, Dim)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!d.on) Chip("Włącz", false) { d.start() } else {
            Chip("Wstecz", false) { d.back() }
            if (d === a.radio) Chip("Pomiń przywitanie", false) { d.send(14) }
            Chip("Zrzut", false) { a.shot(d) }
            Chip("Uruchom od nowa", false) { d.restart() }
            Chip(if (wipe) "Na pewno wyczyścić?" else "Wyczyść dane", wipe) { if (wipe) d.wipe(); wipe = !wipe }
            Chip("Wyłącz", false) { d.stop() }
        }
    }
    if (d.on) {
        Field("Tekst do pola na ekranie", text) { text = it }
        if (text.isNotEmpty()) Chip("Wpisz", false) { d.text(text); text = "" }
    }
}

@Composable
private fun Install(a: MainActivity, miss: List<Setup.Part>) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        T("CAR OS Emulator", 26, bold = true)
        T("Zainstaluj obie aplikacje w wersji do emulatora. Działają osobno i nie ruszają zwykłego CAR OS ani CAR OS Connect, jeśli masz je na tym telefonie.", 15, Dim)
        val ok = remember(Setup.tick) { Setup.canInstall(ctx) }
        if (!ok) Big("Pozwól na instalowanie aplikacji", false) { Setup.askInstall(ctx) }
        else miss.forEach { p -> Big("Zainstaluj ${p.name} ${p.version}", false) { Setup.install(ctx, p) } }
        Setup.message?.let { T(it, 14, Blue) }
    }
}

// ---------- drobiazgi ----------

@Composable
private fun T(t: String, size: Int = 14, color: Color = Ink, bold: Boolean = false, center: Boolean = false) =
    Text(t, color = color, fontSize = size.sp, lineHeight = (size * 1.3).sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, textAlign = if (center) TextAlign.Center else null)

@Composable
private fun Head(t: String) = Column { Spacer(Modifier.height(6.dp)); T(t, 13, Dim, bold = true) }

@Composable
private fun Chip(t: String, on: Boolean, click: () -> Unit) = Box(
    Modifier.clip(RoundedCornerShape(9.dp)).background(if (on) BlueBg else Color(0xFF1A1F26)).border(1.dp, if (on) Blue else Line, RoundedCornerShape(9.dp)).clickable(onClick = click).padding(horizontal = 12.dp, vertical = 9.dp),
) { T(t, 13, if (on) Blue else Ink) }

@Composable
private fun Big(t: String, stop: Boolean, click: () -> Unit) = Box(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (stop) Color(0xFF5A1418) else Blue).clickable(onClick = click).padding(vertical = 13.dp, horizontal = 8.dp), Alignment.Center,
) { T(t, 14, if (stop) Ink else Color(0xFF07131C), bold = true, center = true) }

@Composable
private fun Switch(t: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { set(!on) }, verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.weight(1f)) { T(t, 14) }
    Switch(on, set, colors = SwitchDefaults.colors(checkedTrackColor = BlueBg, checkedThumbColor = Blue, uncheckedTrackColor = Bg, uncheckedThumbColor = Dim, uncheckedBorderColor = Line))
}

@Composable
private fun Slide(t: String, v: Float, r: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = Column {
    T(t, 13)
    Slider(v.coerceIn(r.start, r.endInclusive), set, valueRange = r, colors = SliderDefaults.colors(thumbColor = Blue, activeTrackColor = Blue, inactiveTrackColor = Line))
}

@Composable
private fun Field(hint: String, v: String, set: (String) -> Unit) = Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(Bg).border(1.dp, Line, RoundedCornerShape(9.dp)).padding(horizontal = 12.dp, vertical = 11.dp)) {
    if (v.isEmpty()) Text(hint, color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    BasicTextField(v, set, Modifier.fillMaxWidth(), singleLine = true, textStyle = TextStyle(Ink, 14.sp), cursorBrush = SolidColor(Blue))
}
