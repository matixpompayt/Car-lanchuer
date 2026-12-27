package pl.mati.carlauncher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pl.mati.carlauncher.data.Adas
import pl.mati.carlauncher.data.Prefs
import kotlin.math.roundToInt

private val ADAS_RED = Color(0xFFFF3B30)
private val ADAS_AMBER = Color(0xFFFF9F0A)
private val ADAS_GREEN = Color(0xFF34C759)
private val ADAS_INFO = Color(0xFF4FA3FF)

/** ADAS zainstalowany i włączony jako dodatek. */
@Composable
fun adasOn(): Boolean {
    val inst by Adas.installed.collectAsState()
    val en by Prefs.adasEnabled.collectAsState()
    return inst != null && en
}

/** Stan ADAS odświeżany co sekundę (żeby „świeżość” danych wygasała bez nowych broadcastów). */
@Composable
fun adasState(): Adas.State? {
    val st by Adas.state.collectAsState()
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    if (tick < 0) return null
    return st
}

private fun colorOf(a: Adas.Alert): Color = when (a) {
    Adas.Alert.FCW, Adas.Alert.PEDESTRIAN, Adas.Alert.CUT_IN -> ADAS_RED
    Adas.Alert.LDW_LEFT, Adas.Alert.LDW_RIGHT, Adas.Alert.HEADWAY, Adas.Alert.SPEEDING, Adas.Alert.STOP_SIGN -> ADAS_AMBER
    Adas.Alert.LEAD_MOVED, Adas.Alert.GREEN_LIGHT -> ADAS_GREEN
    Adas.Alert.CURVE_LEFT, Adas.Alert.CURVE_RIGHT -> ADAS_AMBER
    Adas.Alert.ISLAND, Adas.Alert.CROSSWALK, Adas.Alert.ROUNDABOUT -> ADAS_INFO
}

/**
 * Ostrzeżenia ADAS na całym interfejsie: pulsująca ramka przy krawędziach ekranu (czerwona – kolizja / pieszy,
 * pomarańczowa – pas po swojej stronie, odstęp) i baner u góry. Trzyma się 1,5 s, żeby nie migało.
 */
@Composable
fun AdasAlertOverlay() {
    if (!adasOn()) return
    val enabled by Prefs.adasAlerts.collectAsState()
    val st by Adas.state.collectAsState()
    var shown by remember { mutableStateOf<Adas.Alert?>(null) }
    var seenAt by remember { mutableLongStateOf(0L) }
    val top = st?.top
    LaunchedEffect(top) {
        if (top != null) { shown = top; seenAt = System.currentTimeMillis() } else {
            delay(1500)
            if (System.currentTimeMillis() - seenAt >= 1400) shown = null
        }
    }
    val a = if (enabled) shown else null
    val pulse by rememberInfiniteTransition(label = "adas").animateFloat(0.45f, 1f, infiniteRepeatable(tween(380), RepeatMode.Reverse), label = "p")
    AnimatedVisibility(a != null, enter = fadeIn(tween(120)), exit = fadeOut(tween(400))) {
        val al = a ?: shown ?: return@AnimatedVisibility
        val col = colorOf(al)
        val strong = al == Adas.Alert.FCW || al == Adas.Alert.PEDESTRIAN
        Box(
            Modifier.fillMaxSize().drawBehind {
                val e = (if (strong) 90.dp else 60.dp).toPx()
                val c = col.copy(alpha = (if (strong) 0.75f else 0.5f) * pulse)
                val left = al != Adas.Alert.LDW_RIGHT
                val right = al != Adas.Alert.LDW_LEFT
                val vert = al != Adas.Alert.LDW_LEFT && al != Adas.Alert.LDW_RIGHT
                if (left) drawRect(Brush.horizontalGradient(listOf(c, Color.Transparent), 0f, e), Offset.Zero, Size(e, size.height))
                if (right) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, c), size.width - e, size.width), Offset(size.width - e, 0f), Size(e, size.height))
                if (vert) {
                    drawRect(Brush.verticalGradient(listOf(c, Color.Transparent), 0f, e), Offset.Zero, Size(size.width, e))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, c), size.height - e, size.height), Offset(0f, size.height - e), Size(size.width, e))
                }
            },
        ) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 18.dp)) {
                Row(
                    Modifier.clip(RoundedCornerShape(26.dp)).background(if (strong) col else CarColors.Panel.copy(alpha = 0.96f))
                        .padding(horizontal = 26.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        when (al) {
                            Adas.Alert.PEDESTRIAN -> Icons.Rounded.DirectionsWalk
                            Adas.Alert.GREEN_LIGHT -> Icons.Rounded.Traffic
                            else -> Icons.Rounded.Warning
                        }, null,
                        tint = if (strong) Color.White else col, modifier = Modifier.size(if (strong) 42.dp else 32.dp),
                    )
                    Text(
                        al.text,
                        fontSize = if (al == Adas.Alert.FCW) 40.sp else 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (strong) Color.White else CarColors.Text,
                    )
                }
            }
        }
    }
}

