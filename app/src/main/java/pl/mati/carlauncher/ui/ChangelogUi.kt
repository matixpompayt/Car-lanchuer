package pl.mati.carlauncher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.CarRepair
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import pl.mati.carlauncher.data.Highlights
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.carlauncher.BuildConfig
import pl.mati.carlauncher.data.Changelog

/** Tytuł i punkty jednego wydania. */
@Composable
fun ChangelogPoints(e: Changelog.Entry, size: TextUnit = 18.sp) {
    val accent = LocalAccent.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        e.shownTitle?.let { Text(it, fontSize = size * 1.15f, fontWeight = FontWeight.SemiBold, color = CarColors.Text) }
        e.shownPoints.forEach { p ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("•", fontSize = size, color = accent, fontWeight = FontWeight.Bold)
                Text(p, fontSize = size, color = CarColors.Text2)
            }
        }
    }
}

/** Karta wersji na liście zmian. */
@Composable
fun ChangelogCard(e: Changelog.Entry, badge: String? = null, fresh: Boolean = false) {
    val accent = LocalAccent.current
    val current = e.version == BuildConfig.VERSION_NAME
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).carSurface(RoundedCornerShape(20.dp), CarColors.Card)
            .then(if (current || fresh) Modifier.border(1.5.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(20.dp)) else Modifier)
            .padding(horizontal = 22.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("CAR OS ${e.version}", fontSize = 15.sp, color = CarColors.Muted, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
            e.date?.let { Text(it, fontSize = 15.sp, color = CarColors.Dim) }
            (badge ?: if (current) "ZAINSTALOWANA" else null)?.let {
                Text(
                    it, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = accent,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(accent.copy(alpha = 0.14f)).padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }
        ChangelogPoints(e)
    }
}

/**
 * Raz po aktualizacji, tylko na postoju: 1–3 karty z najważniejszymi nowościami i przyciskiem, który od razu
 * dodaje albo pokazuje funkcję. Pełna lista zmian schowana pod „Drobne zmiany i poprawki”.
 */
@Composable
fun WhatsNewOverlay() {
    val e by Changelog.whatsNew.collectAsState()
    val tutorial by Guide.current.collectAsState()
    val news = e ?: return
    val parked = rememberParked()
    // otwarte ręcznie z Ustawień pokazuje się od razu
    AnimatedVisibility((parked || news.browse) && tutorial == null, enter = fadeIn() + scaleIn(initialScale = 0.97f), exit = fadeOut()) { NewsScreen(news) }
}

@Composable
internal fun NewsScreen(news: Changelog.News) {
    val cards = news.highlights.take(3)
    var list by remember { mutableStateOf(cards.isEmpty()) }
    val th = CarColors.theme
    val wall by pl.mati.carlauncher.data.Prefs.wallpaper.collectAsState()
    androidx.activity.compose.BackHandler { if (list && cards.isNotEmpty()) list = false else Changelog.markSeen() }
    Box(
        Modifier.fillMaxSize().background(themeBackground(th, wall))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        ThemeScenery(th)
        Column(
            Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 36.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Co nowego", fontSize = 44.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "CAR OS ${BuildConfig.VERSION_NAME}" + if (news.fresh > 1) ", zmiany z ${news.fresh} wersji" else "",
                        fontSize = 19.sp, color = CarColors.Text2,
                    )
                }
                PrimaryButton("Jedziemy", { Changelog.markSeen() })
            }
            if (list) NewsList(news, Modifier.weight(1f)) else Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                BigHighlight(cards[0], Modifier.weight(1.5f).fillMaxHeight()) { list = true }
                if (cards.size > 1) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    cards.drop(1).forEach { SmallHighlight(it, Modifier.weight(1f).fillMaxWidth()) { list = true } }
                }
            }
            if (cards.isNotEmpty()) SecondaryButton(if (list) "Wróć do nowości" else "Drobne zmiany i poprawki", { list = !list }, Modifier.fillMaxWidth(), height = 58.dp)
        }
    }
}

/** Wszystkie wersje: na górze to, co doszło od ostatniej aktualizacji. */
@Composable
private fun NewsList(news: Changelog.News, modifier: Modifier) {
    val fresh = news.fresh.coerceIn(0, news.entries.size)
    LazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!news.browse) items(news.highlights.drop(3)) { h -> SettingRow(h.title, h.text) { HighlightButton(h) {} } }
        if (fresh > 0) {
            item { SectionLabel("Nowe w tej aktualizacji") }
            items(news.entries.take(fresh)) { ChangelogCard(it, fresh = true) }
            if (fresh < news.entries.size) item { SectionLabel("Wcześniejsze wersje") }
        }
        items(news.entries.drop(fresh)) { ChangelogCard(it) }
    }
}

