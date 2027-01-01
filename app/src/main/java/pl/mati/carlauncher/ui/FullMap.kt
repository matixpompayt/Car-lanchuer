package pl.mati.carlauncher.ui

import pl.mati.carlauncher.BuildConfig
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.carlauncher.data.Prefs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ściska zawartość w poziomie o [f]: licznik, który rozciąga obraz z radia na swój szeroki ekran,
 * pokaże ją wtedy w normalnych proporcjach (na samym radiu będzie węższa).
 */
fun Modifier.squeezeX(f: Float): Modifier = if (f <= 1.01f) this else this.layout { m, c ->
    val w = c.maxWidth
    val h = c.maxHeight
    val wide = (w * f).roundToInt()
    val p = m.measure(Constraints.fixed(wide, h))
    layout(w, h) { p.placeWithLayer((w - wide) / 2, 0) { scaleX = 1f / f } }
}

/** Mapa na pełnym ekranie (przycisk w rogu mapy), z dopasowaniem do wirtualnego licznika. */
@Composable
fun FullMapOverlay() {
    val full by UiState.mapFull.collectAsState()
    val test by UiState.clusterTest.collectAsState()
    val f by Prefs.clusterStretch.collectAsState()
    val viewPref by Prefs.clusterView.collectAsState()
    val routeNow by pl.mati.carlauncher.data.RouteRepository.route.collectAsState()
    // automatycznie: z trasą klasyczny, bez trasy asystent
    val view = ClusterView.effective(viewPref, routeNow != null, adasOn())
    BackHandler(enabled = full) {
        if (ClusterLayout.editing.value) { ClusterLayout.save(); ClusterLayout.editing.value = false; return@BackHandler }
        if (TeslaLayout.editing.value) { TeslaLayout.save(); TeslaLayout.editing.value = false; UiState.recenter.value++; return@BackHandler }
        UiState.mapFull.value = false
        UiState.clusterTest.value = false
    }
    AnimatedVisibility(full, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(CarColors.MapBg)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            val editing by ClusterLayout.editing.collectAsState()
            Box(Modifier.fillMaxSize().squeezeX(f)) {
                // widok jak w Tesli (mapa 3D / asystent); klasyczny – elementy ustawiane palcem
                if (view == ClusterView.CLASSIC || editing) ClusterMap() else TeslaCluster()
                if (test) ClusterPattern()
            }
            if (test) ClusterControls(f)
            if (editing) LayoutEditorBar()
            val teslaEditing by TeslaLayout.editing.collectAsState()
            if (teslaEditing && !editing && view != ClusterView.CLASSIC) TeslaEditorBar()
        }
    }
}

/** Układ elementów na mapie pełnoekranowej (licznik): pozycja (ułamek ekranu) i wielkość – ustawiane palcem. */
object ClusterLayout {
    data class Item(val x: Float, val y: Float, val s: Float)
    val NAMES = linkedMapOf("car" to "Auto", "banner" to "Manewr", "eta" to "Przyjazd", "speed" to "Ograniczenie", "gear" to "Bieg", "adas" to "Asystent pasa", "buttons" to "Przyciski")
    /** Widżety do dodania (Ustaw elementy → Dodaj widżet). */
    val OPTIONAL = linkedMapOf("weather" to "Pogoda u celu i na trasie", "media" to "Mini odtwarzacz")
    /** Dodane widżety (kolejność dodania). */
    val added = androidx.compose.runtime.mutableStateListOf<String>()

    /** Wszystkie elementy na liczniku: stałe + dodane widżety. */
    fun names(): Map<String, String> = LinkedHashMap(NAMES).apply { if (BuildConfig.PLAY) remove("adas"); added.forEach { put(it, OPTIONAL[it] ?: it) } }

    fun add(k: String) {
        if (k !in OPTIONAL || k in added) return
        added += k
        selected.value = k
        save()
    }

    fun remove(k: String) {
        added.remove(k)
        if (selected.value == k) selected.value = "car"
        save()
    }

