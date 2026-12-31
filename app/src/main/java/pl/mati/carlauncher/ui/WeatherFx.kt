package pl.mati.carlauncher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// ---------------------------------------------------------------------
// Zależności od aplikacji (w CAR OS Connect podmienione na telefonowe)
// ---------------------------------------------------------------------

@Composable
private fun fxEnabled(): Boolean = pl.mati.carlauncher.data.Prefs.weatherFx.collectAsState().value

@Composable
private fun fxCode(): Int? = pl.mati.carlauncher.data.WeatherRepository.code.collectAsState().value

@Composable
private fun fxDay(): Boolean = pl.mati.carlauncher.data.WeatherRepository.isDay.collectAsState().value

private fun fxSpeed(): Int = (pl.mati.carlauncher.data.Vehicle.data.value.speed ?: 0).coerceIn(0, 200)

@Composable
private fun fxLight(): Boolean = CarColors.isLight

// =====================================================================
// Pogoda na ekranie: śnieg, deszcz (krople na szybie), burza, mgła, słońce, gwiazdy
// =====================================================================

object Sky {
    enum class Fx { NONE, SNOW, RAIN, STORM, FOG, SUN, STARS }

    /** [power] 0–1 – jak mocno (mżawka / ulewa, lekki / gęsty śnieg). */
    data class Now(val fx: Fx = Fx.NONE, val power: Float = 0f)

    /** Podgląd z ustawień (30 s). */
    val preview = MutableStateFlow<Now?>(null)
    internal val previewAt = MutableStateFlow(0L)

    fun showPreview(fx: Fx) {
        preview.value = Now(fx, if (fx == Fx.RAIN) 0.75f else 1f)
        previewAt.value = System.currentTimeMillis()
    }

    /** Kod pogody WMO (Open-Meteo) → efekt. */
    fun fromCode(code: Int?, day: Boolean): Now = when (code) {
        0 -> if (day) Now(Fx.SUN, 1f) else Now(Fx.STARS, 1f)
        1 -> if (day) Now(Fx.SUN, 0.75f) else Now(Fx.STARS, 0.75f)
        2 -> if (day) Now(Fx.SUN, 0.45f) else Now(Fx.STARS, 0.4f)
        45 -> Now(Fx.FOG, 0.8f)
        48 -> Now(Fx.FOG, 1f)
        51, 56 -> Now(Fx.RAIN, 0.25f)
        53 -> Now(Fx.RAIN, 0.35f)
        55, 57 -> Now(Fx.RAIN, 0.5f)
        61, 66 -> Now(Fx.RAIN, 0.45f)
        63, 80 -> Now(Fx.RAIN, 0.7f)
        81 -> Now(Fx.RAIN, 0.8f)
        65, 67, 82 -> Now(Fx.RAIN, 1f)
        71, 77 -> Now(Fx.SNOW, 0.4f)
        73, 85 -> Now(Fx.SNOW, 0.7f)
        75, 86 -> Now(Fx.SNOW, 1f)
        95 -> Now(Fx.STORM, 0.85f)
        96, 99 -> Now(Fx.STORM, 1f)
        else -> Now()
    }

    fun label(n: Now): String = when (n.fx) {
        Fx.NONE -> "pochmurno, bez efektu"
        Fx.SNOW -> "śnieg"
        Fx.RAIN -> if (n.power < 0.4f) "mżawka" else if (n.power < 0.9f) "deszcz" else "ulewa"
        Fx.STORM -> "burza"
        Fx.FOG -> "mgła"
        Fx.SUN -> "słońce"
        Fx.STARS -> "pogodna noc"
    }
}

/** Aktualny efekt: podgląd z ustawień, a poza nim pogoda (gdy efekty włączone). */
@Composable
fun skyNow(): Sky.Now {
    val pv by Sky.preview.collectAsState()
    val on = fxEnabled()
    val code = fxCode()
    val day = fxDay()
    return pv ?: if (on) Sky.fromCode(code, day) else Sky.Now()
}

/** Dotyk na szybie (krople) – zbierany przez frostWipe() na głównym kontenerze. */
object Glass {
    @Volatile internal var on = false
    internal val touches = ArrayList<Offset>()
    internal fun touch(p: Offset) {
        if (!on) return
        if (touches.size < 64) touches += p
    }
}

