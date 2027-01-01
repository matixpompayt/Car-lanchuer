package pl.mati.carlauncher.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import pl.mati.carlauncher.data.ForecastRepository
import pl.mati.carlauncher.data.LocationRepository
import pl.mati.carlauncher.data.NavRepository
import pl.mati.carlauncher.data.RouteRepository
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.SpeedLimitRepository
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import java.util.Calendar
import kotlin.math.roundToInt

/** Opóźnienie przez korki jeszcze przed autem (s) dla bieżącej trasy; 0 – brak danych. */
@Composable
fun rememberTrafficDelay(routeId: Long): Int {
    val info by pl.mati.carlauncher.data.TrafficRepository.info.collectAsState()
    val along by RouteRepository.alongNow.collectAsState()
    val i = info ?: return 0
    if (i.routeId != routeId) return 0
    return pl.mati.carlauncher.data.TrafficRepository.delayAhead(along)
}

fun trafficColor(delayS: Int): androidx.compose.ui.graphics.Color = when {
    delayS >= 15 * 60 -> androidx.compose.ui.graphics.Color(0xFFE5483F)
    delayS >= 5 * 60 -> androidx.compose.ui.graphics.Color(0xFFF26B1D)
    else -> androidx.compose.ui.graphics.Color(0xFFF5A623)
}

fun formatDistance(m: Double): String =
    if (m >= 1000) "${(m / 1000).toFloat().pl1()} km" else "${(m / 10).roundToInt() * 10} m"

fun formatEta(secondsFromNow: Double): String {
    val c = Calendar.getInstance()
    c.add(Calendar.SECOND, secondsFromNow.roundToInt())
    return formatTime(c.timeInMillis)
}

