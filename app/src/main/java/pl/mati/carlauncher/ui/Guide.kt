package pl.mati.carlauncher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import pl.mati.carlauncher.data.Changelog
import pl.mati.carlauncher.data.LocationRepository
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.Vehicle

/**
 * Samouczek na żywym ekranie (podświetla prawdziwe elementy) i krótkie podpowiedzi przy pierwszym
 * wejściu na ekran. Jedno i drugie pokazuje się tylko na postoju.
 */
object Guide {
    class Step(val anchor: String, val title: String, val text: String)
    class Tip(val id: String, val anchor: String?, val title: String, val text: String)

    /** Kolejność samouczka; elementu nie ma w wybranym motywie = krok pominięty. */
    val STEPS = listOf(
        Step("map", "Mapa jedzie za tobą", "Przesuń ją palcem, kiedy chcesz. Po chwili sama wróci do auta."),
        Step("mapfull", "Mapa na cały ekran", "Dotknij tego przycisku. Ten sam widok pokażesz na wirtualnym liczniku."),
        Step("tiles", "Kafle ułóż po swojemu", "Przytrzymaj kafel, żeby zmienić układ ekranu, przesunąć go albo usunąć."),
        Step("nav", "Wszystko pod ręką", "Nawigacja, muzyka, telefon i aplikacje są zawsze o jedno dotknięcie stąd."),
        Step("status", "Pociągnij w dół", "Otworzysz panel z głośnością, jasnością i szybkimi przełącznikami."),
    )

    /** Podpowiedzi: klucz = ekran (albo „cluster” – mapa na pełnym ekranie). */
    val TIPS = mapOf(
        "cluster" to Tip("cluster", "clusterEdit", "Ustaw licznik po swojemu", "Dotknij ołówka, żeby przesuwać elementy i dodać widżety."),
        Screen.STORE.name to Tip(
            "store", null, "Aplikacje do auta",
            if (pl.mati.carlauncher.BuildConfig.PLAY) "Wybierz aplikację, a otworzy się jej strona w Google Play." else "Z tego ekranu zainstalujesz je i zaktualizujesz jednym przyciskiem.",
        ),
        Screen.VEHICLE.name to Tip("vehicle", null, "Dane prosto z auta", "Obroty, bieg i temperatury daje adapter OBD2. Bez niego zobaczysz prędkość z GPS."),
        Screen.TRIPS.name to Tip("trips", null, "Dziennik prowadzi się sam", "Każda jazda zapisuje się tutaj bez klikania."),
    )

    internal val anchors = mutableStateMapOf<String, Pair<Any, Rect>>()
    /** Klucz bieżącego kroku samouczka (null = wyłączony). */
    val current = MutableStateFlow<String?>(null)
    val tipsOn = MutableStateFlow(Prefs.store?.getBoolean("tips_on", true) ?: true)

    fun rect(key: String): Rect? = anchors[key]?.second?.takeIf { it.width > 4f && it.height > 4f }

    fun startTutorial() {
        UiState.mapFull.value = false
        UiState.homeEdit.value = false
        UiState.go(Screen.HOME)
        current.value = STEPS.first().anchor
    }

    fun setTips(on: Boolean) {
        tipsOn.value = on
        Prefs.store?.edit()?.putBoolean("tips_on", on)?.apply()
    }

    private fun seen(): Set<String> = (Prefs.store?.getString("tips_seen", "") ?: "").split(',').filter { it.isNotBlank() }.toSet()
    fun isSeen(id: String) = id in seen()
    fun markSeen(id: String) { Prefs.store?.edit()?.putString("tips_seen", (seen() + id).joinToString(","))?.apply() }
    /** Pokaż podpowiedzi od nowa. */
    fun resetTips() { Prefs.store?.edit()?.remove("tips_seen")?.apply() }

    fun speedNow(): Int = Vehicle.data.value.speed ?: LocationRepository.gpsSpeed.value ?: 0
}

/** Oznacza element jako cel samouczka / podpowiedzi. */
fun Modifier.guide(key: String): Modifier = composed {
    val owner = remember { Any() }
    DisposableEffect(key) { onDispose { if (Guide.anchors[key]?.first === owner) Guide.anchors.remove(key) } }
    onGloballyPositioned {
        val r = it.boundsInRoot()
        val old = Guide.anchors[key]
        if (old == null || old.first !== owner || old.second != r) Guide.anchors[key] = owner to r
    }
}

/**
 * Czy można pokazać okno: auto stoi. Po ruszeniu od razu nie, a po zatrzymaniu dopiero gdy stoi
 * [calmMs] (światła i korek to nie postój).
 */
@Composable
fun rememberParked(calmMs: Long = 45_000): Boolean {
    var parked by remember { mutableStateOf(Guide.speedNow() < 3) }
    LaunchedEffect(Unit) {
        var since = 0L
        while (true) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (Guide.speedNow() >= 3) { since = 0L; parked = false }
            else if (!parked) {
                if (since == 0L) since = now
                if (now - since >= calmMs) parked = true
            }
            delay(500)
        }
    }
    return parked
}

/** Karta samouczka: odwrócone kolory motywu, żeby odcinała się od przygaszonego ekranu. */
@Composable
private fun GuideCard(title: String, text: String, modifier: Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(CarColors.theme.radius(28.dp))
    Column(
        modifier.width(440.dp).clip(shape).background(CarColors.Text)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = CarColors.BgDeep)
        Text(text, fontSize = 20.sp, lineHeight = 28.sp, color = CarColors.BgDeep.copy(alpha = 0.82f))
        content()
    }
}

