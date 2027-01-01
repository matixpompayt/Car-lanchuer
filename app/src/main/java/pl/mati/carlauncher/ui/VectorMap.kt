package pl.mati.carlauncher.ui

import pl.mati.caros.core.Model3D
import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.osmdroid.util.GeoPoint
import pl.mati.carlauncher.data.LocationRepository
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.RouteRepository

/**
 * MapView MapLibre + stan (styl gotowy, śledzenie auta).
 * [chase] – licznik w stylu Tesli: kamera nisko za autem (auto przy dole ekranu), zawsze 3D,
 * mapa bez gestów, świecąca trasa.
 */
private class VectorHolder(ctx: Context, val chase: Boolean = false, val renderScale: Float = 1f, val plain: Boolean = false) {
    /** Widok 3D: ustawienie mapy albo zawsze na liczniku. */
    val d3: Boolean get() = chase || Prefs.map3d.value
    val view: MapView
    var map: MapLibreMap? = null
    private var styleRef: Style? = null
    /**
     * Wczytany styl mapy – null, gdy mapa została zamknięta albo wczytuje się nowy styl
     * (stary obiekt wtedy już nie działa i każde jego użycie wywalało aplikację).
     */
    var style: Style?
        get() = styleRef?.takeIf { !released && it.isFullyLoaded }
        set(v) { styleRef = v }
    var ready by mutableStateOf(false)
    private var released = false
    private val density = ctx.resources.displayMetrics.density

