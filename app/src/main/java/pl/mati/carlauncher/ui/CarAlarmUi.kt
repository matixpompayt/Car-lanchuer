package pl.mati.carlauncher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.caros.core.CarAlarm
import pl.mati.caros.core.CarAlarm.Kind
import pl.mati.carlauncher.data.CarAlarms
import pl.mati.carlauncher.data.ObdManager
import pl.mati.carlauncher.data.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val RED_TOP = Color(0xFFF23B43)
private val RED_MID = Color(0xFFC40D18)
private val RED_LOW = Color(0xFF55000A)

/** Alarm auta nad całym CAR OS: czerwony ekran, po 10 s zwija się do paska u góry. */
@Composable
fun CarAlarmOverlay() {
    val full by CarAlarms.full.collectAsState()
    val active by CarAlarms.active.collectAsState()
    val mapFull by UiState.mapFull.collectAsState()
    val stretch by Prefs.clusterStretch.collectAsState()
    // licznik rozciąga obraz – alarm na nim w normalnych proporcjach
    val f = if (mapFull) stretch else 1f
    var last by remember { mutableStateOf<CarAlarms.Shown?>(null) }
    var strip by remember { mutableStateOf<List<CarAlarms.Shown>>(emptyList()) }
    full?.let { last = it }
    if (active.isNotEmpty()) strip = active

    Box(Modifier.fillMaxSize().squeezeX(f), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(full == null && active.isNotEmpty(), enter = fadeIn(tween(250, 150)) + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            AlarmStrip(strip)
        }
    }
    AnimatedVisibility(
        full != null,
        enter = fadeIn(tween(160)) + scaleIn(tween(260), initialScale = 1.05f),
        exit = fadeOut(tween(260)) + scaleOut(tween(320), targetScale = 0.2f, transformOrigin = TransformOrigin(0.5f, 0.02f)),
    ) {
        last?.let { AlarmFull(it, f) }
    }
}

