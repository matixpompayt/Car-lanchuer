package pl.mati.caros.emulator

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Ui(a: MainActivity) = MaterialTheme(darkColorScheme(primary = C.Accent, onPrimary = C.OnAccent, background = C.Bench, surface = C.Panel, onSurface = C.Ink)) {
    val den = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides if (a.pc && LocalConfiguration.current.screenWidthDp >= 1500) Density(den.density * 1.15f, den.fontScale) else den) {
    val tick = Apps.tick
    val ready = remember(tick) { Kind.entries.all { Apps.has(it) } }
    Box(Modifier.fillMaxSize().background(C.Bench).systemBarsPadding().imePadding()) {
        if (a.leaving) {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Glyph(R.drawable.i_power_settings_new, C.Dim, 40.dp); T("Wyłączam CAR OS i Connect", 18) }
            return@Box
        }
        if (!ready && a.radio.on.not() && a.phone.on.not()) { First(a); return@Box }
        val cfg = LocalConfiguration.current
        val side = cfg.screenWidthDp > cfg.screenHeightDp; val low = side && cfg.screenHeightDp < 520; val big = side && !low
        // liczy się wysokość, bo przy klawiaturze komputera Android zgłasza ją jako widoczną, choć nic nie zajmuje
        val ime = WindowInsets.ime.getBottom(LocalDensity.current) > with(LocalDensity.current) { 120.dp.toPx() }
        // klawiatura do pisania na ekranie radia albo telefonu: miejsce zostaje dla tego ekranu
        val typing = ime && !ownField.value; val own = ime && ownField.value
        LaunchedEffect(typing) { a.typing = typing }
        // ten sam widok ekranów w każdym układzie, bez uruchamiania aplikacji od nowa przy obrocie
        val stage = remember { movableContentOf<Modifier> { m -> Stage(a, m) } }
        val s = a.section
        when {
            low -> Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f)) { if (!ime) News(a); stage(Modifier.weight(1f).fillMaxWidth().padding(8.dp)); if (!typing) DriveBar(a, false, true) }
                if (s != null && !typing) Panel(a, s, Modifier.width(310.dp).fillMaxHeight().background(C.Panel))
                if (!ime) Column(Modifier.fillMaxHeight().background(C.Panel).verticalScroll(rememberScrollState()).padding(4.dp)) {
                    Shown.entries.forEach { x -> IconBtn(x.icon, x.label, 42.dp, if (x in a.shown) C.Accent else C.Dim) { a.toggle(x) } }
                    Box(Modifier.width(42.dp).padding(vertical = 4.dp).height(1.dp).background(C.Edge))
                    Section.entries.forEach { x -> IconBtn(x.icon, x.label, 42.dp, if (x == s) C.Accent else C.Ink) { a.section = if (x == s) null else x } }
                    Box(Modifier.width(42.dp).padding(vertical = 4.dp).height(1.dp).background(C.Edge))
                    IconBtn(R.drawable.i_power_settings_new, "Wyłącz emulator", 42.dp, C.Hot) { a.askOff = true }
                }
            }
            big -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f)) {
                    Column(Modifier.weight(1f).fillMaxHeight()) { Screens(a); News(a); stage(Modifier.weight(1f).fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp)) }
                    Column(Modifier.width(if (s == null) 84.dp else 392.dp).fillMaxHeight().background(C.Panel)) {
                        if (s == null) Column(Modifier.padding(vertical = 6.dp)) { Section.entries.forEach { x -> Tab(x, false, Modifier.fillMaxWidth()) { a.section = x } } }
                        else { Row(Modifier.fillMaxWidth().padding(6.dp)) { Section.entries.forEach { x -> Tab(x, x == s, Modifier.weight(1f)) { a.section = if (x == s) null else x } } }; Panel(a, s, Modifier.fillMaxWidth().weight(1f)) }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(C.Bench))
                DriveBar(a, true, false)
            }
            else -> Column(Modifier.fillMaxSize()) {
                if (!ime) { Screens(a); News(a) }
                if (!own) stage(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 10.dp))
                if (s != null && !typing) Panel(a, s, (if (own) Modifier.weight(1f) else Modifier.fillMaxHeight(.44f)).fillMaxWidth().background(C.Panel))
                if (!ime) {
                    if (s == null) DriveBar(a, false, false) else { Box(Modifier.fillMaxWidth().height(1.dp).background(C.Raised)); DriveBar(a, false, true) }
                    Row(Modifier.fillMaxWidth().background(C.Panel).padding(horizontal = 6.dp).padding(bottom = 4.dp)) { Section.entries.forEach { x -> Tab(x, x == s, Modifier.weight(1f)) { a.section = if (x == s) null else x } } }
                }
            }
        }
    }
    }
    listOf(a.radio to "CAR OS", a.phone to "CAR OS Connect").forEach { (d, n) -> d.crash?.let { Crash(a, d, n, it) } }
    if (a.askOff) Off(a)
}

/** Które ekrany stoją na stole. Licznik pojawia się dopiero po włączeniu. */
@Composable
private fun Screens(a: MainActivity) = Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        listOf(Shown.RADIO, Shown.PHONE, Shown.CLUSTER).forEach { s ->
            val on = s in a.shown
            Row(
                Modifier.clip(RoundedCornerShape(11.dp)).background(if (on) C.Panel else Color.Transparent).clickable(role = Role.Checkbox, onClickLabel = if (on) "Ukryj" else "Pokaż") { a.toggle(s) }.padding(horizontal = 12.dp, vertical = 9.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) { Glyph(s.icon, if (on) C.Accent else C.Dim, 20.dp); T(s.label, 15, if (on) C.Ink else C.Dim, FontWeight.Medium, lines = 1) }
        }
    }
    IconBtn(R.drawable.i_power_settings_new, "Wyłącz emulator", 44.dp, C.Hot) { a.askOff = true }
}