    private val DEFAULT = mapOf(
        // auto: (x, y) to ŚRODEK auta na ekranie, s – wielkość auta
        "car" to Item(0.5f, 0.5f, 1f),
        "weather" to Item(0.58f, 0.05f, 1f),
        "media" to Item(0.58f, 0.74f, 1f),
        "banner" to Item(0.07f, 0.12f, 1f),
        "eta" to Item(0.36f, 0.56f, 1f),
        "speed" to Item(0.07f, 0.45f, 1f),
        "gear" to Item(0.07f, 0.79f, 1f),
        "adas" to Item(0.2f, 0.68f, 1f),
        "buttons" to Item(0.88f, 0.26f, 1f),
    )
    val items = androidx.compose.runtime.mutableStateMapOf<String, Item>()
    val editing = kotlinx.coroutines.flow.MutableStateFlow(false)
    val selected = kotlinx.coroutines.flow.MutableStateFlow("banner")
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        items.putAll(DEFAULT)
        try {
            val o = org.json.JSONObject(Prefs.store?.getString("cluster_layout", "{}") ?: "{}")
            o.keys().forEach { k ->
                val a = o.getJSONArray(k)
                items[k] = Item(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat())
            }
        } catch (_: Exception) {}
        // auto nieruszane palcem (dawne domyślne 0,66) – z powrotem na środek, jak w pierwszej wersji
        items["car"]?.let { if (it.x == 0.5f && it.y == 0.66f) items["car"] = it.copy(y = 0.5f) }
        // dawne domyślne miejsca, w których bieg nachodził na prędkość
        if (items["speed"] == Item(0.07f, 0.42f, 1f)) items["speed"] = DEFAULT.getValue("speed")
        if (items["gear"] == Item(0.07f, 0.7f, 1f)) items["gear"] = DEFAULT.getValue("gear")
        (Prefs.store?.getString("cluster_widgets", "") ?: "").split(',').filter { it in OPTIONAL }.distinct().forEach { added += it }
    }

    fun get(k: String): Item = items[k] ?: DEFAULT.getValue(k)

    fun move(k: String, dx: Float, dy: Float) {
        val i = get(k)
        items[k] = if (k == "car") i.copy(x = (i.x + dx).coerceIn(0.06f, 0.94f), y = (i.y + dy).coerceIn(0.08f, 0.94f))
        else i.copy(x = (i.x + dx).coerceIn(-0.05f, 0.98f), y = (i.y + dy).coerceIn(-0.05f, 0.98f))
    }

    fun resize(k: String, d: Float) {
        val i = get(k)
        items[k] = i.copy(s = (Math.round((i.s + d).coerceIn(0.5f, 2.5f) * 10) / 10f))
    }

    fun reset() {
        items.clear()
        items.putAll(DEFAULT)
        save()
    }

    fun save() {
        val o = org.json.JSONObject()
        items.forEach { (k, v) -> o.put(k, org.json.JSONArray().put(v.x.toDouble()).put(v.y.toDouble()).put(v.s.toDouble())) }
        Prefs.store?.edit()?.putString("cluster_layout", o.toString())?.putString("cluster_widgets", added.joinToString(","))?.apply()
    }
}

/**
 * Mapa na pełnym ekranie pod wirtualny licznik. Każdy element (manewr, przyjazd, ograniczenie, przyciski)
 * można przesunąć palcem i powiększyć/zmniejszyć w trybie „Ustaw elementy”.
 */
