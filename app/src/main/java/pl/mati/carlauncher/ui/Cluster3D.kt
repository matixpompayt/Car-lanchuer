package pl.mati.carlauncher.ui

import pl.mati.carlauncher.BuildConfig
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import pl.mati.carlauncher.data.Adas
import pl.mati.carlauncher.data.Guidance
import pl.mati.carlauncher.data.LocationRepository
import pl.mati.carlauncher.data.ObdManager
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.RouteRepository
import pl.mati.carlauncher.data.SpeedLimitRepository
import pl.mati.carlauncher.data.TripRepository
import pl.mati.carlauncher.data.Vehicle
import pl.mati.carlauncher.data.Winter
import pl.mati.caros.core.Model3D
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Licznik w stylu Tesli (mapa na pełnym ekranie, obraz 1920 × 720):
 *  - „Mapa 3D” – kamera nisko za autem, świecąca trasa, budynki 3D,
 *  - „Asystent” – droga narysowana jak w Tesli: pasy z ADAS, auto przed tobą z odległością,
 *  - „Automatycznie” – z trasą mapa, bez trasy asystent (gdy jest dodatek ADAS),
 *  - „Klasyczny” – dawny układ z elementami do przeciągania.
 * Po bokach zawsze: prędkość, ograniczenie, bieg, obroty, temperatury; muzyka; manewr i przyjazd.
 */
object ClusterView {
    const val AUTO = "auto"
    const val ADAS = "adas"
    const val CLASSIC = "classic"
    val NAMES = listOf(AUTO to "Automatycznie", CLASSIC to "Klasyczny", ADAS to "Asystent")
    val SHORT = listOf(AUTO to pl.mati.carlauncher.data.Lang.raw("Auto")!!, CLASSIC to "Klasyczny", ADAS to "Asystent")

    /** Który widok pokazać: automatycznie – z trasą klasyczny (mapa), bez trasy asystent (gdy jest dodatek ADAS). */
    fun effective(pref: String, route: Boolean, adas: Boolean): String = if (BuildConfig.PLAY) CLASSIC else when (pref) {
        AUTO -> if (route || !adas) CLASSIC else ADAS
        ADAS -> ADAS
        else -> CLASSIC
    }
}

/** Układ licznika jest projektowany na wysokość 720 (szerokość 1920) – jednostki dp = piksele projektu. */
private const val CLU_H = 720f

private val CLU_AMBER = Color(0xFFFF9F0A)
private val CLU_RED = Color(0xFFFF3B30)

/** Układ elementów nowego licznika: każdy element przeciągany palcem, z wielkością i ukrywaniem. */
object TeslaLayout {
    /** [x], [y] – punkt zaczepienia elementu (ułamek ekranu), [s] – wielkość. */
    data class Item(val x: Float, val y: Float, val s: Float = 1f, val hidden: Boolean = false)

    /** [ax], [ay] – który punkt elementu leży w (x, y): 0,0 = lewy górny róg, 1,1 = prawy dolny. */
    class Def(val name: String, val ax: Float, val ay: Float, val x: Float, val y: Float)

    val DEFS: Map<String, Def> = linkedMapOf(
        "status" to Def("Godzina", 0f, 0f, 0.025f, 0.042f),
        "speed" to Def("Prędkość", 0f, 0f, 0.025f, 0.3f),
        "engine" to Def("Bieg i silnik", 0f, 1f, 0.025f, 0.958f),
        "top" to Def("Manewr / ADAS", 0.5f, 0f, 0.5f, 0.039f),
        "media" to Def("Muzyka", 1f, 0f, 0.975f, 0.039f),
        "side" to Def("Asystent / jazda", 1f, 0f, 0.975f, 0.35f),
        "eta" to Def("Przyjazd", 1f, 1f, 0.975f, 0.958f),
        "car" to Def("Auto", 0.5f, 0.5f, 0.5f, 0.8f),
    )
    val items = androidx.compose.runtime.mutableStateMapOf<String, Item>()
    val editing = kotlinx.coroutines.flow.MutableStateFlow(false)
    val selected = kotlinx.coroutines.flow.MutableStateFlow("speed")
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        try {
            val o = org.json.JSONObject(Prefs.store?.getString("tesla_layout", "{}") ?: "{}")
            o.keys().forEach { k ->
                if (k !in DEFS) return@forEach
                val a = o.getJSONArray(k)
                items[k] = Item(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.optBoolean(3, false))
            }
        } catch (_: Exception) {}
    }

    fun get(k: String): Item = items[k] ?: DEFS.getValue(k).let { Item(it.x, it.y) }

    fun move(k: String, dx: Float, dy: Float) {
        val i = get(k)
        // auto – tylko w górę / w dół (kamera mapy i scena asystenta)
        items[k] = if (k == "car") i.copy(y = (i.y + dy).coerceIn(0.55f, 0.95f))
        else i.copy(x = (i.x + dx).coerceIn(0f, 1f), y = (i.y + dy).coerceIn(0f, 1f))
    }

    fun resize(k: String, d: Float) {
        if (k == "car") return
        val i = get(k)
        items[k] = i.copy(s = Math.round((i.s + d).coerceIn(0.5f, 2.5f) * 10) / 10f)
    }

    fun toggleHidden(k: String) {
        if (k == "car") return
        val i = get(k)
        items[k] = i.copy(hidden = !i.hidden)
    }

    fun reset() {
        items.clear()
        save()
    }

    fun save() {
        val o = org.json.JSONObject()
        items.forEach { (k, v) ->
            o.put(k, org.json.JSONArray().put(v.x.toDouble()).put(v.y.toDouble()).put(v.s.toDouble()).put(v.hidden))
        }
        Prefs.store?.edit()?.putString("tesla_layout", o.toString())?.apply()
    }

    /** Gdzie na wysokości ekranu stoi auto (0.8 = domyślnie). */
    fun carY(): Float = get("car").y
}

