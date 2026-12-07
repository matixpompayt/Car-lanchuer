package pl.mati.carlauncher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import pl.mati.carlauncher.data.ObdManager
import pl.mati.carlauncher.data.Prefs

/** Podgląd wszystkiego, co przychodzi z adaptera OBD (ELM327): PIDy, bloki VAG, konsola. */
object ObdViewer {
    val open = MutableStateFlow(false)
}

@Composable
fun ObdViewerOverlay() {
    val open by ObdViewer.open.collectAsState()
    LaunchedEffect(open) {
        ObdManager.explore.value = open
        if (!open) ObdManager.vagReq.value = null
    }
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) { ViewerContent() }
}

private enum class Tab(val label: String) { PIDS("OBD2 na żywo"), VAG("Bloki VAG (jak VCDS)"), CONSOLE("Konsola") }

@Composable
private fun ViewerContent() {
    val status by ObdManager.status.collectAsState()
    val msg by ObdManager.message.collectAsState()
    val info by ObdManager.info.collectAsState()
    val sup by ObdManager.supported.collectAsState()
    var tab by remember { mutableStateOf(Tab.PIDS) }

    Box(
        Modifier.fillMaxSize().background(CarColors.Bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Podgląd adaptera OBD", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = CarColors.Text)
                    Text(
                        when (status) {
                            ObdManager.Status.CONNECTED -> listOfNotNull(info.version, info.protocol, "${sup.size} PID-ów obsługiwanych").joinToString(" · ")
                            ObdManager.Status.CONNECTING -> "Łączenie z adapterem…"
                            ObdManager.Status.ERROR -> "Błąd: ${msg ?: "—"}"
                            ObdManager.Status.OFF -> "Adapter wyłączony – wybierz go w Ustawienia → Samochód"
                        },
                        fontSize = 15.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Tab.values().forEach { t -> CarChip(t.label, tab == t, { tab = t }) }
                RoundIconButton(Icons.Rounded.Close, "Zamknij", 52.dp, { ObdViewer.open.value = false })
            }
            if (status != ObdManager.Status.CONNECTED) {
                val mac by Prefs.obdMac.collectAsState()
                Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Brak połączenia z adapterem", fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text)
                    Text("Włącz zapłon (najlepiej silnik) i poczekaj na połączenie.", fontSize = 17.sp, color = CarColors.Muted, modifier = Modifier.padding(top = 8.dp))
                    mac?.let { m ->
                        SecondaryButton("Połącz teraz", { ObdManager.start(m) }, Modifier.padding(top = 20.dp), height = 56.dp)
                    }
                }
                return@Column
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (tab) {
                    Tab.PIDS -> PidsTab()
                    Tab.VAG -> VagTab()
                    Tab.CONSOLE -> ConsoleTab()
                }
            }
        }
    }
}

// ---------- OBD2 ----------