@Composable
private fun ClusterMap() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val accent = LocalAccent.current
    val guide by pl.mati.carlauncher.data.Guidance.state.collectAsState()
    val route by pl.mati.carlauncher.data.RouteRepository.route.collectAsState()
    val prog by pl.mati.carlauncher.data.RouteRepository.progress.collectAsState()
    val voice by Prefs.navVoice.collectAsState()
    val scale by Prefs.clusterUiScale.collectAsState()
    val editing by ClusterLayout.editing.collectAsState()
    val selected by ClusterLayout.selected.collectAsState()
    remember { ClusterLayout.load(); 0 }
    val res by Prefs.clusterRes.collectAsState()
    val car = ClusterLayout.get("car")
    val carAt = remember { { ClusterLayout.get("car").let { floatArrayOf(it.x, it.y) } } }
    // tylko „są obroty / nie ma” – sama zmiana obrotów nie przelicza całego licznika kilka razy na sekundę
    val vehicle = pl.mati.carlauncher.data.Vehicle.data.collectAsState()
    val rpmOn by remember { androidx.compose.runtime.derivedStateOf { vehicle.value.rpm != null } }
    FrameMeter("pełny ekran, mapa $res%")
    Box(Modifier.fillMaxSize()) {
        // auto tam, gdzie je ustawisz; rozdzielczość mapy z ustawień (mniej = płynniej na radiu)
        androidx.compose.runtime.key(res) {
            VectorMap(
                Modifier.fillMaxSize(), full = true,
                renderScale = (res / 100f).coerceIn(0.3f, 1f), plainBuildings = res < 100,
                carAt = carAt,
                carSize = car.s,
            )
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            val bannerW = maxWidth * 0.58f / scale
            val d = androidx.compose.ui.platform.LocalDensity.current

            /** Element w swojej pozycji; w trybie ustawiania – ramka i przeciąganie. */
            @Composable
            fun Placed(key: String, content: @Composable () -> Unit) {
                val it = ClusterLayout.get(key)
                val sel = editing && selected == key
                Box(
                    Modifier
                        .offset { androidx.compose.ui.unit.IntOffset((it.x * wPx).roundToInt(), (it.y * hPx).roundToInt()) }
                        .graphicsLayer {
                            scaleX = it.s; scaleY = it.s
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                        }
                        .then(
                            if (editing) Modifier
                                .border(3.dp, if (sel) accent else Color.White.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                .pointerInput(key) {
                                    detectDragGestures(onDragStart = { ClusterLayout.selected.value = key }) { ch, drag ->
                                        ch.consume()
                                        val cur = ClusterLayout.get(key)
                                        ClusterLayout.move(key, drag.x * cur.s / wPx, drag.y * cur.s / hPx)
                                    }
                                }
                                .clickable { ClusterLayout.selected.value = key }
                            else Modifier,
                        ),
                ) { content() }
            }

            // auto: ramka do przeciągnięcia (środek ramki = środek auta); po puszczeniu mapa ustawia auto tam
            if (editing) {
                val sel = selected == "car"
                Box(
                    Modifier
                        .layout { m, c ->
                            val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
                            layout(p.width, p.height) { p.place((car.x * wPx - p.width / 2f).roundToInt(), (car.y * hPx - p.height / 2f).roundToInt()) }
                        }
                        .size(190.dp * car.s, 130.dp * car.s)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.1f))
                        .border(3.dp, if (sel) accent else Color.White.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                        .pointerInput("car") {
                            detectDragGestures(
                                onDragStart = { ClusterLayout.selected.value = "car" },
                                onDragEnd = { UiState.recenter.value++ },
                            ) { ch, drag ->
                                ch.consume()
                                ClusterLayout.move("car", drag.x / wPx, drag.y / hPx)
                            }
                        }
                        .clickable { ClusterLayout.selected.value = "car" },
                    contentAlignment = Alignment.Center,
                ) { Text("Auto ✥", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            }

            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * scale, d.fontScale),
            ) {
                val g = guide ?: if (editing) pl.mati.carlauncher.data.Guidance.State(
                    0, "right", "Skręć w prawo", "Jana Pawła II", 300.0, null, null,
                    lanes = listOf(
                        pl.mati.carlauncher.data.Guidance.Lane(listOf("left"), false, null),
                        pl.mati.carlauncher.data.Guidance.Lane(listOf("straight"), false, null),
                        pl.mati.carlauncher.data.Guidance.Lane(listOf("straight", "right"), true, "right"),
                    ),
                ) else null
                if (g != null) Placed("banner") { GuidanceBanner(g, Modifier.width(bannerW)) }

                Placed("speed") {
                    if (editing) Box(
                        Modifier.size(74.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White)
                            .border(9.dp, Color(0xFFE0262B), androidx.compose.foundation.shape.CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Text("50", color = Color(0xFF111111), fontWeight = FontWeight.Bold, fontSize = 30.sp) }
                    else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpeedLimitBadge(Modifier)
                    }
                }

                // wrzucony bieg (+ podpowiedź ↑/↓) – gdy są obroty z adaptera OBD
                if (rpmOn || editing) Placed("gear") { GearBadge(72.dp) }
                // dodatek ADAS: asystent pasa i odstęp od auta przed tobą
                if (adasOn() || (editing && !BuildConfig.PLAY)) Placed("adas") { LaneAssist(96.dp) }

                Placed("buttons") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        MapButton(Icons.Rounded.FullscreenExit, "Zamknij pełny ekran") {
                            if (!editing) { UiState.mapFull.value = false; UiState.clusterTest.value = false }
                        }
                        MapButton(Icons.Rounded.MyLocation, "Wróć do auta") { if (!editing) UiState.recenter.value++ }
                        if (route != null && guide != null) {
                            MapButton(if (voice) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff, if (voice) "Wycisz głos" else "Włącz głos") {
                                if (!editing) Prefs.setNavVoice(!voice)
                            }
                        }
                        Box(Modifier.guide("clusterEdit")) { MapButton(Icons.Rounded.Edit, "Ustaw elementy") { ClusterLayout.editing.value = true } }
                        // widok asystenta (droga z pasami z ADAS)
                        if (!editing && !BuildConfig.PLAY) MapButton(Icons.Rounded.ViewInAr, "Widok asystenta") { Prefs.setClusterView(ClusterView.ADAS) }
                    }
                }

                // dodane widżety
                if ("weather" in ClusterLayout.added) Placed("weather") { RouteWeatherWidget(editing) }
                if ("media" in ClusterLayout.added) {
                    val np = rememberNowPlaying()
                    if (np.title != null || editing) Placed("media") { MiniPlayer(np, editing) }
                }

                val r = route
                if (r != null || editing) {
                    Placed("eta") {
                        val p = prog
                        val remM = p?.remainingM ?: r?.distanceM ?: 8400.0
                        val remS = p?.remainingS ?: r?.durationS ?: 720.0
                        Row(
                            Modifier.clip(RoundedCornerShape(18.dp)).background(CarColors.Panel.copy(alpha = 0.94f))
                                .padding(horizontal = 18.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (p?.arrived == true) {
                                Text(if (r?.finalDest != null) "Jesteś na parkingu" else "Jesteś na miejscu", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            } else {
                                Text(formatEta(remS), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = accent)
                                Text("${(remS / 60).roundToInt()} min · ${formatDistance(remM)}", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                                val jam = if (r != null) rememberTrafficDelay(r.id) else 0
                                if (jam >= 60) Text("korki +${(jam / 60.0).roundToInt()} min", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = trafficColor(jam))
                            }
                            if (!editing && r != null && p?.arrived != true) ParkButton(38.dp)
                            RoundIconButton(Icons.Rounded.Close, "Zakończ trasę", 38.dp, {
                                if (!editing) pl.mati.carlauncher.data.RouteRepository.cancel(ctx)
                            })
                        }
                    }
                }
            }
        }
    }
}