/** Przykładowy manewr do ustawiania elementów bez trasy. */
private val SAMPLE_GUIDE = Guidance.State(
    0, "right", "Skręć w prawo", "Jana Pawła II", 300.0, null, null,
    lanes = listOf(
        Guidance.Lane(listOf("left"), false, null),
        Guidance.Lane(listOf("straight"), false, null),
        Guidance.Lane(listOf("straight", "right"), true, "right"),
    ),
)

@Composable
fun TeslaCluster() {
    // nowy licznik to już tylko widok asystenta (mapa jest w widoku klasycznym)
    val adasView = true
    val ui by Prefs.clusterUiScale.collectAsState()
    val editing by TeslaLayout.editing.collectAsState()
    remember { TeslaLayout.load(); 0 }
    val light = CarColors.isLight
    val snowy by Winter.snowy.collectAsState()
    val scene = remember(light, snowy) { SceneColors(light, snowy) }
    // przyciski: na chwilę po otwarciu, potem po dotknięciu ekranu (licznik ma być czysty)
    var taps by remember { mutableIntStateOf(0) }
    var controls by remember { mutableStateOf(true) }
    LaunchedEffect(taps) {
        controls = true
        delay(if (taps == 0) 4_000 else 7_000)
        controls = false
    }
    val shade = if (adasView) scene.skyLow else CarColors.MapBg
    BoxWithConstraints(Modifier.fillMaxSize().background(shade)) {
        val unit = (constraints.maxHeight / CLU_H * (ui / 1.5f)).coerceAtLeast(0.3f)
        CompositionLocalProvider(LocalDensity provides Density(unit, 1f)) {
            if (adasView) AdasScene(scene, Modifier.fillMaxSize())
            if (!editing) Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures { if (controls) controls = false else taps++ }
                },
            )
            ClusterHud(adasView, shade, controls && !editing) { taps++ }
        }
    }
}

/** Karta licznika; gdy w okolicy jest śnieg – z czapą śniegu na górze (jak karty na ekranie głównym). */
private fun Modifier.cluCard(shape: Shape = RoundedCornerShape(26.dp), cap: Dp = 26.dp): Modifier =
    this.snowCap(cap).clip(shape).background(CarColors.Panel.copy(alpha = 0.93f))

