package pl.mati.caros.emulator

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class Section(val label: String, val icon: Int) {
    ROUTE("Trasa", R.drawable.i_route), LINKS("Łączność", R.drawable.i_link), CAR("Auto", R.drawable.i_directions_car),
    FAULTS("Usterki", R.drawable.i_car_repair), APPS("Aplikacje", R.drawable.i_apps)
}

@Composable
fun Panel(a: MainActivity, s: Section, m: Modifier) = Column(m.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) {
    when (s) { Section.ROUTE -> Routes(a); Section.LINKS -> Links(a); Section.CAR -> Car(a); Section.FAULTS -> Faults(a); Section.APPS -> AppsPanel(a) }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun RouteRow(name: String, about: String, icon: Int, on: Boolean, click: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) C.Raised else C.Panel).clickable(role = Role.Button, onClick = click).padding(horizontal = 10.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Glyph(icon, if (on) C.Accent else C.Dim)
    Column { T(name, 15, w = FontWeight.Medium); T(about, 13, C.Dim) }
}

@Composable
private fun Routes(a: MainActivity) {
    val now = a.route?.name
    Engine.PRESETS.forEach { p -> RouteRow(p.name, p.about, R.drawable.i_route, now == p.name) { a.preset(p) } }
    RouteRow("Trasa z CAR OS", "Jedzie tam, dokąd prowadzi nawigacja na radiu", R.drawable.i_navigation, now == "Trasa z CAR OS") { a.navRoute() }
    RouteRow("Bez internetu", "Krótka pętla zapisana w emulatorze", R.drawable.i_cloud_off, now == "Bez internetu") { a.choose("Bez internetu") { Engine.offline() } }
    Rule()
    var from by remember { mutableStateOf("") }; var to by remember { mutableStateOf("") }
    val go = {
        val f = from.trim(); val t = to.trim()
        if (f.isNotEmpty() && t.isNotEmpty()) a.choose("$f – $t") { val x = Engine.find(f); Thread.sleep(1100); val y = Engine.find(t); Engine.plan("$f – $t", x + y) }
    }
    Field("Skąd, np. Szczecin", from) { from = it }
    Field("Dokąd", to, go, true) { to = it }
    Btn("Wyznacz trasę i jedź", modifier = Modifier.fillMaxWidth(), on = from.isNotBlank() && to.isNotBlank() && a.busy == null, click = go)
    Rule()
    SwitchRow("Stała prędkość", a.manual, "Zamiast prędkości z trasy") { a.manual = it; a.engine.manual = it }
    if (a.manual) Slide("Prędkość", "${a.wanted.toInt()} km/h", a.wanted, 0f..200f) { a.wanted = it; a.engine.wanted = it.toDouble() }
}

@Composable
private fun Links(a: MainActivity) {
    Btn("Sparuj radio z telefonem", Look.MAIN, R.drawable.i_link, Modifier.fillMaxWidth()) { a.pair() }
    T("Przekazuje kod parowania z CAR OS do Connect, jak po zeskanowaniu QR.", 13, C.Dim)
    Rule()
    SwitchRow("Internet", a.net) { a.net = it }
    SwitchRow("GPS", a.gps) { a.gps = it }
    SwitchRow("Adapter OBD", a.obd, "Wyłączenie działa jak wyjęcie z gniazda") { a.setObdOn(it) }
    Btn(if (a.tunnel > 0) "Wyjedź z tunelu (${a.tunnel} s)" else "Wjedź do tunelu na 30 s", if (a.tunnel > 0) Look.HOT else Look.PLAIN, modifier = Modifier.fillMaxWidth()) { a.startTunnel() }
    T("W tunelu znika GPS i internet, potem wracają same.", 13, C.Dim)
}

@Composable
private fun Car(a: MainActivity) {
    val d = a.dash
    SwitchRow("Zapłon", a.ignition, "Wyłączenie gasi radio i rozłącza telefon") { a.setPower(it) }
    SwitchRow("Telefon odchodzi od auta", a.walking, "Pieszo, do 300 m. Do sprawdzania parkowania") { a.setWalk(it) }
    Rule()
    Slide("Paliwo", "${a.fuel.toInt()}%", a.fuel, 0f..100f) { a.fuel = it; a.engine.fuel = it.toDouble() }
    Slide("Temperatura na dworze", "${a.outside.toInt()} °C", a.outside, -25f..40f) { a.outside = it; a.engine.outside = it.toDouble() }
    Rule()
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        listOf("Obroty" to "${d.rpm}", "Bieg" to if (d.gear == 0) "N" else "${d.gear}", "Płyn" to "${d.coolant}°", "Olej" to "${d.oil}°", "Napięcie" to "${d.volt} V".replace('.', ',')).forEach { (t, v) -> Column { T(t, 12, C.Dim); Num(v, 20) } }
    }
}

@Composable
private fun Faults(a: MainActivity) {
    SwitchRow("Brak doładowania", a.fault, "Kod P0299, turbina prawie nie pompuje", true) { a.fault = it; a.engine.fault = it }
    SwitchRow("Przegrzewanie silnika", a.overheat, "Płyn rośnie do 124 °C, potem kod P0217", true) { a.overheat = it; a.engine.overheat = it }
    SwitchRow("Brak ładowania", a.alternator, "Napięcie powoli spada, kod P0562", true) { a.alternator = it; a.engine.badAlternator = it }
    Rule()
    T("CAR OS odczyta je przez OBD jak z prawdziwego sterownika. Skasowanie błędów w CAR OS naprawia doładowanie.", 13, C.Dim)
}