/**
 * Asystent pasa jak na liczniku VW: dwie linie pasa (zielone – wykryte, szare – nie, pomarańczowe migające –
 * zjeżdżasz na tę stronę) i auto przed tobą z odległością (czerwone – za blisko / kolizja).
 */
@Composable
fun LaneAssist(size: Dp, modifier: Modifier = Modifier, showText: Boolean = true) {
    val st = adasState()
    val live = st?.live == true
    // animacja tylko przy zjeżdżaniu z pasa (stale włączona odświeżała cały ekran 60 razy na sekundę)
    val warnNow = live && (st?.active?.contains(Adas.Alert.LDW_LEFT) == true || st?.active?.contains(Adas.Alert.LDW_RIGHT) == true)
    val blink = if (warnNow) {
        val b by rememberInfiniteTransition(label = "ldw").animateFloat(0.25f, 1f, infiniteRepeatable(tween(300), RepeatMode.Reverse), label = "b")
        b
    } else 1f
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.06f
            fun lineColor(detected: Boolean, warn: Boolean) = when {
                !live -> CarColors.Muted.copy(alpha = 0.35f)
                warn -> ADAS_AMBER.copy(alpha = blink)
                detected -> ADAS_GREEN
                else -> CarColors.Muted.copy(alpha = 0.55f)
            }
            val warnL = st?.active?.contains(Adas.Alert.LDW_LEFT) == true && live
            val warnR = st?.active?.contains(Adas.Alert.LDW_RIGHT) == true && live
            // na zakręcie linie wyginają się w jego stronę (im ciaśniej, tym mocniej)
            val cr = if (live) st?.curveR ?: 0f else 0f
            val bend = if (cr == 0f) 0f else kotlin.math.sign(cr) * (60f / kotlin.math.abs(cr)).coerceIn(0.05f, 0.3f) * w
            fun lane(x0: Float, x1: Float, col: Color) {
                if (bend == 0f) { drawLine(col, Offset(x0, h * 0.96f), Offset(x1, h * 0.18f), stroke, StrokeCap.Round); return }
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(x0, h * 0.96f)
                    quadraticBezierTo((x0 + x1) / 2f, h * 0.5f, x1 + bend, h * 0.18f)
                }
                drawPath(p, col, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = StrokeCap.Round))
            }
            lane(w * 0.14f, w * 0.4f, lineColor(st?.laneL == true, warnL))
            lane(w * 0.86f, w * 0.6f, lineColor(st?.laneR == true, warnR))
            // auto przed tobą: im bliżej, tym niżej i większe
            val lead = st?.leadM
            if (st != null && live && lead != null) {
                val k = (lead / 60f).coerceIn(0f, 1f)
                val y = h * (0.78f - 0.56f * k)
                val cw = w * (0.34f - 0.2f * k)
                val ch = cw * 0.62f
                val danger = st.active.contains(Adas.Alert.FCW) || (st.headway ?: 9f) < 0.8f
                val near = (st.headway ?: 9f) < 1.5f
                val c = when {
                    danger -> ADAS_RED
                    near -> ADAS_AMBER
                    else -> CarColors.Text
                }
                drawRoundRect(c, Offset(w / 2 - cw / 2, y - ch / 2), Size(cw, ch), CornerRadius(cw * 0.18f))
                drawRect(CarColors.Card2.copy(alpha = 0.8f), Offset(w / 2 - cw * 0.34f, y - ch * 0.32f), Size(cw * 0.68f, ch * 0.28f))
            }
        }
        val lim = st?.limit
        if (live && lim != null) AdasLimitSign(lim, (size.value * 0.42f).dp, Modifier.padding(top = 4.dp))
        val ck = st?.curveKmh ?: 0
        if (live && ck > 0 && (st?.curveR ?: 0f) != 0f) {
            Text("↷ $ck km/h".replace("↷", if ((st?.curveR ?: 0f) < 0f) "↶" else "↷"),
                fontSize = (size.value * 0.13f).sp, fontFamily = Condensed, color = ADAS_AMBER, modifier = Modifier.padding(top = 2.dp))
        }
        if (showText) {
            val lead = st?.leadM
            Text(
                when {
                    !live -> "ADAS"
                    lead != null -> "${lead.roundToInt()} m"
                    else -> "pas"
                },
                fontSize = (size.value * 0.16f).sp,
                fontFamily = Condensed,
                color = if (live) CarColors.Text else CarColors.Muted,
            )
        }
    }
}