/** Nazwa, wartość i jednostka standardowego PID-u (SAE J1979, mode 01). */
private fun decodePid(pid: Int, b: IntArray): Triple<String, String, String> {
    val A = b.getOrElse(0) { 0 }
    val B = b.getOrElse(1) { 0 }
    val ab = A * 256 + B
    fun pct(v: Int) = (v * 100 / 255).toString()
    fun trim(v: Int) = String.format(PL, "%.1f", (v - 128) * 100 / 128.0)
    return when (pid) {
        0x01 -> Triple("Kontrolka silnika / błędy", (if (A and 0x80 != 0) "MIL ON" else "MIL off") + " · ${A and 0x7F} kod.", "")
        0x03 -> Triple("Układ paliwowy", "%02X %02X".format(A, B), "")
        0x04 -> Triple("Obciążenie silnika", pct(A), "%")
        0x05 -> Triple("Płyn chłodzący", "${A - 40}", "°C")
        0x06 -> Triple("Korekta krótka (bank 1)", trim(A), "%")
        0x07 -> Triple("Korekta długa (bank 1)", trim(A), "%")
        0x0A -> Triple("Ciśnienie paliwa", "${A * 3}", "kPa")
        0x0B -> Triple("Ciśnienie w kolektorze (MAP)", "$A", "kPa")
        0x0C -> Triple("Obroty", "${ab / 4}", "/min")
        0x0D -> Triple("Prędkość", "$A", "km/h")
        0x0E -> Triple("Wyprzedzenie zapłonu", String.format(PL, "%.1f", A / 2.0 - 64), "°")
        0x0F -> Triple("Powietrze zasysane", "${A - 40}", "°C")
        0x10 -> Triple("Przepływomierz (MAF)", String.format(PL, "%.2f", ab / 100.0), "g/s")
        0x11 -> Triple("Przepustnica", pct(A), "%")
        0x13 -> Triple("Sondy lambda (obecne)", Integer.toBinaryString(A), "")
        0x1C -> Triple("Norma OBD", "%02X".format(A), "")
        0x1F -> Triple("Czas od uruchomienia", "${ab / 60}:${"%02d".format(ab % 60)}", "min")
        0x21 -> Triple("Przejechane z kontrolką", "$ab", "km")
        0x22 -> Triple("Ciśnienie na listwie (wzgl.)", String.format(PL, "%.1f", ab * 0.079), "kPa")
        0x23 -> Triple("Ciśnienie na listwie (common rail)", "${ab * 10}", "kPa")
        0x2C -> Triple("EGR – zadany", pct(A), "%")
        0x2D -> Triple("EGR – błąd", trim(A), "%")
        0x2E -> Triple("Odpowietrzanie zbiornika", pct(A), "%")
        0x30 -> Triple("Rozgrzania od skasowania błędów", "$A", "")
        0x31 -> Triple("Km od skasowania błędów", "$ab", "km")
        0x33 -> Triple("Ciśnienie atmosferyczne", "$A", "kPa")
        0x42 -> Triple("Napięcie sterownika", String.format(PL, "%.2f", ab / 1000.0), "V")
        0x43 -> Triple("Obciążenie bezwzględne", "${ab * 100 / 255}", "%")
        0x44 -> Triple("Lambda zadana", String.format(PL, "%.3f", ab / 32768.0), "")
        0x45 -> Triple("Przepustnica względna", pct(A), "%")
        0x46 -> Triple("Temperatura otoczenia", "${A - 40}", "°C")
        0x47, 0x48 -> Triple("Przepustnica B/C", pct(A), "%")
        0x49 -> Triple("Pedał gazu D", pct(A), "%")
        0x4A -> Triple("Pedał gazu E", pct(A), "%")
        0x4C -> Triple("Przepustnica – zadana", pct(A), "%")
        0x4D -> Triple("Czas z kontrolką", "$ab", "min")
        0x4E -> Triple("Czas od skasowania błędów", "$ab", "min")
        0x51 -> Triple("Rodzaj paliwa", "%02X".format(A), "")
        0x5C -> Triple("Olej", "${A - 40}", "°C")
        0x5E -> Triple("Zużycie paliwa", String.format(PL, "%.1f", ab / 20.0), "l/h")
        0x61 -> Triple("Moment zadany", "${A - 125}", "%")
        0x62 -> Triple("Moment rzeczywisty", "${A - 125}", "%")
        0x63 -> Triple("Moment odniesienia", "$ab", "Nm")
        else -> Triple("PID %02X".format(pid), b.joinToString(" ") { "%02X".format(it) }, "")
    }
}