/** Pasek trybu ustawiania elementów (na radiu, nie ściskany). */
@Composable
private fun LayoutEditorBar() {
    val sel by ClusterLayout.selected.collectAsState()
    val it = ClusterLayout.get(sel)
    var top by remember { androidx.compose.runtime.mutableStateOf(true) }
    var adding by remember { androidx.compose.runtime.mutableStateOf(false) }
    Box(Modifier.fillMaxSize().padding(vertical = 14.dp), contentAlignment = if (top) Alignment.TopCenter else Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth(0.96f).clip(RoundedCornerShape(24.dp)).carSurface(RoundedCornerShape(24.dp), CarColors.Panel, heavy = true)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ClusterLayout.names().forEach { (k, n) -> CarChip(n, sel == k, { ClusterLayout.selected.value = k }) }
            }
            // Dodaj widżet: lista widżetów, których jeszcze nie ma na liczniku
            if (adding) Row(
                Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val free = ClusterLayout.OPTIONAL.filterKeys { k -> k !in ClusterLayout.added }
                if (free.isEmpty()) Text("Wszystkie widżety są już na liczniku", fontSize = 17.sp, color = CarColors.Muted)
                free.forEach { (k, n) -> CarChip("+ $n", false, { ClusterLayout.add(k); adding = false }) }
            }
            Row(
                Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(if (sel == "car") "Przeciągnij auto w dowolne miejsce" else "Przeciągnij elementy palcem", fontSize = 17.sp, color = CarColors.Muted)
                RoundIconButton(Icons.Rounded.Remove, "Mniejszy", 48.dp, { ClusterLayout.resize(sel, -0.1f) })
                Text(String.format(PL, "%.1f×", it.s), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                RoundIconButton(Icons.Rounded.Add, "Większy", 48.dp, { ClusterLayout.resize(sel, 0.1f) })
                if (sel in ClusterLayout.OPTIONAL) SecondaryButton("Usuń widżet", { ClusterLayout.remove(sel) }, height = 48.dp)
                SecondaryButton(if (adding) "Zamknij listę" else "Dodaj widżet", { adding = !adding }, height = 48.dp, icon = if (adding) null else Icons.Rounded.Add)
                RoundIconButton(Icons.Rounded.SwapVert, if (top) "Pasek na dół" else "Pasek do góry", 48.dp, { top = !top })
                SecondaryButton("Domyślne", { ClusterLayout.reset(); UiState.recenter.value++ }, height = 48.dp)
                PrimaryButton("Gotowe", { ClusterLayout.save(); ClusterLayout.editing.value = false; UiState.recenter.value++ })
            }
        }
    }
}