    init {
        MapLibre.getInstance(ctx)
        val opts = MapLibreMapOptions.createFromAttributes(ctx, null).textureMode(true)
        // licznik w niższej jakości: mapa rysowana w mniejszym obrazie i powiększana (mniej pikseli dla radia);
        // mniejsza gęstość pikseli mapy = te same napisy, linie i zasięg widoku
        if (renderScale < 0.99f) opts.pixelRatio(ctx.resources.displayMetrics.density * renderScale)
        view = MapView(ctx, opts)
        view.onCreate(null)
        // licznik: równe 30 klatek/s zamiast rwanych 40–60 – radio ma wtedy zapas na resztę ekranu
        if (chase) try { view.setMaximumFps(if (Prefs.clusterSmooth.value) 60 else 30) } catch (_: Exception) {}
        view.getMapAsync { m ->
            map = m
            m.uiSettings.apply {
                // pochylenie tylko przyciskiem 3D/2D – przypadkowy ruch dwoma palcami nie spłaszczy mapy
                isTiltGesturesEnabled = false
                // licznik: mapa tylko jedzie za autem (dotknięcie pokazuje przyciski)
                if (chase) setAllGesturesEnabled(false)
                isLogoEnabled = false
                isCompassEnabled = false
                isAttributionEnabled = true
                attributionGravity = Gravity.BOTTOM or Gravity.START
                setAttributionMargins((18 * density).toInt(), 0, 0, (98 * density).toInt())
            }
            // od pierwszej klatki widok jak przy jeździe (3D, pochylony, za autem)
            LocationRepository.location.value?.let { m.cameraPosition = cameraFor(it) }
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    // ktoś przesuwa / przybliża mapę palcem – puść auto, po chwili wróć samo
                    following = false
                    main.removeCallbacks(autoReturn)
                    if (!previewing) main.postDelayed(autoReturn, AUTO_RETURN_MS)
                }
            }
            // dotknięcie pinezki parkingu = wybór na liście
            m.addOnMapClickListener { ll ->
                if (pl.mati.carlauncher.data.ParkNear.state.value == null || style == null) return@addOnMapClickListener false
                val pt = m.projection.toScreenLocation(ll)
                val r = 22 * density
                val hit = try {
                    m.queryRenderedFeatures(android.graphics.RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), L_PARK).firstOrNull()?.getStringProperty("id")
                } catch (_: Exception) { null } ?: return@addOnMapClickListener false
                pl.mati.carlauncher.data.ParkNear.select(hit)
                true
            }
            loadStyle(ctx)
        }
        // styl mapy się nie wczytał (np. karta SIM jeszcze bez zasięgu po starcie) – spróbuj znowu
        view.addOnDidFailLoadingMapListener { msg ->
            pl.mati.carlauncher.data.Diag.mapState = "błąd: $msg"
            pl.mati.carlauncher.data.Diag.log("Mapa: nie wczytała się – $msg (sieć: ${pl.mati.carlauncher.data.Diag.netDesc})")
            if (!ready) {
                styleTries++
                retryH.removeCallbacks(retry)
                retryH.postDelayed(retry, (3_000L * styleTries).coerceAtMost(30_000L))
            }
        }
    }

    private val appCtx: Context = ctx.applicationContext
    private var styleTries = 0
    private var styleAt = 0L
    private val retryH = android.os.Handler(android.os.Looper.getMainLooper())
    private val retry = Runnable { loadStyle(appCtx) }

    private fun loadStyle(ctx: Context) {
        val m = map ?: return
        if (ready || released) return
        styleAt = android.os.SystemClock.uptimeMillis()
        pl.mati.carlauncher.data.Diag.mapState = "ładuje styl (próba ${styleTries + 1})"
        if (styleTries > 0) pl.mati.carlauncher.data.Diag.log("Mapa: ponawiam wczytanie (próba ${styleTries + 1}, sieć: ${pl.mati.carlauncher.data.Diag.netDesc})")
        m.setStyle(Style.Builder().fromUri(CarMapStyle.STYLE_URL)) { st ->
            if (released) return@setStyle
            val ms = android.os.SystemClock.uptimeMillis() - styleAt
            pl.mati.carlauncher.data.Diag.mapState = "wczytana"
            pl.mati.carlauncher.data.Diag.log("Mapa: wczytana w ${ms} ms (próba ${styleTries + 1}, sieć: ${pl.mati.carlauncher.data.Diag.netDesc})")
            onStyle(ctx, m, st)
        }
    }

    /** Mapa znika z ekranu: anuluj wszystko, co czeka (render auta, ponowienia, powrót kamery). */
    fun release() {
        released = true
        renderGen++
        main.removeCallbacksAndMessages(null)
        retryH.removeCallbacksAndMessages(null)
        try { renderer.shutdownNow() } catch (_: Exception) {}
    }

    /** Internet wrócił – gdy mapa wciąż pusta, wczytaj od razu. */
    fun retryNow() {
        if (released || ready || map == null) return
        retryH.removeCallbacks(retry)
        loadStyle(appCtx)
    }

    @SuppressLint("MissingPermission")
    private fun onStyle(ctx: Context, m: MapLibreMap, st: Style) {
        if (plain) CarMapStyle.plainStyles.add(st)
        CarMapStyle.applyDark(st)
        st.addImage(IMG_EMPTY, android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888))
        val below = CarMapStyle.firstSymbolId(st)
        CarMapStyle.add3dBuildings(st, below, CarColors.isLight)
        CarMapStyle.add2dBuildings(st, below, CarColors.isLight)
        CarMapStyle.addHouseNumbers(st, below, CarColors.isLight)
        CarMapStyle.setHouseNumbers(st, Prefs.mapHouseNumbers.value && !d3 && !noHouseNums)
        initRoads(st)
        st.addSource(GeoJsonSource(SRC_ALTS))
        st.addSource(GeoJsonSource(SRC_ROUTE))
        st.addSource(GeoJsonSource(SRC_DEST))
        fun add(l: org.maplibre.android.style.layers.Layer) { if (below != null) st.addLayerBelow(l, below) else st.addLayer(l) }
        add(
            LineLayer(L_ALTS, SRC_ALTS).withProperties(
                PropertyFactory.lineColor(android.graphics.Color.parseColor("#66717F")),
                PropertyFactory.lineWidth(7f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        // licznik: poświata pod trasą (jak neon)
        if (chase) add(
            LineLayer(L_GLOW, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(Prefs.accent.value),
                PropertyFactory.lineWidth(34f),
                PropertyFactory.lineBlur(22f),
                PropertyFactory.lineOpacity(0.55f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        add(
            LineLayer(L_CASING, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(android.graphics.Color.parseColor("#05070A")),
                PropertyFactory.lineWidth(14f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        add(
            LineLayer(L_ROUTE, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(Prefs.accent.value),
                PropertyFactory.lineWidth(if (chase) 11f else 8.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        // korki na trasie (z TomTom) – nad linią trasy, kolor wg wielkości opóźnienia
        st.addSource(GeoJsonSource(SRC_JAMS))
        add(
            LineLayer(L_JAMS, SRC_JAMS).withProperties(
                PropertyFactory.lineColor(org.maplibre.android.style.expressions.Expression.toColor(org.maplibre.android.style.expressions.Expression.get("c"))),
                PropertyFactory.lineWidth(8.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        add(
            CircleLayer(L_DEST, SRC_DEST).withProperties(
                PropertyFactory.circleRadius(9f),
                PropertyFactory.circleColor(android.graphics.Color.WHITE),
                PropertyFactory.circleStrokeColor(Prefs.accent.value),
                PropertyFactory.circleStrokeWidth(4f),
            ),
        )
        // auto 3D na wierzchu (zawsze przodem do kamery – wybierana klatka z modelu)
        // znaki: światła, STOP, ustąp, przejścia, przejazdy, fotoradary (pod autem)
        SignIcons.KINDS.forEach { k -> st.addImage("sign_$k", SignIcons.bitmap(k, (40 * density).toInt())) }
        st.addSource(GeoJsonSource(SRC_SIGNS))
        st.addLayer(
            org.maplibre.android.style.layers.SymbolLayer(L_SIGNS, SRC_SIGNS).withProperties(
                PropertyFactory.iconImage(org.maplibre.android.style.expressions.Expression.concat(
                    org.maplibre.android.style.expressions.Expression.literal("sign_"),
                    org.maplibre.android.style.expressions.Expression.get("k"),
                )),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconSize(
                    org.maplibre.android.style.expressions.Expression.interpolate(
                        org.maplibre.android.style.expressions.Expression.linear(), org.maplibre.android.style.expressions.Expression.zoom(),
                        org.maplibre.android.style.expressions.Expression.stop(14.5, 0.45),
                        org.maplibre.android.style.expressions.Expression.stop(17, 0.8),
                        org.maplibre.android.style.expressions.Expression.stop(19, 1.15),
                    ),
                ),
            ).also { it.minZoom = 14.5f },
        )
        // parkingi przy celu – pinezki z numerami jak na liście
        st.addSource(GeoJsonSource(SRC_PARK))
        st.addLayer(
            org.maplibre.android.style.layers.SymbolLayer(L_PARK, SRC_PARK).withProperties(
                PropertyFactory.iconImage(org.maplibre.android.style.expressions.Expression.get("img")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                PropertyFactory.symbolSortKey(org.maplibre.android.style.expressions.Expression.get("z")),
            ),
        )
        st.addSource(GeoJsonSource(SRC_ME))
        st.addLayer(
            org.maplibre.android.style.layers.SymbolLayer(L_ME, SRC_ME).withProperties(
                PropertyFactory.iconImage(org.maplibre.android.style.expressions.Expression.get("img")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconSize(carScale),
            ),
        )
        meHidden = false
        m.addOnCameraMoveListener { updateMe() }
        CarMapStyle.set3d(st, d3)
        // licznik: kropka pozycji niepotrzebna (auto rysuje nakładka) – bez jej animacji w każdej klatce
        if (!chase) try {
            val lc = m.locationComponent
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(ctx, st)
                    .useDefaultLocationEngine(false)
                    .locationComponentOptions(locOptions(ctx, Prefs.accent.value))
                    .build(),
            )
            lc.isLocationComponentEnabled = true
            lc.renderMode = RenderMode.GPS
            LocationRepository.location.value?.let { lc.forceLocationUpdate(it) }
        } catch (_: Exception) {
        }
        style = st
        if (CarColors.isLight) applyTheme(true)
        ready = true
        renderCar()
        follow()
    }

    /** Ikona auta (typ nadwozia + kolor z ustawień) zamiast kropki pozycji. */
    fun locOptions(ctx: Context, @Suppress("UNUSED_PARAMETER") accent: Int = 0): LocationComponentOptions =
        LocationComponentOptions.builder(ctx)
            .gpsName(IMG_EMPTY)
            .foregroundName(IMG_EMPTY)
            .foregroundStaleName(IMG_EMPTY)
            .backgroundName(IMG_EMPTY)
            .backgroundStaleName(IMG_EMPTY)
            .bearingName(IMG_EMPTY)
            .enableStaleState(false)
            .elevation(0f)
            .accuracyAlpha(0f)
            .minZoomIconScale(0.75f)
            .maxZoomIconScale(1.0f)
            .build()

    // ---------- auto 3D ----------
    private val renderer = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var framesReady = false
    private var renderGen = 0
    private var lastBearing = 0f

    /** Renderuje model auta z 36 kątów (co 10°) dla bieżącego widoku 2D/3D – w tle. */
    fun renderCar() {
        if (released) return
        val body = Prefs.carBody.value
        val paint = Prefs.carPaint.value
        val is3d = d3
        val elev = if (chase) 28.0 else if (is3d) 32.0 else 90.0
        val size = ((if (is3d) 92 else 70) * density).toInt()
        val gen = ++renderGen
        if (renderer.isShutdown) return
        renderer.execute {
            // zima: śnieg na dachu, masce i klapie
            val faces = Model3D.car(body, paint).let { if (pl.mati.carlauncher.data.Winter.snowy.value) Model3D.snowy(it) else it }
            val frames = (0 until 36).map { i -> Model3D.carIcon(body, paint, i * 10.0, elev, size, faces) }
            main.post {
                // mapa zamknięta / nowy styl w trakcie renderowania – te klatki już niepotrzebne
                val st = style ?: return@post
                if (gen != renderGen) return@post
                try {
                    frames.forEachIndexed { i, b -> st.addImage("car3d_$i", b) }
                } catch (_: Exception) {
                    return@post
                }
                framesReady = true
                if (chase || carAt != null) chaseCar.value = frames[0]
                updateMe()
            }
        }
    }

    /** Licznik: auto (tyłem, klatka 0) rysowane nad mapą w stałym miejscu ekranu. */
    val chaseCar = androidx.compose.runtime.mutableStateOf<android.graphics.Bitmap?>(null)
    /** Licznik i kamera jedzie za autem – auto rysuje nakładka zamiast warstwy mapy. */
    val chaseOn = androidx.compose.runtime.mutableStateOf(false)
    private var meHidden = false

    /** Ustawia auto na mapie: pozycja (tam gdzie kamera śledzi auto) i klatka zgodna z kierunkiem jazdy. */
    fun updateMe() {
        val m = map ?: return
        val st = style ?: return
        if (!framesReady) return
        // licznik: kamera jedzie za autem, więc auto stoi w jednym miejscu ekranu – rysuje je nakładka.
        // Bez tego pozycja auta szła do mapy w każdej klatce ruchu kamery (spore obciążenie radia).
        val overlay = following && (chase || (carAt != null && Prefs.mapHeadingUp.value))
        if (overlay != meHidden) {
            meHidden = overlay
            chaseOn.value = overlay
            try { st.getLayer(L_ME)?.setProperties(PropertyFactory.visibility(if (overlay) Property.NONE else Property.VISIBLE)) } catch (_: Exception) {}
        }
        if (overlay) return
        val loc = LocationRepository.location.value ?: return
        val target = if (following) m.cameraPosition.target else shown
        val lat = target?.latitude ?: loc.latitude
        val lon = target?.longitude ?: loc.longitude
        takeBearing(loc)
        val rel = ((lastBearing - m.cameraPosition.bearing) % 360 + 360) % 360
        val idx = Math.round(rel / 10.0).toInt() % 36
        val f = Feature.fromGeometry(Point.fromLngLat(lon, lat))
        f.addStringProperty("img", "car3d_$idx")
        st.getSourceAs<GeoJsonSource>(SRC_ME)?.setGeoJson(f)
    }

    // ---------- kamera za autem ----------
    // Własne śledzenie zamiast LocationComponent: przy każdym odczycie GPS kamera płynnie
    // jedzie do auta i ZAWSZE wymusza pochylenie 3D, przybliżenie i kierunek – nic tego nie rozjedzie.
    var following = false
        private set
    private var previewing = false
    private var lastFix = 0L
    private val autoReturn = Runnable { if (!following && !previewing) follow() }

    private fun takeBearing(l: android.location.Location) {
        // na drodze: kierunek drogi (równy, bez drgań GPS), inaczej kierunek z GPS
        val rb = roadBearing
        if (rb != null && Prefs.mapSnap.value) {
            lastBearing = rb
            return
        }
        if (l.hasBearing() && (!l.hasSpeed() || l.speed > 1.5f)) lastBearing = l.bearing
    }

    // ---------- auto na drodze ----------
    private var roadLayers: Array<String> = emptyArray()
    private var shown: LatLng? = null
    private var shownAt = 0L
    private var roadKey: String? = null
    private var roadBearing: Float? = null

    /** Warstwy dróg z mapy (bez chodników, torów, obrysów). */
    private fun initRoads(st: Style) {
        val skip = Regex("casing|path|pedestrian|rail|transit|ferry|aerial|cable|oneway|label|area|name")
        roadLayers = st.layers
            .filter { it is LineLayer && it.sourceLayer == "transportation" && !skip.containsMatchIn(it.id) }
            .map { it.id }.toTypedArray()
    }

    /**
     * Pozycja do pokazania: na postoju bez „pływania”, w ruchu przyciągnięta do najbliższej drogi
     * pasującej kierunkiem do jazdy (z preferencją drogi, po której jedziemy).
     */
    private fun displayPos(l: android.location.Location): LatLng {
        val raw = LatLng(l.latitude, l.longitude)
        if (!Prefs.mapSnap.value) {
            roadBearing = null
            shown = raw
            return raw
        }
        val now = android.os.SystemClock.uptimeMillis()
        val prev = shown
        val acc = if (l.hasAccuracy()) l.accuracy else 15f
        val slow = l.hasSpeed() && l.speed < 1.2f
        if (prev != null && slow && now - shownAt < 120_000 && prev.distanceTo(raw) < maxOf(12.0, acc.toDouble())) {
            return prev
        }
        val s = snap(l, raw, acc)
        roadBearing = s?.second
        val out = s?.first ?: raw
        shown = out
        shownAt = now
        return out
    }

    private fun prop(f: Feature, k: String): String? = try {
        if (f.hasProperty(k)) f.getStringProperty(k) else null
    } catch (_: Exception) {
        null
    }

    private fun snap(l: android.location.Location, raw: LatLng, acc: Float, commit: Boolean = true): Pair<LatLng, Float?>? {
        val m = map ?: return null
        if (roadLayers.isEmpty()) return null
        val pt = m.projection.toScreenLocation(raw)
        if (pt.x < 0 || pt.y < 0 || pt.x > view.width || pt.y > view.height) return null
        val maxM = acc.toDouble().coerceIn(12.0, 30.0)
        val mpp = m.projection.getMetersPerPixelAtLatitude(raw.latitude).coerceAtLeast(0.01)
        val r = (maxM / mpp).toFloat().coerceIn(24f, 320f)
        val feats = try {
            m.queryRenderedFeatures(android.graphics.RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), *roadLayers)
        } catch (_: Exception) {
            return null
        }
        if (feats.isEmpty()) {
            if (commit) roadKey = null
            return null
        }
        val moving = l.hasBearing() && l.hasSpeed() && l.speed > 2f
        val lat0 = raw.latitude
        val lon0 = raw.longitude
        val kx = 111_320.0 * Math.cos(Math.toRadians(lat0))
        val ky = 110_540.0
        var best = Double.MAX_VALUE
        var bestX = 0.0
        var bestY = 0.0
        var bestBearing: Float? = null
        var bestKey: String? = null
        val noCar = setOf("path", "track", "rail", "transit", "ferry", "aerialway", "bridleway", "cycleway", "footway", "pedestrian", "steps")
        for (f in feats) {
            val cls = prop(f, "class")
            if (cls != null && cls in noCar) continue
            val key = prop(f, "name") ?: prop(f, "ref") ?: f.id()
            val lines: List<List<Point>> = when (val g = f.geometry()) {
                is LineString -> listOf(g.coordinates())
                is org.maplibre.geojson.MultiLineString -> g.coordinates()
                else -> continue
            }
            for (line in lines) for (i in 0 until line.size - 1) {
                val ax = (line[i].longitude() - lon0) * kx
                val ay = (line[i].latitude() - lat0) * ky
                val dx = (line[i + 1].longitude() - lon0) * kx - ax
                val dy = (line[i + 1].latitude() - lat0) * ky - ay
                val len2 = dx * dx + dy * dy
                if (len2 < 0.01) continue
                val t = ((-ax) * dx + (-ay) * dy) / len2
                val tc = t.coerceIn(0.0, 1.0)
                val qx = ax + tc * dx
                val qy = ay + tc * dy
                val d = Math.hypot(qx, qy)
                if (d > maxM) continue
                var score = d
                var dir: Float? = null
                if (moving) {
                    val segB = ((Math.toDegrees(Math.atan2(dx, dy)) + 360) % 360).toFloat()
                    val diff = Math.abs(((l.bearing - segB) % 360 + 540) % 360 - 180) // 0..180
                    val reverse = diff > 90
                    val ad = if (reverse) 180 - diff else diff
                    if (ad > 45) continue
                    score += ad * 0.25
                    dir = if (reverse) (segB + 180) % 360 else segB
                }
                if (key != null && key == roadKey) score -= 3.0 // trzymaj się drogi, po której jedziesz
                if (score < best) {
                    best = score
                    bestX = qx
                    bestY = qy
                    bestBearing = dir
                    bestKey = key
                }
            }
        }
        if (best == Double.MAX_VALUE) {
            if (commit) roadKey = null
            return null
        }
        if (commit) roadKey = bestKey
        return LatLng(lat0 + bestY / ky, lon0 + bestX / kx) to bestBearing
    }

    /**
     * Przybliżenie zależne od prędkości: wolno = kamera blisko auta, im szybciej tym dalej
     * (widać więcej drogi przed autem). Prędkość wygładzona, żeby mapa nie „pompowała”.
     */
    private var smoothKmh = 0.0
    /** Dodatkowe przybliżenie (mapa na pełnym ekranie / licznik). */
    var zoomBoost = 0.0
    /** Wielkość auta na mapie. */
    var carScale = 1f

    private fun followZoom(l: android.location.Location): Double {
        val kmh = if (l.hasSpeed()) (l.speed * 3.6).coerceIn(0.0, 200.0) else 0.0
        smoothKmh += (kmh - smoothKmh) * 0.35
        val z = zoomForSpeed(smoothKmh)
        return ((if (d3) z else z - 0.6) + zoomBoost).coerceAtMost(21.0)
    }

    private fun zoomForSpeed(kmh: Double): Double {
        // km/h → zoom (3D); między punktami płynnie
        val pts = arrayOf(0.0 to 18.7, 15.0 to 18.5, 30.0 to 18.0, 50.0 to 17.4, 70.0 to 16.9, 90.0 to 16.4, 120.0 to 15.8, 150.0 to 15.3)
        if (kmh <= pts.first().first) return pts.first().second
        for (i in 1 until pts.size) {
            val (k1, z1) = pts[i]
            if (kmh <= k1) {
                val (k0, z0) = pts[i - 1]
                return z0 + (z1 - z0) * (kmh - k0) / (k1 - k0)
            }
        }
        return pts.last().second
    }

    /** Pełny ekran / licznik: bez numerów domów (niezależnie od ustawienia). */
    var noHouseNums = false

    /** Gdzie na ekranie stoi auto (ułamki szerokości i wysokości) – ustawiane palcem na liczniku; null = środek. */
    var carAt: (() -> FloatArray)? = null

    fun carFrac(): FloatArray = when {
        chase -> floatArrayOf(0.5f, TeslaLayout.carY())
        else -> carAt?.invoke() ?: floatArrayOf(0.5f, 0.5f)
    }

    fun cameraFor(l: android.location.Location, target: LatLng = shown ?: LatLng(l.latitude, l.longitude)): CameraPosition {
        takeBearing(l)
        val is3d = d3
        val bearing = if (chase || Prefs.mapHeadingUp.value) lastBearing.toDouble() else 0.0
        val f = carFrac()
        // auto nisko na ekranie = widać dużo dalej (więcej mapy i budynków do rysowania) – wtedy kamera mniej pochylona
        val tiltBase = if (chase) 60.0 else if (is3d) 58.0 - ((f[1] - 0.5) * 45.0).coerceIn(0.0, 16.0) else 0.0
        val zt = adaptive(l, followZoom(l), tiltBase, f[1].toDouble())
        val b = CameraPosition.Builder()
            .target(target)
            .zoom(zt[0].coerceIn(3.0, 21.0))
            .tilt(zt[1].coerceIn(0.0, 60.0))
            .bearing(bearing)
        // auto w wybranym miejscu ekranu: margines z jednej strony przesuwa środek widoku (= auto)
        if ((chase || carAt != null) && view.width > 0 && view.height > 0) {
            val w = view.width.toDouble()
            val h = view.height.toDouble()
            val px = (2.0 * f[0] - 1.0).coerceIn(-0.9, 0.9)
            val py = (2.0 * f[1] - 1.0).coerceIn(-0.9, 0.9)
            b.padding(
                if (px > 0) w * px else 0.0, if (py > 0) h * py else 0.0,
                if (px < 0) -w * px else 0.0, if (py < 0) -h * py else 0.0,
            )
        }
        return b.build()
    }

    // ---------- kamera adaptacyjna ----------
    // Bez trasy: przybliżenie od prędkości. Przed skrętem kamera płynnie się oddala tak, żeby było widać
    // miejsce manewru i kawałek drogi za nim; na dużym skrzyżowaniu (rondo, dużo dróg/pasów, zjazd)
    // bardziej, z mniejszym pochyleniem i półprzezroczystymi budynkami – nic nie zasłania, gdzie skręcić.
    // Po manewrze wraca wolniej (jeszcze chwilę widać skrzyżowanie).
    private var zAdj = 0.0
    private var tAdj = 0.0
    private var stoppedSince = 0L

    /** Zoom, przy którym [meters] przed autem wypada na ok. 60% wysokości nad autem. */
    private fun zoomToShow(meters: Double, lat: Double, tiltDeg: Double, fy: Double): Double {
        val pr = (density * renderScale).toDouble()
        val hLogical = (if (view.height > 0) view.height else 720) / pr
        val up = (hLogical * fy * 0.6).coerceAtLeast(50.0)
        val cosT = Math.cos(Math.toRadians(tiltDeg)).coerceAtLeast(0.35)
        val mpp = (meters * cosT / up).coerceAtLeast(0.05)
        return Math.log(40_075_016.686 * Math.cos(Math.toRadians(lat)) / (512.0 * mpp)) / Math.log(2.0)
    }

    /** [zoom, pochylenie] po uwzględnieniu manewru przed autem. */
    private fun adaptive(l: android.location.Location, zSpeed: Double, tiltBase: Double, fy: Double): DoubleArray {
        var wantZ = 0.0
        var wantT = 0.0
        var turning = false
        val g = pl.mati.carlauncher.data.Guidance.state.value
        // postój (np. światła): po 3 s kamera wolno się przybliża; przed skrzyżowaniem z pasami – tak, żeby było je widać
        val nowMs = android.os.SystemClock.uptimeMillis()
        if (l.hasSpeed() && l.speed < 0.8f) { if (stoppedSince == 0L) stoppedSince = nowMs } else stoppedSince = 0L
        val stopped = stoppedSince != 0L && nowMs - stoppedSince > 3000
        if (Prefs.mapAdaptive.value && g != null && !g.arrived && g.kind != "straight" && g.kind != "arrive" && g.lat != 0.0) {
            val v = maxOf(smoothKmh / 3.6, 8.0)
            // od ilu metrów przed manewrem (szybciej = wcześniej; duże skrzyżowanie – jeszcze wcześniej)
            val start = (v * 14).coerceIn(160.0, 650.0) * (if (g.big) 1.25 else 1.0)
            if (g.distanceM < start) {
                // płynne wejście: 0 na początku podejścia → pełne od 60% drogi
                val w = ((start - g.distanceM) / (start * 0.4)).coerceIn(0.0, 1.0)
                val tTurn = if (tiltBase > 0) (if (g.big) 34.0 else 46.0) else 0.0
                // za manewrem widać jeszcze kawałek drogi (więcej na dużym; drugi manewr tuż za nim – oba)
                val extra = (if (g.big) 110.0 else 60.0) + (if (g.thenKind != null) 80.0 else 0.0)
                val fit = zoomToShow(g.distanceM + extra, l.latitude, tTurn, fy) - (if (g.big) 0.25 else 0.0)
                val target = minOf(zSpeed, fit).coerceAtLeast(maxOf(14.5, zSpeed - 2.0))
                wantZ = (target - zSpeed) * w
                wantT = (tTurn - tiltBase) * w
                turning = w > 0.05
            }
        }
        if (Prefs.mapAdaptive.value && stopped && !turning) {
            val ahead = if (g != null && g.lanesAhead) g.aheadM else null
            val target = if (ahead != null) minOf(zSpeed + 0.8, zoomToShow(ahead + 45.0, l.latitude, tiltBase, fy)) else zSpeed + 0.6
            wantZ = (target.coerceAtMost(21.0) - zSpeed).coerceAtLeast(-1.5)
        }
        // oddalanie szybciej, powrót wolniej
        zAdj += (wantZ - zAdj) * (if (wantZ < zAdj) 0.45 else 0.2)
        tAdj += (wantT - tAdj) * (if (wantT < tAdj) 0.45 else 0.2)
        if (Math.abs(zAdj) < 0.01) zAdj = 0.0
        if (Math.abs(tAdj) < 0.1) tAdj = 0.0
        return doubleArrayOf(zSpeed + zAdj, tiltBase + tAdj)
    }

    /** Kamera jedzie za autem (3D: pochylona, opcjonalnie obrót z kierunkiem jazdy). */
    fun follow() {
        val m = map ?: return
        following = true
        previewing = false
        main.removeCallbacks(autoReturn)
        try { m.locationComponent.cameraMode = CameraMode.NONE } catch (_: Exception) {}
        val l = LocationRepository.location.value ?: return
        m.animateCamera(CameraUpdateFactory.newCameraPosition(cameraFor(l)), 800)
    }

    /** Nowa pozycja GPS: kamera płynnie (liniowo, przez czas między odczytami) jedzie za autem. */
    fun onLocation(l: android.location.Location) {
        val m = map ?: return
        if (!ready) return
        val pos = displayPos(l)
        if (!following) return
        val now = android.os.SystemClock.uptimeMillis()
        val dt = if (lastFix == 0L) 1000L else (now - lastFix).coerceIn(300L, 1500L)
        lastFix = now
        takeBearing(l)
        m.easeCamera(CameraUpdateFactory.newCameraPosition(cameraFor(l, predict(l, pos, dt))), dt.toInt(), false)
    }

    /**
     * Gdzie auto będzie przy następnym odczycie GPS: kamera jedzie tam przez czas między odczytami,
     * więc auto na mapie jest tam, gdzie naprawdę jest (bez sekundowego spóźnienia). Na łuku – dociągnięte do drogi.
     */
    private fun predict(l: android.location.Location, pos: LatLng, dtMs: Long): LatLng {
        if (!l.hasSpeed() || l.speed < 2.5f) return pos
        val d = (l.speed * dtMs / 1000.0 * 0.9).coerceAtMost(40.0)
        val b = Math.toRadians(lastBearing.toDouble())
        val p = LatLng(
            pos.latitude + d * Math.cos(b) / 110_540.0,
            pos.longitude + d * Math.sin(b) / (111_320.0 * Math.cos(Math.toRadians(pos.latitude))),
        )
        if (!Prefs.mapSnap.value || roadKey == null) return p
        val probe = android.location.Location(l).apply { latitude = p.latitude; longitude = p.longitude }
        return snap(probe, p, 15f, commit = false)?.first ?: p
    }

    /** Dzień / noc: kolory mapy, budynków i obwódki trasy. */
    fun applyTheme(light: Boolean) {
        val st = style ?: return
        CarMapStyle.apply(st, light)
        st.getLayer(L_CASING)?.setProperties(PropertyFactory.lineColor(android.graphics.Color.parseColor(if (light) "#FFFFFF" else "#05070A")))
        st.getLayer(L_ALTS)?.setProperties(PropertyFactory.lineColor(android.graphics.Color.parseColor(if (light) "#9AA3AE" else "#66717F")))
    }

    fun setSigns(list: List<pl.mati.carlauncher.data.SpeedLimitRepository.Sign>) {
        val s = style?.getSourceAs<GeoJsonSource>(SRC_SIGNS) ?: return
        s.setGeoJson(FeatureCollection.fromFeatures(list.map {
            Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)).apply { addStringProperty("k", it.kind) }
        }))
    }

    private var parkOn = false

    /** Pinezki parkingów (null – schowaj). Przy pierwszym pokazaniu mapa obejmuje cel i parkingi, po wyborze – cel i ten parking. */
    fun setParks(s: pl.mati.carlauncher.data.ParkNear.State?) {
        val st = style ?: return
        val src = st.getSourceAs<GeoJsonSource>(SRC_PARK) ?: return
        val l = s?.spots.orEmpty()
        src.setGeoJson(FeatureCollection.fromFeatures(l.mapIndexed { i, p ->
            val sel = p.id == s?.selected
            val free = p.fee == false && !p.customers
            val k = pl.mati.caros.core.ParkPins.key(i + 1, free, sel)
            if (st.getImage(k) == null) st.addImage(k, pl.mati.caros.core.ParkPins.bitmap(i + 1, free, sel, density))
            Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                addStringProperty("img", k); addStringProperty("id", p.id); addNumberProperty("z", if (sel) 100 else 50 - i)
            }
        }))
        if (s == null || l.isEmpty()) { parkOn = false; return }
        val t = GeoPoint(s.target.lat, s.target.lon)
        setDest(t)
        val p = l.firstOrNull { it.id == s.selected }
        val show = (if (p != null) listOf(GeoPoint(p.lat, p.lon)) else if (!parkOn) l.take(8).map { GeoPoint(it.lat, it.lon) } else { return }) + t
        parkOn = true
        // margines, żeby bardzo bliski parking nie przybliżył mapy do maksimum
        val m = 0.0009
        showBounds(show + show.flatMap { listOf(GeoPoint(it.latitude + m, it.longitude + m * 1.6), GeoPoint(it.latitude - m, it.longitude - m * 1.6)) })
    }

    fun stopFollow() {
        following = false
        main.removeCallbacks(autoReturn)
    }

    fun showBounds(points: List<GeoPoint>) {
        val m = map ?: return
        if (points.size < 2) return
        stopFollow()
        previewing = true
        if (chase || carAt != null) try {
            m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).padding(0.0, 0.0, 0.0, 0.0).build()))
        } catch (_: Exception) {}
        val b = LatLngBounds.Builder()
        points.forEach { b.include(LatLng(it.latitude, it.longitude)) }
        try {
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 0.0, 0.0, (70 * density).toInt()), 1000)
        } catch (_: Exception) {
        }
    }

    fun setLine(src: String, lines: List<List<GeoPoint>>) {
        val s = style?.getSourceAs<GeoJsonSource>(src) ?: return
        s.setGeoJson(FeatureCollection.fromFeatures(lines.filter { it.size >= 2 }.map { pts ->
            Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.longitude, it.latitude) }))
        }))
    }

    /** Warstwa natężenia ruchu TomTom (null – wyłącz). Pod trasą, nad drogami. */
    fun setTraffic(url: String?) {
        val st = style ?: return
        try {
            st.getLayer(L_TRAFFIC)?.let { st.removeLayer(L_TRAFFIC) }
            st.getSource(SRC_TRAFFIC)?.let { st.removeSource(SRC_TRAFFIC) }
            if (url == null) return
            val ts = org.maplibre.android.style.sources.TileSet("2.1.0", url)
            ts.setMinZoom(6f)
            ts.setMaxZoom(22f)
            st.addSource(org.maplibre.android.style.sources.RasterSource(SRC_TRAFFIC, ts, 512))
            val layer = org.maplibre.android.style.layers.RasterLayer(L_TRAFFIC, SRC_TRAFFIC)
                .withProperties(PropertyFactory.rasterOpacity(0.9f), PropertyFactory.rasterFadeDuration(0f))
            if (st.getLayer(L_ALTS) != null) st.addLayerBelow(layer, L_ALTS) else st.addLayer(layer)
        } catch (_: Exception) {
        }
    }

    fun setJams(jams: List<pl.mati.carlauncher.data.TrafficRepository.Jam>) {
        val s = style?.getSourceAs<GeoJsonSource>(SRC_JAMS) ?: return
        s.setGeoJson(FeatureCollection.fromFeatures(jams.filter { it.points.size >= 2 }.map { j ->
            Feature.fromGeometry(LineString.fromLngLats(j.points.map { Point.fromLngLat(it.longitude, it.latitude) })).apply {
                addStringProperty(
                    "c",
                    when {
                        j.kind == "ROAD_CLOSURE" || j.magnitude == 4 -> "#7A0E0E"
                        j.magnitude == 3 -> "#D9302B"
                        j.magnitude == 2 -> "#F26B1D"
                        else -> "#F5A623"
                    },
                )
            }
        }))
    }

    fun setDest(p: GeoPoint?) {
        val s = style?.getSourceAs<GeoJsonSource>(SRC_DEST) ?: return
        s.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(p?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) })))
    }

    companion object {
        const val SRC_ALTS = "caros-alts"
        const val SRC_ROUTE = "caros-route"
        const val SRC_DEST = "caros-dest"
        const val L_ALTS = "caros-alts-line"
        const val L_CASING = "caros-route-casing"
        const val L_GLOW = "caros-route-glow"
        const val L_ROUTE = "caros-route-line"
        const val L_DEST = "caros-dest-dot"
        const val SRC_TRAFFIC = "caros-traffic"
        const val L_TRAFFIC = "caros-traffic-flow"
        const val SRC_JAMS = "caros-jams"
        const val L_JAMS = "caros-jams-line"
        const val SRC_ME = "caros-me"
        const val SRC_PARK = "caros-park"
        const val L_PARK = "caros-park-pins"
        const val SRC_SIGNS = "caros-signs"
        const val L_SIGNS = "caros-signs-layer"
        const val L_ME = "caros-me-car"
        const val IMG_EMPTY = "caros-empty"
        const val AUTO_RETURN_MS = 12_000L
    }
}