@Composable
private fun PidsTab() {
    val sup by ObdManager.supported.collectAsState()
    val vals by ObdManager.pidValues.collectAsState()
    val rows = remember(sup) { sup.chunked(3) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { CarInfoCard() }
        item {
            Text(
                "Wszystko, co sterownik silnika podaje przez standardowe OBD2 (tyle udostępnia – więcej danych jest w zakładce „Bloki VAG”). Każda wartość odświeża się po kolei co kilka sekund.",
                fontSize = 15.sp, color = CarColors.Muted,
            )
        }
        items(rows) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { pid ->
                    val raw = vals[pid]
                    val (name, v, unit) = if (raw != null) decodePid(pid, raw.bytes) else Triple(decodePid(pid, IntArray(0)).first, "…", "")
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).carSurface(RoundedCornerShape(16.dp), CarColors.Card)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(name, fontSize = 14.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(v, fontFamily = Condensed, fontSize = 30.sp, color = CarColors.Text, maxLines = 1)
                            if (unit.isNotEmpty()) Text(" $unit", fontSize = 16.sp, color = CarColors.Muted, modifier = Modifier.padding(bottom = 4.dp))
                        }
                        Text(
                            "01 %02X".format(pid) + (raw?.let { " → " + it.bytes.joinToString(" ") { b -> "%02X".format(b) } } ?: ""),
                            fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = CarColors.Dim, maxLines = 1,
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun CarInfoCard() {
    val ci by ObdManager.carInfo.collectAsState()
    var askClear by remember { mutableStateOf(false) }
    CarCard(Modifier.fillMaxWidth(), radius = 20.dp) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto (OBD2)", fontSize = 16.sp, color = CarColors.Muted)
                    val c = ci
                    if (c == null) Text("Czytam VIN i kody błędów…", fontSize = 20.sp, color = CarColors.Text)
                    else {
                        Text("VIN: ${c.vin ?: "—"}", fontSize = 20.sp, fontFamily = FontFamily.Monospace, color = CarColors.Text)
                        listOfNotNull(c.ecu?.let { "Sterownik: $it" }, c.calIds.takeIf { it.isNotEmpty() }?.let { "Kalibracja: ${it.joinToString(", ")}" })
                            .forEach { Text(it, fontSize = 15.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
                SecondaryButton("Odśwież", { ObdManager.infoReq.value = 1 }, height = 48.dp)
                Spacer(Modifier.width(10.dp))
                SecondaryButton("Skasuj błędy", { askClear = true }, height = 48.dp, icon = Icons.Rounded.Delete)
            }
            ci?.let { c ->
                val codes = c.dtc.map { it to false } + c.pending.filter { it !in c.dtc }.map { it to true }
                Text(
                    if (codes.isEmpty()) "Błędy silnika (OBD2): brak" else "Błędy silnika (OBD2): " + codes.joinToString("   ") { (code, pend) -> if (pend) "$code (oczekujący)" else code },
                    fontSize = 18.sp, fontFamily = FontFamily.Monospace,
                    color = if (codes.isEmpty()) CarColors.Green else CarColors.Orange,
                )
                c.note?.let { Text(it, fontSize = 15.sp, color = LocalAccent.current) }
            }
            if (askClear) {
                // potwierdzenie na miejscu (panel byłby schowany pod podglądem)
                Text(
                    "Skasować błędy silnika? Zgaśnie kontrolka, ale skasują się też testy gotowości (readiness) – auto musi potem przejechać kilka cykli. Najlepiej przy włączonym zapłonie i zgaszonym silniku.",
                    fontSize = 15.sp, color = CarColors.Orange,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Anuluj", { askClear = false }, height = 48.dp)
                    SecondaryButton("Tak, skasuj", { ObdManager.infoReq.value = 2; askClear = false }, height = 48.dp, icon = Icons.Rounded.Delete)
                }
            }
        }
    }
}

// ---------- bloki VAG ----------

/** Typowe bloki silnika TDI (PD / EDC16) z opisami pól jak w VCDS. */
private val ENGINE_LIVE = listOf(
    11 to listOf("Obroty", "Doładowanie zadane", "Doładowanie rzeczywiste", "Zawór N75"),
    3 to listOf("Obroty", "MAF zadany", "MAF rzeczywisty", "Zawór EGR (N18)"),
    8 to listOf("Obroty", "Dawka – żądanie kierowcy", "Dawka – limit obrotów", "Dawka – limit MAF"),
    10 to listOf("MAF", "Ciśnienie atmosferyczne", "Ciśnienie w kolektorze", "Pedał gazu"),
    13 to listOf("Równomierność cyl. 1", "Równomierność cyl. 2", "Równomierność cyl. 3", "Równomierność cyl. 4"),
)

private val MODULES = listOf(0x01 to "Silnik", 0x17 to "Zegary", 0x03 to "ABS", 0x08 to "Klima", 0x19 to "Gateway", 0x09 to "Elektronika")

@Composable
private fun VagTab() {
    val req by ObdManager.vagReq.collectAsState()
    val res by ObdManager.vagResult.collectAsState()
    val seenMap by ObdManager.vagSeen.collectAsState()
    val prog by ObdManager.vagProgress.collectAsState()
    var module by remember { mutableIntStateOf(0x01) }
    var group by remember { mutableIntStateOf(11) }
    val engineLive = req?.let { it.live && it.module == 0x01 && it.groups == ENGINE_LIVE.map { e -> e.first } } == true
    val live = req?.live == true && !engineLive
    val scanning = req?.scan == true
    val busy = req != null && !req!!.live && !scanning

    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text(
                if (ObdManager.isKline()) "Bloki pomiarowe jak w VCDS. Twoje auto ma diagnostykę po linii K: połączenie ze sterownikiem trwa kilka sekund, potem bloki idą co ok. 0,3 s. W tym czasie inne wskazania OBD stoją."
                else "Bloki pomiarowe jak w VCDS (protokół VW TP2.0). Wybierz sterownik i numer bloku. Odczyt trwa ok. 1 s, w tym czasie inne wskazania OBD stoją.",
                fontSize = 15.sp, color = CarColors.Muted,
            )
        }
        // silnik na żywo: doładowanie, MAF, dawka, równomierność – kilka bloków naraz, z opisami
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Silnik na żywo", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text)
                    Text("Bloki 011, 003, 008, 010, 013 z sterownika silnika – odświeżanie ok. co 1 s. Opisy pól typowe dla TDI.", fontSize = 14.sp, color = CarColors.Muted)
                }
                CarChip(if (engineLive) "Zatrzymaj" else "Start", engineLive, {
                    ObdManager.vagReq.value = if (engineLive) null else ObdManager.VagReq(0x01, ENGINE_LIVE.map { it.first }, live = true)
                }, icon = Icons.Rounded.PlayArrow)
            }
        }
        if (engineLive || ENGINE_LIVE.any { seenMap.containsKey(0x01 to it.first) }) {
            items(ENGINE_LIVE) { (g, names) ->
                val f = seenMap[0x01 to g]
                LabeledBlock("Silnik · blok %03d".format(g), names, f)
            }
        }
        item { Spacer(Modifier.height(6.dp)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                MODULES.forEach { (m, name) -> CarChip("%02X %s".format(m, name), module == m, { module = m }) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Blok", fontSize = 20.sp, color = CarColors.Muted)
                RoundIconButton(Icons.Rounded.Remove, "Poprzedni", 52.dp, { group = (group - 1).coerceIn(0, 255) })
                Text("%03d".format(group), fontFamily = Condensed, fontSize = 40.sp, color = CarColors.Text, modifier = Modifier.width(80.dp))
                RoundIconButton(Icons.Rounded.Add, "Następny", 52.dp, { group = (group + 1).coerceIn(0, 255) })
                listOf(1, 2, 3, 4, 50, 125).forEach { g -> CarChip("%03d".format(g), group == g, { group = g }) }
                Spacer(Modifier.weight(1f))
                SecondaryButton(if (busy) "Czytam…" else "Odczytaj", {
                    if (!busy) ObdManager.vagReq.value = ObdManager.VagReq(module, listOf(group), live = false)
                }, height = 56.dp, icon = Icons.Rounded.PlayArrow)
                CarChip("Na żywo", live, {
                    ObdManager.vagReq.value = if (live) null else ObdManager.VagReq(module, listOf(group), live = true)
                })
            }
        }
        // przegląd wszystkich bloków sterownika (jak lista w VCDS) – ok. 0,2 s na blok
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton(if (scanning) "Zatrzymaj skanowanie" else "Skanuj wszystkie bloki %02X".format(module), {
                    ObdManager.vagReq.value = if (scanning) null else ObdManager.VagReq(module, (1..255).toList(), live = false, scan = true)
                }, height = 52.dp)
                prog?.let { (done, all, found) ->
                    Text(
                        (if (scanning) "Blok $done z $all" else "Skanowanie zakończone") + " · znalezione: $found",
                        fontSize = 16.sp, color = CarColors.Muted,
                    )
                }
            }
        }
        // zmiana bloku w trybie na żywo – czytaj nowy
        item {
            LaunchedEffect(module, group) {
                val r = ObdManager.vagReq.value
                if (r != null && r.live && !engineLive && (r.module != module || r.groups != listOf(group))) {
                    ObdManager.vagReq.value = ObdManager.VagReq(module, listOf(group), true)
                }
            }
            res?.let { r -> BlockCard("Sterownik %02X · blok %03d".format(r.module, r.group) + if (live) " · na żywo" else "", r.fields, r.error) }
        }
        if (seenMap.isNotEmpty()) {
            item { Text("Odczytane w tym połączeniu (dotknij, żeby wybrać)", fontSize = 16.sp, color = CarColors.Muted, modifier = Modifier.padding(top = 6.dp)) }
            items(seenMap.entries.sortedWith(compareBy({ it.key.first }, { it.key.second })).toList()) { (k, f) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).carSurface(RoundedCornerShape(14.dp), CarColors.Card)
                        .clickable { module = k.first; group = k.second }.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("%02X / %03d".format(k.first, k.second), fontFamily = FontFamily.Monospace, fontSize = 16.sp, color = LocalAccent.current)
                    Text(
                        f.joinToString("   ") { fd -> fd.decoded()?.let { (v, u) -> "$v $u".trim() } ?: "f%02X %d/%d".format(fd.formula, fd.a, fd.b) },
                        fontSize = 16.sp, color = CarColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Blok z opisami pól (silnik na żywo). */
@Composable
private fun LabeledBlock(title: String, names: List<String>, fields: List<pl.mati.carlauncher.data.VagKwp.Field>?) {
    CarCard(Modifier.fillMaxWidth(), radius = 18.dp) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontSize = 14.sp, color = CarColors.Dim)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                names.forEachIndexed { i, n ->
                    val d = fields?.getOrNull(i)?.decoded()
                    Column(Modifier.weight(1f)) {
                        Text(n, fontSize = 14.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(d?.first ?: "--", fontFamily = Condensed, fontSize = 30.sp, color = CarColors.Text, maxLines = 1)
                            if (!d?.second.isNullOrEmpty()) Text(" ${d!!.second}", fontSize = 14.sp, color = CarColors.Muted, modifier = Modifier.padding(bottom = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BlockCard(title: String, fields: List<pl.mati.carlauncher.data.VagKwp.Field>?, error: String?) {
    CarCard(Modifier.fillMaxWidth(), radius = 20.dp) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 16.sp, color = CarColors.Muted)
            if (fields == null) {
                Text("Brak odczytu: ${error ?: "—"}", fontSize = 18.sp, color = CarColors.Orange)
                return@Column
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                fields.forEachIndexed { i, f ->
                    val d = f.decoded()
                    Column(Modifier.weight(1f)) {
                        Text("Pole ${i + 1}", fontSize = 13.sp, color = CarColors.Dim)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(d?.first ?: "?", fontFamily = Condensed, fontSize = 34.sp, color = CarColors.Text, maxLines = 1)
                            if (!d?.second.isNullOrEmpty()) Text(" ${d!!.second}", fontSize = 15.sp, color = CarColors.Muted, modifier = Modifier.padding(bottom = 5.dp))
                        }
                        Text("wzór %02X · %d · %d".format(f.formula, f.a, f.b), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = CarColors.Dim)
                    }
                }
                repeat((4 - fields.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ---------- konsola ----------

@Composable
private fun ConsoleTab() {
    val lines by ObdManager.console.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Komendy wysyłane do ELM327 i jego odpowiedzi (ostatnie 120).", fontSize = 15.sp, color = CarColors.Muted, modifier = Modifier.weight(1f))
            SecondaryButton("Wyczyść", { ObdManager.console.value = emptyList() }, height = 48.dp, icon = Icons.Rounded.Delete)
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)).background(androidx.compose.ui.graphics.Color.Black).padding(12.dp),
            state = list,
        ) {
            items(lines) { l ->
                Text(l, fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = androidx.compose.ui.graphics.Color(0xFF7CFC9A), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (lines.isEmpty()) item { Text("Czekam na komendy…", fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = CarColors.Dim) }
        }
        Spacer(Modifier.height(2.dp))
    }
}