private fun icon(id: String) = when (id) {
    "store" -> Icons.Rounded.Storefront
    "history" -> Icons.Rounded.History
    "screens" -> Icons.Rounded.Dashboard
    "alarms" -> Icons.Rounded.ReportProblem
    "parking" -> Icons.Rounded.LocalParking
    "abroad" -> Icons.Rounded.Public
    "hotspot" -> Icons.Rounded.WifiTethering
    "tutorial" -> Icons.Rounded.School
    "tips" -> Icons.Rounded.Lightbulb
    "setup", "welcome" -> Icons.Rounded.DirectionsCar
    "lang" -> Icons.Rounded.Translate
    "settings" -> Icons.Rounded.Search
    "weather" -> Icons.Rounded.AcUnit
    "media" -> Icons.Rounded.MusicNote
    "widgets" -> Icons.Rounded.Widgets
    else -> Icons.Rounded.Navigation
}

/** Przycisk karty: dodaje widżet na licznik albo otwiera funkcję. */
@Composable
private fun HighlightButton(h: Highlights.Item, modifier: Modifier = Modifier, onList: () -> Unit) {
    val label = h.action ?: return
    remember { ClusterLayout.load(); 0 }
    val widget = h.id == "weather" || h.id == "media"
    val done = widget && h.id in ClusterLayout.added
    fun act() {
        when (h.id) {
            "weather", "media" -> if (!done) { ClusterLayout.add(h.id); Toaster.show("${h.title}: dodane na licznik (widok klasyczny)") }
            "store" -> { Changelog.markSeen(); UiState.go(Screen.STORE) }
            "history" -> onList()
            "abroad" -> { Changelog.markSeen(); UiState.openSettings("abroad") }
            "hotspot" -> { Changelog.markSeen(); UiState.openSettings("conn") }
            "parking" -> { Changelog.markSeen(); UiState.go(Screen.NAV) }
            "alarms" -> { Changelog.markSeen(); UiState.openSettings("alarm") }
            "widgets" -> { Changelog.markSeen(); ClusterLayout.editing.value = true; UiState.mapFull.value = true }
            "tutorial" -> { Changelog.markSeen(); Guide.startTutorial() }
            "setup", "welcome" -> { Changelog.markSeen(); UiState.openSetup(0) }
            "lang" -> { Changelog.markSeen(); UiState.openSettings("lang") }
            "settings" -> { Changelog.markSeen(); UiState.openSettings("look") }
        }
    }
    // w kolorze akcentu – na każdym motywie odcina się od karty
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(if (CarColors.theme.pill || GlassUi.on) 29.dp else CarColors.theme.radius(18.dp))
    Row(
        modifier.height(58.dp).clip(shape).background(accent.copy(alpha = 0.18f)).clickable { act() }.padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        if (done) Icon(Icons.Rounded.Check, null, tint = CarColors.Text, modifier = Modifier.size(24.dp))
        Text(if (done) "Dodane" else label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = CarColors.Text)
    }
}

