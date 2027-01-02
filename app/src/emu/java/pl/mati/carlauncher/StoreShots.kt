package pl.mati.carlauncher

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import pl.mati.carlauncher.data.CanRepository
import pl.mati.carlauncher.data.Changelog
import pl.mati.carlauncher.data.Events
import pl.mati.carlauncher.data.FuelRepository
import pl.mati.carlauncher.data.Gear
import pl.mati.carlauncher.data.Lang
import pl.mati.carlauncher.data.LocationRepository
import pl.mati.carlauncher.data.MediaRepository
import pl.mati.carlauncher.data.ObdManager
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.Profile
import pl.mati.carlauncher.data.RouteRepository
import pl.mati.carlauncher.data.ServiceRepository
import pl.mati.carlauncher.data.SpeedLimitRepository
import pl.mati.carlauncher.data.TripRepository
import pl.mati.carlauncher.data.Vehicle
import pl.mati.carlauncher.ui.Guide
import pl.mati.carlauncher.ui.Phase
import pl.mati.carlauncher.ui.Screen
import pl.mati.carlauncher.ui.UiState
import java.io.File
import kotlin.math.cos

/** Zrzuty do Google Play: prawdziwa aplikacja na emulatorze, z mapą i zmyślonymi danymi auta (jazda po Warszawie). */
class StoreShots {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val out = File(ctx.getExternalFilesDir(null), "shots").apply { mkdirs() }

    @Volatile private var line: List<Pair<Double, Double>> = listOf(52.22535 to 20.99100, 52.22873 to 21.00340)
    @Volatile private var t0 = SystemClock.elapsedRealtime()
    @Volatile private var base = 60.0
    private var along: Double
        get() = if (parked) base else base + (SystemClock.elapsedRealtime() - t0) * 0.0133
        set(v) { base = v; t0 = SystemClock.elapsedRealtime() }
    @Volatile private var drive = true
    /** Planowanie trasy: auto stoi. */
    @Volatile private var parked = false
    /** Zostaw prawdziwą pogodę na trasie (etykieta na mapie). */
    @Volatile private var wantWeather = false

    private fun ui(b: () -> Unit) = ins.runOnMainSync(b)
    private fun say(m: String) { Log.i("SHOTS", m) }

    private fun d(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val r = FloatArray(1); Location.distanceBetween(a.first, a.second, b.first, b.second, r); return r[0].toDouble()
    }