/** Całkowite wyłączenie. Druga możliwość zostawia sam emulator. */
@Composable
private fun Off(a: MainActivity) = AlertDialog(
    { a.askOff = false }, containerColor = C.Panel, tonalElevation = 0.dp,
    title = { T("Wyłączyć emulator?", 20, w = FontWeight.SemiBold) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("CAR OS i CAR OS Connect zamkną się całkowicie, także w tle. Ustawienia i parowanie zostają." + if (a.pc) " Zamknie się też okno Androida." else "", 15, C.Dim)
            Btn("Wyłącz wszystko", Look.HOT, R.drawable.i_power_settings_new, Modifier.fillMaxWidth()) { a.askOff = false; a.quit() }
            if (a.radio.on || a.phone.on) Btn("Tylko CAR OS i Connect", modifier = Modifier.fillMaxWidth()) { a.appsOff() }
        }
    },
    confirmButton = { Btn("Anuluj") { a.askOff = false } },
)

@Composable
private fun Tab(s: Section, on: Boolean, m: Modifier, click: () -> Unit) = Column(
    m.clip(RoundedCornerShape(12.dp)).background(if (on) C.Raised else Color.Transparent).clickable(role = Role.Tab, onClick = click).padding(vertical = 8.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally,
) { Glyph(s.icon, if (on) C.Accent else C.Dim); T(s.label, 12, if (on) C.Ink else C.Dim, FontWeight.Medium, lines = 1) }

/** Pasek z nową wersją: każda aplikacja osobno. */
@Composable
private fun News(a: MainActivity) {
    val tick = Apps.tick
    val list = remember(tick, Apps.packs, Apps.channel.toMap()) { Kind.entries.filter { Apps.has(it) && Apps.waiting(it) != null } }
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        list.forEach { k ->
            val w = Apps.waiting(k) ?: return@forEach; val p = Apps.progress[k]
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp)).background(C.Panel).padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                T(if (p == null) "Jest ${k.title} ${w.version}" else if (p == Apps.OPEN) "Potwierdź instalację ${k.title}" else if (p == Apps.RETRY) "Słaby zasięg, ponawiam ${k.title}" else "Pobieram ${k.title} ${w.version}, ${(p * 100).toInt()}%", 15, modifier = Modifier.weight(1f).padding(vertical = 9.dp), lines = 1)
                if (p == null) Btn("Zaktualizuj", Look.MAIN) { Apps.install(k) }
            }
        }
        Apps.emulator?.let { u ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp)).background(C.Panel).padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                T(Apps.emulatorProgress?.let { "Pobieram emulator ${u.version}, ${(it * 100).toInt()}%" } ?: "Jest nowy emulator ${u.version}", 15, modifier = Modifier.weight(1f).padding(vertical = 9.dp), lines = 1)
                if (Apps.emulatorProgress == null) Btn("Zaktualizuj", Look.MAIN) { Apps.installEmulator() }
            }
        }
    }
}

/** Pierwsze uruchomienie: brakuje co najmniej jednej aplikacji. */
@Composable
private fun First(a: MainActivity) {
    val ctx = LocalContext.current; val tick = Apps.tick
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 460.dp), Arrangement.spacedBy(18.dp)) {
            T("Zainstaluj CAR OS i Connect", 28, w = FontWeight.SemiBold)
            T("Emulator uruchamia je w osobnych wersjach. Zwykły CAR OS i Connect na tym urządzeniu zostają bez zmian.", 16, C.Dim)
            if (!remember(tick) { Apps.allowed(ctx) }) Btn("Pozwól emulatorowi instalować aplikacje", Look.MAIN, modifier = Modifier.fillMaxWidth()) { Apps.askAllowed(ctx) }
            Kind.entries.forEach { k -> Box(Modifier.clip(RoundedCornerShape(16.dp)).background(C.Panel).padding(16.dp)) { AppRow(k) } }
            Apps.note?.let { T(it, 14, C.Hot) }
            Apps.offline?.let { T("Nie sprawdzono nowszych wersji. $it", 13, C.Dim) }
            if (Apps.offline != null && !Apps.checking) Btn("Sprawdź ponownie", icon = R.drawable.i_refresh) { Apps.check(self = !a.pc, ask = true) }
            if (Kind.entries.any { Apps.has(it) }) Btn("Otwórz z tym, co jest") { a.startShown() }
        }
    }
}

@Composable
private fun Crash(a: MainActivity, d: Device, name: String, text: String) = AlertDialog(
    { d.crash = null }, containerColor = C.Panel, tonalElevation = 0.dp,
    title = { T("$name się wyłączył", 20, w = FontWeight.SemiBold) },
    text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { T("Emulator uruchamia aplikację od nowa. Opis błędu:", 15, C.Dim); Text(text, Modifier.heightIn(max = 300.dp).clip(RoundedCornerShape(10.dp)).background(C.Bench).verticalScroll(rememberScrollState()).padding(12.dp), C.Ink, 11.sp, fontFamily = FontFamily.Monospace) } },
    confirmButton = { Btn("Wyślij opis", Look.MAIN) { a.share("$name ${d.version}\n$text") } },
    dismissButton = { Btn("Zamknij") { d.crash = null } },
)