private fun scoreColor(score: Int): Color = when {
    score >= 85 -> ADAS_GREEN
    score >= 65 -> ADAS_AMBER
    else -> ADAS_RED
}

private fun Adas.Trip.dur(): String {
    val m = (durS / 60).coerceAtLeast(0)
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

/** Znak ograniczenia prędkości odczytany przez ADAS. */
@Composable
fun AdasLimitSign(v: Int, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White)
            .drawBehind { drawCircle(Color(0xFFD62026), radius = this.size.minDimension / 2 * 0.89f, style = androidx.compose.ui.graphics.drawscope.Stroke(this.size.minDimension * 0.11f)) },
        contentAlignment = Alignment.Center,
    ) {
        Text("$v", color = Color.Black, fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = (size.value * (if (v >= 100) 0.34f else 0.42f)).sp)
    }
}

/** Nagrania z karty kamerki: zapisz klip, lista zablokowanych, odtwarzanie w ADAS. */
fun LazyListScope.adasRecordingItems() {
    item {
        val inst by Adas.installed.collectAsState()
        val en by Prefs.adasEnabled.collectAsState()
        if (inst == null || !en) return@item
        val ctx = LocalContext.current
        LaunchedEffect(Unit) { Adas.requestRecordings() }
        val r by Adas.recs.collectAsState()
        val st = adasState()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Nagrania")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton("Zapisz klip teraz", { Adas.lockClip(); scopeRefresh() })
                SecondaryButton("Wszystkie nagrania", { Adas.openRecordings(ctx, 0, src = r?.source) }, height = 56.dp)
                SecondaryButton("Odśwież", { Adas.requestRecordings() }, height = 56.dp)
            }
            val info = when {
                r == null -> "Wczytuję listę nagrań…"
                r?.available != true -> "ADAS nie działa albo nie ma kamery."
                else -> "Nagrania w pamięci radia. " +
                    (if (r?.recording == true || st?.camRec == true) "Nagrywa. " else "Nie nagrywa. ") +
                    "Klip zapisuje się sam przy ostrzeżeniu o kolizji i mocnym hamowaniu."
            }
            Text(info, fontSize = 16.sp, color = CarColors.Muted, modifier = Modifier.padding(horizontal = 8.dp))
            val locked = r?.locked.orEmpty().take(10)
            if (locked.isNotEmpty()) Caption("Zapisane klipy", Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            locked.forEach { f ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    Text(Adas.prettyClip(f), fontSize = 18.sp, fontFamily = Condensed, modifier = Modifier.weight(1f))
                    SecondaryButton("Odtwórz", { Adas.openRecordings(ctx, 1, f, r?.source) }, height = 48.dp)
                }
            }
        }
    }
}