/** Pasek ustawiania elementów nowego licznika (na radiu, nie ściskany); można go przenieść na dół. */
@Composable
private fun TeslaEditorBar() {
    val sel by TeslaLayout.selected.collectAsState()
    val it = TeslaLayout.get(sel)
    var top by remember { androidx.compose.runtime.mutableStateOf(true) }
    Box(Modifier.fillMaxSize().padding(vertical = 14.dp), contentAlignment = if (top) Alignment.TopCenter else Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth(0.96f).clip(RoundedCornerShape(24.dp)).carSurface(RoundedCornerShape(24.dp), CarColors.Panel, heavy = true)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TeslaLayout.DEFS.forEach { (k, d) -> CarChip(d.name, sel == k, { TeslaLayout.selected.value = k }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (sel == "car") {
                    Text("Przeciągnij auto w górę / w dół", fontSize = 17.sp, color = CarColors.Muted)
                } else {
                    Text("Przeciągnij palcem", fontSize = 17.sp, color = CarColors.Muted)
                    RoundIconButton(Icons.Rounded.Remove, "Mniejszy", 48.dp, { TeslaLayout.resize(sel, -0.1f) })
                    Text(String.format(PL, "%.1f×", it.s), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    RoundIconButton(Icons.Rounded.Add, "Większy", 48.dp, { TeslaLayout.resize(sel, 0.1f) })
                    SecondaryButton(if (it.hidden) "Pokaż" else "Ukryj", { TeslaLayout.toggleHidden(sel) }, height = 48.dp)
                }
                RoundIconButton(Icons.Rounded.SwapVert, if (top) "Pasek na dół" else "Pasek do góry", 48.dp, { top = !top })
                SecondaryButton("Domyślne", { TeslaLayout.reset(); UiState.recenter.value++ }, height = 48.dp)
                PrimaryButton("Gotowe", { TeslaLayout.save(); TeslaLayout.editing.value = false; UiState.recenter.value++ })
            }
        }
    }
}

/** Okrągły przycisk z tłem – widoczny na jasnej i ciemnej mapie. */
@Composable
private fun MapButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(54.dp).clip(androidx.compose.foundation.shape.CircleShape).background(CarColors.Panel.copy(alpha = 0.92f))
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Icon(icon, label, tint = CarColors.Text, modifier = Modifier.size(30.dp)) }
}

