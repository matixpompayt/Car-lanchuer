package pl.mati.carlauncher.data

import pl.mati.carlauncher.BuildConfig
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Dodatek CAR OS ADAS (osobna aplikacja pl.mati.caros.adas): kamera + ostrzeżenia w tle.
 *  - CAR OS uruchamia / zatrzymuje go (automatycznie przy jeździe, zawsze albo ręcznie),
 *  - podaje mu prędkość z auta (OBD / CAN) i kolor akcentu,
 *  - odbiera stan (ostrzeżenia, auto przed tobą, linie pasa) i pokazuje go na swoim interfejsie,
 *  - instaluje i aktualizuje go z GitHuba (Ustawienia → Samochód → Dodatki).
 */
object Adas {
    /** ADAS z GitHuba (radio, aktualizacje przez CAR OS) albo z Google Play (inna nazwa pakietu, inny podpis) */
    const val PKG_GITHUB = "pl.mati.caros.adas"
    const val PKG_PLAY = "com.caros.adas"
    private val PKGS = listOf(PKG_GITHUB, PKG_PLAY)
    /** pakiet zainstalowanego ADAS (gdy oba – ten z GitHuba) */
    @Volatile var PKG = PKG_GITHUB
        private set
    /** klasa usługi jest taka sama w obu wersjach */
    private const val SERVICE = "pl.mati.caros.adas.AdasService"
    /** zainstalowany ADAS jest z Google Play – aktualizuje go sklep, nie CAR OS */
    val fromPlay: Boolean get() = PKG == PKG_PLAY && installed.value != null
    private const val REPO = "matixpompayt/Caros-adas"
    private const val STATE_ACTION = "pl.mati.caros.adas.STATE"
    private const val TRIPS_ACTION = "pl.mati.caros.adas.TRIPS"

    /** Jazda zapisana przez ADAS (najnowsza pierwsza; current = trwa). */
    data class Trip(
        val start: Long,
        val durS: Long,
        val km: Float,
        val score: Int,
        val fcw: Int,
        val ldw: Int,
        val headway: Int,
        val ped: Int,
        val green: Int,
        val avgHw: Float?,
        val minHw: Float?,
        val lanePct: Int?,
        val current: Boolean,
    )

    val trips = MutableStateFlow<List<Trip>>(emptyList())

    /** Nagrania z karty kamerki FV (z ADAS). */
    data class Recs(val available: Boolean, val sd: Boolean, val recording: Boolean, val locked: List<String>, val normal: List<String>, val source: String = "fv")

    val recs = MutableStateFlow<Recs?>(null)

    fun requestRecordings() {
        if (BuildConfig.PLAY) return
        if (!started) return
        try { app.sendBroadcast(Intent("pl.mati.caros.adas.GET_RECORDINGS").setPackage(PKG)) } catch (_: Exception) {}
    }

    /** zablokuj bieżący klip na karcie kamerki */
    fun lockClip() {
        if (!started) return
        try { app.sendBroadcast(Intent("pl.mati.caros.adas.LOCK").setPackage(PKG)) } catch (_: Exception) {}
    }

    /** ekran nagrań w ADAS; [name] = od razu odtwórz ten plik */
    fun openRecordings(ctx: Context, type: Int = 1, name: String? = null, src: String? = null) {
        val i = Intent("pl.mati.caros.adas.RECORDINGS_UI").setPackage(PKG).putExtra("type", type)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (src != null) i.putExtra("src", src)
        if (name != null) i.putExtra("name", name)
        try { ctx.startActivity(i) } catch (_: Exception) {}
    }

    /** nazwa pliku z kamerki → „14.12.2026 10:23:11” */
    fun prettyClip(name: String): String {
        val base = name.substringAfterLast('/')
        val m = Regex("""(20\d\d)[_\-]?(\d\d)[_\-]?(\d\d)[_\-]?(\d\d)[_\-]?(\d\d)[_\-]?(\d\d)""").find(base) ?: return base
        val (y, mo, d, h, mi, s) = m.destructured
        return "$d.$mo.$y $h:$mi:$s"
    }