/** Zwinięty alarm: czerwony pasek, dopóki wartość nie wróci do normy. */
@Composable
private fun AlarmStrip(list: List<CarAlarms.Shown>) {
    val a = list.firstOrNull() ?: return
    val shape = RoundedCornerShape(26.dp)
    val pulse = rememberInfiniteTransition(label = "strip").animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
    Row(
        Modifier.padding(top = 5.dp).height(52.dp).clip(shape)
            .drawBehind { drawRect(RED_MID); drawRect(RED_TOP.copy(alpha = pulse.value * 0.8f)) }
            .border(1.dp, Color.White.copy(alpha = 0.35f), shape)
            .clickable { CarAlarms.expand(a.kind) }
            .padding(start = 16.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AlarmSymbol(a.kind, Modifier.size(34.dp))
        Text(a.kind.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
        Text(CarAlarms.format(a.kind, a.value), fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = Condensed, color = Color.White, maxLines = 1)
        list.drop(1).forEach { o -> AlarmSymbol(o.kind, Modifier.size(30.dp)) }
    }
}

/** Cały ekran na czerwono: co się dzieje, ile teraz jest i co zrobić. */
@Composable
fun AlarmFull(a: CarAlarms.Shown, squeeze: Float = 1f) {
    BackHandler { CarAlarms.collapse() }
    val t = rememberInfiniteTransition(label = "alarm")
    val pulse = t.animateFloat(0f, 1f, infiniteRepeatable(tween(720), RepeatMode.Reverse), label = "pulse")
    val wave = t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "wave")
    Box(
        Modifier.fillMaxSize()
            // wartości animacji czytane dopiero przy rysowaniu – bez przeliczania ekranu w każdej klatce
            .drawBehind {
                val c = Offset(size.width * 0.27f, size.height * 0.46f)
                drawRect(Brush.radialGradient(listOf(RED_TOP, RED_MID, RED_LOW), c, size.width * 0.85f))
                val e = size.height * 0.3f
                val dark = Color.Black.copy(alpha = 0.18f + 0.3f * pulse.value)
                drawRect(Brush.verticalGradient(listOf(dark, Color.Transparent), 0f, e), size = Size(size.width, e))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, dark), size.height - e, size.height), Offset(0f, size.height - e), Size(size.width, e))
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { CarAlarms.collapse() },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().squeezeX(squeeze)) {
            // projekt na 1280×720, na innych ekranach w tej samej proporcji
            val k = min(maxWidth.value / 1280f, maxHeight.value / 720f).coerceIn(0.45f, 1.6f)
            Row(
                Modifier.fillMaxSize().padding(horizontal = (72 * k).dp, vertical = (44 * k).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((64 * k).dp),
            ) {
                Box(
                    Modifier.size((380 * k).dp).drawBehind {
                        val r = size.minDimension / 2
                        for (i in 0..2) {
                            val p = (wave.value + i / 3f) % 1f
                            drawCircle(Color.White.copy(alpha = 0.32f * (1f - p)), r * (0.72f + 0.5f * p), style = Stroke(3.dp.toPx()))
                        }
                        drawCircle(Color.Black.copy(alpha = 0.22f), r * 0.74f)
                        drawCircle(Color.White.copy(alpha = 0.55f + 0.45f * pulse.value), r * 0.74f, style = Stroke(6.dp.toPx() * k))
                    },
                    contentAlignment = Alignment.Center,
                ) { AlarmSymbol(a.kind, Modifier.size((186 * k).dp), wave) }

                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((14 * k).dp)) {
                    Text(
                        if (a.demo) "PRÓBNY ALARM" else "ALARM", fontSize = (20 * k).sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = (3 * k).sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.28f)).padding(horizontal = (18 * k).dp, vertical = (6 * k).dp),
                    )
                    Text(a.kind.title, fontSize = (58 * k).sp, lineHeight = (62 * k).sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((28 * k).dp)) {
                        Text(CarAlarms.format(a.kind, a.value), fontSize = (92 * k).sp, lineHeight = (94 * k).sp, fontWeight = FontWeight.Bold, fontFamily = Condensed, color = Color.White, maxLines = 1)
                        AlarmGauge(a, k, Modifier.weight(1f))
                    }
                    Text(a.kind.hint, fontSize = (25 * k).sp, lineHeight = (33 * k).sp, color = Color.White.copy(alpha = 0.95f))
                    CloseButton(k, Modifier.padding(top = (10 * k).dp))
                }
            }
        }
    }
}