@Composable
fun WeatherFxOverlay() {
    val now = skyNow()
    val previewAt by Sky.previewAt.collectAsState()
    LaunchedEffect(previewAt) {
        if (previewAt == 0L) return@LaunchedEffect
        delay(30_000)
        Sky.preview.value = null
    }
    val rain = now.fx == Sky.Fx.RAIN || now.fx == Sky.Fx.STORM
    SideEffect { Glass.on = rain }
    AnimatedVisibility(now.fx == Sky.Fx.SUN, enter = fadeIn(tween(3000)), exit = fadeOut(tween(3000))) { SunLayer(now.power) }
    AnimatedVisibility(now.fx == Sky.Fx.STARS && !fxLight(), enter = fadeIn(tween(3000)), exit = fadeOut(tween(3000))) { StarsLayer(now.power) }
    AnimatedVisibility(now.fx == Sky.Fx.FOG, enter = fadeIn(tween(4000)), exit = fadeOut(tween(4000))) { FogLayer(now.power) }
    AnimatedVisibility(rain, enter = fadeIn(tween(1500)), exit = fadeOut(tween(4000))) { RainLayer(if (now.fx == Sky.Fx.STORM) 1f else now.power, now.fx == Sky.Fx.STORM) }
}

// ---------------------------------------------------------------------
// Deszcz: krople na szybie
// ---------------------------------------------------------------------

private class Drop(var x: Float, var y: Float, var r: Float) {
    var vx = 0f
    var vy = 0f
    var sliding = false
    var moved = 0f
    val phase = Random.nextFloat() * 6.3f
}

/**
 * Krople osiadają na ekranie, większe spływają (zbierają po drodze mniejsze i zostawiają ślad).
 * W czasie jazdy pęd powietrza spycha je do góry i na boki – jak na przedniej szybie. Ścieranie palcem.
 * Przy burzy: błyskawice.
 */
