package pl.mati.carlauncher.ui

import pl.mati.carlauncher.data.Events

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// Eventy: efekty z pliku events.json – spadające / unoszące się / przelatujące emoji, ozdoby przy dole,
// biegacz (zajączek), wybuch przy starcie, baner (z żartem na prima aprilis, prezentem, woskiem), plakietka.
// =====================================================================

/** Dotyk (przebijanie balonów) – zbierany przez frostWipe() na głównym kontenerze. */
object EventTouch {
    @Volatile internal var on = false
    internal val touches = ArrayList<Offset>()
    internal fun touch(p: Offset) { if (on && touches.size < 32) touches += p }
}

/** Emoji → bitmapa (rysowane raz, potem tylko obracane i skalowane). */
private object EmojiCache {
    private val map = HashMap<String, Bitmap>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    fun get(e: String, px: Int): Bitmap {
        val sz = ((px + 15) / 16 * 16).coerceIn(16, 256)
        val key = "$e|$sz"
        return map.getOrPut(key) {
            if (map.size > 120) map.clear()
            val b = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            paint.textSize = sz * 0.8f
            val fm = paint.fontMetrics
            c.drawText(e, sz / 2f, sz / 2f - (fm.ascent + fm.descent) / 2f, paint)
            b
        }
    }
}

private class P(
    var x: Float, var y: Float, var vx: Float, var vy: Float,
    val e: String, val size: Float, val kind: Int, val life0: Float,
) {
    var life = life0
    var rot = Random.nextFloat() * 360f
    val rotV = (Random.nextFloat() - 0.5f) * 90f
    val phase = Random.nextFloat() * 6.3f
}

// kind: 0 spada, 1 unosi się (balony), 2 przelatuje, 3 dryfuje (świetliki), 4 wybuch, 5 iskierka po przebiciu