    private fun fix(): Location {
        var left = along
        var i = 0
        while (i < line.size - 2 && left > d(line[i], line[i + 1])) { left -= d(line[i], line[i + 1]); i++ }
        val a = line[i]; val b = line[i + 1]
        val f = (left / d(a, b).coerceAtLeast(0.1)).coerceIn(0.0, 1.0)
        return Location(LocationManager.GPS_PROVIDER).apply {
            latitude = a.first + (b.first - a.first) * f
            longitude = a.second + (b.second - a.second) * f
            val dy = b.first - a.first
            val dx = (b.second - a.second) * cos(Math.toRadians(a.first))
            bearing = ((Math.toDegrees(kotlin.math.atan2(dx, dy)) + 360) % 360).toFloat()
            speed = if (parked) 0f else 13.3f; accuracy = 4f
            time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
    }

    private fun cover(): Bitmap {
        val b = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 640f, intArrayOf(0xFF1B1140.toInt(), 0xFF6A2A7A.toInt(), 0xFFF2745F.toInt()), floatArrayOf(0f, .45f, .72f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, 640f, 640f, p)
        p.shader = RadialGradient(320f, 400f, 150f, 0xFFFFD08A.toInt(), 0xFFFF8A5C.toInt(), Shader.TileMode.CLAMP); c.drawCircle(320f, 400f, 120f, p)
        p.shader = LinearGradient(0f, 420f, 0f, 640f, 0xFF241242.toInt(), 0xFF0B0718.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 420f, 640f, 640f, p)
        p.shader = null; p.color = 0xFF3A2160.toInt()
        c.drawPath(Path().apply { moveTo(306f, 420f); lineTo(334f, 420f); lineTo(520f, 640f); lineTo(120f, 640f); close() }, p)
        p.color = 0xFFFFD08A.toInt()
        for (k in 0..3) { val y = 440f + k * k * 18f + k * 12f; c.drawRect(318f - k * 2f, y, 322f + k * 2f, y + 14f + k * 10f, p) }
        return b
    }

    private val art by lazy { cover() }

    /** Udawana awaria (alarmy auta) zamiast zwykłych odczytów. */
    @Volatile private var fault: ObdManager.ObdData? = null

    private fun shell(c: String) { ins.uiAutomation.executeShellCommand(c).close(); Thread.sleep(600) }

    /** Dane, które w aucie przychodzą z radia i adaptera. */
    private fun feed() {
        val o = fault ?: ObdManager.ObdData(speed = if (parked) 0 else 48, rpm = if (parked) 830 else 1650, coolant = 90, load = 31, mapKpa = 136, voltage = 14.2f, oil = 94)
        for (p in listOf("04", "05", "0B", "5C", "RV")) ObdManager.readAt[p] = System.currentTimeMillis()
        if (ObdManager.data.value != o) ObdManager.data.value = o
        ObdManager.status.value = ObdManager.Status.CONNECTED
        val can = mapOf(CanRepository.Field.FUEL to 58.0, CanRepository.Field.RANGE to 540.0, CanRepository.Field.OUTSIDE to 6.0)
        if (CanRepository.values.value != can) CanRepository.values.value = can
        Gear.state.value = Gear.State("4", 0, 4, false)
        val m = MediaRepository.MediaState("Nocna trasa", "Twoja muzyka", art, true, 214_000L, "com.example.muzyka", "Muzyka")
        if (MediaRepository.state.value != m) MediaRepository.state.value = m
        if (SpeedLimitRepository.limit.value == null) { SpeedLimitRepository.limit.value = 50; SpeedLimitRepository.estimated.value = false }
        SpeedLimitRepository.over.value = false
        Changelog.whatsNew.value = null
        if (!wantWeather) pl.mati.carlauncher.data.ForecastRepository.routeWeather.value = null
        MediaRepository.access.value = true
    }

    private fun shot(name: String, wait: Long = 5000) {
        Thread.sleep(wait)
        val b = ins.uiAutomation.takeScreenshot()
        if (b == null) { say("brak obrazu $name"); return }
        File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        say("$name ${b.width}x${b.height}")
    }

    private fun theme(t: String) = ui { Prefs.uiTheme.value = t }
    private fun go(s: Screen) = ui { UiState.go(s) }

    private fun demoData() {
        val day = 86_400_000L; val now = System.currentTimeMillis()
        fun trip(ago: Double, km: Double, min: Int, max: Int, a: Int, b: Int): TripRepository.Trip {
            val s = now - (ago * day).toLong()
            return TripRepository.Trip(s, s + min * 60_000L, km * 1000, min * 60L - 90, max, 90, a, b)
        }
        TripRepository.trips.value = listOf(
            trip(0.12, 18.4, 27, 92, 0, 1), trip(0.45, 6.2, 14, 63, 0, 0), trip(1.1, 41.7, 38, 121, 1, 0), trip(1.4, 42.1, 41, 118, 0, 1),
            trip(2.2, 9.8, 19, 71, 0, 0), trip(3.1, 126.0, 84, 140, 1, 1), trip(4.3, 12.5, 22, 78, 0, 0), trip(6.2, 33.9, 35, 104, 0, 0),
        )
        ServiceRepository.odometerKm.value = 214_380.0; ServiceRepository.odometerSet.value = true
        FuelRepository.fills.value = listOf(
            FuelRepository.Fill("a", now - 3 * day, 214_120, 47.2, 311.0, true), FuelRepository.Fill("b", now - 16 * day, 213_350, 48.9, 322.7, true),
            FuelRepository.Fill("c", now - 30 * day, 212_560, 46.1, 302.4, true), FuelRepository.Fill("d", now - 45 * day, 211_800, 49.5, 327.0, true),
        )
        try { FuelRepository.recompute() } catch (_: Exception) {}
    }

    /** Metry trasy tuż przed dużym skrętem z pasami ruchu (żeby na zrzucie był konkretny manewr). */
    private fun beforeTurn(r: RouteRepository.Route): Double {
        val turns = r.steps.filter { it.type == "turn" && (it.modifier == "left" || it.modifier == "right") }
        val st = turns.firstOrNull { "Belwederska" in it.toString() } ?: turns.firstOrNull { it.alongM > 1200 && (it.lanes?.size ?: 0) >= 2 } ?: turns.firstOrNull { it.alongM > 600 } ?: return 400.0
        say("manewr: ${st.type} ${st.modifier} ${st.alongM} ${st.lanes?.size}")
        return (st.alongM - 330).coerceAtLeast(60.0)
    }

    /**
     * Ustawienia dla próby wersji release (bez kodu testu w środku): po przywitaniu, bez efektów i podpowiedzi.
     * engine=osm – mapa bez silnika 3D, żeby sterownik emulatora nie przeszkadzał w klikaniu po ekranach.
     */
    @Test fun seed() {
        val a = InstrumentationRegistry.getArguments()
        Prefs.init(ctx)
        ui {
            // seen=2.0 – jak po aktualizacji z tej wersji, wtedy powinno się pokazać „Co nowego”
            Prefs.store?.edit()?.clear()?.putInt("cl_seen_code", Int.MAX_VALUE)?.putString("cl_seen_ver", a.getString("seen") ?: BuildConfig.VERSION_NAME)
                ?.putBoolean("tips_on", false)?.putString("ev_on", "0")
                ?.putString("lang", a.getString("lang") ?: "pl")?.commit()
            Prefs.setProfile(Profile("Anna", "Auto", "Moje auto", "2.0 TDI", "2018", setupDone = true))
            Prefs.setBootAnim(false); Prefs.setWinter("off"); Prefs.setWeatherFx(false); Prefs.setAutoNight(false); Prefs.setThemeMode("dark")
            Prefs.setSuggestHome(false); Prefs.setTireSnooze(Long.MAX_VALUE / 2); Prefs.setMapEngine(a.getString("engine") ?: "osm")
            Prefs.store?.edit()?.putInt("seeded", 1)?.commit()
        }
    }

    /** Jeden ekran na jedno uruchomienie: am instrument -e shot vw -e lang pl … */
    @Test fun one() {
        val a = InstrumentationRegistry.getArguments()
        val name = a.getString("shot") ?: "home"; val lang = a.getString("lang") ?: "pl"; val diag = a.getString("diag") ?: ""
        Prefs.init(ctx)
        Prefs.store?.edit()?.clear()?.putInt("cl_seen_code", Int.MAX_VALUE)?.putString("cl_seen_ver", BuildConfig.VERSION_NAME)?.putBoolean("tips_on", false)?.putString("ev_on", "0")?.putString("lang", lang)?.commit()
        Prefs.profile.value = Profile("Anna", "", if (lang == "en") "My car" else "Moje auto", "2.0 TDI", "2018", setupDone = true)
        Prefs.bootAnim.value = false; Prefs.winter.value = "off"; Prefs.weatherFx.value = false; Prefs.iceWarn.value = false
        Prefs.themeMode.value = "dark"; Prefs.autoNight.value = false; Prefs.nightNow.value = false
        Prefs.tireSnooze.value = Long.MAX_VALUE / 2; Prefs.suggestHome.value = false; Prefs.destSuggest.value = false; Prefs.turboTimer.value = false
        Prefs.navVoice.value = false; Prefs.mapAdaptive.value = false; Prefs.clusterRes.value = 100; Prefs.clusterView.value = "classic"
        Prefs.carBody.value = "kombi"; Prefs.carPaint.value = 0xFF1F4E8C.toInt()
        Prefs.homeTiles.value = "today,gear,weather,fuel"
        if ("skins" in diag) Prefs.mapRealBuildings.value = false
        if ("flat" in diag) Prefs.map3d.value = false
        if ("signs" in diag) Prefs.mapSigns.value = false
        val wx = "wx" in diag
        wantWeather = wx
        val themes = listOf("fullmap", "vw", "sport", "minimal", "miami", "retro")
        Prefs.uiTheme.value = if (name in themes) name else "classic"
        val needsRoute = name in themes || name in listOf("nav", "plan", "cluster", "navscreen")
        parked = name == "plan"
        val origin = 52.20560 to 21.01750
        line = listOf(origin, 52.20660 to 21.02120); base = 10.0
        LocationRepository.onLocationChanged(fix())
        // od razu właściwy ekran, żeby mapa ekranu głównego nie była zamykana w trakcie rysowania
        UiState.screen.value = when (name) {
            "plan", "navscreen" -> Screen.NAV; "vehicle" -> Screen.VEHICLE; "trips" -> Screen.TRIPS; "fuel" -> Screen.FUEL
            "prices" -> Screen.PRICES; "weather" -> Screen.WEATHER; "service" -> Screen.SERVICE; "apps" -> Screen.APPS; "store" -> Screen.STORE; "look" -> Screen.SETTINGS
            else -> Screen.HOME
        }
        if (name == "cluster") UiState.mapFull.value = true
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(5000)
        ui { UiState.phase.value = Phase.MAIN; Events.enabledAll.value = false; Guide.tipsOn.value = false }
        ui { ctx.getSystemService(LocationManager::class.java).removeUpdates(LocationRepository); demoData() }
        Thread {
            var n = 0
            while (drive) {
                try { ui { if (n % 4 == 0) LocationRepository.onLocationChanged(fix()); feed() } } catch (e: Throwable) { say("dane: $e") }
                n++; Thread.sleep(250)
            }
        }.start()
        if (diag.isNotEmpty() && !wx) { Thread.sleep(45_000); shot("$lang-diag-$diag", 100); drive = false; return }
        if (needsRoute) {
            ui { RouteRepository.planTo(RouteRepository.Place("Wilanów", "Warszawa", 52.16700, 21.08950)) }
            var w = 0
            while (RouteRepository.plan.value?.computing != false && w++ < 30) Thread.sleep(500)
            say("plan: " + RouteRepository.plan.value?.let { "${it.alternatives.size} ${it.error}" })
            if (name != "plan") {
                ui { RouteRepository.start(ctx) }
                Thread.sleep(500)
                RouteRepository.route.value?.let { r -> val at = beforeTurn(r); line = r.points.map { it.latitude to it.longitude }; along = at }
            }
        }
        val suffix = if (wx) "-wx" else ""
        if (parked) Thread.sleep(40_000)
        shot("$lang-$name$suffix", if (needsRoute || name == "home") 16_000 else 14_000)
        shot("$lang-$name$suffix-2", if (needsRoute || name == "home") 5000 else 100)
        if (parked) shot("$lang-$name-3", 15_000)
        drive = false
    }

    /** Alarmy auta: prawdziwe wykrywanie przegrzania z udawanych odczytów, pasek, próbne alarmy, ustawienia, licznik i inna aplikacja. */
    @Test fun alarms() {
        val lang = InstrumentationRegistry.getArguments().getString("lang") ?: "pl"
        Prefs.init(ctx)
        Prefs.store?.edit()?.clear()?.putInt("cl_seen_code", Int.MAX_VALUE)?.putString("cl_seen_ver", BuildConfig.VERSION_NAME)?.putBoolean("tips_on", false)?.putString("ev_on", "0")
            ?.putString("lang", lang)?.putFloat("al_boost", 1.24f)?.commit()
        Prefs.profile.value = Profile("Anna", "", if (lang == "en") "My car" else "Moje auto", "2.0 TDI", "2018", setupDone = true)
        Prefs.bootAnim.value = false; Prefs.winter.value = "off"; Prefs.weatherFx.value = false; Prefs.iceWarn.value = false
        Prefs.themeMode.value = "dark"; Prefs.autoNight.value = false; Prefs.tireSnooze.value = Long.MAX_VALUE / 2; Prefs.suggestHome.value = false
        Prefs.destSuggest.value = false; Prefs.turboTimer.value = false; Prefs.mapEngine.value = "osm"; Prefs.homeTiles.value = "coolant,boost,volt"
        line = listOf(52.20560 to 21.01750, 52.20660 to 21.02120); base = 10.0
        LocationRepository.onLocationChanged(fix())
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(5000)
        ui { UiState.phase.value = Phase.MAIN; Events.enabledAll.value = false; Guide.tipsOn.value = false }
        ui { ctx.getSystemService(LocationManager::class.java).removeUpdates(LocationRepository); demoData() }
        Thread {
            while (drive) { try { ui { feed() } } catch (e: Throwable) { say("dane: $e") }; Thread.sleep(250) }
        }.start()
        val a = pl.mati.carlauncher.data.CarAlarms
        val kinds = pl.mati.caros.core.CarAlarm.Kind.entries
        fun state() = "pełny=${a.full.value?.kind} trwa=${a.active.value.map { it.kind }} historia=${a.history.value.size}"
        Thread.sleep(6000)
        say("przed: ${state()}")
        fault = ObdManager.ObdData(speed = 92, rpm = 2400, coolant = 118, load = 40, mapKpa = 150, voltage = 14.1f, oil = 112)
        var w = 0
        while (a.full.value == null && w++ < 80) Thread.sleep(250)
        say("alarm po ${w * 250} ms: ${state()}")
        shot("$lang-alarm-1-silnik", 2500)
        Thread.sleep(10_000)
        say("po 12 s: ${state()}")
        shot("$lang-alarm-2-pasek", 500)
        fault = null
        Thread.sleep(6000)
        say("ostygł: ${state()}")
        for (k in kinds.drop(1)) { ui { a.preview(k) }; shot("$lang-alarm-3-${k.id}", 1800) }
        Thread.sleep(16_000)
        say("po próbnych: ${state()}")
        ui { UiState.openSettings("alarm") }
        shot("$lang-alarm-4-ustawienia", 3000)
        repeat(3) { shell("input swipe 1300 900 1300 200 300") }
        shot("$lang-alarm-5-historia", 2000)
        ui { UiState.go(Screen.HOME); Prefs.uiTheme.value = "minimal"; Prefs.themeMode.value = "light"; a.preview(kinds[2]) }
        Thread.sleep(2000); ui { a.collapse() }
        shot("$lang-alarm-6-jasny", 1500)
        Thread.sleep(14_000)
        ui { Changelog.showAll() }
        // „Co nowego” gasi feed(), więc zrzut od razu
        drive = false; Thread.sleep(600); ui { Changelog.showAll() }
        shot("$lang-alarm-7-nowosci", 2500)
        ui { Changelog.markSeen() }
        // alarm nad inną aplikacją: pokazuje się i sam znika
        shell("appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow")
        shell("am start -a android.settings.SETTINGS")
        Thread.sleep(5000)
        ui { a.preview(kinds[0]) }
        shot("$lang-alarm-8-inna-aplikacja", 2500)
        shot("$lang-alarm-9-po-alarmie", 10_000)
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(4000)
        // wirtualny licznik, który rozciąga obraz 1,5 raza
        ui { Prefs.themeMode.value = "dark"; Prefs.clusterStretch.value = 1.5f; UiState.mapFull.value = true }
        Thread.sleep(3000); ui { a.preview(kinds[2]) }
        shot("$lang-alarm-6-licznik", 2000); ui { a.collapse() }; shot("$lang-alarm-6-licznik-pasek", 1500)
        shot("$lang-alarms", 100)
    }

    // ---------- 2.1: parkingi przy celu i „Za granicą” (wszystko na danych próbnych, bez pytania serwerów map) ----------

    /** Trasa po prostych między miastami, punkt co ~500 m; [mw] – autostrada od–do (km) i jej numer. */
    private fun route(dest: RouteRepository.Place, pts: List<Pair<Double, Double>>, mw: List<Triple<Int, Int, String>>): RouteRepository.Route {
        val g = ArrayList<org.osmdroid.util.GeoPoint>()
        for (i in 1 until pts.size) {
            val n = (d(pts[i - 1], pts[i]) / 500).toInt().coerceAtLeast(1)
            for (k in 0 until n) g += org.osmdroid.util.GeoPoint(pts[i - 1].first + (pts[i].first - pts[i - 1].first) * k / n, pts[i - 1].second + (pts[i].second - pts[i - 1].second) * k / n)
        }
        g += org.osmdroid.util.GeoPoint(pts.last().first, pts.last().second)
        val cum = DoubleArray(g.size)
        for (i in 1 until g.size) cum[i] = cum[i - 1] + d(g[i - 1].latitude to g[i - 1].longitude, g[i].latitude to g[i].longitude)
        return RouteRepository.Route(
            dest, emptyList(), g, cum, cum.last(), cum.last() / 25,
            roads = mw.map { RouteRepository.RoadPart(it.first * 1000.0, it.second * 1000.0, true, it.third) }.ifEmpty { listOf(RouteRepository.RoadPart(0.0, cum.last(), false, "")) },
        )
    }

    private fun parks(la: Double, lo: Double): List<pl.mati.caros.core.Parkings.Spot> {
        fun p(id: Int, dy: Int, dx: Int, t: String) = """{"type":"way","id":$id,"center":{"lat":${la + dy / 110540.0},"lon":${lo + dx / 68000.0}},"tags":{"amenity":"parking",$t}}"""
        return pl.mati.caros.core.Parkings.parse(
            org.json.JSONObject(
                """{"elements":[${p(1, 120, 60, "\"fee\":\"Mo-Fr 08:00-18:00\",\"parking\":\"surface\",\"capacity\":\"48\"")},
                ${p(2, -160, 190, "\"fee\":\"no\",\"parking\":\"surface\",\"capacity\":\"120\"")},
                ${p(3, 260, -150, "\"fee\":\"yes\",\"parking\":\"underground\",\"name\":\"Garaż Centrum\",\"capacity\":\"340\"")},
                ${p(4, -60, -240, "\"access\":\"customers\",\"name\":\"Supermarket\",\"maxstay\":\"2 hours\"")},
                ${p(5, 30, 380, "\"parking\":\"surface\"")},
                ${p(6, 420, 260, "\"fee\":\"no\",\"park_ride\":\"yes\",\"name\":\"P+R Południe\",\"capacity\":\"410\"")},
                ${p(7, 10, 20, "\"access\":\"private\"")}]}""",
            ),
            la, lo,
        )
    }

    @Test fun travel() {
        val lang = InstrumentationRegistry.getArguments().getString("lang") ?: "pl"
        Prefs.init(ctx)
        Prefs.store?.edit()?.clear()?.putInt("cl_seen_code", Int.MAX_VALUE)?.putString("cl_seen_ver", BuildConfig.VERSION_NAME)?.putBoolean("tips_on", false)?.putString("ev_on", "0")
            ?.putString("lang", lang)?.putBoolean("ab_zones", false)?.commit()
        Prefs.profile.value = Profile("Anna", "", if (lang == "en") "My car" else "Moje auto", "2.0 TDI", "2018", setupDone = true)
        Prefs.bootAnim.value = false; Prefs.winter.value = "off"; Prefs.weatherFx.value = false; Prefs.iceWarn.value = false
        Prefs.themeMode.value = "dark"; Prefs.autoNight.value = false; Prefs.tireSnooze.value = Long.MAX_VALUE / 2; Prefs.suggestHome.value = false
        Prefs.destSuggest.value = false; Prefs.turboTimer.value = false; Prefs.mapEngine.value = "osm"; Prefs.homeTiles.value = "today,gear,weather,fuel"
        Prefs.abroadZones.value = false; Prefs.navVoice.value = false; Prefs.vignettes.value = emptyMap(); Prefs.abroadMuted.value = emptySet(); Prefs.greenSticker.value = false
        val wien = RouteRepository.Place(if (lang == "en") "Vienna" else "Wiedeń", "Austria", 48.2082, 16.3738)
        val pts = listOf(50.0413 to 18.2200, 49.9350 to 18.3900, 49.8300 to 18.2600, 49.5900 to 17.2500, 49.1950 to 16.6080, 48.8050 to 16.6400, 48.2082 to 16.3738)
        val r = route(wien, pts, listOf(Triple(20, 200, "D1"), Triple(262, 300, "A5")))
        line = pts.take(2); base = 50.0; parked = true
        LocationRepository.onLocationChanged(fix())
        UiState.screen.value = Screen.NAV
        RouteRepository.plan.value = RouteRepository.Plan(wien, alternatives = listOf(r), computing = false)
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(5000)
        ui { UiState.phase.value = Phase.MAIN; Events.enabledAll.value = false; Guide.tipsOn.value = false }
        ui { ctx.getSystemService(LocationManager::class.java).removeUpdates(LocationRepository); demoData() }
        Thread {
            var n = 0
            while (drive) { try { ui { if (n % 4 == 0) LocationRepository.onLocationChanged(fix()); feed() } } catch (e: Throwable) { say("dane: $e") }; n++; Thread.sleep(250) }
        }.start()
        val w = pl.mati.carlauncher.data.AbroadWatch
        Thread.sleep(6000)
        fun legs() = w.routes.value[r.id]?.stops?.joinToString { "${it.country.iso} ${(it.leg.fromM / 1000).toInt()}–${(it.leg.toM / 1000).toInt()} ${it.need}" }
        say("kraje na trasie: ${legs()}; tu: ${w.here.value}; przepisy: ${w.updated.value}")
        shot("$lang-abroad-1-plan", 1500)
        shell("input swipe 1700 900 1700 420 300"); shot("$lang-abroad-1b-plan", 1500)
        // ustawienia i kraj
        ui { RouteRepository.plan.value = null; UiState.openSettings("abroad") }
        shot("$lang-abroad-2-ustawienia", 2500)
        shell("input swipe 1300 900 1300 250 300"); shot("$lang-abroad-3-ustawienia", 1500)
        ui { Prefs.setVignette("CZ", System.currentTimeMillis() + 9 * 86_400_000L) }
        shell("input swipe 1300 300 1300 700 200"); shell("input tap 1300 620"); shot("$lang-abroad-4-kraj", 2000)
        shell("input keyevent 4"); Thread.sleep(1200)
        ui { Prefs.setVignette("CZ", null) }
        // jazda: 8,2 km przed granicą karta ma się pokazać sama
        val cz = w.routes.value[r.id]?.stops?.firstOrNull()?.leg?.fromM ?: 20_000.0
        line = r.points.map { it.latitude to it.longitude }; parked = false; along = cz - 12_000
        ui { RouteRepository.plan.value = RouteRepository.Plan(wien, alternatives = listOf(r), computing = false); RouteRepository.start(ctx); UiState.go(Screen.HOME) }
        Thread.sleep(7000)
        say("12 km przed: karta=${w.card.value} along=${RouteRepository.alongNow.value.toInt()} granica=${cz.toInt()}")
        along = cz - 8200
        var k = 0
        while (w.card.value == null && k++ < 60) Thread.sleep(250)
        say("karta po ${k * 250} ms: ${w.card.value}")
        shot("$lang-abroad-5-granica", 2500)
        shell("input tap 420 560"); shot("$lang-abroad-6-mam", 1500)
        ui { w.card.value = null; Prefs.setVignette("CZ", System.currentTimeMillis() + 9 * 86_400_000L) }
        Thread.sleep(3000)
        say("po zamknięciu: ${w.card.value}")
        // przejazd: kraj auta zmienia się na CZ
        along = cz + 1500; Thread.sleep(45_000)
        say("za granicą: tu=${w.here.value} karta=${w.card.value} along=${RouteRepository.alongNow.value.toInt()} trasa=${RouteRepository.route.value?.id == r.id}")
        // strefa 1,2 km przed autem (próbny obrys) i kończąca się winieta
        val at = along + 1300
        val z = pl.mati.caros.core.Zones.Zone("r1", "DE", "Umweltzone Berlin", listOf(doubleArrayOf(52.0, 13.0, 52.0, 13.1, 52.1, 13.1, 52.0, 13.0)))
        ui { Prefs.abroadZones.value = true; w.card.value = null; w.routes.value = mapOf(r.id to pl.mati.carlauncher.data.AbroadWatch.RouteInfo(w.routes.value[r.id]!!.stops, listOf(pl.mati.caros.core.Zones.Entry(z, at)))) }
        k = 0; while (w.card.value == null && k++ < 60) Thread.sleep(250)
        say("strefa po ${k * 250} ms: ${w.card.value}")
        shot("$lang-abroad-7-strefa", 2000)
        ui { Prefs.abroadZones.value = false; w.card.value = pl.mati.carlauncher.data.AbroadWatch.Card.Ends("AT", System.currentTimeMillis() + 2 * 86_400_000L) }
        shot("$lang-abroad-8-koniec", 2000)
        ui { w.card.value = pl.mati.carlauncher.data.AbroadWatch.Card.Border("DE", 3400, pl.mati.caros.core.Abroad.Need.NONE) }
        shot("$lang-abroad-9-niemcy", 2000)
        ui { Prefs.uiTheme.value = "minimal"; Prefs.themeMode.value = "light"; w.card.value = pl.mati.carlauncher.data.AbroadWatch.Card.Border("IT", 9100, pl.mati.caros.core.Abroad.Need.NONE) }
        shot("$lang-abroad-9-jasny", 2500)
        ui { w.card.value = null; Prefs.uiTheme.value = "classic"; Prefs.themeMode.value = "dark"; RouteRepository.stop() }
        shot("$lang-travel", 100)
        drive = false
    }

    /** Parkingi: lista i pinezki, wybór, jazda na parking i ostatnia mila; na końcu mapa 3D (sterownik emulatora nie lubi jej zamykania). */
    @Test fun parks() {
        val lang = InstrumentationRegistry.getArguments().getString("lang") ?: "pl"
        begin(lang)
        Prefs.mapEngine.value = "osm"
        val pn = pl.mati.carlauncher.data.ParkNear
        val dest = RouteRepository.Place("Łazienki Królewskie", "Warszawa", 52.2135, 21.0293)
        val wr = route(dest, listOf(52.20560 to 21.01750, 52.2090 to 21.0190, 52.2135 to 21.0293), emptyList())
        line = wr.points.map { it.latitude to it.longitude }; along = 50.0; parked = true
        LocationRepository.onLocationChanged(fix())
        UiState.screen.value = Screen.NAV
        RouteRepository.plan.value = RouteRepository.Plan(dest, alternatives = listOf(wr), computing = false)
        launch()
        val spots = parks(dest.lat, dest.lon)
        say("parkingi: " + spots.joinToString { "${it.id}/${it.name}/${it.walkM}m/${it.fee}" })
        shot("$lang-park-1-plan", 6000)
        ui { pn.state.value = pl.mati.carlauncher.data.ParkNear.State(dest, loading = false, spots = spots) }
        shot("$lang-park-2-lista", 6000)
        ui { pn.select(spots[1].id) }
        shot("$lang-park-3-wybrany", 4000)
        ui { pn.state.value = pl.mati.carlauncher.data.ParkNear.State(dest, loading = false, spots = emptyList(), error = true) }
        shot("$lang-park-4-blad", 1500)
        // parking wybrany: cel = parking, a dalej pieszo do prawdziwego celu
        val pk = pn.placeOf(spots[1], dest)
        val pr = route(pk, listOf(52.20560 to 21.01750, 52.2090 to 21.0190, pk.lat to pk.lon), emptyList())
        ui { pn.close(); RouteRepository.plan.value = RouteRepository.Plan(pk, alternatives = listOf(pr), computing = false, finalDest = dest) }
        shot("$lang-park-5-plan", 4000)
        ui { RouteRepository.start(ctx); UiState.go(Screen.HOME) }
        parked = false; line = pr.points.map { it.latitude to it.longitude }; along = 100.0
        shot("$lang-park-6-jazda", 6000)
        say("prowadzi na: ${RouteRepository.route.value?.dest?.name}, potem: ${RouteRepository.route.value?.finalDest?.name}, lista zamknięta: ${pn.state.value == null}")
        say("ostatnia mila z parkingu: " + pl.mati.carlauncher.data.LastMile.destFor(pk.lat, pk.lon))
        along = pr.cumulative.last() - 20; parked = true; Thread.sleep(6000)
        shot("$lang-park-7-na-parkingu", 500)
        ui { RouteRepository.stop(); RouteRepository.plan.value = RouteRepository.Plan(dest, alternatives = listOf(wr), computing = false); UiState.go(Screen.NAV) }
        Thread.sleep(3000)
        ui { pn.state.value = pl.mati.carlauncher.data.ParkNear.State(dest, loading = false, spots = spots, selected = spots[1].id); Prefs.mapEngine.value = "vector" }
        shot("$lang-park-8-3d", 20_000)
        shot("$lang-parks", 100)
        drive = false
    }

    /** Kreator, wybór układu ekranu: przełączanie układów nie może wyłączyć aplikacji (sprężysta animacja makiety). */
    @Test fun wizard() {
        val lang = InstrumentationRegistry.getArguments().getString("lang") ?: "pl"
        begin(lang); Prefs.mapEngine.value = "osm"; line = listOf(52.20560 to 21.01750, 52.2135 to 21.0293); parked = true
        launch()
        ui { Prefs.animations.value = true; Prefs.uiTheme.value = "classic"; UiState.openSetup(9) }
        shot("$lang-wizard-1", 3000)
        for (k in 1..4) {
            ui { Prefs.setHomeShowMedia(false) }; Thread.sleep(1200)
            ui { Prefs.setHomeShowMedia(true) }; Thread.sleep(1200)
            ui { Prefs.setHomeShowMap(false) }; Thread.sleep(1200)
            ui { Prefs.setHomeShowMap(true); Prefs.setHomeSwap(k % 2 == 1) }; Thread.sleep(1200)
            say("układy $k: krok ${UiState.setupStep.value}, faza ${UiState.phase.value}, motyw ${pl.mati.carlauncher.ui.CarColors.theme.home}")
        }
        shot("$lang-wizard", 500)
        drive = false
    }

    /** Skąd jest internet: Wi-Fi, hotspot (sieć z limitem), brak sieci i karta „Wi-Fi wyłączone”. */
    @Test fun net() {
        val lang = InstrumentationRegistry.getArguments().getString("lang") ?: "pl"
        begin(lang); Prefs.mapEngine.value = "osm"; line = listOf(52.20560 to 21.01750, 52.2135 to 21.0293); parked = true
        launch()
        val n = pl.mati.carlauncher.data.NetState
        fun st() = "${n.state.value} offline=${n.offline.value} wifi=${pl.mati.carlauncher.data.SystemControls.wifiOn.value} karta=${n.askWifi.value}"
        ui { pl.mati.carlauncher.data.ConnectRepository.paired.value = true }
        say("start: ${st()}"); shot("$lang-net-1-wifi", 2000)
        shell("cmd netpolicy set metered-network AndroidWifi true"); Thread.sleep(6000)
        say("sieć z limitem: ${st()}"); shot("$lang-net-2-hotspot", 1000)
        ui { UiState.controlCenter.value = true }; shot("$lang-net-3-panel", 2500); ui { UiState.controlCenter.value = false }
        shell("svc data disable"); shell("svc wifi disable"); Thread.sleep(8000)
        say("po 8 s bez sieci: ${st()}"); Thread.sleep(20_000)
        say("po 28 s bez sieci: ${st()}"); shot("$lang-net-4-brak", 500)
        ui { UiState.openSettings("conn") }; shot("$lang-net-5-ustawienia", 2500); ui { UiState.go(Screen.HOME) }
        val t = System.currentTimeMillis(); shell("svc wifi enable")
        while (n.state.value.kind.name == "NONE" && System.currentTimeMillis() - t < 90_000) Thread.sleep(200)
        say("sieć wróciła po ${(System.currentTimeMillis() - t) / 1000} s: ${st()}"); Thread.sleep(3000); say("po chwili: ${st()}"); shot("$lang-net", 1000)
        shell("cmd netpolicy set metered-network AndroidWifi undefined"); shell("svc data enable")
        drive = false
    }

    /** Pełny ekran (licznik) z trasą: ikonka P przy czasie przyjazdu. */
    @Test fun parkfull() {
        val lang = InstrumentationRegistry.getArguments().getString("lang") ?: "pl"
        begin(lang)
        Prefs.clusterView.value = "classic"; Prefs.clusterRes.value = 100
        val dest = RouteRepository.Place("Łazienki Królewskie", "Warszawa", 52.2135, 21.0293)
        val wr = route(dest, listOf(52.20560 to 21.01750, 52.2090 to 21.0190, 52.2135 to 21.0293), emptyList())
        line = wr.points.map { it.latitude to it.longitude }; along = 50.0; parked = true
        LocationRepository.onLocationChanged(fix())
        UiState.screen.value = Screen.HOME; UiState.mapFull.value = true
        launch()
        ui { RouteRepository.plan.value = RouteRepository.Plan(dest, alternatives = listOf(wr), computing = false); RouteRepository.start(ctx) }
        shot("$lang-parkfull-1", 16_000)
        ui { pl.mati.carlauncher.data.AbroadWatch.card.value = pl.mati.carlauncher.data.AbroadWatch.Card.Border("CZ", 8200, pl.mati.caros.core.Abroad.Need.YES) }
        shot("$lang-parkfull", 2500)
        drive = false
    }

    private fun begin(lang: String) {
        Prefs.init(ctx)
        Prefs.store?.edit()?.clear()?.putInt("cl_seen_code", Int.MAX_VALUE)?.putString("cl_seen_ver", BuildConfig.VERSION_NAME)?.putBoolean("tips_on", false)?.putString("ev_on", "0")
            ?.putString("lang", lang)?.commit()
        Prefs.profile.value = Profile("Anna", "", if (lang == "en") "My car" else "Moje auto", "2.0 TDI", "2018", setupDone = true)
        Prefs.bootAnim.value = false; Prefs.winter.value = "off"; Prefs.weatherFx.value = false; Prefs.iceWarn.value = false
        Prefs.themeMode.value = "dark"; Prefs.autoNight.value = false; Prefs.tireSnooze.value = Long.MAX_VALUE / 2; Prefs.suggestHome.value = false
        Prefs.destSuggest.value = false; Prefs.turboTimer.value = false; Prefs.homeTiles.value = "today,gear,weather,fuel"
        Prefs.abroadZones.value = false; Prefs.navVoice.value = false; Prefs.vignettes.value = emptyMap()
    }

    private fun launch() {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(5000)
        ui { UiState.phase.value = Phase.MAIN; Events.enabledAll.value = false; Guide.tipsOn.value = false }
        ui { ctx.getSystemService(LocationManager::class.java).removeUpdates(LocationRepository); demoData() }
        Thread {
            var n = 0
            while (drive) { try { ui { if (n % 4 == 0) LocationRepository.onLocationChanged(fix()); feed() } } catch (e: Throwable) { say("dane: $e") }; n++; Thread.sleep(250) }
        }.start()
    }
}