/** Mapa wektorowa 3D (OpenFreeMap): ciemny styl CAR OS, budynki 3D, trasa i warianty. */
@Composable
fun VectorMap(
    modifier: Modifier,
    full: Boolean = false,
    chase: Boolean = false,
    renderScale: Float = 1f,
    plainBuildings: Boolean = false,
    /** Licznik klasyczny: miejsce auta na ekranie (ułamki) – kamera ustawia auto tam. */
    carAt: (() -> FloatArray)? = null,
    /** Licznik klasyczny: wielkość auta (mnożnik). */
    carSize: Float = 1f,
) {
    val ctx = LocalContext.current
    val lifecycle = (ctx as? ComponentActivity)?.lifecycle
    val accent = LocalAccent.current
    val route by RouteRepository.route.collectAsState()
    val plan by RouteRepository.plan.collectAsState()
    val loc by LocationRepository.location.collectAsState()
    val is3dPref by Prefs.map3d.collectAsState()
    val is3d = is3dPref || chase
    val headingUp by Prefs.mapHeadingUp.collectAsState()
    // pełny ekran / licznik: kamera dużo bliżej i większe auto
    val h = remember {
        VectorHolder(ctx, chase, renderScale, plainBuildings).also {
            it.carAt = carAt
            it.noHouseNums = full || chase
            if (chase) { it.zoomBoost = 1.5; it.carScale = 1.9f }
            else if (full) { it.zoomBoost = 1.4; it.carScale = 1.8f }
        }
    }
    val recenter by UiState.recenter.collectAsState()
    LaunchedEffect(recenter) { if (recenter > 0 && h.ready) h.follow() }
    val ready = h.ready

    // start: pierwsza pozycja → kamera jedzie za autem (jak po dotknięciu „moja pozycja”)
    var followedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(loc != null, ready) {
        if (!ready || loc == null || followedOnce) return@LaunchedEffect
        followedOnce = true
        if (route == null && plan == null) {
            delay(400)
            h.follow()
        }
    }

    // pozycja auta z GPS radia
    LaunchedEffect(loc, ready) {
        val l = loc ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        if (!h.chase) try { h.map?.locationComponent?.forceLocationUpdate(l) } catch (_: Exception) {}
        h.onLocation(l)
        h.updateMe()
    }

    // znaki drogowe z OSM
    val signs by pl.mati.carlauncher.data.SpeedLimitRepository.signs.collectAsState()
    val signsOn by Prefs.mapSigns.collectAsState()
    LaunchedEffect(signs, signsOn, ready) {
        if (ready) h.setSigns(if (signsOn) signs else emptyList())
    }

    // kolor akcentu: trasa, cel, strzałka auta
    LaunchedEffect(accent, ready) {
        if (!ready) return@LaunchedEffect
        val a = accent.toArgb()
        h.style?.getLayer(VectorHolder.L_ROUTE)?.setProperties(PropertyFactory.lineColor(a))
        h.style?.getLayer(VectorHolder.L_GLOW)?.setProperties(PropertyFactory.lineColor(a))
        h.style?.getLayer(VectorHolder.L_DEST)?.setProperties(PropertyFactory.circleStrokeColor(a))
    }
    // licznik klasyczny: wielkość auta ustawiana palcem
    LaunchedEffect(carSize, ready) {
        if (!ready) return@LaunchedEffect
        try { h.style?.getLayer(VectorHolder.L_ME)?.setProperties(PropertyFactory.iconSize(h.carScale * carSize)) } catch (_: Exception) {}
    }

    // ikona auta: typ nadwozia i kolor
    val carBody by Prefs.carBody.collectAsState()
    val carPaint by Prefs.carPaint.collectAsState()
    // śnieg w okolicy (z pogody): zaśnieżona mapa, budynki i auto
    val winter by pl.mati.carlauncher.data.Winter.snowy.collectAsState()
    LaunchedEffect(carBody, carPaint, is3d, ready, winter) {
        if (ready) h.renderCar()
    }

    // dzień / noc
    val lightMap = CarColors.isLight
    val mapTheme by Prefs.mapTheme.collectAsState()
    val realBld by Prefs.mapRealBuildings.collectAsState()
    LaunchedEffect(lightMap, mapTheme, realBld, ready, winter) {
        if (ready) h.applyTheme(lightMap)
    }

    // numery domów (przełącznik w ustawieniach mapy)
    // w 2D – zwykła warstwa mapy; w 3D budynki by je zasłoniły, więc rysujemy je nad mapą (HouseNumbersOverlay)
    val houseNumsPref by Prefs.mapHouseNumbers.collectAsState()
    // na pełnym ekranie numery domów niepotrzebne (i mniej pracy dla radia)
    val houseNums = houseNumsPref && !full && !chase
    LaunchedEffect(houseNums, is3d, ready) {
        if (ready) h.style?.let { CarMapStyle.setHouseNumbers(it, houseNums && !is3d) }
    }

    // 2D / 3D i obrót mapy
    LaunchedEffect(is3d, headingUp, ready) {
        if (!ready) return@LaunchedEffect
        h.style?.let { CarMapStyle.set3d(it, is3d) }
        if (route == null && plan == null) h.follow()
    }

    // trasa: rysowanie, podgląd całej trasy, po 6 s powrót do auta
    LaunchedEffect(route?.id, ready) {
        if (!ready || plan != null) return@LaunchedEffect
        val r = route
        if (r == null || r.points.size < 2) {
            h.setLine(VectorHolder.SRC_ROUTE, emptyList())
            h.setDest(null)
            h.follow()
            return@LaunchedEffect
        }
        h.setLine(VectorHolder.SRC_ROUTE, listOf(r.points))
        h.setDest(r.dest.point)
        // trasa przeliczona w czasie jazdy albo auto już jedzie – bez oddalania mapy
        val moving = (LocationRepository.location.value?.speed ?: 0f) > 4f
        if (r.rerouted || moving) {
            h.follow()
            return@LaunchedEffect
        }
        h.showBounds(r.points)
        delay(5000)
        h.follow()
    }

    // planowanie: wybrany wariant w kolorze akcentu, pozostałe szare
    val planKey = plan?.let { p -> p.alternatives.map { it.id } to p.selected }
    LaunchedEffect(planKey, ready) {
        if (!ready) return@LaunchedEffect
        val p = plan
        if (p == null || p.alternatives.isEmpty()) {
            h.setLine(VectorHolder.SRC_ALTS, emptyList())
            val r = route
            h.setLine(VectorHolder.SRC_ROUTE, if (r != null) listOf(r.points) else emptyList())
            h.setDest(r?.dest?.point)
            if (r == null && p == null) h.follow()
            return@LaunchedEffect
        }
        h.setLine(VectorHolder.SRC_ALTS, p.alternatives.filterIndexed { i, _ -> i != p.selected }.map { it.points })
        h.setLine(VectorHolder.SRC_ROUTE, listOfNotNull(p.chosen?.points))
        h.setDest(p.dest.point)
        h.showBounds(p.alternatives.flatMap { it.points })
    }

    // parkingi przy celu: pinezki, a po zamknięciu listy mapa wraca do trasy / auta
    val park by pl.mati.carlauncher.data.ParkNear.state.collectAsState()
    var parkSeen by remember { mutableStateOf(false) }
    LaunchedEffect(park?.spots, park?.selected, park == null, ready) {
        if (!ready) return@LaunchedEffect
        if (park == null && !parkSeen) return@LaunchedEffect
        h.setParks(park)
        if (park != null) { parkSeen = true; return@LaunchedEffect }
        parkSeen = false
        val p = plan
        h.setDest(p?.dest?.point ?: route?.dest?.point)
        if (p != null && p.alternatives.isNotEmpty()) h.showBounds(p.alternatives.flatMap { it.points }) else if (p == null) h.follow()
    }

    // korki: warstwa natężenia ruchu (odświeżana co 5 min) i korki na trasie
    val tKey by Prefs.tomtomKey.collectAsState()
    val tMap by Prefs.trafficMap.collectAsState()
    val tTick by pl.mati.carlauncher.data.TrafficRepository.tick.collectAsState()
    LaunchedEffect(tKey, tMap, tTick, ready) {
        if (ready) h.setTraffic(if (tMap) pl.mati.carlauncher.data.TrafficRepository.flowTilesUrl() else null)
    }
    val tInfo by pl.mati.carlauncher.data.TrafficRepository.info.collectAsState()
    val tPlan by pl.mati.carlauncher.data.TrafficRepository.plan.collectAsState()
    LaunchedEffect(tInfo, tPlan, route?.id, planKey, ready) {
        if (!ready) return@LaunchedEffect
        val p = plan
        val jams = if (p != null) p.chosen?.let { tPlan[it.id]?.jams } else tInfo?.takeIf { it.routeId == route?.id }?.jams
        h.setJams(jams ?: emptyList())
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> h.view.onStart()
                Lifecycle.Event.ON_RESUME -> h.view.onResume()
                Lifecycle.Event.ON_PAUSE -> h.view.onPause()
                Lifecycle.Event.ON_STOP -> h.view.onStop()
                else -> Unit
            }
        }
        val st = lifecycle?.currentState
        if (st?.isAtLeast(Lifecycle.State.STARTED) == true) h.view.onStart()
        if (st?.isAtLeast(Lifecycle.State.RESUMED) == true) h.view.onResume()
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            h.release()
            try {
                h.view.onPause()
                h.view.onStop()
                h.view.onDestroy()
            } catch (_: Exception) {
            }
        }
    }

    // internet wrócił (karta SIM / Wi-Fi) – pusta mapa wczytuje się od razu, bez czekania
    LaunchedEffect(h) {
        pl.mati.carlauncher.data.Diag.online.collect { if (it == true) h.retryNow() }
    }
    Box(modifier) {
        AndroidView(factory = { h.view }, modifier = Modifier.fillMaxSize().lowRes(h.renderScale))
        // styl Miami w 3D: palmy wzdłuż ulic i poświata zachodu słońca
        MiamiOverlay(
            if (ready) h.map else null, if (ready) h.style else null, mapTheme == CarMapStyle.THEME_MIAMI && is3d, CarColors.isLight,
            { try { h.map?.locationComponent?.lastKnownLocation?.let { org.maplibre.android.geometry.LatLng(it.latitude, it.longitude) } } catch (_: Exception) { null } },
            Modifier.fillMaxSize(),
        )
        // licznik: bez numerów domów i skośnych dachów – co chwilę czytały budynki z kafelków (przycięcia na radiu)
        HouseNumbersOverlay(if (ready) h.map else null, if (ready) h.style else null, houseNums && is3d, CarColors.isLight, Modifier.fillMaxSize())
        // skośne dachy, kominy, attyki (dla „budynków jak prawdziwe”; na radiu mniej budynków naraz)
        BuildingRoofsOverlay(if (ready) h.map else null, if (ready) h.style else null, realBld && is3d && !chase && !full, 350)
        if (chase || carAt != null) ChaseCarOverlay(h, carSize)
        // zima: sanie Mikołaja co kilka minut
        if (!full) SleighOverlay(Modifier.matchParentSize())
        // na pełnym ekranie przyciski są w układzie licznika (ClusterMap)
        if (!full) Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // pełny ekran
            Box(
                Modifier.guide("mapfull").size(52.dp).clip(CircleShape).carSurface(CircleShape, CarColors.Overlay, heavy = true).clickable {
                    UiState.mapFull.value = !full
                    if (full) UiState.clusterTest.value = false
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    if (full) "Zamknij pełny ekran" else "Mapa na pełny ekran", tint = CarColors.Text, modifier = Modifier.size(28.dp),
                )
            }
            // 2D / 3D
            Box(
                Modifier.size(52.dp).clip(CircleShape).carSurface(CircleShape, CarColors.Overlay, heavy = true).clickable { Prefs.setMap3d(!is3d) },
                contentAlignment = Alignment.Center,
            ) { Text(if (is3d) "3D" else "2D", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (is3d) accent else CarColors.Text) }
            // obrót z kierunkiem jazdy / północ u góry
            Box(
                Modifier.size(52.dp).clip(CircleShape).carSurface(CircleShape, CarColors.Overlay, heavy = true).clickable { Prefs.setMapHeadingUp(!headingUp) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (headingUp) Icons.Rounded.Navigation else Icons.Rounded.Explore,
                    if (headingUp) "Mapa obraca się z autem" else "Północ u góry",
                    tint = if (headingUp) accent else CarColors.Text, modifier = Modifier.size(26.dp),
                )
            }
            // wróć do auta
            Box(
                Modifier.size(52.dp).clip(CircleShape).carSurface(CircleShape, CarColors.Overlay, heavy = true).clickable { h.follow() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.MyLocation, "Moja pozycja", tint = CarColors.Text, modifier = Modifier.size(26.dp)) }
        }
    }
}