@Composable
private fun BigHighlight(h: Highlights.Item, modifier: Modifier, onList: () -> Unit) {
    val shape = RoundedCornerShape(CarColors.theme.radius(30.dp))
    Column(modifier.clip(shape).carSurface(shape, CarColors.Card)) {
        Box(Modifier.weight(1f).fillMaxWidth().background(CarColors.MapBg), contentAlignment = Alignment.Center) {
            if (h.id == "weather") WeatherArt() else if (h.id == "tutorial") TutorialArt() else if (h.id == "store") StoreArt() else if (h.id == "alarms") AlarmArt()
            else Icon(icon(h.id), null, tint = LocalAccent.current, modifier = Modifier.size(130.dp))
        }
        Row(Modifier.padding(horizontal = 28.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(h.title, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text(h.text, fontSize = 19.sp, lineHeight = 26.sp, color = CarColors.Text2)
            }
            HighlightButton(h, onList = onList)
        }
    }
}

@Composable
private fun SmallHighlight(h: Highlights.Item, modifier: Modifier, onList: () -> Unit) {
    val shape = RoundedCornerShape(CarColors.theme.radius(30.dp))
    Column(modifier.clip(shape).carSurface(shape, CarColors.Card).padding(22.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconBadge(icon(h.id), 68.dp)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(h.title, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text(h.text, fontSize = 18.sp, lineHeight = 24.sp, color = CarColors.Text2)
            }
        }
        HighlightButton(h, Modifier.fillMaxWidth(), onList)
    }
}

/** Półka z aplikacjami do auta: muzyka, radio, podcasty, nawigacja, mapy i diagnostyka. */
@Composable
private fun StoreArt() {
    val apps = listOf(
        Triple(Icons.Rounded.MusicNote, Color(0xFF2FBF71), Color(0xFF13804A)), Triple(Icons.Rounded.Navigation, Color(0xFF4DA3FF), Color(0xFF1E5FD0)),
        Triple(Icons.Rounded.Radio, Color(0xFFFFA94D), Color(0xFFE0661A)), Triple(Icons.Rounded.Podcasts, Color(0xFFB07BFF), Color(0xFF6A36D9)),
        Triple(Icons.Rounded.Map, Color(0xFF3CC8C8), Color(0xFF15807F)), Triple(Icons.Rounded.CarRepair, Color(0xFFFF7B7B), Color(0xFFC9343B)),
    )
    Column(verticalArrangement = Arrangement.spacedBy(26.dp)) {
        apps.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                row.forEach { (ic, a, b) ->
                    Box(
                        Modifier.size(104.dp).clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(a, b)))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(28.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(ic, null, tint = Color.White, modifier = Modifier.size(56.dp)) }
                }
            }
        }
    }
}

/** Pasek pogody po drodze (jak w widżecie). */
@Composable
private fun WeatherArt() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf(Triple(3, "4°", "teraz"), Triple(3, "3°", "12 km"), Triple(61, "2°", "25 km"), Triple(71, "0°", "38 km"), Triple(71, "−1°", "cel")).forEach { (c, t, km) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(weatherIcon(c), null, tint = if (c == 3) CarColors.Text2 else CarColors.RainText, modifier = Modifier.size(42.dp))
                Text(t, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text(km, fontSize = 17.sp, color = CarColors.Text2)
            }
        }
    }
}

/** Miniatura samouczka: przygaszony ekran i podświetlony przycisk z kartą. */
@Composable
private fun TutorialArt() {
    val accent = LocalAccent.current
    val card = CarColors.Card2
    val line = CarColors.Track
    val text = CarColors.Text
    val bg = CarColors.BgDeep
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize().padding(26.dp)) {
        val h = size.height
        val w = (h * 16f / 9f).coerceAtMost(size.width)
        val x = (size.width - w) / 2
        fun rr(l: Float, t: Float, ww: Float, hh: Float, c: Color, r: Float = 0.05f) =
            drawRoundRect(c, Offset(x + l * w, t * h), Size(ww * w, hh * h), CornerRadius(r * h))
        rr(0f, 0f, 1f, 1f, bg, 0.08f)
        rr(0.02f, 0.05f, 0.06f, 0.9f, card)
        rr(0.1f, 0.05f, 0.54f, 0.9f, card)
        rr(0.66f, 0.05f, 0.32f, 0.43f, card)
        rr(0.66f, 0.52f, 0.32f, 0.43f, card)
        rr(0.3f, 0.05f, 0.03f, 0.9f, line, 0f)
        rr(0.1f, 0.4f, 0.54f, 0.05f, line, 0f)
        val c = Offset(x + 0.585f * w, 0.28f * h)
        drawCircle(card, 0.085f * h, c)
        drawCircle(accent, 0.105f * h, c, style = Stroke(0.02f * h))
        rr(0.17f, 0.28f, 0.33f, 0.48f, text, 0.06f)
        rr(0.2f, 0.36f, 0.2f, 0.06f, bg, 0.02f)
        rr(0.2f, 0.46f, 0.27f, 0.035f, bg.copy(alpha = 0.5f), 0.02f)
        rr(0.2f, 0.53f, 0.22f, 0.035f, bg.copy(alpha = 0.5f), 0.02f)
        rr(0.32f, 0.62f, 0.15f, 0.09f, bg, 0.045f)
    }
}

/** Tło motywu (karbon, neon, Miami) przygaszone, żeby napisy przywitania i nowości były czytelne. */
@Composable
internal fun ThemeScenery(th: SysTheme) {
    when (th.bg) {
        BgStyle.SPORT -> CarbonPattern()
        BgStyle.RETRO -> RetroBackground()
        BgStyle.MIAMI -> MiamiBackground()
        else -> return
    }
    if (th.bg != BgStyle.SPORT) Box(Modifier.fillMaxSize().background(CarColors.BgDeep.copy(alpha = 0.62f)))
}