@Composable
private fun RainLayer(power: Float, storm: Boolean) {
    val dp = LocalDensity.current.density
    val light = fxLight()
    val pw by rememberUpdatedState(power)
    val drops = remember { ArrayList<Drop>() }
    val frame = remember { mutableLongStateOf(0L) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    // błyskawica: kiedy, kształt
    var flashAt by remember { mutableLongStateOf(0L) }
    var bolt by remember { mutableStateOf<List<List<Offset>>>(emptyList()) }

    LaunchedEffect(area) {
        if (area == IntSize.Zero) return@LaunchedEffect
        val w = area.width.toFloat()
        val h = area.height.toFloat()
        val rnd = Random(System.nanoTime())
        var last = System.nanoTime()
        var spawnAcc = 0f
        var nextBolt = 3f + rnd.nextFloat() * 5f
        // od razu trochę kropel
        repeat((30 * pw).toInt()) { drops += Drop(rnd.nextFloat() * w, rnd.nextFloat() * h, dp * (1.2f + rnd.nextFloat().pow(3) * 4.5f)) }
        while (true) {
            val nowN = System.nanoTime()
            val dt = ((nowN - last) / 1e9f).coerceIn(0f, 0.1f)
            last = nowN
            val kmh = fxSpeed()
            val p = pw
            val max = (50 + 120 * p).toInt()
            spawnAcc += dt * p * 26f * (1f + kmh / 50f)
            while (spawnAcc >= 1f) {
                spawnAcc -= 1f
                if (drops.size < max) drops += Drop(rnd.nextFloat() * w, rnd.nextFloat() * h, dp * (1.1f + rnd.nextFloat().pow(3) * 5f))
            }
            // starte palcem
            if (Glass.touches.isNotEmpty()) {
                val wipe = 28f * dp
                for (t in Glass.touches) drops.removeAll { hypot(it.x - t.x, it.y - t.y) < wipe + it.r }
                Glass.touches.clear()
            }
            val air = if (kmh > 15) (kmh - 15) / 100f else 0f
            val trail = ArrayList<Drop>()
            for (d in drops) {
                if (air > 0f) {
                    // pęd powietrza: do góry i na boki, większe szybciej
                    val k = air * (0.5f + d.r / (5f * dp))
                    d.vx = (d.x - w / 2) / w * 260f * dp * k
                    d.vy = -150f * dp * k
                    d.sliding = false
                } else {
                    if (!d.sliding && d.r > 4.2f * dp && rnd.nextFloat() < dt * 0.5f) d.sliding = true
                    if (d.sliding) {
                        // spływa skokami: przyspiesza i przystaje
                        val target = if (sin(d.phase + nowN / 3e8f) > -0.3f) 70f * dp * (d.r / (6f * dp)) else 4f * dp
                        d.vy += (target - d.vy) * (dt * 4f).coerceAtMost(1f)
                        d.vx = sin(d.phase * 3f + d.y / (14f * dp)) * 6f * dp
                    } else {
                        d.vx *= 0.8f; d.vy *= 0.8f
                    }
                }
                val step = hypot(d.vx, d.vy) * dt
                d.x += d.vx * dt
                d.y += d.vy * dt
                if (d.sliding) {
                    d.moved += step
                    if (d.moved > 11f * dp) {
                        d.moved = 0f
                        trail += Drop(d.x + (rnd.nextFloat() - 0.5f) * 2f * dp, d.y - d.r * 1.1f, d.r * (0.25f + rnd.nextFloat() * 0.15f))
                        d.r *= 0.975f
                    }
                    if (d.r < 3f * dp) d.sliding = false
                }
            }
            // spływająca kropla zbiera mniejsze po drodze
            val dead = HashSet<Drop>()
            for (d in drops) {
                if (!d.sliding || d in dead) continue
                for (o in drops) {
                    if (o === d || o in dead) continue
                    if (hypot(o.x - d.x, o.y - d.y) < (d.r + o.r) * 0.85f) {
                        d.r = sqrt(d.r * d.r + o.r * o.r).coerceAtMost(9f * dp)
                        dead += o
                    }
                }
            }
            if (dead.isNotEmpty()) drops.removeAll(dead)
            drops.removeAll { it.y > h + 20f * dp || it.y < -20f * dp || it.x < -20f * dp || it.x > w + 20f * dp }
            if (drops.size + trail.size < max + 40) drops += trail
            // burza
            if (storm) {
                nextBolt -= dt
                if (nextBolt <= 0f) {
                    nextBolt = 5f + rnd.nextFloat() * 11f
                    flashAt = System.currentTimeMillis()
                    bolt = makeBolt(rnd, w, h)
                }
            }
            frame.longValue = nowN
            delay(33)
        }
    }

    Canvas(Modifier.fillMaxSize().onSizeChanged { area = it }) {
        @Suppress("UNUSED_VARIABLE") val f = frame.longValue
        // błyskawica
        if (storm && flashAt > 0) {
            val age = (System.currentTimeMillis() - flashAt) / 1000f
            // dwa błyski: główny i krótki powtórny
            val a = when {
                age < 0.08f -> 0.55f
                age < 0.16f -> 0.1f
                age < 0.24f -> 0.38f
                else -> 0.38f * (1f - (age - 0.24f) / 0.5f)
            }.coerceIn(0f, 1f)
            if (a > 0.01f) {
                drawRect(Color(0xFFE8EEFF).copy(alpha = a * 0.6f))
                if (age < 0.45f) for ((i, line) in bolt.withIndex()) {
                    val path = Path().apply { moveTo(line[0].x, line[0].y); for (k in 1 until line.size) lineTo(line[k].x, line[k].y) }
                    val main = i == 0
                    drawPath(path, Color(0xFFB9C8FF).copy(alpha = a * 0.6f), style = Stroke((if (main) 9f else 5f) * dp, cap = StrokeCap.Round))
                    drawPath(path, Color.White.copy(alpha = (a * 2f).coerceAtMost(1f)), style = Stroke((if (main) 2.6f else 1.4f) * dp, cap = StrokeCap.Round))
                }
            }
        }
        // krople jak soczewki: cień, jaśniejsza krawędź, odblask
        val shadow = if (light) Color.Black.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.22f)
        for (d in drops) {
            val c = Offset(d.x, d.y)
            val r = d.r
            if (d.sliding) drawLine(Color.White.copy(alpha = 0.10f), Offset(d.x, d.y - r * 1.4f), c, r * 1.5f, StrokeCap.Round)
            drawCircle(shadow, r, Offset(d.x, d.y + r * 0.28f))
            drawCircle(Color(0xFFD8E6F5).copy(alpha = if (light) 0.35f else 0.16f), r, c)
            drawCircle(Color.White.copy(alpha = 0.32f), r, c, style = Stroke(0.9f * dp))
            drawCircle(Color.White.copy(alpha = 0.8f), r * 0.26f, Offset(d.x - r * 0.36f, d.y - r * 0.38f))
        }
    }
}