/** Wzór: koła i kwadrat – na liczniku mają wyglądać okrągło i kwadratowo. */
@Composable
private fun ClusterPattern() {
    val accent = LocalAccent.current
    Canvas(Modifier.fillMaxSize()) {
        val r = min(size.width, size.height) * 0.32f
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(accent, r, c, style = Stroke(width = 8f))
        drawCircle(accent.copy(alpha = 0.5f), r * 0.55f, c, style = Stroke(width = 6f))
        drawRect(Color.Red, Offset(c.x - r * 0.38f, c.y - r * 0.38f), androidx.compose.ui.geometry.Size(r * 0.76f, r * 0.76f), style = Stroke(width = 6f))
        for (k in listOf(0.18f, 0.82f)) drawCircle(accent, size.height * 0.1f, Offset(size.width * k, c.y), style = Stroke(width = 6f))
    }
}

@Composable
private fun ClusterControls(f: Float) {
    Box(Modifier.fillMaxSize().padding(bottom = 26.dp), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.clip(RoundedCornerShape(26.dp)).carSurface(RoundedCornerShape(26.dp), CarColors.Panel, heavy = true).padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Patrz na licznik: koła mają być okrągłe, kwadrat kwadratowy", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            val ui by Prefs.clusterUiScale.collectAsState()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Proporcje", fontSize = 17.sp, color = CarColors.Muted)
                RoundIconButton(Icons.Rounded.Remove, "Mniej", 52.dp, { Prefs.setClusterStretch(f - 0.05f) })
                Text(if (f <= 1.01f) "wył." else String.format(PL, "%.2f×", f), fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = Condensed)
                RoundIconButton(Icons.Rounded.Add, "Więcej", 52.dp, { Prefs.setClusterStretch(f + 0.05f) })
                Text("Wielkość", fontSize = 17.sp, color = CarColors.Muted)
                RoundIconButton(Icons.Rounded.Remove, "Mniejsze", 52.dp, { Prefs.setClusterUiScale(ui - 0.1f) })
                Text(String.format(PL, "%.1f×", ui), fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = Condensed)
                RoundIconButton(Icons.Rounded.Add, "Większe", 52.dp, { Prefs.setClusterUiScale(ui + 0.1f) })
                PrimaryButton("Gotowe", { UiState.clusterTest.value = false })
            }
        }
    }
}

/** Pomiar płynności: co 30 s do dziennika średnia liczba klatek i najdłuższe przycięcie. */
@Composable
private fun FrameMeter(name: String) {
    androidx.compose.runtime.LaunchedEffect(name) {
        var start = 0L
        var last = 0L
        var n = 0
        var slow = 0
        var worst = 0L
        while (true) {
            val t = androidx.compose.runtime.withFrameNanos { it }
            if (last != 0L) {
                val d = t - last
                n++
                if (d > 50_000_000L) slow++
                if (d > worst) worst = d
            } else start = t
            last = t
            if (t - start > 30_000_000_000L) {
                pl.mati.carlauncher.data.Diag.log("Płynność ($name): ${n * 1_000_000_000L / (t - start)} kl./s, przycięcia: $slow, najdłuższe ${worst / 1_000_000} ms")
                start = t; n = 0; slow = 0; worst = 0
            }
        }
    }
}