    /** Ustawienia ADAS (z odpowiedzi ADAS; null = jeszcze nie znane). */
    val settings = MutableStateFlow<org.json.JSONObject?>(null)

    /** poproś ADAS o aktualne ustawienia */
    fun requestSettings() {
        if (BuildConfig.PLAY) return
        if (!started) return
        try { app.sendBroadcast(Intent("pl.mati.caros.adas.GET_SETTINGS").setPackage(PKG)) } catch (_: Exception) {}
    }

    /** zmień jedno ustawienie ADAS (Boolean / Float / String) */
    fun setSetting(key: String, value: Any) {
        if (!started) return
        val i = Intent("pl.mati.caros.adas.SET_SETTINGS").setPackage(PKG)
        when (value) {
            is Boolean -> i.putExtra(key, value)
            is Float -> i.putExtra(key, value)
            is Double -> i.putExtra(key, value.toFloat())
            is Int -> i.putExtra(key, value.toFloat())
            is String -> i.putExtra(key, value)
            else -> return
        }
        // od razu w interfejsie, potwierdzi odpowiedź ADAS
        settings.value?.let { settings.value = org.json.JSONObject(it.toString()).put(key, value) }
        try { app.sendBroadcast(i) } catch (_: Exception) {}
    }

    private fun parseTrips(json: String): List<Trip> = try {
        val arr = org.json.JSONObject(json).getJSONArray("trips")
        (0 until arr.length()).map { k ->
            val o = arr.getJSONObject(k)
            Trip(
                start = o.optLong("start"),
                durS = o.optLong("durS"),
                km = o.optDouble("km", 0.0).toFloat(),
                score = o.optInt("score", 100),
                fcw = o.optInt("fcw"), ldw = o.optInt("ldw"), headway = o.optInt("headway"),
                ped = o.optInt("ped"), green = o.optInt("green"),
                avgHw = o.optDouble("avgHw", -1.0).takeIf { it >= 0 }?.toFloat(),
                minHw = o.optDouble("minHw", -1.0).takeIf { it >= 0 }?.toFloat(),
                lanePct = o.optInt("lanePct", -1).takeIf { it >= 0 },
                current = o.optBoolean("current"),
            )
        }
    } catch (_: Exception) { emptyList() }

    /** Ostrzeżenia ADAS (nazwy jak w aplikacji ADAS). */
    enum class Alert(val text: String, val priority: Int) {
        FCW("HAMUJ!", 100),
        CUT_IN("Ktoś wjeżdża przed ciebie", 95),
        PEDESTRIAN("Pieszy lub rowerzysta przed tobą", 90),
        LDW_LEFT("Zjeżdżasz z pasa w lewo", 60),
        LDW_RIGHT("Zjeżdżasz z pasa w prawo", 60),
        HEADWAY("Za blisko – zachowaj odstęp", 40),
        STOP_SIGN("Znak STOP", 50),
        SPEEDING("Za szybko", 45),
        GREEN_LIGHT("Zielone – ruszaj", 35),
        LEAD_MOVED("Auto przed tobą ruszyło", 30),
        CURVE_LEFT("Zakręt w lewo – zwolnij", 42),
        CURVE_RIGHT("Zakręt w prawo – zwolnij", 42),
        ISLAND("Wysepka przed tobą", 38),
        CROSSWALK("Przejście dla pieszych", 37),
        ROUNDABOUT("Rondo", 36),
    }

    data class State(
        val running: Boolean,
        val source: String,
        val status: String,
        val active: Set<Alert>,
        val leadM: Float?,
        val ttc: Float?,
        val headway: Float?,
        val laneL: Boolean,
        val laneR: Boolean,
        val fps: Float,
        val version: String,
        val at: Long,
        val night: Boolean = false,
        /** ograniczenie prędkości ze znaku (null = brak) */
        val limit: Int? = null,
        val camRec: Boolean = false,
        val camSd: Boolean = false,
        val lockedAt: Long = 0L,
        /** zakręt: promień w m ze znakiem (− lewo, + prawo), 0 = prosto */
        val curveR: Float = 0f,
        /** zalecana prędkość na zakręcie (0 = brak) */
        val curveKmh: Int = 0,
        /** co widać na drodze: crosswalk, hatch, keep_right, keep_left, roundabout, crossing */
        val road: Set<String> = emptySet(),
    ) {
        /** Świeże dane z działającego ADAS (ostatnie 3 s). */
        val live: Boolean get() = running && System.currentTimeMillis() - at < 3000
        val top: Alert? get() = if (live) active.maxByOrNull { it.priority } else null
    }