/** Błyskawica: zygzak od góry ekranu z 1–2 odgałęzieniami. */
private fun makeBolt(rnd: Random, w: Float, h: Float): List<List<Offset>> {
    val out = ArrayList<List<Offset>>()
    var x = w * (0.15f + rnd.nextFloat() * 0.7f)
    var y = 0f
    val end = h * (0.35f + rnd.nextFloat() * 0.25f)
    val main = arrayListOf(Offset(x, y))
    while (y < end) {
        y += h * (0.03f + rnd.nextFloat() * 0.04f)
        x += (rnd.nextFloat() - 0.5f) * w * 0.05f
        main += Offset(x, y)
    }
    out += main
    repeat(1 + rnd.nextInt(2)) {
        val from = main[2 + rnd.nextInt((main.size - 3).coerceAtLeast(1))]
        val dir = if (rnd.nextBoolean()) 1 else -1
        var bx = from.x
        var by = from.y
        val br = arrayListOf(from)
        repeat(3 + rnd.nextInt(3)) {
            by += h * (0.02f + rnd.nextFloat() * 0.03f)
            bx += dir * w * (0.01f + rnd.nextFloat() * 0.03f)
            br += Offset(bx, by)
        }
        out += br
    }
    return out
}

// ---------------------------------------------------------------------
// Mgła
// ---------------------------------------------------------------------

@Composable
private fun FogLayer(power: Float) {
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { frame.longValue = System.nanoTime(); delay(66) } }
    val light = fxLight()
    val fog = if (light) Color(0xFFB8C2CC) else Color(0xFFD9E0E8)
    Canvas(Modifier.fillMaxSize()) {
        val t = frame.longValue / 1e9f
        val w = size.width
        val h = size.height
        // gęstsza przy dole, jak nad drogą
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, fog.copy(alpha = 0.16f * power), fog.copy(alpha = 0.38f * power)), startY = h * 0.25f, endY = h))
        drawRect(Brush.verticalGradient(listOf(fog.copy(alpha = 0.14f * power), Color.Transparent), startY = 0f, endY = h * 0.3f))
        // powoli płynące kłęby
        for (i in 0 until 6) {
            val speed = 10f + i * 4f
            val r = h * (0.45f + (i % 3) * 0.15f)
            val span = w + 2 * r
            val x = ((i * 0.37f * span + t * speed) % span) - r
            val y = h * (0.55f + (i % 3) * 0.15f) + sin(t * 0.2f + i) * h * 0.03f
            drawCircle(Brush.radialGradient(listOf(fog.copy(alpha = 0.2f * power), Color.Transparent), Offset(x, y), r), r, Offset(x, y))
        }
    }
}

// ---------------------------------------------------------------------
// Słońce: poświata, promienie, odblask obiektywu
// ---------------------------------------------------------------------

private val FLARE = listOf(
    Triple(0.45f, 26f, Color(0xFFFFE08A)), Triple(0.7f, 12f, Color(0xFF9EE6FF)), Triple(1.0f, 40f, Color(0xFFB5FF9E)),
    Triple(1.25f, 18f, Color(0xFFFFC2E2)), Triple(1.6f, 56f, Color(0xFF8FD3FF)), Triple(1.85f, 10f, Color(0xFFFFE08A)),
)