/** Zastępczy element w trybie ustawiania (gdy np. nic nie gra albo nie ma trasy). */
@Composable
private fun Ghost(name: String, w: Dp, h: Dp) {
    Box(Modifier.size(w, h).cluCard(RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) {
        Text(name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text2)
    }
}

@Composable
private fun ClusterHud(adasView: Boolean, shade: Color, controls: Boolean, onTouch: () -> Unit) {
    val accent = LocalAccent.current
    val guide by Guidance.state.collectAsState()
    val route by RouteRepository.route.collectAsState()
    val editing by TeslaLayout.editing.collectAsState()
    val selected by TeslaLayout.selected.collectAsState()
    val d by Vehicle.data.collectAsState()
    val trip by TripRepository.current.collectAsState()
    val np = rememberNowPlaying()
    val adas = adasOn()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        // poświaty po bokach i u góry – napisy czytelne nad mapą, horyzont znika we mgle
        Box(
            Modifier.fillMaxHeight().width(520.dp).background(
                Brush.horizontalGradient(0f to shade.copy(alpha = 0.95f), 0.62f to shade.copy(alpha = 0.72f), 1f to Color.Transparent),
            ),
        )
        Box(
            Modifier.align(Alignment.TopEnd).fillMaxHeight().width(480.dp).background(
                Brush.horizontalGradient(0f to Color.Transparent, 0.38f to shade.copy(alpha = 0.6f), 1f to shade.copy(alpha = 0.93f)),
            ),
        )
        if (!adasView) Box(
            Modifier.fillMaxWidth().height(170.dp).background(
                Brush.verticalGradient(0f to shade, 0.45f to shade.copy(alpha = 0.75f), 1f to Color.Transparent),
            ),
        )

        /**
         * Element na swoim miejscu (punkt zaczepienia elementu w zapisanej pozycji, wielkość wokół niego).
         * W trybie ustawiania: ramka, przeciąganie palcem, dotknięcie = wybór; ukryte – półprzezroczyste.
         */
        @Composable
        fun Placed(key: String, real: Boolean, ghost: (@Composable () -> Unit)? = null, dy: Float = 0f, content: @Composable () -> Unit) {
            val def = TeslaLayout.DEFS.getValue(key)
            val it = TeslaLayout.get(key)
            if (!editing && (it.hidden || !real)) return
            val sel = editing && selected == key
            Box(
                Modifier
                    .layout { m, c ->
                        val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
                        layout(p.width, p.height) {
                            p.place((it.x * wPx - def.ax * p.width).roundToInt(), ((it.y + dy) * hPx - def.ay * p.height).roundToInt())
                        }
                    }
                    .graphicsLayer {
                        scaleX = it.s
                        scaleY = it.s
                        transformOrigin = TransformOrigin(def.ax, def.ay)
                        alpha = if (it.hidden) 0.35f else 1f
                    }
                    .then(
                        if (editing) Modifier.border(3.dp, if (sel) accent else Color.White.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        else Modifier,
                    ),
            ) {
                if (real || ghost == null) content() else ghost()
                if (editing) Box(
                    Modifier.matchParentSize()
                        .pointerInput(key) {
                            detectDragGestures(
                                onDragStart = { TeslaLayout.selected.value = key },
                                onDragEnd = { if (key == "car") UiState.recenter.value++ },
                            ) { ch, drag ->
                                ch.consume()
                                val cur = TeslaLayout.get(key)
                                TeslaLayout.move(key, drag.x * cur.s / wPx, drag.y * cur.s / hPx)
                            }
                        }
                        .pointerInput(key) { detectTapGestures { TeslaLayout.selected.value = key } },
                )
            }
        }

        Placed("status", true) { StatusRow() }
        Placed("speed", true) { CluSpeedBlock() }
        val engineReal = d.rpm != null || d.coolant != null || d.oil != null || d.voltage != null
        Placed("engine", engineReal, { Ghost("Bieg i silnik", 440.dp, 112.dp) }) {
            Box(Modifier.width(440.dp)) { EngineBlock(d) }
        }
        val g = guide ?: if (editing && !adasView) SAMPLE_GUIDE else null
        Placed("top", g != null || adasView) {
            if (g != null) ManeuverCard(g) else AdasStatusPill()
        }
        Placed("media", np.title != null, { Ghost("Muzyka", 400.dp, 206.dp) }) {
            Box(Modifier.width(400.dp)) { MediaCard(np) }
        }
        Placed("side", if (adasView) trip != null else adas, { Ghost(if (adasView) "Ta jazda" else "Asystent pasa", 400.dp, 110.dp) }) {
            Box(Modifier.width(400.dp)) { if (adasView) TripCard() else AdasCard() }
        }
        Placed("eta", route != null, { Ghost("Przyjazd", 440.dp, 56.dp) }) { EtaPill(Modifier) }
        // auto: w widoku asystenta jego środek jest nieco niżej niż punkt kamery mapy
        if (editing) Placed("car", false, {
            Box(
                Modifier.size(300.dp, 180.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center,
            ) { Text("Auto ↕", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text) }
        }, dy = if (adasView) 0.075f else 0f) {}

        AnimatedVisibility(controls, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) {
            ControlsBar(adasView, onTouch)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// lewa strona: godzina, prędkość, ograniczenie, bieg, obroty, temperatury
// ---------------------------------------------------------------------------------------------

@Composable
private fun StatusRow() {
    val obd by ObdManager.status.collectAsState()
    val temp = outsideTemp()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        ClockText()
        if (temp != null) Text("$temp °C", fontSize = 22.sp, color = CarColors.Text2)
        if (obd != ObdManager.Status.OFF) ObdChip(obd)
    }
}

@Composable
private fun CluSpeedBlock() {
    val d by Vehicle.data.collectAsState()
    val gps by LocationRepository.gpsSpeed.collectAsState()
    val limOn by Prefs.speedLimits.collectAsState()
    val lim by SpeedLimitRepository.limit.collectAsState()
    val over by SpeedLimitRepository.over.collectAsState()
    val st = adasState()
    val speed = smoothInt(d.speed ?: gps)
    Column {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Text(
                speed?.toString() ?: "--",
                fontSize = 180.sp, lineHeight = 172.sp, fontFamily = Condensed, fontWeight = FontWeight.SemiBold,
                color = if (over) CLU_RED else CarColors.Text, maxLines = 1,
            )
            val l = (if (limOn) lim else null) ?: st?.takeIf { it.live }?.limit
            if (l != null) LimitSign(l, 84.dp, Modifier.padding(bottom = 22.dp))
        }
        Text("KM/H", fontSize = 24.sp, color = CarColors.Text2, letterSpacing = 3.sp)
    }
}

@Composable
private fun ClockText() {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(5_000)
        }
    }
    Text(formatTime(now), fontSize = 27.sp, fontWeight = FontWeight.SemiBold, fontFamily = Condensed, color = CarColors.Text)
}

@Composable
private fun ObdChip(s: ObdManager.Status) {
    val c = when (s) {
        ObdManager.Status.CONNECTED -> CarColors.Green
        ObdManager.Status.CONNECTING -> CarColors.Orange
        else -> CarColors.Muted
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(c))
        Text("OBD", fontSize = 20.sp, color = if (s == ObdManager.Status.CONNECTED) CarColors.Text2 else CarColors.Muted)
    }
}

@Composable
private fun LimitSign(v: Int, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(Color.White).border(size * 0.115f, Color(0xFFE0262B), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("$v", color = Color(0xFF111111), fontWeight = FontWeight.Bold, fontSize = (size.value * if (v >= 100) 0.31f else 0.38f).sp)
    }
}