    val state = MutableStateFlow<State?>(null)
    /** Wersja zainstalowanego ADAS (null = nie ma). */
    val installed = MutableStateFlow<String?>(null)
    private var installedCode = 0L

    sealed class Upd {
        object Idle : Upd()
        object Checking : Upd()
        object UpToDate : Upd()
        data class Available(val name: String, val code: Int, val url: String, val size: Long) : Upd()
        data class Downloading(val name: String, val progress: Float) : Upd()
        data class Ready(val name: String, val file: File) : Upd()
        data class Error(val message: String) : Upd()
    }

    val upd = MutableStateFlow<Upd>(Upd.Idle)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var started = false
    private lateinit var app: Context

    fun start(ctx: Context) {
        if (started || BuildConfig.PLAY) return // dodatek działa tylko z wersją z GitHuba
        started = true
        app = ctx.applicationContext
        refreshInstalled()
        ContextCompat.registerReceiver(app, receiver, IntentFilter(STATE_ACTION), ContextCompat.RECEIVER_EXPORTED)
        // jazdy z ADAS – trzymamy ostatnią listę, żeby była widoczna też, gdy ADAS nie działa
        val tsp = app.getSharedPreferences("adas_trips", Context.MODE_PRIVATE)
        trips.value = parseTrips(tsp.getString("json", null) ?: "{\"trips\":[]}")
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val json = i.getStringExtra("json") ?: return
                trips.value = parseTrips(json)
                tsp.edit().putString("json", json).apply()
            }
        }, IntentFilter(TRIPS_ACTION), ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val json = i.getStringExtra("json") ?: return
                settings.value = try { org.json.JSONObject(json) } catch (_: Exception) { null }
            }
        }, IntentFilter("pl.mati.caros.adas.SETTINGS"), ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val o = try { org.json.JSONObject(i.getStringExtra("json") ?: return) } catch (_: Exception) { return }
                fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
                recs.value = Recs(o.optBoolean("available"), o.optBoolean("sd"), o.optBoolean("recording"), list("locked"), list("normal"), o.optString("source", "fv"))
            }
        }, IntentFilter("pl.mati.caros.adas.RECORDINGS"), ContextCompat.RECEIVER_EXPORTED)
        // ADAS: wyślij nagranie do telefonu (CAR OS Connect pobierze je z radia w sieci hotspotu)
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val o = try { org.json.JSONObject(i.getStringExtra("json") ?: return) } catch (_: Exception) { return }
                val err = try { ConnectRepository.publishClip(o) } catch (e: Exception) { e.message ?: "Błąd" }
                try {
                    c.sendBroadcast(Intent("pl.mati.caros.adas.CLIP_RESULT").setPackage(PKG).putExtra("id", o.optString("id")).putExtra("err", err))
                } catch (_: Exception) {}
            }
        }, IntentFilter("pl.mati.caros.adas.CLIP_OFFER"), ContextCompat.RECEIVER_EXPORTED)
        // po instalacji / aktualizacji / usunięciu ADAS
        val pf = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.data?.schemeSpecificPart !in PKGS) return
                refreshInstalled()
                if (i.action == Intent.ACTION_PACKAGE_REMOVED) state.value = null
                if (upd.value is Upd.Ready) upd.value = Upd.UpToDate
            }
        }, pf, ContextCompat.RECEIVER_EXPORTED)
        scope.launch { controller() }
        // sprawdź aktualizację dodatku raz po starcie
        scope.launch { delay(60_000); if (installed.value != null) check(silent = true) }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val active = (i.getStringExtra("active") ?: "").split(',').mapNotNull { n -> Alert.values().firstOrNull { it.name == n } }.toSet()
            fun f(k: String) = i.getFloatExtra(k, -1f).takeIf { it >= 0f }
            state.value = State(
                running = i.getBooleanExtra("running", false),
                source = i.getStringExtra("source") ?: "",
                status = i.getStringExtra("status") ?: "",
                active = active,
                leadM = f("leadM"),
                ttc = f("ttc"),
                headway = f("headway"),
                laneL = i.getBooleanExtra("laneL", false),
                laneR = i.getBooleanExtra("laneR", false),
                fps = i.getFloatExtra("fps", 0f),
                version = i.getStringExtra("version") ?: "",
                at = System.currentTimeMillis(),
                night = i.getBooleanExtra("night", false),
                limit = i.getIntExtra("limit", 0).takeIf { it > 0 },
                camRec = i.getBooleanExtra("camRec", false),
                camSd = i.getBooleanExtra("camSd", false),
                lockedAt = i.getLongExtra("lockedAt", 0L),
                curveR = i.getFloatExtra("curveR", 0f),
                curveKmh = i.getIntExtra("curveKmh", 0),
                road = (i.getStringExtra("road") ?: "").split(',').filter { it.isNotBlank() }.toSet(),
            )
        }
    }

    fun refreshInstalled() {
        if (BuildConfig.PLAY) return
        for (p in PKGS) {
            val pi = try { app.packageManager.getPackageInfo(p, 0) } catch (_: Exception) { null } ?: continue
            PKG = p
            installedCode = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
            installed.value = pi.versionName ?: "?"
            return
        }
        PKG = PKG_GITHUB
        installedCode = 0
        installed.value = null
    }

    // ------------------------------------------------------------------ sterowanie

    private fun component() = ComponentName(PKG, SERVICE)

    fun startNow() {
        if (installed.value == null) return
        lastStart = System.currentTimeMillis()
        val i = Intent("pl.mati.caros.adas.START").setComponent(component()).putExtra("from", "caros")
        try { ContextCompat.startForegroundService(app, i) } catch (e: Exception) { Diag.log("ADAS: nie mogę uruchomić – ${e.message}") }
    }

    fun stopNow() {
        if (installed.value == null) return
        val i = Intent("pl.mati.caros.adas.STOP").setComponent(component())
        try { app.startService(i) } catch (_: Exception) {}
    }

    /** Ekran ADAS: podgląd kamery z wykrywaniem, kalibracja, ustawienia. */
    fun openPreview(ctx: Context) {
        val i = ctx.packageManager.getLaunchIntentForPackage(PKG)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        try { ctx.startActivity(i) } catch (_: Exception) {}
    }

    private var lastStart = 0L
    private var stillSince = 0L
    private var lastAccent = 0

    /** Co pół sekundy: prędkość z auta dla ADAS, kolor akcentu, automatyczny start i stop. */
    private suspend fun controller() {
        var tick = 0
        while (true) {
            delay(500)
            tick++
            if (installed.value == null || !Prefs.adasEnabled.value) {
                if (state.value?.live == true && installed.value != null) stopNow()
                continue
            }
            val obd = Vehicle.data.value.speed
            if (obd != null) {
                try { app.sendBroadcast(Intent("pl.mati.caros.SPEED").setPackage(PKG).putExtra("kmh", obd.toFloat())) } catch (_: Exception) {}
            }
            val acc = Prefs.accent.value
            if (acc != lastAccent || tick % 120 == 0) {
                lastAccent = acc
                try { app.sendBroadcast(Intent("pl.mati.caros.THEME").setPackage(PKG).putExtra("accent", acc)) } catch (_: Exception) {}
            }
            val now = System.currentTimeMillis()
            val running = state.value?.live == true
            val kmh = obd ?: LocationRepository.gpsSpeed.value ?: 0
            when (Prefs.adasMode.value) {
                "always" -> if (!running && now - lastStart > 15_000) startNow()
                "auto" -> {
                    if (kmh >= 5) {
                        stillSince = 0
                        if (!running && now - lastStart > 15_000) startNow()
                    } else if (running) {
                        if (stillSince == 0L) stillSince = now
                        // dłuższy postój (parking, nie światła) – kamera odpoczywa
                        if (now - stillSince > Prefs.adasStopMin.value * 60_000L) { stopNow(); stillSince = 0 }
                    }
                }
                else -> {}
            }
        }
    }

    // ------------------------------------------------------------------ instalacja i aktualizacje

    fun check(silent: Boolean = false) {
        if (BuildConfig.PLAY || upd.value is Upd.Downloading) return
        // ADAS ze Sklepu Play ma inny podpis – APK z GitHuba by się na niego nie zainstalował
        if (fromPlay) { if (!silent) upd.value = Upd.Error("ADAS z Google Play – aktualizacje przez Sklep Play"); return }
        job?.cancel()
        job = scope.launch {
            if (!silent) upd.value = Upd.Checking
            try {
                val r = fetch()
                upd.value = when {
                    r == null -> if (silent) Upd.Idle else Upd.Error("Brak wydań ADAS")
                    installed.value == null || r.code > installedCode -> r
                    else -> Upd.UpToDate
                }
                if (r != null && installed.value != null && r.code > installedCode) {
                    NotificationRepository.postSystem("adas-update", "Aktualizacja CAR OS ADAS", "Wersja ${r.name} – Ustawienia → Kamera ADAS", null)
                }
            } catch (e: Exception) {
                upd.value = if (silent) Upd.Idle else Upd.Error(e.message ?: "Brak połączenia")
            }
        }
    }

    /** Najnowsze wydanie ADAS z GitHuba; numer builda z „<!-- code:N -->” w opisie (jak versionCode). */
    private fun fetch(): Upd.Available? {
        val c = URL("https://api.github.com/repos/$REPO/releases?per_page=15").openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "CarOS")
        try {
            if (c.responseCode !in 200..299) throw IOException("Serwer: HTTP ${c.responseCode}")
            val arr = org.json.JSONArray(c.inputStream.bufferedReader().use { it.readText() })
            var best: Upd.Available? = null
            for (k in 0 until arr.length()) {
                val j = arr.getJSONObject(k)
                if (j.optBoolean("draft")) continue
                val code = Regex("""<!-- code:(\d+) -->""").find(j.optString("body"))?.groupValues?.get(1)?.toIntOrNull() ?: continue
                val assets = j.optJSONArray("assets") ?: continue
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk") && (best == null || code > best.code)) {
                        best = Upd.Available(j.optString("tag_name").removePrefix("v"), code, a.optString("browser_download_url"), a.optLong("size"))
                    }
                }
            }
            return best
        } finally {
            c.disconnect()
        }
    }

    fun download() {
        val r = upd.value as? Upd.Available ?: return
        job?.cancel()
        job = scope.launch {
            val out = File(File(app.cacheDir, "updates").apply { mkdirs() }, "adas.apk")
            try {
                upd.value = Upd.Downloading(r.name, 0f)
                val c = (URL(r.url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("Accept", "application/octet-stream")
                }
                try {
                    if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
                    val total = if (c.contentLengthLong > 0) c.contentLengthLong else r.size
                    c.inputStream.use { input ->
                        out.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastEmit = 0L
                            while (isActive) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                val now = System.currentTimeMillis()
                                if (now - lastEmit > 150 && total > 0) { lastEmit = now; upd.value = Upd.Downloading(r.name, (done.toFloat() / total).coerceIn(0f, 1f)) }
                            }
                        }
                    }
                } finally {
                    c.disconnect()
                }
                if (!isActive) return@launch
                upd.value = Upd.Ready(r.name, out)
                install(app)
            } catch (e: Exception) {
                out.delete()
                upd.value = Upd.Error("Pobieranie nie powiodło się: ${e.message}")
            }
        }
    }

    /** Systemowy instalator (na Androidzie 10 raz trzeba zezwolić CAR OS na instalowanie aplikacji). */
    fun install(ctx: Context): Boolean {
        val s = upd.value as? Upd.Ready ?: return false
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { ctx.startActivity(i) } catch (_: Exception) {}
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", s.file)
        @Suppress("DEPRECATION")
        val i = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setData(uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        return try { ctx.startActivity(i); true } catch (_: Exception) { false }
    }
}