/** Licznik: auto nad mapą w punkcie, za którym jedzie kamera (środek w poziomie, wysokość z ustawień auta). */
@Composable
private fun ChaseCarOverlay(h: VectorHolder, size: Float) {
    val on by h.chaseOn
    val bmp by h.chaseCar
    val b = bmp ?: return
    if (!on) return
    val img = remember(b) { b.asImageBitmap() }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val f = h.carFrac()
        val w = img.width * h.carScale * size
        val hh = img.height * h.carScale * size
        // tak samo jak margines kamery w cameraFor (najwyżej 5–95% ekranu)
        val cx = this.size.width * f[0].coerceIn(0.05f, 0.95f)
        val cy = this.size.height * f[1].coerceIn(0.05f, 0.95f)
        drawImage(
            img,
            dstOffset = androidx.compose.ui.unit.IntOffset((cx - w / 2f).toInt(), (cy - hh / 2f).toInt()),
            dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), hh.toInt()),
        )
    }
}

/**
 * Widok mapy mierzony mniejszy ([q] wymiarów) i powiększony do pełnego rozmiaru – mapa rysuje q² pikseli.
 * Nakładki (auto, napisy aplikacji) zostają w pełnej rozdzielczości.
 */
private fun Modifier.lowRes(q: Float): Modifier = if (q >= 0.99f) this else this.layout { m, c ->
    val w = c.maxWidth
    val hgt = c.maxHeight
    val p = m.measure(androidx.compose.ui.unit.Constraints.fixed((w * q).toInt().coerceAtLeast(1), (hgt * q).toInt().coerceAtLeast(1)))
    layout(w, hgt) {
        p.placeWithLayer(0, 0) {
            scaleX = w / p.width.toFloat()
            scaleY = hgt / p.height.toFloat()
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
        }
    }
}