@Composable
fun MapCard(
    modifier: Modifier, full: Boolean = false, showSpeed: Boolean = true, radius: androidx.compose.ui.unit.Dp = 24.dp,
    topPad: androidx.compose.ui.unit.Dp = 0.dp, bottomPad: androidx.compose.ui.unit.Dp = 0.dp,
    /** Odtwarzacz w dolnym pasku w czasie nawigacji (motyw Pełna mapa). */
    mediaInBar: Boolean = false,
) {
    // mapa na pełnym ekranie – tu tylko puste tło (jedna mapa naraz)
    val mapFull by UiState.mapFull.collectAsState()
    if (mapFull && !full) {
        CarCard(modifier, color = CarColors.MapBg, radius = radius) {}
        return
    }
    val googleNav by NavRepository.state.collectAsState()
    val guide by pl.mati.carlauncher.data.Guidance.state.collectAsState()
    val route by RouteRepository.route.collectAsState()
    // gdy prowadzi CAR OS – baner CAR OS zamiast powiadomienia Map Google
    val nav = if (guide != null) null else googleNav
    val prog by RouteRepository.progress.collectAsState()
    val ctx = LocalContext.current
    val accent = LocalAccent.current

    val engine by Prefs.mapEngine.collectAsState()
    CarCard(modifier.guide("map"), color = CarColors.MapBg, radius = radius) {
        if (engine == "osm") OsmMap(Modifier.fillMaxSize()) else VectorMap(Modifier.fillMaxSize(), full)

        // Następny manewr (z powiadomienia Map Google / Waze)
        nav?.let { n ->
            val icon = remember(n.icon) { n.icon?.asImageBitmap() }
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp + topPad, bottom = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .carSurface(RoundedCornerShape(18.dp), CarColors.Overlay, heavy = true)
                    .clickable { Launch.navigation(ctx) }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)).background(accent),
                    contentAlignment = Alignment.Center,
                ) {
                    if (icon != null) {
                        Image(icon, null, modifier = Modifier.size(42.dp), colorFilter = ColorFilter.tint(CarColors.Bg))
                    } else {
                        Icon(Icons.Rounded.Navigation, null, tint = CarColors.Bg, modifier = Modifier.size(36.dp))
                    }
                }
                Column {
                    Text(n.primary, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    n.secondary?.let {
                        Text(it, fontSize = 19.sp, color = CarColors.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        guide?.let { g ->
            GuidanceBanner(g, Modifier.align(Alignment.TopCenter).padding(start = 16.dp, end = 16.dp, top = 16.dp + topPad, bottom = 16.dp).fillMaxWidth())
        }
        val bannerUp = nav != null || guide != null
        // pasy ruchu wydłużają baner – elementy pod nim zjeżdżają niżej
        val belowBanner by androidx.compose.animation.core.animateDpAsState(
            when {
                guide?.lanes != null && guide?.arrived != true -> 128.dp + LaneStripHeight
                bannerUp -> 128.dp
                else -> 16.dp
            },
            androidx.compose.animation.core.tween(260), label = "belowBanner",
        )

        // Ograniczenie prędkości (OSM) + aktualna prędkość
        Column(
            Modifier.align(Alignment.TopStart).padding(top = belowBanner + topPad, start = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showSpeed) SpeedLimitBadge(Modifier)
        }

        // Pogoda na trasie
        val rw by ForecastRepository.routeWeather.collectAsState()
        rw?.let { w ->
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    // z banerem manewru etykieta schodzi na wysokość przycisków mapy – staje obok nich
                    .padding(top = belowBanner + topPad, end = if (bannerUp) 84.dp else 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (w.rain) CarColors.RainBg.copy(alpha = 0.92f) else CarColors.Overlay)
                    .clickable { UiState.go(Screen.WEATHER) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(routeWxIcon(w), null, tint = if (w.rain) CarColors.RainText else if (w.kind == "frost") androidx.compose.ui.graphics.Color(0xFF7FC8FF) else CarColors.Green, modifier = Modifier.size(22.dp))
                Text(w.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = if (bannerUp) 300.dp else 420.dp))
            }
        }

        // Dolny pasek: cel + przyjazd albo szukaj
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + bottomPad)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .carSurface(RoundedCornerShape(18.dp), CarColors.Overlay, heavy = true)
                .clickable { if (route == null || guide != null) UiState.go(Screen.NAV) else Launch.navigation(ctx) }
                .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val r = route
            val p = prog
            when {
                r != null -> {
                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                        if (p?.arrived == true) {
                            Text(if (r.finalDest != null) "Jesteś na parkingu" else "Jesteś na miejscu", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        } else {
                            val remM = p?.remainingM ?: r.distanceM
                            val remS = p?.remainingS ?: r.durationS
                            val jam = rememberTrafficDelay(r.id)
                            Text(
                                androidx.compose.ui.text.buildAnnotatedString {
                                    append(pl.mati.carlauncher.data.Lang.tr("${formatEta(remS)} przyjazd"))
                                    if (jam >= 60) {
                                        pushStyle(androidx.compose.ui.text.SpanStyle(color = trafficColor(jam)))
                                        append(pl.mati.carlauncher.data.Lang.tr("  ·  korki +${(jam / 60.0).roundToInt()} min"))
                                        pop()
                                    }
                                },
                                fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            )
                            Text(
                                "${(remS / 60).roundToInt()} min · ${formatDistance(remM)} · ${r.dest.name}",
                                fontSize = 16.sp, color = CarColors.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (mediaInBar) BarMedia(Modifier.weight(1.5f))
                    if (p?.arrived != true) ParkButton(46.dp)
                    if (guide != null) {
                        val voice by Prefs.navVoice.collectAsState()
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).carSurface(CircleShape, CarColors.Raised).clickable { Prefs.setNavVoice(!voice) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (voice) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                if (voice) "Wycisz głos" else "Włącz głos", tint = if (voice) CarColors.Text else CarColors.Muted, modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).carSurface(CircleShape, CarColors.Raised).clickable { RouteRepository.cancel(ctx) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Close, "Zakończ trasę", tint = CarColors.Text, modifier = Modifier.size(26.dp)) }
                }
                nav?.extra != null -> {
                    Text(nav?.extra ?: "", fontSize = 20.sp, modifier = Modifier.weight(1f).padding(vertical = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (mediaInBar) BarMedia(Modifier.weight(1.5f))
                    Icon(Icons.Rounded.Navigation, "Nawigacja", tint = accent, modifier = Modifier.padding(end = 10.dp).size(28.dp))
                }
                else -> {
                    Icon(Icons.Rounded.Search, null, tint = CarColors.Muted, modifier = Modifier.size(26.dp))
                    Text("Dokąd jedziemy?", fontSize = 20.sp, color = CarColors.Muted, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
                    Icon(Icons.Rounded.Navigation, "Nawigacja", tint = accent, modifier = Modifier.padding(end = 10.dp).size(28.dp))
                }
            }
        }
    }
}

/** Mały odtwarzacz w pasku przyjazdu: okładka, tytuł i przyciski. */
@Composable
private fun BarMedia(modifier: Modifier) {
    val m = rememberNowPlaying()
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(CarColors.Raised.copy(alpha = 0.6f))
            .clickable { UiState.go(Screen.MUSIC) }.padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AlbumArt(m.art, 44.dp, 10.dp)
        Column(Modifier.weight(1f)) {
            Text(pl.mati.carlauncher.data.Lang.raw(m.title) ?: "Nic nie gra", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pl.mati.carlauncher.data.Lang.raw(m.artist ?: m.appName) ?: "Dotknij, aby wybrać źródło", fontSize = 14.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoundIconButton(Icons.Rounded.SkipPrevious, "Poprzedni", 44.dp, { Player.previous(m) })
        RoundIconButton(
            if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (m.playing) "Pauza" else "Odtwórz", 44.dp,
            { Player.playPause(m) }, filled = true,
        )
        RoundIconButton(Icons.Rounded.SkipNext, "Następny", 44.dp, { Player.next(m) })
    }
}

/** Znak ograniczenia prędkości jak na drodze; pod nim prędkość auta (czerwona po przekroczeniu). */
@Composable
fun SpeedLimitBadge(modifier: Modifier) {
    val on by Prefs.speedLimits.collectAsState()
    val lim by SpeedLimitRepository.limit.collectAsState()
    val over by SpeedLimitRepository.over.collectAsState()
    val gps by LocationRepository.gpsSpeed.collectAsState()
    if (!on || lim == null) return
    val pulse = if (over) {
        val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "sl")
        val f by t.animateFloat(1f, 1.12f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(450), androidx.compose.animation.core.RepeatMode.Reverse), label = "slf")
        f
    } else 1f
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(74.dp)
                .graphicsLayer { scaleX = pulse; scaleY = pulse }
                .clip(CircleShape)
                .background(Color.White)
                .border(9.dp, Color(0xFFE0262B), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(lim.toString(), color = Color(0xFF111111), fontWeight = FontWeight.Bold, fontSize = if (lim!! >= 100) 26.sp else 30.sp)
        }
        val est by SpeedLimitRepository.estimated.collectAsState()
        if (est) Text("wg przepisów", fontSize = 12.sp, color = CarColors.Text2, modifier = Modifier.clip(RoundedCornerShape(8.dp)).carSurface(RoundedCornerShape(8.dp), CarColors.Overlay, heavy = true).padding(horizontal = 6.dp, vertical = 2.dp))
        gps?.let { v ->
            Box(
                Modifier.clip(RoundedCornerShape(12.dp)).background(if (over) Color(0xFFE0262B) else CarColors.Overlay).padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text("$v km/h", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}

/** Mapa OSM (osmdroid): ciemna, śledzi auto, rysuje wyznaczoną trasę. */
@Composable
private fun OsmMap(modifier: Modifier) {
    val ctx = LocalContext.current
    val lifecycle = (ctx as? ComponentActivity)?.lifecycle
    val accent = LocalAccent.current
    val route by RouteRepository.route.collectAsState()
    val plan by RouteRepository.plan.collectAsState()

    val holder = remember {
        val map = MapView(ctx)
        val me = MyLocationNewOverlay(GpsMyLocationProvider(ctx), map)
        val casing = Polyline(map).apply {
            outlinePaint.color = android.graphics.Color.rgb(10, 12, 15)
            outlinePaint.strokeWidth = 22f
            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
            outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
            outlinePaint.isAntiAlias = true
        }
        val line = Polyline(map).apply {
            outlinePaint.strokeWidth = 13f
            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
            outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
            outlinePaint.isAntiAlias = true
        }
        val dest = Polyline(map).apply {
            outlinePaint.color = android.graphics.Color.WHITE
            outlinePaint.strokeWidth = 26f
            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
        }
        map.apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERT_COLORS)
            overlayManager.tilesOverlay.setLoadingBackgroundColor(android.graphics.Color.rgb(17, 22, 28))
            overlayManager.tilesOverlay.setLoadingLineColor(android.graphics.Color.rgb(29, 36, 45))
            controller.setZoom(16.0)
            LocationRepository.location.value?.let { controller.setCenter(GeoPoint(it.latitude, it.longitude)) }
            me.enableMyLocation()
            me.enableFollowLocation()
            overlays.add(casing)
            overlays.add(line)
            overlays.add(dest)
            overlays.add(me)
        }
        MapParts(map, me, casing, line, dest, ArrayList())
    }

    holder.line.outlinePaint.color = accent.toArgb()
    // dzień: zwykła jasna mapa, noc: odwrócone kolory
    val lightMap = CarColors.isLight
    LaunchedEffect(lightMap) {
        holder.map.overlayManager.tilesOverlay.setColorFilter(if (lightMap) null else TilesOverlay.INVERT_COLORS)
        holder.map.invalidate()
    }

    // Trasa: rysowanie + podgląd całej trasy, potem powrót do śledzenia auta
    LaunchedEffect(route?.id) {
        val r = route
        if (r == null || r.points.size < 2) {
            holder.casing.setPoints(emptyList())
            holder.line.setPoints(emptyList())
            holder.dest.setPoints(emptyList())
            holder.map.invalidate()
            holder.me.enableFollowLocation()
            return@LaunchedEffect
        }
        holder.casing.setPoints(r.points)
        holder.line.setPoints(r.points)
        holder.dest.setPoints(listOf(r.dest.point, GeoPoint(r.dest.lat + 0.000001, r.dest.lon)))
        if (r.rerouted) {
            holder.map.invalidate()
            return@LaunchedEffect
        }
        holder.me.disableFollowLocation()
        holder.map.post {
            try {
                holder.map.zoomToBoundingBox(BoundingBox.fromGeoPoints(r.points).increaseByScale(1.25f), true)
            } catch (_: Exception) {
            }
        }
        holder.map.invalidate()
        delay(6000)
        holder.map.controller.setZoom(16.5)
        holder.me.enableFollowLocation()
    }

    // Planowanie: wszystkie warianty, wybrany na wierzchu w kolorze akcentu
    val planKey = plan?.let { p -> p.alternatives.map { it.id } to p.selected }
    LaunchedEffect(planKey, accent) {
        holder.alts.forEach { holder.map.overlays.remove(it) }
        holder.alts.clear()
        val p = plan
        if (p == null || p.alternatives.isEmpty()) {
            if (route == null) holder.me.enableFollowLocation()
            holder.map.invalidate()
            return@LaunchedEffect
        }
        val order = p.alternatives.indices.sortedBy { if (it == p.selected) 1 else 0 }
        for (i in order) {
            val r = p.alternatives[i]
            val sel = i == p.selected
            if (sel) {
                holder.alts += Polyline(holder.map).apply {
                    setPoints(r.points)
                    outlinePaint.color = android.graphics.Color.rgb(10, 12, 15)
                    outlinePaint.strokeWidth = 22f
                    outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                    outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                }
            }
            holder.alts += Polyline(holder.map).apply {
                setPoints(r.points)
                outlinePaint.color = if (sel) accent.toArgb() else android.graphics.Color.rgb(96, 106, 120)
                outlinePaint.strokeWidth = if (sel) 13f else 10f
                outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
                outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
                outlinePaint.isAntiAlias = true
            }
        }
        holder.alts += Polyline(holder.map).apply {
            setPoints(listOf(p.dest.point, GeoPoint(p.dest.lat + 0.000001, p.dest.lon)))
            outlinePaint.color = android.graphics.Color.WHITE
            outlinePaint.strokeWidth = 26f
            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
        }
        holder.alts.forEachIndexed { k, o -> holder.map.overlays.add(k, o) }
        holder.me.disableFollowLocation()
        val all = p.alternatives.flatMap { it.points }
        holder.map.post {
            try { holder.map.zoomToBoundingBox(BoundingBox.fromGeoPoints(all).increaseByScale(1.2f), true) } catch (_: Exception) {}
        }
        holder.map.invalidate()
    }

    // parkingi przy celu: pinezki z numerami jak na liście
    val park by pl.mati.carlauncher.data.ParkNear.state.collectAsState()
    val pins = remember { ArrayList<org.osmdroid.views.overlay.Marker>() }
    LaunchedEffect(park?.spots, park?.selected, park == null) {
        val had = pins.isNotEmpty()
        pins.forEach { holder.map.overlays.remove(it) }
        pins.clear()
        val s = park
        if (s == null || s.spots.isEmpty()) {
            if (had && s == null && plan == null) holder.me.enableFollowLocation()
            holder.map.invalidate()
            return@LaunchedEffect
        }
        val d = ctx.resources.displayMetrics.density
        s.spots.forEachIndexed { i, p ->
            pins += org.osmdroid.views.overlay.Marker(holder.map).apply {
                position = GeoPoint(p.lat, p.lon)
                icon = android.graphics.drawable.BitmapDrawable(ctx.resources, pl.mati.caros.core.ParkPins.bitmap(i + 1, p.fee == false && !p.customers, p.id == s.selected, d))
                setAnchor(org.osmdroid.views.overlay.Marker.ANCHOR_CENTER, org.osmdroid.views.overlay.Marker.ANCHOR_BOTTOM)
                setInfoWindow(null)
                setOnMarkerClickListener { _, _ -> pl.mati.carlauncher.data.ParkNear.select(p.id); true }
            }
        }
        // zaznaczony na wierzchu
        pins.reversed().sortedBy { if (it.position.latitude == s.spots.firstOrNull { q -> q.id == s.selected }?.lat) 1 else 0 }.forEach { holder.map.overlays.add(it) }
        holder.me.disableFollowLocation()
        val sel = s.spots.firstOrNull { it.id == s.selected }
        if (had && sel == null) { holder.map.invalidate(); return@LaunchedEffect }
        val m = 0.0009
        val area = ((if (sel != null) listOf(sel) else s.spots.take(8)).map { GeoPoint(it.lat, it.lon) } + GeoPoint(s.target.lat, s.target.lon))
            .flatMap { listOf(GeoPoint(it.latitude + m, it.longitude + m * 1.6), GeoPoint(it.latitude - m, it.longitude - m * 1.6)) }
        holder.map.post { try { holder.map.zoomToBoundingBox(BoundingBox.fromGeoPoints(area).increaseByScale(1.25f), true) } catch (_: Exception) {} }
        holder.map.invalidate()
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> holder.map.onResume()
                Lifecycle.Event.ON_PAUSE -> holder.map.onPause()
                else -> Unit
            }
        }
        lifecycle?.addObserver(observer)
        if (lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) holder.map.onResume()
        onDispose {
            lifecycle?.removeObserver(observer)
            holder.map.onPause()
            holder.map.onDetach()
        }
    }

    Box(modifier) {
        AndroidView(factory = { holder.map }, modifier = Modifier.fillMaxSize())
        // przycisk: wróć do auta
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .size(52.dp)
                .clip(CircleShape)
                .carSurface(CircleShape, CarColors.Overlay, heavy = true)
                .clickable {
                    holder.me.enableFollowLocation()
                    holder.map.controller.setZoom(16.5)
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.MyLocation, "Moja pozycja", tint = CarColors.Text, modifier = Modifier.size(26.dp)) }
    }
}

private class MapParts(
    val map: MapView,
    val me: MyLocationNewOverlay,
    val casing: Polyline,
    val line: Polyline,
    val dest: Polyline,
    val alts: MutableList<Polyline>,
)