private fun scopeRefresh() {
    // lista odświeży się po zapisaniu pliku przez kamerkę
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Adas.requestRecordings() }, 4000)
}

/** Ocena jazdy + szczegóły (ostatnia albo trwająca jazda). */
@Composable
fun AdasTripCard(t: Adas.Trip, modifier: Modifier = Modifier) {
    CarCard(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ValueText("${t.score}", "", 56.sp, color = scoreColor(t.score))
                Caption("ocena")
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    (if (t.current) "Teraz · " else formatDate(t.start) + " " + formatTime(t.start) + " · ") +
                        "${t.km.pl1()} km · ${t.dur()}",
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                )
                val parts = buildList {
                    add("kolizja ${t.fcw}")
                    add("pas ${t.ldw}")
                    add("odstęp ${t.headway}")
                    if (t.ped > 0) add("piesi ${t.ped}")
                    if (t.green > 0) add("zielone ${t.green}")
                }
                Text("Ostrzeżenia: " + parts.joinToString(" · "), fontSize = 16.sp, color = CarColors.Muted)
                val more = buildList {
                    t.avgHw?.let { add("średni odstęp ${it.pl1()} s") }
                    t.minHw?.let { add("najmniejszy ${it.pl1()} s") }
                    t.lanePct?.let { add("środek pasa $it %") }
                }
                if (more.isNotEmpty()) Text(more.joinToString(" · "), fontSize = 16.sp, color = CarColors.Muted)
            }
        }
    }
}