@Composable
private fun SunLayer(power: Float) {
    val dp = LocalDensity.current.density
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { frame.longValue = System.nanoTime(); delay(50) } }
    Canvas(Modifier.fillMaxSize()) {
        val t = frame.longValue / 1e9f
        val w = size.width
        val h = size.height
        val s = Offset(w * 0.88f, h * 0.07f)
        val pulse = 0.9f + 0.1f * sin(t * 0.8f)
        val p = power * pulse
        val glowR = h * 0.6f
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFFFFF4D6).copy(alpha = 0.5f * p), Color(0xFFFFC76B).copy(alpha = 0.16f * p), Color.Transparent),
                s, glowR,
            ),
            glowR, s,
        )
        // promienie – powoli się obracają
        val rays = 14
        val base = t * 0.035f
        for (i in 0 until rays) {
            val a = base + i * (2 * PI.toFloat() / rays)
            val len = h * (0.55f + 0.25f * sin(t * 0.5f + i * 1.7f))
            val half = 0.035f + 0.02f * ((i * 7) % 3) / 2f
            val tip1 = Offset(s.x + cos(a - half) * len, s.y + sin(a - half) * len)
            val tip2 = Offset(s.x + cos(a + half) * len, s.y + sin(a + half) * len)
            val path = Path().apply { moveTo(s.x, s.y); lineTo(tip1.x, tip1.y); lineTo(tip2.x, tip2.y); close() }
            drawPath(path, Brush.radialGradient(listOf(Color(0xFFFFF1C4).copy(alpha = 0.13f * p), Color.Transparent), s, len))
        }
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f * p), Color(0xFFFFE9A8).copy(alpha = 0.3f * p), Color.Transparent), s, 34f * dp), 34f * dp, s)
        // odblask obiektywu na linii słońce → środek ekranu
        val c = Offset(w / 2, h / 2)
        for ((k, r, col) in FLARE) {
            val q = Offset(s.x + (c.x - s.x) * k, s.y + (c.y - s.y) * k)
            drawCircle(col.copy(alpha = 0.09f * p), r * dp, q)
            drawCircle(col.copy(alpha = 0.12f * p), r * dp, q, style = Stroke(1.2f * dp))
        }
    }
}

// ---------------------------------------------------------------------
// Gwiazdy w nocy (pogodne niebo)
// ---------------------------------------------------------------------

private class Star(val x: Float, val y: Float, val r: Float, val speed: Float, val phase: Float)

@Composable
private fun StarsLayer(power: Float) {
    val dp = LocalDensity.current.density
    val frame = remember { mutableLongStateOf(0L) }
    val stars = remember {
        val rnd = Random(42)
        List(80) { Star(rnd.nextFloat(), rnd.nextFloat().pow(1.6f) * 0.42f, 0.5f + rnd.nextFloat().pow(3) * 1.6f, 0.6f + rnd.nextFloat() * 2.2f, rnd.nextFloat() * 6.3f) }
    }
    // spadająca gwiazda co 15–40 s
    var shootAt by remember { mutableLongStateOf(0L) }
    var shoot by remember { mutableStateOf(Offset.Zero to Offset.Zero) }
    LaunchedEffect(Unit) {
        val rnd = Random(System.nanoTime())
        var next = System.currentTimeMillis() + 6_000L
        while (true) {
            val now = System.currentTimeMillis()
            if (now > next) {
                // Perseidy (event): spadające gwiazdy co kilka sekund
                val meteors = pl.mati.carlauncher.data.Events.active.value.any { it.special == "meteors" }
                next = now + if (meteors) 2_500L + rnd.nextLong(5_000L) else 15_000L + rnd.nextLong(25_000L)
                shootAt = now
                val sx = 0.15f + rnd.nextFloat() * 0.6f
                shoot = Offset(sx, 0.03f + rnd.nextFloat() * 0.12f) to Offset(if (rnd.nextBoolean()) 0.22f else -0.22f, 0.13f)
            }
            frame.longValue = System.nanoTime()
            delay(50)
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val t = frame.longValue / 1e9f
        val w = size.width
        val h = size.height
        for (s in stars) {
            val fade = (1f - s.y / 0.42f).coerceIn(0f, 1f)
            val a = (power * fade * (0.35f + 0.35f * (0.5f + 0.5f * sin(t * s.speed + s.phase)))).coerceIn(0f, 1f)
            drawCircle(Color(0xFFEFF4FF).copy(alpha = a), s.r * dp, Offset(s.x * w, s.y * h))
        }
        val age = (System.currentTimeMillis() - shootAt) / 900f
        if (shootAt > 0 && age in 0f..1f) {
            val (from, dir) = shoot
            val head = Offset((from.x + dir.x * age) * w, (from.y + dir.y * age) * h)
            val tail = Offset((from.x + dir.x * (age - 0.25f).coerceAtLeast(0f)) * w, (from.y + dir.y * (age - 0.25f).coerceAtLeast(0f)) * h)
            // sin(π) to nie dokładnie 0 (−8·10⁻⁸) – ujemna przezroczystość wywalała aplikację
            val a = (power * sin(age * PI.toFloat())).coerceIn(0f, 1f)
            drawLine(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.85f * a)), tail, head), tail, head, 1.8f * dp, StrokeCap.Round)
        }
    }
}