/** Kanał, wersja i pobieranie jednej aplikacji. */
@Composable
fun AppRow(k: Kind, tools: @Composable () -> Unit = {}) {
    val tick = Apps.tick
    val ch = Apps.channel.getValue(k); val wait = Apps.waiting(k); val p = Apps.progress[k]
    val ver = remember(tick, ch, p == null) { Apps.version(k) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            T(k.title, 17, w = FontWeight.SemiBold)
            T(ver ?: "Nie zainstalowano", 14, C.Dim)
        }
        Choice(Channel.entries.map { it to it.label }, ch, Modifier.fillMaxWidth()) { if (p == null) Apps.choose(k, it) }
        when {
            p == Apps.OPEN -> {
                T("Potwierdź instalację ${wait?.version.orEmpty()} w okienku Androida.", 14, C.Dim)
                Btn("Pokaż okienko jeszcze raz", modifier = Modifier.fillMaxWidth()) { Apps.install(k) }
            }
            p == Apps.RETRY -> { T("Słaby zasięg, ponawiam pobieranie ${wait?.version.orEmpty()}", 14, C.Dim); LinearProgressIndicator(Modifier.fillMaxWidth(), C.Accent, C.Raised) }
            p != null -> { T("Pobieram ${wait?.version.orEmpty()}, ${(p * 100).toInt()}%", 14, C.Dim); LinearProgressIndicator({ p }, Modifier.fillMaxWidth(), C.Accent, C.Raised) }
            wait != null -> {
                val here = remember(tick, wait, p) { Apps.ready(wait) }
                Btn((if (ver == null) "Zainstaluj " else "Zaktualizuj do ") + wait.version + if (here) ", już pobrane" else ", ${wait.size / 1_000_000} MB", Look.MAIN, if (here) null else R.drawable.i_download, Modifier.fillMaxWidth()) { Apps.install(k) }
                if (Apps.failed[k] == true) {
                    T("Poprzednia instalacja się nie udała. Jeśli powtórka też nie pomoże, spróbuj inaczej:", 13, C.Dim)
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        Btn("Drugi sposób", modifier = Modifier.weight(1f)) { Apps.install(k, other = true) }
                        Btn("Przeglądarka", modifier = Modifier.weight(1f)) { Apps.browser(k) }
                    }
                }
            }
            ver == null && Apps.checking -> T("Sprawdzam wersje", 14, C.Dim)
            ver == null -> T("W tym kanale nie ma teraz wersji", 14, C.Dim)
        }
        tools()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppsPanel(a: MainActivity) {
    val ctx = LocalContext.current; val tick = Apps.tick
    if (!remember(tick) { Apps.allowed(ctx) }) Btn("Pozwól emulatorowi instalować aplikacje", Look.MAIN, modifier = Modifier.fillMaxWidth()) { Apps.askAllowed(ctx) }
    Kind.entries.forEach { k ->
        val d = if (k == Kind.CAR) a.radio else a.phone
        AppRow(k) {
            var wipe by remember { mutableStateOf(false) }
            if (d.on) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (k == Kind.CAR) Btn("Pomiń przywitanie") { d.send(14) }
                Btn("Wyłącz") { d.stop() }
                Btn(if (wipe) "Na pewno wyczyścić?" else "Wyczyść dane", if (wipe) Look.HOT else Look.PLAIN) { if (wipe) d.wipe(); wipe = !wipe }
            }
        }
        Rule()
    }
    T("Oficjalna i beta są zainstalowane osobno i mają osobne dane. Po zmianie kanału sparuj je od nowa.", 13, C.Dim)
    Head("Rozdzielczość radia")
    Choice(listOf(1280 to "1280×720", 1024 to "1024×600"), a.radio.w, Modifier.fillMaxWidth()) { size(a, it) }
    Choice(listOf(1920 to "1920×1080", 2000 to "2000×1200"), a.radio.w, Modifier.fillMaxWidth()) { size(a, it) }
    Head("Emulator ${BuildConfig.VERSION_NAME}")
    Btn("Wyłącz emulator", icon = R.drawable.i_power_settings_new, modifier = Modifier.fillMaxWidth()) { a.askOff = true }
    Apps.emulator?.let { u ->
        Apps.emulatorProgress?.let { p -> T("Pobieram ${u.version}, ${(p * 100).toInt()}%", 14, C.Dim) }
            ?: Btn("Zaktualizuj emulator do ${u.version}", Look.MAIN, R.drawable.i_download, Modifier.fillMaxWidth()) { Apps.installEmulator() }
    }
    if (a.pc) T("Nową wersję emulatora pobiera program na Windows przy uruchomieniu.", 13, C.Dim)
    Btn(if (Apps.checking) "Sprawdzam" else "Sprawdź aktualizacje", icon = R.drawable.i_refresh, modifier = Modifier.fillMaxWidth(), on = !Apps.checking) { Apps.check(self = !a.pc, ask = true) }
    Apps.note?.let { T(it, 14, C.Dim) }
    Apps.offline?.let { T("Nie sprawdzono nowszych wersji. $it", 13, C.Dim) }
}

private fun size(a: MainActivity, w: Int) = when (w) { 1024 -> a.radio.size(1024, 600, 160); 1920 -> a.radio.size(1920, 1080, 240); 2000 -> a.radio.size(2000, 1200, 240); else -> a.radio.size(1280, 720, 160) }