/** Ustawienia ADAS z poziomu CAR OS (zapisywane w samym ADAS). */
fun LazyListScope.adasOptionItems() {
    item {
        val inst by Adas.installed.collectAsState()
        val en by Prefs.adasEnabled.collectAsState()
        if (inst == null || !en) return@item
        LaunchedEffect(Unit) { Adas.requestSettings() }
        val js by Adas.settings.collectAsState()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Ostrzeżenia ADAS")
            val s = js
            if (s == null) {
                Text(
                    "Wczytuję ustawienia z ADAS… (zaktualizuj ADAS do 0.1-beta9 lub nowszej, jeśli nic się nie pojawia)",
                    fontSize = 16.sp, color = CarColors.Muted, modifier = Modifier.padding(horizontal = 8.dp),
                )
                return@Column
            }
            @Composable
            fun sw(key: String, title: String, sub: String) {
                val on = s.optBoolean(key, true)
                SettingRow(title, sub, onClick = { Adas.setSetting(key, !on) }) { CarSwitch(on) }
            }
            sw("fcw", "Ostrzeganie przed kolizją", "Gdy szybko zbliżasz się do auta przed tobą")
            val ttc = s.optDouble("fcwTtc", 2.2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Czułość", fontSize = 16.sp, color = CarColors.Muted)
                CarChip("Wcześnie", ttc >= 2.6, { Adas.setSetting("fcwTtc", 2.8f) })
                CarChip("Normalnie", ttc > 1.9 && ttc < 2.6, { Adas.setSetting("fcwTtc", 2.2f) })
                CarChip("Późno", ttc <= 1.9, { Adas.setSetting("fcwTtc", 1.6f) })
            }
            sw("cutIn", "Ktoś wjeżdża przed ciebie", "Auto z sąsiedniego pasa wciska się blisko przed ciebie")
            sw("ldw", "Pilnowanie pasa", "Ostrzeżenie przy zjeżdżaniu z pasa")
            val ldwMin = s.optDouble("ldwMinKmh", 60.0).toInt()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Pilnowanie pasa od", fontSize = 16.sp, color = CarColors.Muted)
                SecondaryButton("−", { Adas.setSetting("ldwMinKmh", (ldwMin - 10).coerceAtLeast(30).toFloat()) }, height = 48.dp)
                Text("$ldwMin km/h", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                SecondaryButton("+", { Adas.setSetting("ldwMinKmh", (ldwMin + 10).coerceAtMost(100).toFloat()) }, height = 48.dp)
            }
            sw("smartLaneChange", "Cisza przy celowej zmianie pasa", "Szybkie, płynne przejście przez linię nie piszczy")
            sw("headway", "Za mały odstęp", "Poniżej 0,8 s za autem powyżej 50 km/h")
            sw("pedestrians", "Piesi i rowerzyści", "Przed tobą na drodze")
            sw("stopGo", "Auto przed tobą ruszyło", "Gdy stoisz w korku albo na światłach")
            sw("goReminder", "Przypomnij „Ruszaj”", "Gdy dalej stoisz, a przed tobą już pusto")
            sw("greenLight", "Zielone – ruszaj", "Stoisz na czerwonym, zapala się zielone")
            sw("voice", "Komunikaty głosowe", "Oprócz dźwięku ADAS mówi, co się dzieje")
            sw("signs", "Rozpoznawanie znaków", "Kamera czyta ograniczenia prędkości i znak STOP")
            if (s.optBoolean("signs", true)) {
                sw("announceLimit", "Mów nowe ograniczenie", "„Ograniczenie 50” przy nowym znaku")
                sw("speeding", "Ostrzegaj przy przekroczeniu", "Gdy jedziesz szybciej niż znak + tolerancja")
                val tol = s.optDouble("speedTol", 10.0).toInt()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("Tolerancja", fontSize = 16.sp, color = CarColors.Muted)
                    for (t in listOf(0, 5, 10, 15)) CarChip("+$t", tol == t, { Adas.setSetting("speedTol", t.toFloat()) })
                }
                sw("stopSign", "Znak STOP", "Przypomnienie przy znaku STOP")
            }
            sw("curves", "Zakręty", "Ostrzeżenie, gdy jedziesz za szybko na łuk")
            if (s.optBoolean("curves", true)) {
                val ct = s.optDouble("curveTol", 10.0).toInt()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("Tolerancja na zakręcie", fontSize = 16.sp, color = CarColors.Muted)
                    for (t in listOf(0, 5, 10, 15)) CarChip("+$t", ct == t, { Adas.setSetting("curveTol", t.toFloat()) })
                }
            }
            sw("islands", "Wysepki i ronda", "Kreskowanie przed wysepką, znaki C-9/C-10 i rondo C-12")
            sw("crosswalks", "Przejścia dla pieszych", "Zebra na jezdni i znak D-6")
            sw("lockOnCollision", "Zapisz klip przy ostrzeżeniu o kolizji", "Bieżący plik nie zostanie nadpisany")
            sw("lockOnBrake", "Zapisz klip przy mocnym hamowaniu", "Z akcelerometru albo nagłego spadku prędkości")
            sw("phoneRecord", "Nagrywaj w pętli do pamięci radia", "Obraz z kamery – najstarsze pliki kasują się same")
            sw("recStamp", "Prędkość na nagraniu", "W rogu filmu prędkość z auta, na dole ustawienia kalibracji ADAS")
            val nm = s.optString("nightMode", "auto")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Tryb nocny", fontSize = 16.sp, color = CarColors.Muted)
                CarChip(pl.mati.carlauncher.data.Lang.raw("Auto")!!, nm == "auto", { Adas.setSetting("nightMode", "auto") })
                CarChip("Zawsze", nm == "on", { Adas.setSetting("nightMode", "on") })
                CarChip("Wyłączony", nm == "off", { Adas.setSetting("nightMode", "off") })
            }
            val md = s.optString("model", "auto")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Wykrywanie", fontSize = 16.sp, color = CarColors.Muted)
                CarChip(pl.mati.carlauncher.data.Lang.raw("Auto")!!, md == "auto", { Adas.setSetting("model", "auto") })
                CarChip("Szybkie", md == "fast", { Adas.setSetting("model", "fast") })
                CarChip("Dokładne", md == "accurate", { Adas.setSetting("model", "accurate") })
            }
        }
    }
}