@Composable
fun EventFxOverlay() {
    val primary by Events.primary.collectAsState()
    val burst by Events.burstNow.collectAsState()
    val day = evIsDay()
    val dp = LocalDensity.current.density
    val ev by rememberUpdatedState(primary)
    val isDay by rememberUpdatedState(day)
    val parts = remember { ArrayList<P>() }
    val frame = remember { mutableLongStateOf(0L) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    var groundT by remember { mutableLongStateOf(0L) }
    var runnerX by remember { mutableStateOf(Float.NaN) }

    // krople na ekranie (śmigus-dyngus) – z efektów pogody
    LaunchedEffect(primary?.id) {
        groundT = System.currentTimeMillis()
        if (primary?.special == "drops") evDrops()
    }
    // wybuch (start eventu, podgląd, kafel)
    LaunchedEffect(burst, area) {
        val b = burst ?: return@LaunchedEffect
        if (area == IntSize.Zero || System.currentTimeMillis() - b.second > 5000) return@LaunchedEffect
        val w = area.width.toFloat(); val h = area.height.toFloat()
        repeat(46) {
            val e = b.first[it % b.first.size]
            val a = Random.nextFloat()
            parts += P(w * (0.2f + 0.6f * a), h + 20 * dp, (Random.nextFloat() - 0.5f) * 520 * dp, -(560 + Random.nextFloat() * 420) * dp, e, (26 + Random.nextFloat() * 20) * dp, 4, 2.6f)
        }
    }

    LaunchedEffect(area) {
        if (area == IntSize.Zero) return@LaunchedEffect
        val w = area.width.toFloat()
        val h = area.height.toFloat()
        var last = System.nanoTime()
        var nextRunner = 6f
        while (true) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f)
            last = now
            val e = ev
            val f = e?.fall
            EventTouch.on = f?.tap == true
            // przebijanie palcem
            if (EventTouch.touches.isNotEmpty()) {
                for (t in EventTouch.touches) {
                    val hit = parts.filter { it.kind in 0..2 }.minByOrNull { hypot(it.x - t.x, it.y - t.y) }
                    if (hit != null && hypot(hit.x - t.x, hit.y - t.y) < hit.size * 0.8f) {
                        parts.remove(hit)
                        repeat(8) { k ->
                            val a = k / 8f * 6.28f
                            parts += P(hit.x, hit.y, cos(a) * 160 * dp, sin(a) * 160 * dp, "✨", 16 * dp, 5, 0.5f)
                        }
                    }
                }
                EventTouch.touches.clear()
            }
            // nowe
            if (f != null && !(f.night && isDay)) {
                val count = parts.count { it.kind in 0..3 }
                when (f.mode) {
                    "rise" -> if (count < (6 + 20 * f.density).toInt() && Random.nextFloat() < dt * (1 + 3 * f.density))
                        parts += P(Random.nextFloat() * w, h + 40 * dp, 0f, -(45 + Random.nextFloat() * 50) * dp, f.items.random(), (40 + Random.nextFloat() * 16) * dp, 1, 99f)
                    "fly" -> if (count < (2 + 5 * f.density).toInt() && Random.nextFloat() < dt * 0.6f) {
                        val left = Random.nextBoolean()
                        parts += P(if (left) -40 * dp else w + 40 * dp, h * (0.1f + Random.nextFloat() * 0.45f), (if (left) 1 else -1) * (140 + Random.nextFloat() * 110) * dp, 0f, f.items.random(), (30 + Random.nextFloat() * 14) * dp, 2, 99f)
                    }
                    "drift" -> if (count < (6 + 18 * f.density).toInt() && Random.nextFloat() < dt * 2f)
                        parts += P(Random.nextFloat() * w, Random.nextFloat() * h, 0f, 0f, f.items.random(), (16 + Random.nextFloat() * 10) * dp, 3, 6f + Random.nextFloat() * 6f)
                    else -> if (count < (8 + 28 * f.density).toInt() && Random.nextFloat() < dt * (1.5f + 4 * f.density))
                        parts += P(Random.nextFloat() * w, -40 * dp, 0f, (50 + Random.nextFloat() * 60) * dp, f.items.random(), (24 + Random.nextFloat() * 16) * dp, 0, 99f)
                }
            }
            // biegacz (zajączek) – co 18–30 s przebiega po dole ekranu
            if (e?.runner != null) {
                if (runnerX.isNaN()) {
                    nextRunner -= dt
                    if (nextRunner <= 0f) { runnerX = w + 40 * dp; nextRunner = 18f + Random.nextFloat() * 12f }
                } else {
                    runnerX -= 230 * dp * dt
                    if (runnerX < -60 * dp) runnerX = Float.NaN
                }
            } else runnerX = Float.NaN
            // ruch
            for (p in parts) {
                when (p.kind) {
                    0 -> { p.x += sin(p.phase + p.y / (60 * dp)) * 28 * dp * dt; p.y += p.vy * dt }
                    1 -> { p.x += sin(p.phase + p.y / (90 * dp)) * 20 * dp * dt; p.y += p.vy * dt }
                    2 -> { p.x += p.vx * dt; p.y += sin(p.phase + p.x / (70 * dp)) * 40 * dp * dt }
                    3 -> {
                        p.vx += (Random.nextFloat() - 0.5f) * 60 * dp * dt; p.vy += (Random.nextFloat() - 0.5f) * 60 * dp * dt
                        p.vx = p.vx.coerceIn(-20 * dp, 20 * dp); p.vy = p.vy.coerceIn(-20 * dp, 20 * dp)
                        p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt
                    }
                    else -> { p.vy += 900 * dp * dt; p.vx *= 0.99f; p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt }
                }
                p.rot += p.rotV * dt * (if (p.kind == 4) 4f else 1f)
            }
            parts.removeAll {
                it.life <= 0f || it.y > h + 60 * dp || it.y < -80 * dp && it.kind == 1 ||
                    (it.kind == 2 && (it.x < -80 * dp || it.x > w + 80 * dp))
            }
            frame.longValue = now
            delay(33)
        }
    }

    Canvas(Modifier.fillMaxSize().onSizeChanged { area = it }) {
        @Suppress("UNUSED_VARIABLE") val fr = frame.longValue
        val nc = drawContext.canvas.nativeCanvas
        val m = Matrix()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        fun emoji(e: String, x: Float, y: Float, size: Float, rot: Float, alpha: Float, sx: Float = 1f) {
            val b = EmojiCache.get(e, size.toInt())
            val s = size / b.width
            m.reset()
            m.postTranslate(-b.width / 2f, -b.height / 2f)
            m.postScale(s * sx, s)
            m.postRotate(rot)
            m.postTranslate(x, y)
            paint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
            nc.drawBitmap(b, m, paint)
        }
        // ozdoby przy dole (kwiaty, dynie) – wyrastają po kolei
        val ground = primary?.ground.orEmpty()
        if (ground.isNotEmpty()) {
            val t = (System.currentTimeMillis() - groundT) / 1000f
            val step = 70 * dp
            val n = (size.width / step).toInt() + 1
            for (i in 0 until n) {
                val grow = ((t - i * 0.08f) / 1.2f).coerceIn(0f, 1f)
                if (grow <= 0f) continue
                val sz = 34 * dp * (0.8f + 0.25f * ((i * 7) % 3) / 2f)
                val x = i * step + step / 2 + ((i * 37) % 17 - 8) * dp
                val y = size.height - sz * 0.45f * grow
                emoji(ground[i % ground.size], x, y, sz * grow, sin(t * 1.3f + i) * 6f, 0.95f)
            }
        }
        for (p in parts) {
            val a = when (p.kind) {
                3 -> (sin((1f - p.life / p.life0) * 3.14f) * (0.6f + 0.4f * sin(p.phase + fr / 2e8f))).coerceIn(0f, 1f)
                4, 5 -> (p.life / p.life0 * 1.6f).coerceIn(0f, 1f)
                else -> 0.92f
            }
            if (p.kind == 3) drawCircle(Brush.radialGradient(listOf(Color(0xFFEFFF8A).copy(alpha = 0.45f * a), Color.Transparent), Offset(p.x, p.y), p.size * 1.4f), p.size * 1.4f, Offset(p.x, p.y))
            val flap = if (p.kind == 2) 0.75f + 0.25f * abs(sin(fr / 9e7f + p.phase)) else 1f
            emoji(p.e, p.x, p.y, p.size, if (p.kind == 2) 0f else p.rot * 0.3f, a, if (p.kind == 2 && p.vx > 0) -flap else flap)
        }
        if (!runnerX.isNaN()) {
            val hop = abs(sin(runnerX / (38 * dp))) * 22 * dp
            emoji(primary?.runner ?: "🐇", runnerX, size.height - 34 * dp - hop, 46 * dp, 0f, 1f)
        }
    }
}