@Composable
private fun EngineBlock(d: ObdManager.ObdData) {
    val profile by Prefs.profile.collectAsState()
    val rpm = d.rpm
    val temps = listOfNotNull(
        d.coolant?.let { "Płyn" to "$it °C" },
        d.oil?.let { "Olej" to "$it °C" },
        d.voltage?.let { "Akumulator" to String.format(PL, "%.1f V", it) },
    )
    if (rpm == null && temps.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (rpm != null) {
            // napis bez animacji (pasek jest płynny) – mniej przeliczania ekranu w każdej klatce
            val shown = (rpm + 25) / 50 * 50
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                GearBadge(72.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RpmBar(rpm, profile.rpmMax, profile.rpmRed)
                    Text(String.format(PL, "%,d obr/min", shown), fontSize = 19.sp, color = CarColors.Text2)
                }
            }
        }
        if (temps.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            temps.forEach { (k, v) ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(k, fontSize = 19.sp, color = CarColors.Text2)
                    Text(v, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text)
                }
            }
        }
    }
}

@Composable
private fun RpmBar(rpm: Int, max: Int, red: Int) {
    val accent = LocalAccent.current
    val f by animateFloatAsState((rpm.toFloat() / max.coerceAtLeast(1)).coerceIn(0f, 1f), tween(450, easing = LinearEasing), label = "rpm")
    val rf = (red.toFloat() / max.coerceAtLeast(1)).coerceIn(0f, 1f)
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(CarColors.Track, cornerRadius = r)
        drawRect(CLU_RED.copy(alpha = 0.32f), Offset(size.width * rf, 0f), Size(size.width * (1 - rf), size.height))
        drawRoundRect(if (f >= rf) CLU_RED else accent, size = Size(size.width * f, size.height), cornerRadius = r)
    }
}

// ---------------------------------------------------------------------------------------------
// środek u góry: manewr / stan asystenta; dół: przyjazd
// ---------------------------------------------------------------------------------------------

@Composable
private fun ManeuverCard(g: Guidance.State) {
    val accent = LocalAccent.current
    Column(
        Modifier.widthIn(min = 360.dp, max = 640.dp).cluCard().padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(contentAlignment = Alignment.Center) {
                ManeuverGlyph(g.kind, g.angle, accent, Modifier.size(72.dp))
                if (g.kind == "roundabout" && g.exit != null) Text(
                    "${g.exit}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = CarColors.Bg,
                    modifier = Modifier.align(Alignment.BottomEnd).clip(RoundedCornerShape(8.dp)).background(accent).padding(horizontal = 6.dp),
                )
            }
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    if (g.arrived) g.action else Guidance.distanceShort(g.distanceM),
                    fontSize = 46.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold, fontFamily = Condensed, maxLines = 1, color = CarColors.Text,
                )
                Text(
                    if (g.arrived) g.street else listOf(g.action, g.street).filter { it.isNotBlank() }.joinToString(" · "),
                    fontSize = 22.sp, color = CarColors.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            g.thenKind?.let { k ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("potem", fontSize = 15.sp, color = CarColors.Muted)
                    ManeuverGlyph(k, g.thenAngle, CarColors.Text2, Modifier.size(38.dp))
                }
            }
        }
        val lanes = g.lanes
        if (lanes != null && !g.arrived && g.lanesAhead) Text(
            "Pasy na skrzyżowaniu przed tobą" + (g.aheadM?.let { " · ${it.toInt()} m" } ?: ""),
            fontSize = 16.sp, color = CarColors.Muted, modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        if (lanes != null && !g.arrived) Row(
            Modifier.align(Alignment.CenterHorizontally),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            lanes.forEach { l ->
                Box(
                    Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(if (l.valid) accent.copy(alpha = 0.22f) else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) { LaneGlyph(l, CarColors.Text, Modifier.size(34.dp)) }
            }
        }
    }
}

@Composable
private fun EtaPill(modifier: Modifier) {
    val accent = LocalAccent.current
    val r by RouteRepository.route.collectAsState()
    val p by RouteRepository.progress.collectAsState()
    val route = r ?: return
    val remM = p?.remainingM ?: route.distanceM
    val remS = p?.remainingS ?: route.durationS
    val jam = rememberTrafficDelay(route.id)
    Row(
        modifier.cluCard(RoundedCornerShape(50), 32.dp).padding(horizontal = 26.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (p?.arrived == true) {
            Text(if (route.finalDest != null) "Jesteś na parkingu" else "Jesteś na miejscu", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = CarColors.Text)
        } else {
            Text("${(remS / 60).roundToInt()} min", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = accent)
            Text(formatDistance(remM), fontSize = 22.sp, color = CarColors.Text2)
            Text("przyjazd", fontSize = 20.sp, color = CarColors.Muted)
            Text(formatEta(remS), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = CarColors.Text)
            if (jam >= 60) Text("korki +${(jam / 60.0).roundToInt()} min", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = trafficColor(jam))
        }
    }
}

private fun laneText(st: Adas.State): String = when {
    st.laneL && st.laneR -> "pas wykryty"
    st.laneL || st.laneR -> "jedna linia pasa"
    else -> "brak linii pasa"
}

/** Mały znaczek asystenta pasa: dwie linie (kolor = stan). */
@Composable
private fun LanesIcon(col: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.12f
        drawLine(col, Offset(w * 0.22f, h * 0.94f), Offset(w * 0.4f, h * 0.08f), sw, StrokeCap.Round)
        drawLine(col, Offset(w * 0.78f, h * 0.94f), Offset(w * 0.6f, h * 0.08f), sw, StrokeCap.Round)
    }
}