/** Ustawienia → ADAS: jazdy (ocena, ostrzeżenia, odstęp, trzymanie pasa). */
fun LazyListScope.adasTripItems() {
    item {
        val inst by Adas.installed.collectAsState()
        if (inst == null) return@item
        val list by Adas.trips.collectAsState()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("Jazdy z ADAS")
            if (list.isEmpty()) {
                Text(
                    "Tu pojawią się twoje jazdy: ocena 0–100, ostrzeżenia, odstęp od auta przed tobą i trzymanie środka pasa. " +
                        "Ocena spada za ostrzeżenia przed kolizją, za mały odstęp i zjazdy z pasa (w przeliczeniu na 10 km).",
                    fontSize = 16.sp, color = CarColors.Muted, modifier = Modifier.padding(horizontal = 8.dp),
                )
            } else {
                AdasTripCard(list.first())
                val rest = list.drop(1).filter { !it.current }.take(10)
                if (rest.isNotEmpty()) {
                    val avg = (list.filter { !it.current }.take(10).map { it.score }.average()).roundToInt()
                    Text("Średnia z ostatnich jazd: $avg", fontSize = 16.sp, color = CarColors.Muted, modifier = Modifier.padding(horizontal = 8.dp))
                }
                rest.forEach { t ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("${t.score}", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scoreColor(t.score), modifier = Modifier.size(width = 44.dp, height = 30.dp))
                        Text(formatDate(t.start) + " " + formatTime(t.start), fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Text("${t.km.pl1()} km · ${t.dur()}", fontSize = 16.sp, color = CarColors.Muted)
                        Text("⚠ ${t.fcw + t.ldw + t.headway}", fontSize = 16.sp, color = CarColors.Muted)
                    }
                }
            }
        }
    }
}