// ---------------------------------------------------------------------
// Baner eventu (raz dziennie) – zwykły, żart (prima aprilis), prezent, wosk
// ---------------------------------------------------------------------

@Composable
fun EventBanner() {
    val queue by Events.banners.collectAsState()
    val d = queue.firstOrNull()
    var stage by remember(d?.id) { mutableStateOf(0) } // 0 – pierwszy widok, 1 – odsłona (żart / prezent / wosk)
    var pick by remember(d?.id) { mutableStateOf("") }
    LaunchedEffect(d?.id, stage) {
        val ev = d ?: return@LaunchedEffect
        when {
            ev.special == "prank" && stage == 0 -> { pick = ev.texts.randomOrNull() ?: "Sprawdź silnik"; delay(5000); stage = 1; Events.burst(listOf("🤡", "😄", "🎉")) }
            (ev.special == "gift" || ev.special == "wax") && stage == 0 -> { delay(20_000); Events.bannerShown(ev) }
            else -> { delay(9000); Events.bannerShown(ev) }
        }
    }
    AnimatedVisibility(
        d != null,
        Modifier.fillMaxSize().padding(top = 70.dp),
        enter = slideInVertically { -it / 3 } + fadeIn(),
        exit = slideOutVertically { -it / 3 } + fadeOut(),
    ) {
        val ev = d ?: return@AnimatedVisibility
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val prankFake = ev.special == "prank" && stage == 0
            val shape = RoundedCornerShape(26.dp)
            Row(
                Modifier.widthIn(max = 760.dp).clip(shape)
                    .background(if (prankFake) Color(0xFFFF9F0A) else EvPanel())
                    .clickable {
                        when {
                            (ev.special == "gift" || ev.special == "wax") && stage == 0 -> {
                                pick = ev.texts.randomOrNull() ?: ""
                                stage = 1
                                Events.burst(if (ev.special == "gift") listOf("🎁", "⭐", "🎉") else listOf("✨", "🔮"))
                            }
                            else -> Events.bannerShown(ev)
                        }
                    }
                    .padding(horizontal = 26.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(if (prankFake) "⚠️" else ev.emoji, fontSize = 44.sp)
                Column {
                    val title = when {
                        prankFake -> pick
                        ev.special == "gift" && stage == 1 -> pick
                        ev.special == "wax" && stage == 1 -> "🔮 $pick"
                        else -> Events.bannerText(ev)
                    }
                    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = if (prankFake) Color.Black else EvText(), textAlign = TextAlign.Start)
                    val sub = when {
                        prankFake -> "Kontrolka ostrzegawcza"
                        ev.special == "gift" && stage == 0 -> "Dotknij, żeby otworzyć prezent 🎁"
                        ev.special == "wax" && stage == 0 -> "Dotknij, żeby lać wosk 🕯️"
                        stage == 1 && (ev.special == "gift" || ev.special == "wax") -> "Dotknij, żeby zamknąć"
                        else -> ev.name
                    }
                    Text(sub, fontSize = 16.sp, color = if (prankFake) Color.Black.copy(alpha = 0.7f) else EvMuted())
                }
            }
        }
    }
    // po odsłonie prezentu / wosku zamknij sam po 12 s
    LaunchedEffect(d?.id, stage) {
        val ev = d ?: return@LaunchedEffect
        if (stage == 1 && ev.special != "prank") { delay(12_000); Events.bannerShown(ev) }
        if (stage == 1 && ev.special == "prank") { delay(7000); Events.bannerShown(ev) }
    }
}