@Composable
private fun AdasStatusPill() {
    val accent = LocalAccent.current
    val inst by Adas.installed.collectAsState()
    val st = adasState()?.takeIf { it.live }
    val live = st != null
    val text = when {
        inst == null -> "dodatek nie jest zainstalowany (Ustawienia → Kamera ADAS)"
        st == null -> "czeka na jazdę"
        else -> listOfNotNull(
            laneText(st),
            when {
                st.leadM == null -> null
                (st.headway ?: 9f) < 1.5f -> "za blisko"
                else -> "odstęp OK"
            },
        ).joinToString(" · ")
    }
    val near = st != null && st.leadM != null && (st.headway ?: 9f) < 1.5f
    Row(
        Modifier.cluCard(RoundedCornerShape(50), 32.dp).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        LanesIcon(if (live) accent else CarColors.Muted, Modifier.size(26.dp))
        Text("ADAS", fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text)
        Text(text, fontSize = 21.sp, color = if (near) CLU_AMBER else CarColors.Text2)
    }
}

// ---------------------------------------------------------------------------------------------
// prawa strona: muzyka, asystent / ta jazda
// ---------------------------------------------------------------------------------------------

@Composable
private fun MediaCard(np: NowPlaying) {
    val title = np.title ?: return
    val accent = LocalAccent.current
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(np.key, title, np.playing) {
        while (true) {
            pos = try { Player.position(np) } catch (_: Exception) { 0L }
            delay(1_000)
        }
    }
    Column(Modifier.fillMaxWidth().cluCard().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AlbumArt(np.art, 76.dp, 16.dp)
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = np.artist?.takeIf { it.isNotBlank() } ?: np.appName
                if (sub != null) Text(sub, fontSize = 19.sp, color = CarColors.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (np.duration > 0) Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(CarColors.Track)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((pos.toFloat() / np.duration).coerceIn(0f, 1f)).background(CarColors.Text))
        }
        if (np.controllable) Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(Icons.Rounded.SkipPrevious, "Poprzedni", 60.dp, { Player.previous(np) })
            Box(
                Modifier.size(width = 80.dp, height = 60.dp).clip(RoundedCornerShape(18.dp)).background(accent)
                    .clickable(onClickLabel = if (np.playing) "Pauza" else "Graj") { Player.playPause(np) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (np.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = CarColors.Bg, modifier = Modifier.size(34.dp))
            }
            RoundIconButton(Icons.Rounded.SkipNext, "Następny", 60.dp, { Player.next(np) })
        }
    }
}

@Composable
private fun AdasCard() {
    if (!adasOn()) return
    val raw = adasState()
    val st = raw?.takeIf { it.live }
    val lead = st?.leadM
    val title = when {
        st == null -> "Asystent jazdy"
        lead != null -> "Auto przed tobą ${lead.roundToInt()} m"
        else -> "Droga przed tobą wolna"
    }
    val sub = when {
        st == null -> if (raw?.running == true) "Czeka na obraz z kamery" else "Nieaktywny – włączy się przy jeździe"
        else -> listOfNotNull(laneText(st), st.headway?.takeIf { lead != null }?.let { "odstęp " + String.format(PL, "%.1f s", it) }).joinToString(" · ")
    }
    Row(
        Modifier.fillMaxWidth().cluCard().padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LaneAssist(62.dp, showText = false)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 17.sp, color = CarColors.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TripCard() {
    val t by TripRepository.current.collectAsState()
    val trip = t ?: return
    val km = trip.distanceM / 1000.0
    val min = (trip.durationS / 60).toInt()
    Column(
        Modifier.fillMaxWidth().cluCard().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Ta jazda", fontSize = 18.sp, color = CarColors.Text2)
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            listOf(
                if (km < 100) String.format(PL, "%.1f km", km) else "${km.roundToInt()} km",
                if (min < 60) "$min min" else "${min / 60} h ${min % 60} min",
                "${trip.avgKmh.roundToInt()} km/h",
            ).forEach { Text(it, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, fontFamily = Condensed, color = CarColors.Text) }
        }
        Text("dystans · czas · średnia", fontSize = 16.sp, color = CarColors.Muted)
    }
}

// ---------------------------------------------------------------------------------------------
// przyciski (po dotknięciu ekranu)
// ---------------------------------------------------------------------------------------------

@Composable
private fun CluButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(64.dp).clip(CircleShape).background(CarColors.Card2).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = CarColors.Text, modifier = Modifier.size(32.dp)) }
}