/** Ustawienia → Samochód → Dodatki: CAR OS ADAS. */
fun LazyListScope.adasSettingsItems() {
    item { SectionLabel("Dodatki – CAR OS ADAS") }
    item {
        val ctx = LocalContext.current
        val inst by Adas.installed.collectAsState()
        val upd by Adas.upd.collectAsState()
        val st = adasState()
        val sub = if (inst == null) {
            "Asystent kierowcy z kamerą (USB albo telefon): ostrzega przed kolizją, zjazdem z pasa, za małym odstępem i pieszymi, " +
                "mówi, kiedy auto przed tobą ruszyło. Działa w tle, ostrzeżenia pokazuje CAR OS. Nie zainstalowany."
        } else {
            "Wersja $inst · " + when {
                st?.live == true -> "działa – " + (if (st.source == "usb") "kamera USB" else "kamera telefonu") + ", ${st.fps.roundToInt()} kl/s"
                st != null && st.status.isNotBlank() -> "zatrzymany – ${st.status}"
                else -> "zatrzymany"
            }
        }
        SettingRow("CAR OS ADAS", sub, onClick = null) {
            when (val u = upd) {
                is Adas.Upd.Checking -> Text("Sprawdzam…", fontSize = 16.sp, color = CarColors.Muted)
                is Adas.Upd.Downloading -> Text("Pobieram ${(u.progress * 100).roundToInt()} %", fontSize = 16.sp, color = CarColors.Muted)
                is Adas.Upd.Available -> PrimaryButton(if (inst == null) "Zainstaluj ${u.name}" else "Aktualizuj do ${u.name}", { Adas.download() })
                is Adas.Upd.Ready -> PrimaryButton("Zainstaluj", { Adas.install(ctx) })
                else -> SecondaryButton(if (inst == null) "Pobierz" else "Sprawdź aktualizację", { Adas.check() }, height = 52.dp)
            }
        }
    }
    item {
        val u by Adas.upd.collectAsState()
        when (val x = u) {
            is Adas.Upd.Error -> Text(x.message, fontSize = 16.sp, color = ADAS_RED, modifier = Modifier.padding(horizontal = 8.dp))
            is Adas.Upd.UpToDate -> Text("Masz najnowszą wersję ADAS", fontSize = 16.sp, color = CarColors.Muted, modifier = Modifier.padding(horizontal = 8.dp))
            else -> {}
        }
    }
    item {
        val inst by Adas.installed.collectAsState()
        if (inst == null) return@item
        val en by Prefs.adasEnabled.collectAsState()
        SettingRow("Dodatek włączony", "Wyłączony = ADAS całkowicie stoi (kamera, wykrywanie, nagrywanie, ostrzeżenia). Same ostrzeżenia wyciszysz kafelkiem w panelu ściąganym z góry – kamera dalej nagrywa.", onClick = {
            Prefs.setAdasEnabled(!en)
            if (en) Adas.stopNow()
        }) { CarSwitch(en) }
    }
    item {
        val inst by Adas.installed.collectAsState()
        val en by Prefs.adasEnabled.collectAsState()
        if (inst == null || !en) return@item
        val mode by Prefs.adasMode.collectAsState()
        val stopMin by Prefs.adasStopMin.collectAsState()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 8.dp)) {
            Text("Kiedy działa", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CarChip("Przy jeździe", mode == "auto", { Prefs.setAdasMode("auto") })
                CarChip("Zawsze", mode == "always", { Prefs.setAdasMode("always") })
                CarChip("Ręcznie", mode == "manual", { Prefs.setAdasMode("manual") })
            }
            if (mode == "auto") Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Rusza z autem, gaśnie po postoju dłuższym niż", fontSize = 16.sp, color = CarColors.Muted)
                SecondaryButton("−", { Prefs.setAdasStopMin((stopMin - 1).coerceAtLeast(1)) }, height = 48.dp)
                Text("$stopMin min", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                SecondaryButton("+", { Prefs.setAdasStopMin((stopMin + 1).coerceAtMost(30)) }, height = 48.dp)
            }
        }
    }
    item {
        val inst by Adas.installed.collectAsState()
        val en by Prefs.adasEnabled.collectAsState()
        if (inst == null || !en) return@item
        val alerts by Prefs.adasAlerts.collectAsState()
        SettingRow("Ostrzeżenia na ekranie", "Baner u góry i pulsująca ramka przy krawędziach (dźwięk i głos daje sam ADAS)", onClick = { Prefs.setAdasAlerts(!alerts) }) { CarSwitch(alerts) }
    }
    item {
        val ctx = LocalContext.current
        val inst by Adas.installed.collectAsState()
        if (inst == null) return@item
        val st = adasState()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (st?.live == true) SecondaryButton("Zatrzymaj ADAS", { Adas.stopNow() }, height = 56.dp)
                else SecondaryButton("Uruchom ADAS", { Adas.startNow() }, height = 56.dp)
                SecondaryButton("Podgląd kamery i kalibracja", { Adas.openPreview(ctx) }, height = 56.dp)
            }
            Text(
                "Pierwszy raz otwórz podgląd i zezwól na kamerę i lokalizację – potem ADAS działa w tle sam.",
                fontSize = 15.sp, color = CarColors.Muted, modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
    adasOptionItems()
    adasRecordingItems()
    adasTripItems()
}
