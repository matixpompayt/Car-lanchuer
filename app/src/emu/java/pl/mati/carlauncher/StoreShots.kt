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
}