@Composable
private fun CardButton(text: String, strong: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (CarColors.theme.pill || GlassUi.on) 30.dp else CarColors.theme.radius(18.dp))
    Box(
        modifier.height(60.dp).clip(shape).background(if (strong) CarColors.BgDeep else CarColors.BgDeep.copy(alpha = 0.12f))
            .clickable(onClick = onClick).padding(horizontal = 26.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (strong) CarColors.Text else CarColors.BgDeep) }
}

/** Kładzie kartę obok celu [r]: tam, gdzie jest najwięcej miejsca; zawsze w całości na ekranie. */
private fun Modifier.nextTo(r: Rect, gap: Float): Modifier = layout { m, c ->
    val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
    val w = c.maxWidth.toFloat()
    val h = c.maxHeight.toFloat()
    val pw = p.width.toFloat()
    val ph = p.height.toFloat()
    val cx = (r.center.x - pw / 2)
    val cy = (r.center.y - ph / 2)
    val (x, y) = when {
        w - r.right >= pw + gap * 2 -> r.right + gap to cy
        r.left >= pw + gap * 2 -> r.left - gap - pw to cy
        h - r.bottom >= ph + gap * 2 -> cx to r.bottom + gap
        r.top >= ph + gap * 2 -> cx to r.top - gap - ph
        else -> cx to cy // cel na cały ekran – karta na środku
    }
    layout(c.maxWidth, c.maxHeight) {
        p.place(
            x.coerceIn(gap, (w - pw - gap).coerceAtLeast(gap)).toInt(),
            y.coerceIn(gap, (h - ph - gap).coerceAtLeast(gap)).toInt(),
        )
    }
}

@Composable
fun GuideOverlay() {
    val cur by Guide.current.collectAsState()
    if (cur != null) Tutorial(cur!!) else Tips()
}

@Composable
internal fun Tutorial(cur: String, instant: Boolean = false) {
    val parked = rememberParked()
    val screen by UiState.screen.collectAsState()
    var ready by remember { mutableStateOf(instant) }
    // ekran główny i mapa muszą się najpierw ułożyć
    LaunchedEffect(Unit) { delay(1200); ready = true }
    if (!ready || !parked || screen != Screen.HOME) return
    val steps = Guide.STEPS.filter { Guide.rect(it.anchor) != null }
    if (steps.isEmpty()) { LaunchedEffect(Unit) { Guide.current.value = null }; return }
    val i = steps.indexOfFirst { it.anchor == cur }.coerceAtLeast(0)
    val s = steps[i]
    fun end() { Guide.current.value = null }
    BackHandler { if (i > 0) Guide.current.value = steps[i - 1].anchor else end() }
    val accent = LocalAccent.current
    BoxWithConstraints(
        Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        val full = Rect(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val pad = if (s.anchor == "mapfull") 8f else 0f
        val target = (Guide.rect(s.anchor) ?: full).inflate(pad).intersect(full.deflate(3f))
        val r by animateRectAsState(target, tween(380), label = "guide")
        val corner = if (s.anchor == "mapfull") target.width / 2 else 24f
        Canvas(Modifier.fillMaxSize()) {
            val rr = RoundRect(r, CornerRadius(corner))
            drawPath(
                Path().apply { fillType = PathFillType.EvenOdd; addRect(full); addRoundRect(rr) },
                Color.Black.copy(alpha = 0.74f),
            )
            drawPath(Path().apply { addRoundRect(rr) }, accent, style = Stroke(4f))
        }
        GuideCard(s.title, s.text, Modifier.nextTo(target, 22f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(top = 4.dp)) {
                steps.indices.forEach { k ->
                    Box(
                        Modifier.size(width = if (k == i) 30.dp else 8.dp, height = 8.dp).clip(CircleShape)
                            .background(CarColors.BgDeep.copy(alpha = if (k == i) 1f else 0.35f)),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (i < steps.lastIndex) CardButton("Koniec", false) { end() }
                CardButton(if (i < steps.lastIndex) "Dalej" else "Jedziemy", true, Modifier.weight(1f)) {
                    if (i < steps.lastIndex) Guide.current.value = steps[i + 1].anchor else end()
                }
            }
        }
    }
}

/** Jedna krótka podpowiedź przy pierwszym wejściu na ekran; nie blokuje dotyku. */
@Composable
private fun Tips() {
    val on by Guide.tipsOn.collectAsState()
    val news by Changelog.whatsNew.collectAsState()
    val full by UiState.mapFull.collectAsState()
    val screen by UiState.screen.collectAsState()
    val editing by ClusterLayout.editing.collectAsState()
    val key = if (full) "cluster" else screen.name
    val tip = Guide.TIPS[key] ?: return
    if (!on || news != null || editing) return
    var seen by remember(key) { mutableStateOf(Guide.isSeen(tip.id)) }
    if (seen) return
    val parked = rememberParked()
    var ready by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) { delay(1500); ready = true }
    val rect = tip.anchor?.let { Guide.rect(it) }
    // podpowiedź o konkretnym elemencie: tylko gdy go widać (np. w widoku asystenta nie ma ołówka)
    val show = ready && parked && (tip.anchor == null || rect != null)
    val th = CarColors.theme
    fun done() { Guide.markSeen(tip.id); seen = true }
    AnimatedVisibility(show, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            val accent = LocalAccent.current
            if (rect != null) Canvas(Modifier.fillMaxSize()) {
                val b = rect.inflate(7f)
                drawRoundRect(accent, b.topLeft, b.size, CornerRadius(b.height / 2), style = Stroke(4f))
            }
            GuideCard(tip.title, tip.text, if (rect != null) Modifier.nextTo(rect, 22f) else Modifier.padding(bottom = th.insetBottom + 8.dp)) {
                CardButton("Jasne", true, Modifier.fillMaxWidth().padding(top = 4.dp)) { done() }
            }
        }
    }
}