@Composable
private fun ControlsBar(adasView: Boolean, onTouch: () -> Unit) {
    val ctx = LocalContext.current
    val route by RouteRepository.route.collectAsState()
    val guide by Guidance.state.collectAsState()
    val voice by Prefs.navVoice.collectAsState()
    val pref by Prefs.clusterView.collectAsState()
    Row(
        Modifier.cluCard(RoundedCornerShape(50), 32.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CluButton(Icons.Rounded.FullscreenExit, "Zamknij pełny ekran") {
            UiState.mapFull.value = false
            UiState.clusterTest.value = false
        }
        if (!adasView) CluButton(Icons.Rounded.MyLocation, "Wróć do auta") { UiState.recenter.value++; onTouch() }
        if (route != null) CluButton(Icons.Rounded.LocalParking, "Parkingi przy celu") { pl.mati.carlauncher.data.ParkNear.open() }
        if (route != null && guide != null) {
            CluButton(if (voice) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff, if (voice) "Wycisz głos" else "Włącz głos") {
                Prefs.setNavVoice(!voice)
                onTouch()
            }
        }
        ClusterView.SHORT.forEach { (k, n) -> CarChip(n, pref == k, { Prefs.setClusterView(k); onTouch() }) }
        CluButton(Icons.Rounded.Edit, "Ustaw elementy") { TeslaLayout.editing.value = true }
        if (route != null) CluButton(Icons.Rounded.Close, "Zakończ trasę") {
            RouteRepository.cancel(ctx)
            onTouch()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// widok asystenta: droga w perspektywie (jak w Tesli)
// ---------------------------------------------------------------------------------------------

private class SceneColors(light: Boolean, val snow: Boolean = false) {
    val skyTop = if (light) Color(0xFFF3F5F7) else Color(0xFF05080C)
    val skyLow = if (light) Color(0xFFE3E8ED) else Color(0xFF0B1118)
    // śnieg w okolicy (z pogody): białe pobocza i zaspy wzdłuż drogi
    val ground = when {
        snow && light -> Color(0xFFF5F8FB)
        snow -> Color(0xFF2B3644)
        light -> Color(0xFFD9DFE5)
        else -> Color(0xFF0D141C)
    }
    val bank = if (light) Color(0xFFFFFFFF) else Color(0xFF8E9DAF)
    val slush = if (light) Color(0xFFE6EBF0) else Color(0xFF3A4656)
    val roadFar = if (light) Color(0xFFCDD4DB) else Color(0xFF151C25)
    val roadNear = if (light) Color(0xFFB8C1CA) else Color(0xFF232C37)
    val edge = if (light) Color(0xFFF8FAFC) else Color(0xFF6B7888)
    val dash = if (light) Color(0xFFF8FAFC) else Color(0xFFAEB9C5).copy(alpha = 0.6f)
    val lead = if (light) 0xFF8E99A5.toInt() else 0xFF717D8A.toInt()
}

/** Kamera sceny: 4 m nad drogą, 15 m za tyłem auta, horyzont na 1/3 wysokości (w metrach i pikselach projektu). */
private const val CAM_H = 4f
private const val EGO_Z = 15f
private const val CAR_L = 4.6f
private const val HALF_LANE = 1.75f
private const val ROAD_EDGE = 5.3f
private const val Z_NEAR = 12.5f
private const val Z_FAR = 230f
private const val DASH = 4f
private const val DASH_PERIOD = 12f

/**
 * Rzut punktu na drodze (x – w bok od środka pasa, z – w przód od kamery, w metrach) na ekran.
 * [k] – krzywizna drogi (1/promień, + w prawo), [shift] – przesunięcie auta w pasie (kamera jedzie za autem).
 */
private class Proj(val w: Float, val h: Float, val k: Float, val shift: Float, dy: Float = 0f) {
    private val s = h / CLU_H
    /** horyzont; [dy] – przesunięcie całej sceny (auto wyżej / niżej, ułamek wysokości) */
    val yh = h * (0.33f + dy)
    val f = 1695f * s
    fun py(z: Float) = yh + f * CAM_H / z
    private fun off(z: Float): Float {
        val d = (z - EGO_Z).coerceAtLeast(0f)
        return k * d * d / 2f
    }
    fun px(x: Float, z: Float) = w / 2f + f * (x + off(z) - shift) / z

    /** Pas na drodze od [xa] do [xb] między odległościami [za]..[zb] (wielokąt, gęściej blisko). */
    fun ribbon(xa: Float, xb: Float, za: Float, zb: Float, n: Int = 28): Path {
        val p = Path()
        val a = za.coerceAtLeast(Z_NEAR)
        val b = zb.coerceAtMost(Z_FAR)
        if (b <= a) return p
        val r = b / a
        for (i in 0..n) {
            val z = a * r.pow(i / n.toFloat())
            if (i == 0) p.moveTo(px(xa, z), py(z)) else p.lineTo(px(xa, z), py(z))
        }
        for (i in n downTo 0) {
            val z = a * r.pow(i / n.toFloat())
            p.lineTo(px(xb, z), py(z))
        }
        p.close()
        return p
    }
}

/** Linia przerywana na drodze (przesuwa się z prędkością auta – [phase] w metrach). */
private fun DrawScope.dashes(p: Proj, x: Float, width: Float, phase: Float, color: Color) {
    var s = -(EGO_Z - Z_NEAR) - phase
    while (s < Z_FAR - EGO_Z) {
        val za = EGO_Z + s
        val zb = za + DASH
        if (zb > Z_NEAR) drawPath(p.ribbon(x - width / 2, x + width / 2, za, zb, 3), color)
        s += DASH_PERIOD
    }
}

@Composable
private fun AdasScene(c: SceneColors, modifier: Modifier) {
    val accent = LocalAccent.current
    val st = adasState()
    val live = st?.live == true
    val d by Vehicle.data.collectAsState()
    val gps by LocationRepository.gpsSpeed.collectAsState()
    val loc by LocationRepository.location.collectAsState()

    // krzywizna: z ADAS (zakręt przed tobą), a bez niego z GPS (jak szybko zmienia się kierunek jazdy)
    var gpsK by remember { mutableFloatStateOf(0f) }
    val lastB = remember { floatArrayOf(Float.NaN, 0f) }
    LaunchedEffect(loc) {
        val l = loc ?: return@LaunchedEffect
        if (!l.hasBearing() || !l.hasSpeed() || l.speed < 5f) {
            gpsK = 0f
            lastB[0] = Float.NaN
            return@LaunchedEffect
        }
        val now = android.os.SystemClock.elapsedRealtime() / 1000f
        if (!lastB[0].isNaN()) {
            val dt = now - lastB[1]
            if (dt in 0.3f..3f) {
                val db = ((l.bearing - lastB[0]) % 360f + 540f) % 360f - 180f
                val k = Math.toRadians(db.toDouble()).toFloat() / dt / l.speed
                gpsK = (gpsK * 0.6f + k * 0.4f).coerceIn(-1f / 60f, 1f / 60f)
            }
        }
        lastB[0] = l.bearing
        lastB[1] = now
    }
    val adasK = if (live && st != null && st.curveR != 0f) (1f / st.curveR).coerceIn(-1f / 60f, 1f / 60f) else null
    val kTarget = adasK ?: gpsK.takeIf { abs(it) > 1f / 1500f } ?: 0f
    val k by animateFloatAsState(kTarget, tween(900), label = "curve")

    // auto przed tobą
    val leadNow = if (live) st?.leadM?.takeIf { it < 90f } else null
    val leadMem = remember { floatArrayOf(30f) }
    if (leadNow != null) leadMem[0] = leadNow
    val lead by animateFloatAsState(leadNow ?: leadMem[0], tween(350), label = "lead")
    val leadA by animateFloatAsState(if (leadNow != null) 1f else 0f, tween(300), label = "leadA")
    val hw = st?.headway
    val danger = live && st != null && (st.active.contains(Adas.Alert.FCW) || (hw ?: 9f) < 0.8f)
    val near = live && (hw ?: 9f) < 1.5f

    // zjeżdżanie z pasa: auto przesuwa się w stronę linii (kamera jedzie za autem – przesuwa się droga)
    val warnL = live && st?.active?.contains(Adas.Alert.LDW_LEFT) == true
    val warnR = live && st?.active?.contains(Adas.Alert.LDW_RIGHT) == true
    val shift by animateFloatAsState(if (warnL) -0.55f else if (warnR) 0.55f else 0f, tween(500), label = "shift")
    val blink by rememberInfiniteTransition(label = "ldw").animateFloat(0.3f, 1f, infiniteRepeatable(tween(300), RepeatMode.Reverse), label = "b")

    // linie przerywane jadą z prędkością auta
    val speedMs = rememberUpdatedState(((d.speed ?: gps ?: 0).toFloat() / 3.6f).coerceAtLeast(0f))
    var odo by remember { mutableFloatStateOf(0f) }
    // 30 klatek/s wystarczy (lżej dla radia niż każda klatka ekranu)
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            val v = speedMs.value
            if (v < 0.3f) {
                last = 0L
                delay(250)
                continue
            }
            val t = System.nanoTime()
            if (last != 0L) odo = (odo + v * (t - last) / 1e9f) % (DASH_PERIOD * 100f)
            last = t
            delay(33)
        }
    }

    // auta 3D z tego samego modelu co na mapie (twoje – typ i kolor z ustawień)
    val body by Prefs.carBody.collectAsState()
    val paint by Prefs.carPaint.collectAsState()
    val winter by Winter.snowy.collectAsState()
    val ego by produceState<ImageBitmap?>(null, body, paint, winter) {
        value = withContext(Dispatchers.Default) {
            try {
                val faces = Model3D.car(body, paint).let { if (winter) Model3D.snowy(it) else it }
                Model3D.carIcon(body, paint, 0.0, 13.0, 620, faces).asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    val leadBmp by produceState<ImageBitmap?>(null, c.lead) {
        value = withContext(Dispatchers.Default) {
            try { Model3D.carIcon("sedan", c.lead, 0.0, 6.0, 360).asImageBitmap() } catch (_: Exception) { null }
        }
    }

    val lineOn = accent
    // wysokość auta na ekranie – ustawiana palcem (jak kamera mapy)
    val carDy = TeslaLayout.get("car").y - 0.8f
    val leftCol = when {
        warnL -> CLU_AMBER.copy(alpha = blink)
        live && st?.laneL == true -> lineOn
        else -> null
    }
    val rightCol = when {
        warnR -> CLU_AMBER.copy(alpha = blink)
        live && st?.laneR == true -> lineOn
        else -> null
    }
    val leadCol = when {
        danger -> CLU_RED
        near -> CLU_AMBER
        else -> null
    }

    BoxWithConstraints(modifier) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        Canvas(Modifier.fillMaxSize()) {
            val p = Proj(size.width, size.height, k, shift, carDy)
            val sc = size.height / CLU_H
            // niebo i ziemia
            drawRect(Brush.verticalGradient(0f to c.skyTop, 0.33f to c.skyLow, 1f to c.ground))
            // jezdnia (3 pasy + pobocze)
            drawPath(
                p.ribbon(-ROAD_EDGE - 0.4f, ROAD_EDGE + 0.4f, Z_NEAR, Z_FAR, 40),
                Brush.verticalGradient(listOf(c.roadFar, c.roadNear), startY = p.py(Z_FAR), endY = size.height),
            )
            // śnieg: zaspy za krawędzią jezdni i rozjeżdżony śnieg przy krawężniku
            if (c.snow) {
                for (sgn in listOf(-1f, 1f)) {
                    val a = sgn * (ROAD_EDGE + 0.35f)
                    val b = sgn * (ROAD_EDGE + 2.6f)
                    drawPath(p.ribbon(minOf(a, b), maxOf(a, b), Z_NEAR, Z_FAR, 32), c.bank)
                    val s1 = sgn * (ROAD_EDGE + 0.3f)
                    val s2 = sgn * (ROAD_EDGE - 0.7f)
                    drawPath(p.ribbon(minOf(s1, s2), maxOf(s1, s2), Z_NEAR, Z_FAR, 32), c.slush.copy(alpha = 0.75f))
                }
            }
            // twój pas podświetlony (do auta przed tobą)
            if (live) {
                val zEnd = if (leadA > 0.5f) EGO_Z + CAR_L + lead else 140f
                drawPath(
                    p.ribbon(-HALF_LANE, HALF_LANE, Z_NEAR, zEnd),
                    Brush.verticalGradient(listOf(accent.copy(alpha = 0.02f), accent.copy(alpha = 0.16f)), startY = p.py(zEnd), endY = size.height),
                )
            }
            // krawędzie jezdni
            drawPath(p.ribbon(-ROAD_EDGE - 0.08f, -ROAD_EDGE + 0.08f, Z_NEAR, Z_FAR), c.edge)
            drawPath(p.ribbon(ROAD_EDGE - 0.08f, ROAD_EDGE + 0.08f, Z_NEAR, Z_FAR), c.edge)
            // linie twojego pasa: wykryte przez ADAS – świecące, inaczej zwykłe przerywane
            val phase = odo % DASH_PERIOD
            for ((x, col) in listOf(-HALF_LANE to leftCol, HALF_LANE to rightCol)) {
                if (col != null) {
                    drawPath(p.ribbon(x - 0.3f, x + 0.3f, Z_NEAR, Z_FAR), col.copy(alpha = col.alpha * 0.22f))
                    drawPath(p.ribbon(x - 0.09f, x + 0.09f, Z_NEAR, Z_FAR), col)
                } else {
                    dashes(p, x, 0.15f, phase, c.dash)
                }
            }
            // mgła na horyzoncie
            drawRect(
                Brush.verticalGradient(0f to c.skyLow, 1f to c.skyLow.copy(alpha = 0f), startY = p.yh - 12f * sc, endY = p.yh + 95f * sc),
                topLeft = Offset(0f, p.yh - 12f * sc), size = Size(size.width, 107f * sc),
            )
            // auto przed tobą + znacznik odległości
            if (leadA > 0.01f) {
                val zr = EGO_Z + CAR_L + lead
                val mark = (leadCol ?: accent).copy(alpha = 0.75f * leadA)
                drawLine(
                    mark, Offset(p.px(-HALF_LANE, zr), p.py(zr)), Offset(p.px(HALF_LANE, zr), p.py(zr)), 3f * sc,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f * sc, 8f * sc)),
                )
                leadBmp?.let { b -> drawCar(b, p, zr + CAR_L / 2, leadA, leadCol) }
            }
            // twoje auto
            ego?.let { b -> drawCar(b, p, EGO_Z + CAR_L / 2, 1f, null, shift) }
        }
        // odległość i czas do auta przed tobą (pod nim)
        if (leadA > 0.01f) {
            val zr = EGO_Z + CAR_L + lead
            val pr = Proj(wPx, hPx, k, shift, carDy)
            val txt = "${lead.roundToInt()} m" + (hw?.let { " · " + String.format(PL, "%.1f s", it) } ?: "")
            Text(
                txt,
                fontSize = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = Condensed,
                color = if (leadCol != null) Color.White else CarColors.Text,
                modifier = Modifier
                    .layout { m, cs ->
                        val pl = m.measure(cs.copy(minWidth = 0, minHeight = 0))
                        layout(pl.width, pl.height) {
                            pl.place((pr.px(0f, zr) - pl.width / 2f).roundToInt(), (pr.py(zr) + 10f * hPx / CLU_H).roundToInt())
                        }
                    }
                    .graphicsLayer { alpha = leadA.coerceIn(0f, 1f) }
                    .clip(RoundedCornerShape(50))
                    .background(leadCol ?: CarColors.Panel.copy(alpha = 0.95f))
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
    }
}

/** Auto (obrazek 3D, 6 m szerokości, środek na ziemi) w odległości [z] od kamery. */
private fun DrawScope.drawCar(b: ImageBitmap, p: Proj, z: Float, alpha: Float, tint: Color?, x: Float = 0f) {
    val sz = (6f * p.f / z).roundToInt().coerceAtLeast(2)
    val cx = p.px(x, z)
    val cy = p.py(z)
    drawImage(
        b,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(b.width, b.height),
        dstOffset = IntOffset((cx - sz / 2f).roundToInt(), (cy - sz / 2f).roundToInt()),
        dstSize = IntSize(sz, sz),
        alpha = alpha.coerceIn(0f, 1f),
        colorFilter = tint?.let { ColorFilter.tint(it, BlendMode.Modulate) },
    )
}