/** „Rozumiem” z odliczaniem – po 10 s alarm sam zwija się do paska. */
@Composable
private fun CloseButton(k: Float, modifier: Modifier) {
    val until by CarAlarms.fullUntil.collectAsState()
    val left = remember { Animatable(1f) }
    LaunchedEffect(until) {
        val ms = (until - System.currentTimeMillis()).coerceIn(0, CarAlarms.FULL_MS)
        left.snapTo(ms.toFloat() / CarAlarms.FULL_MS)
        left.animateTo(0f, tween(ms.toInt(), easing = LinearEasing))
    }
    Row(
        modifier.height((74 * k).dp).clip(RoundedCornerShape(50)).background(Color.White).clickable { CarAlarms.collapse() }.padding(start = (20 * k).dp, end = (38 * k).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((16 * k).dp),
    ) {
        Canvas(Modifier.size((40 * k).dp)) {
            val w = 5.dp.toPx() * k
            val s = Size(size.width - w, size.height - w)
            drawArc(RED_MID.copy(alpha = 0.18f), 0f, 360f, false, Offset(w / 2, w / 2), s, style = Stroke(w))
            drawArc(RED_MID, -90f, 360f * left.value, false, Offset(w / 2, w / 2), s, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text("Rozumiem", fontSize = (28 * k).sp, fontWeight = FontWeight.Bold, color = RED_MID)
    }
}

/** Skala: jasne pole = norma, kreska = granica, kropka = teraz. */
@Composable
private fun AlarmGauge(a: CarAlarms.Shown, k: Float, modifier: Modifier) {
    val learned by CarAlarms.learned.collectAsState()
    // zakres skali i pole normy
    val top = maxOf(learned.boost, 1f)
    val (range, norm) = when (a.kind) {
        Kind.HEAT -> (60f to 130f) to (80f to 105f)
        Kind.OIL -> (60f to 160f) to (80f to 120f)
        Kind.CHARGE, Kind.OVERCHARGE -> (11f to 16.5f) to (13.2f to 14.8f)
        Kind.BOOST -> (0f to top * 1.1f) to (top * 0.6f to top)
    }
    val note = when (a.kind) {
        Kind.BOOST -> if (learned.boost > 0f) "Zwykle do ${CarAlarms.format(a.kind, learned.boost)}" else "Zwykle ponad ${CarAlarms.format(a.kind, 0.5f)}"
        else -> "Norma ${CarAlarms.format(a.kind, norm.first).substringBefore(' ')}–${CarAlarms.format(a.kind, norm.second)}"
    }
    fun pos(v: Float) = ((v - range.first) / (range.second - range.first)).coerceIn(0.02f, 0.98f)
    val at = remember(a.kind) { Animatable(pos(a.value)) }
    LaunchedEffect(a.value) { at.animateTo(pos(a.value), tween(500)) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy((8 * k).dp)) {
        Canvas(Modifier.fillMaxWidth().height((44 * k).dp)) {
            val h = 14.dp.toPx() * k
            val y = size.height / 2
            val r = CornerRadius(h / 2)
            drawRoundRect(Color.Black.copy(alpha = 0.32f), Offset(0f, y - h / 2), Size(size.width, h), r)
            val x0 = pos(norm.first) * size.width
            drawRoundRect(Color.White.copy(alpha = 0.55f), Offset(x0, y - h / 2), Size(pos(norm.second) * size.width - x0, h), r)
            val lx = pos(a.limit) * size.width
            drawLine(Color.White, Offset(lx, y - h * 1.1f), Offset(lx, y + h * 1.1f), 3.dp.toPx() * k, StrokeCap.Round)
            val x = at.value * size.width
            drawCircle(Color.White, 17.dp.toPx() * k, Offset(x, y))
            drawCircle(RED_MID, 11.dp.toPx() * k, Offset(x, y))
        }
        Text(note, fontSize = (19 * k).sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
    }
}

/** Symbol jak kontrolka w zegarach: temperatura płynu, oliwiarka, akumulator, turbo. */
@Composable
fun AlarmSymbol(kind: Kind, modifier: Modifier = Modifier, spin: State<Float>? = null, color: Color = Color.White) {
    Canvas(modifier) {
        val u = size.minDimension / 100f
        when (kind) {
            Kind.HEAT -> heat(u, color)
            Kind.OIL -> oilCan(u, color)
            Kind.CHARGE -> battery(u, color, false)
            Kind.OVERCHARGE -> battery(u, color, true)
            Kind.BOOST -> turbo(u, color, spin?.value ?: 0f)
        }
    }
}

private fun DrawScope.line(u: Float, c: Color, w: Float, x0: Float, y0: Float, x1: Float, y1: Float) =
    drawLine(c, Offset(x0 * u, y0 * u), Offset(x1 * u, y1 * u), w * u, StrokeCap.Round)

private fun DrawScope.waves(u: Float, c: Color, y: Float, x0: Float, x1: Float) {
    val n = ((x1 - x0) / 14f).toInt().coerceAtLeast(1)
    val step = (x1 - x0) / n
    val p = Path().apply {
        moveTo(x0 * u, y * u)
        for (i in 0 until n) {
            val s = x0 + i * step
            val d = if (i % 2 == 0) -7f else 7f
            quadraticBezierTo((s + step / 2) * u, (y + d) * u, (s + step) * u, y * u)
        }
    }
    drawPath(p, c, style = Stroke(6.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.heat(u: Float, c: Color) {
    line(u, c, 11f, 50f, 12f, 50f, 56f)
    drawCircle(c, 13f * u, Offset(50 * u, 62 * u))
    for (y in listOf(16f, 30f, 44f)) line(u, c, 6.5f, 60f, y, 76f, y)
    waves(u, c, 66f, 4f, 32f)
    waves(u, c, 66f, 68f, 96f)
    waves(u, c, 88f, 8f, 92f)
}

private fun DrawScope.oilCan(u: Float, c: Color) {
    val st = Stroke(6.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    // korpus z dzióbkiem
    drawPath(Path().apply {
        moveTo(24 * u, 40 * u); lineTo(58 * u, 40 * u); lineTo(66 * u, 47 * u); lineTo(88 * u, 34 * u)
        lineTo(66 * u, 66 * u); lineTo(24 * u, 66 * u); close()
    }, c, style = st)
    // korek i ucho
    line(u, c, 6.5f, 41f, 30f, 41f, 39f)
    line(u, c, 6.5f, 33f, 29f, 49f, 29f)
    drawPath(Path().apply { moveTo(23 * u, 43 * u); lineTo(8 * u, 36 * u); lineTo(8 * u, 50 * u); lineTo(23 * u, 58 * u) }, c, style = st)
    // kropla
    drawPath(Path().apply {
        moveTo(91 * u, 45 * u)
        cubicTo(97 * u, 54 * u, 98 * u, 62 * u, 91 * u, 62 * u)
        cubicTo(84 * u, 62 * u, 85 * u, 54 * u, 91 * u, 45 * u)
        close()
    }, c)
    waves(u, c, 86f, 15f, 85f)
}

private fun DrawScope.battery(u: Float, c: Color, bolt: Boolean) {
    drawRoundRect(c, Offset(9 * u, 30 * u), Size(82 * u, 52 * u), CornerRadius(7 * u), style = Stroke(7 * u))
    drawRoundRect(c, Offset(19 * u, 16 * u), Size(19 * u, 13 * u), CornerRadius(3 * u))
    drawRoundRect(c, Offset(62 * u, 16 * u), Size(19 * u, 13 * u), CornerRadius(3 * u))
    line(u, c, 7f, 21f, 56f, 35f, 56f)
    line(u, c, 7f, 65f, 56f, 79f, 56f)
    line(u, c, 7f, 72f, 49f, 72f, 63f)
    if (bolt) drawPath(Path().apply {
        moveTo(54 * u, 37 * u); lineTo(41 * u, 58 * u); lineTo(49 * u, 58 * u); lineTo(46 * u, 76 * u)
        lineTo(60 * u, 53 * u); lineTo(51 * u, 53 * u); close()
    }, c)
}

private fun DrawScope.turbo(u: Float, c: Color, spin: Float) {
    val st = Stroke(7 * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val o = Offset(44 * u, 56 * u)
    // ślimak: obudowa z wylotem w prawo
    drawPath(Path().apply {
        moveTo(44 * u, 20 * u)
        lineTo(93 * u, 20 * u); lineTo(93 * u, 44 * u); lineTo(78 * u, 44 * u)
        arcTo(androidx.compose.ui.geometry.Rect(8 * u, 20 * u, 80 * u, 92 * u), -19f, 289f, false)
    }, c, style = st)
    drawCircle(c, 6.5f * u, o)
    rotate(spin * 360f, o) {
        for (i in 0 until 7) {
            val a = Math.toRadians(i * 360.0 / 7)
            val b = a + 0.55
            val m = a + 0.12
            drawPath(Path().apply {
                moveTo(o.x + (9 * cos(a)).toFloat() * u, o.y + (9 * sin(a)).toFloat() * u)
                quadraticBezierTo(o.x + (18 * cos(m)).toFloat() * u, o.y + (18 * sin(m)).toFloat() * u, o.x + (25 * cos(b)).toFloat() * u, o.y + (25 * sin(b)).toFloat() * u)
            }, c, style = Stroke(5 * u, cap = StrokeCap.Round))
        }
    }
}

/** Obrazek na karcie „Co nowego”: mały czerwony ekran alarmu. */
@Composable
fun AlarmArt() {
    val pulse = rememberInfiniteTransition(label = "art").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
    Row(
        Modifier.size(430.dp, 220.dp).clip(RoundedCornerShape(26.dp))
            .drawBehind { drawRect(Brush.radialGradient(listOf(RED_TOP, RED_MID, RED_LOW), Offset(size.width * 0.25f, size.height * 0.5f), size.width * 0.8f)) }
            .padding(horizontal = 30.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        Box(
            Modifier.size(120.dp).drawBehind { drawCircle(Color.Black.copy(alpha = 0.22f)); drawCircle(Color.White.copy(alpha = pulse.value), style = Stroke(4.dp.toPx())) },
            contentAlignment = Alignment.Center,
        ) { AlarmSymbol(Kind.HEAT, Modifier.size(66.dp)) }
        Column {
            Text(Kind.HEAT.title, fontSize = 25.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(CarAlarms.format(Kind.HEAT, 118f), fontSize = 50.sp, fontWeight = FontWeight.Bold, fontFamily = Condensed, color = Color.White)
        }
    }
}

// =====================================================================
// Ustawienia → Alarmy auta
// =====================================================================

private fun describe(k: Kind, l: CarAlarm.Learned, coolant: Int, oil: Int): String = when (k) {
    Kind.HEAT -> "Płyn chłodniczy ma $coolant °C albo więcej"
    Kind.OIL -> "Olej ma $oil °C albo więcej (gdy auto podaje temperaturę oleju)"
    Kind.CHARGE -> "Silnik pracuje, a napięcie spada poniżej ${CarAlarms.format(k, CarAlarm.chargeLimit(l).first)}"
    Kind.OVERCHARGE -> "Napięcie powyżej ${CarAlarms.format(k, CarAlarm.overLimit(l))}, zwykle zepsuty regulator"
    Kind.BOOST -> if (CarAlarm.hasTurbo(l)) "Gaz do końca, a turbo nie dmucha. Twoje auto zwykle robi do ${CarAlarms.format(k, l.boost)}"
        else "Gaz do końca, a turbo nie dmucha. Włączy się, gdy CAR OS raz zobaczy, że turbo działa"
}

fun LazyListScope.alarmItems() {
    item {
        val on by Prefs.alarmsOn.collectAsState()
        val st by ObdManager.status.collectAsState()
        SettingRow(
            "Alarmy na cały ekran",
            if (st == ObdManager.Status.CONNECTED) "Adapter OBD2 połączony, CAR OS pilnuje silnika" else "Potrzebny połączony adapter OBD2",
            onClick = { Prefs.setAlarmsOn(!on) },
        ) { CarSwitch(on) }
    }
    item {
        val v by Prefs.alarmVoice.collectAsState()
        SettingRow("Sygnał i głos alarmu", "Dźwięk i np. „Silnik się przegrzewa”, muzyka na chwilę cichnie", onClick = { Prefs.setAlarmVoice(!v) }) { CarSwitch(v) }
    }
    item { SectionLabel("O czym ostrzegać") }
    items(Kind.entries) { k ->
        val off by Prefs.alarmsOff.collectAsState()
        val l by CarAlarms.learned.collectAsState()
        val c by Prefs.alarmCoolant.collectAsState()
        val o by Prefs.alarmOil.collectAsState()
        SettingRow(k.title, describe(k, l, c, o), onClick = { Prefs.setAlarmKind(k.id, k.id in off) }) { CarSwitch(k.id !in off) }
    }
    item { SectionLabel("Granice temperatur") }
    item {
        val c by Prefs.alarmCoolant.collectAsState()
        SettingRow("Płyn chłodniczy", "W większości aut 115 °C, w starszych dieslach możesz dać 110 °C") {
            RoundIconButton(Icons.Rounded.Remove, "Mniej", 44.dp, { Prefs.setAlarmCoolant(c - 5) })
            Text("$c °C", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            RoundIconButton(Icons.Rounded.Add, "Więcej", 44.dp, { Prefs.setAlarmCoolant(c + 5) })
        }
    }
    item {
        val o by Prefs.alarmOil.collectAsState()
        SettingRow("Olej", "Po szybkiej jeździe 110–125 °C jest normalne") {
            RoundIconButton(Icons.Rounded.Remove, "Mniej", 44.dp, { Prefs.setAlarmOil(o - 5) })
            Text("$o °C", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            RoundIconButton(Icons.Rounded.Add, "Więcej", 44.dp, { Prefs.setAlarmOil(o + 5) })
        }
    }
    item { SectionLabel("Próbny alarm") }
    item {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Kind.entries.forEach { k ->
                val shape = RoundedCornerShape(CarColors.theme.radius(20.dp))
                Column(
                    Modifier.weight(1f).clip(shape).carSurface(shape, CarColors.Card).clickable { CarAlarms.preview(k) }.padding(vertical = 14.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AlarmSymbol(k, Modifier.size(42.dp), color = CarColors.Red)
                    Text(short(k), fontSize = 15.sp, color = CarColors.Text2, maxLines = 1)
                }
            }
        }
    }
    item { SectionLabel("Historia alarmów") }
    item {
        val h by CarAlarms.history.collectAsState()
        if (h.isEmpty()) SettingRow("Żadnych alarmów", "Tu zapisze się data, wartości i przebieg, żeby pokazać je w warsztacie")
        else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            h.forEach { AlarmHistoryRow(it) }
            var sure by remember { mutableStateOf(false) }
            SecondaryButton(if (sure) "Na pewno wyczyścić?" else "Wyczyść historię", { if (sure) { CarAlarms.clearHistory(); sure = false } else sure = true }, height = 52.dp)
        }
    }
}

private fun short(k: Kind) = when (k) {
    Kind.HEAT -> "Silnik"
    Kind.OIL -> "Olej"
    Kind.CHARGE -> "Ładowanie"
    Kind.OVERCHARGE -> "Napięcie"
    Kind.BOOST -> "Turbo"
}

@Composable
private fun AlarmHistoryRow(e: CarAlarms.Entry) {
    val shape = RoundedCornerShape(CarColors.theme.radius(20.dp))
    Row(
        Modifier.fillMaxWidth().clip(shape).carSurface(shape, CarColors.Card).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(CarColors.Red.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            AlarmSymbol(e.kind, Modifier.size(32.dp), color = CarColors.Red)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(e.kind.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text)
            Text(SimpleDateFormat("d.MM.yyyy HH:mm", Locale.ROOT).format(Date(e.time)) + (e.odo?.let { " · $it km" } ?: ""), fontSize = 16.sp, color = CarColors.Text2)
            val parts = listOfNotNull(
                e.speed?.let { "$it km/h" }, e.rpm?.let { "$it obr/min" }, e.coolant?.takeIf { e.kind != Kind.HEAT }?.let { "$it °C" },
                e.voltage?.takeIf { e.kind != Kind.CHARGE && e.kind != Kind.OVERCHARGE }?.let { CarAlarms.format(Kind.CHARGE, it) },
                e.boost?.takeIf { e.kind != Kind.BOOST }?.let { CarAlarms.format(Kind.BOOST, it) },
            )
            if (parts.isNotEmpty()) Text(parts.joinToString(" · "), fontSize = 16.sp, color = CarColors.Muted)
        }
        Text(CarAlarms.format(e.kind, e.worst), fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = Condensed, color = CarColors.Red)
    }
}