/** Plakietka eventu na pasku stanu (korona, flaga, znicz, dynia…). */
@Composable
fun EventBadge() {
    val active by Events.active.collectAsState()
    val b = active.firstNotNullOfOrNull { it.badge } ?: return
    Text(b, fontSize = 22.sp, modifier = Modifier.padding(horizontal = 6.dp))
}

/** Kolory lampek eventu (null = brak). */
@Composable
fun eventLights(): List<Color>? {
    val p by Events.primary.collectAsState()
    return p?.lights?.takeIf { it.isNotEmpty() }?.map { Color(it) }
}

/** Akcent eventu (null = zwykły). */
@Composable
fun eventAccent(): Color? {
    val p by Events.primary.collectAsState()
    val on by Events.accentOn.collectAsState()
    return if (on) p?.accent?.let { Color(it) } else null
}

/** Kafel / karta: trwający event albo najbliższy z odliczaniem. */
data class EventInfo(val emoji: String, val label: String, val value: String, val unit: String, val def: Events.Def?)

@Composable
fun eventInfo(): EventInfo {
    val act by Events.active.collectAsState()
    val all by Events.all.collectAsState()
    val on by Events.enabledAll.collectAsState()
    val off by Events.off.collectAsState()
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); tick++ } }
    if (tick < 0 || !on) return EventInfo("✨", "Eventy", "wył.", "", null)
    act.firstOrNull { it.special == "counter" }?.let { return EventInfo(it.emoji, it.name, Events.counter(it).toString(), "", it) }
    act.firstOrNull()?.let { return EventInfo(it.emoji, it.name, it.emoji, "dziś", it) }
    val next = all.filter { it.id !in off && !it.isTrigger }.mapNotNull { d -> Events.daysTo(d)?.let { d to it } }.minByOrNull { it.second }
        ?: return EventInfo("✨", "Eventy", "–", "", null)
    val (d, days) = next
    return EventInfo(d.emoji, d.name, if (days == 0L) "dziś" else days.toString(), if (days == 0L) "" else if (days == 1L) "dzień" else "dni", d)
}

/** Dotknięcie kafla eventu: licznik (+1), a poza tym ponowny baner i wybuch. */
fun eventTileTap(i: EventInfo) {
    val d = i.def ?: return
    if (d.special == "counter" && Events.isOn(d)) Events.count(d) else Events.preview(d.id)
}
