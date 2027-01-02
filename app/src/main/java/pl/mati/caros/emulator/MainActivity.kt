package pl.mati.caros.emulator

import android.content.ContentValues
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    val engine = Engine()
    private val elm = Elm(engine)
    lateinit var radio: Device
    lateinit var phone: Device

    // przełączniki (Compose)
    var net by mutableStateOf(true)
    var gps by mutableStateOf(true)
    var obd by mutableStateOf(true)
    var tunnel by mutableStateOf(0)
    var ignition by mutableStateOf(true)
    var walking by mutableStateOf(false)
    var driving by mutableStateOf(false)
    var manual by mutableStateOf(false)
    var wanted by mutableStateOf(50f)
    var fault by mutableStateOf(false)
    var overheat by mutableStateOf(false)
    var alternator by mutableStateOf(false)
    var outside by mutableStateOf(4f)
    var fuel by mutableStateOf(60f)
    var busy by mutableStateOf<String?>(null)
    var dash by mutableStateOf(Dash())
    var route by mutableStateOf<Engine.Route?>(null)

    // układ
    var shown by mutableStateOf(setOf(Shown.RADIO, Shown.PHONE))
    var focus by mutableStateOf<Shown?>(null)
    /** Klawiatura telefonu jest otwarta dla ekranu radia albo telefonu. */
    var typing by mutableStateOf(false)
    var section by mutableStateOf<Section?>(null)
    private val prefs by lazy { getSharedPreferences("uklad", MODE_PRIVATE) }

    /** Emulator na komputerze: nowe wersje samego emulatora instaluje program na Windows. */
    var pc = false
    private var followNav = false

    /** Okienko z wyłączaniem. */
    var askOff by mutableStateOf(false)
    /** Trwa zamykanie wszystkiego. */
    var leaving by mutableStateOf(false)

    /** Wyłącza CAR OS i Connect całkowicie, emulator zostaje. */
    fun appsOff() { askOff = false; setDrive(false); radio.stop(); phone.stop() }

    /** Wyłącza wszystko: CAR OS, Connect i sam emulator, a na komputerze także Androida. */
    fun quit() {
        if (leaving) return
        leaving = true; appsOff(); elm.stop()
        val h = android.os.Handler(mainLooper)
        lifecycleScope.launch {
            val limit = android.os.SystemClock.elapsedRealtime() + Device.LIMIT
            delay(700)
            while (!(radio.gone && phone.gone) && android.os.SystemClock.elapsedRealtime() < limit) delay(100)
            // wersje sprzed tej zmiany nie zamykają się same: resztę sprząta system
            val am = getSystemService(android.app.ActivityManager::class.java)
            Kind.entries.forEach { k -> Channel.entries.forEach { c -> try { am.killBackgroundProcesses(k.base + c.suffix) } catch (_: Exception) {} } }
            // program na Windows czeka na ten plik i zamyka Androida
            prefs.getString("sesja", null)?.let { s -> try { java.io.File(getExternalFilesDir(null), "wylacz-$s").writeText("1") } catch (_: Exception) {} }
            finishAndRemoveTask()
            h.postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 800)
        }
    }

    fun device(s: Shown) = if (s == Shown.PHONE) phone else radio

    fun toggle(s: Shown) {
        val n = if (s in shown) shown - s else shown + s
        if (n.isEmpty()) return
        focus = null; shown = n
        prefs.edit().putString("ekrany", n.joinToString(",") { it.name }).apply()
        if (s in n) device(s).start()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // miejsce na paski i klawiaturę liczy układ emulatora, a nie system
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        pc = intent.getBooleanExtra("pc", false) || prefs.getBoolean("pc", false)
        if (pc) prefs.edit().putBoolean("pc", true).apply()
        if (pc) androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        try { getExternalFilesDir(null)?.listFiles { f -> f.name.startsWith("wylacz-") }?.forEach { it.delete() } } catch (_: Exception) {}
        Apps.init(this)
        prefs.getString("ekrany", null)?.split(',')?.mapNotNull { n -> Shown.entries.firstOrNull { it.name == n } }?.toSet()?.takeIf { it.isNotEmpty() }?.let { shown = it }
        section = if (resources.configuration.screenWidthDp >= 900) Section.ROUTE else null
        radio = Device(this, "Radio", Apps.pkg(Kind.CAR), 1280, 720, 160)
        phone = Device(this, "Telefon", Apps.pkg(Kind.PHONE), 1080, 2340, 420)
        Apps.onInstalled = { k -> (if (k == Kind.CAR) radio else phone).use(Apps.pkg(k)); if (Kind.entries.all { Apps.has(it) }) startShown() }
        radio.onPayload = { t ->
            if (t.contains("#caros1.")) { phone.send(9, Bundle().apply { putString("text", t) }); say("Sparowano radio z telefonem") }
            else say("CAR OS nie podał kodu. Dokończ najpierw przywitanie na radiu")
        }
        radio.onRoute = { p ->
            if (p.size >= 4) {
                val r = Engine.fromPoints(p)
                if (followNav && driving) engine.swap(r) else engine.use(r)
                followNav = true; route = r; setDrive(true)
            } else if (!followNav) say("Najpierw uruchom nawigację na radiu")
        }
        engine.use(Engine.offline())
        elm.start()
        lifecycleScope.launch(Dispatchers.Default) {
            var t = System.nanoTime()
            while (true) { delay(100); val n = System.nanoTime(); engine.tick(((n - t) / 1e9).coerceIn(0.01, 1.0)); t = n }
        }
        lifecycleScope.launch {
            while (true) {
                dash = Dash(engine.speed.toInt(), engine.rpm.toInt() / 10 * 10, engine.gear, engine.coolant.toInt(), engine.oil.toInt(), Math.round(engine.volt * 10) / 10f, engine.along)
                delay(200)
            }
        }
        lifecycleScope.launch {
            while (true) {
                push(radio, engine.lat, engine.lon, engine.speed, 4f)
                push(phone, engine.phoneLat, engine.phoneLon, if (walking) 1.4 * 3.6 else engine.speed, if (walking) 7f else 5f)
                if (driving && !engine.driving) { driving = false; say("Koniec trasy") }
                fuel = engine.fuel.toFloat()
                radio.fixSize(); phone.fixSize()
                delay(1000)
            }
        }
        setContent { Ui(this) }
        startShown()
        test(intent)
        if (intent.getBooleanExtra("auto", false)) auto()
    }

    /** Włącza widoczne ekrany, których aplikacje są zainstalowane. */
    fun startShown() {
        if (leaving) return
        if (Apps.has(Kind.CAR) && (Shown.RADIO in shown || Shown.CLUSTER in shown)) radio.start()
        if (Apps.has(Kind.PHONE) && Shown.PHONE in shown) phone.start()
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); test(i) }

    /** Próby na GitHubie ustawiają układ poleceniem: ekrany i otwarty panel. */
    private fun test(i: Intent) {
        i.getStringExtra("sesja")?.let { prefs.edit().putString("sesja", it).apply() }
        if (i.getBooleanExtra("wylacz", false)) quit()
        i.getStringExtra("ekrany")?.let { t -> shown = t.split(',').mapNotNull { n -> Shown.entries.firstOrNull { it.name == n } }.toSet(); focus = null; startShown() }
        i.getStringExtra("panel")?.let { t -> section = Section.entries.firstOrNull { it.name == t } }
        i.getStringExtra("kanal")?.let { t -> Channel.entries.firstOrNull { it.key == t }?.let { c -> Kind.entries.forEach { Apps.choose(it, c) } } }
        i.getStringExtra("instaluj")?.let { t ->
            lifecycleScope.launch { Apps.check(self = false, ask = true); while (Apps.checking) delay(200); Kind.entries.firstOrNull { it.key == t }?.let { Apps.install(it) } }
        }
        if (i.hasExtra("licznik")) radio.clusterView(i.getBooleanExtra("licznik", true))
    }

    private fun push(d: Device, lat: Double, lon: Double, kmh: Double, acc: Float) = d.send(6, Bundle().apply {
        val tun = tunnel > 0
        putBoolean("net", net && !tun); putBoolean("gps", gps && !tun); putBoolean("bt", ignition && !walking); putBoolean("obd", obd)
        putDouble("lat", lat); putDouble("lon", lon); putFloat("speed", (kmh / 3.6).toFloat()); putFloat("bearing", engine.bearing.toFloat()); putFloat("acc", acc)
        putDouble("fuel", engine.fuel); putDouble("outside", engine.outside)
    })

    fun setDrive(v: Boolean) {
        if (v && !ignition) setPower(true)
        if (v && walking) setWalk(false)
        driving = v; engine.driving = v
    }

    fun setPower(v: Boolean) {
        ignition = v; engine.ignition = v
        if (!v) { driving = false; engine.driving = false }
        radio.send(12, Bundle().apply { putBoolean("on", v) })
    }

    fun setWalk(v: Boolean) { if (v && driving) setPower(false); walking = v; engine.walking = v }
    fun setObdOn(v: Boolean) { obd = v; if (!v) elm.drop() }

    fun startTunnel() {
        if (tunnel > 0) { tunnel = 0; return }
        tunnel = 30
        lifecycleScope.launch { while (tunnel > 0) { delay(1000); if (tunnel > 0) tunnel-- } }
    }

    fun choose(name: String, go: suspend () -> Engine.Route) {
        busy = name
        lifecycleScope.launch {
            try {
                val r = withContext(Dispatchers.IO) { go() }
                followNav = false; engine.use(r); route = r; setDrive(true)
            } catch (e: Exception) { say("Trasa: ${e.message}") }
            busy = null
        }
    }

    fun preset(p: Engine.Companion.Preset) = choose(p.name) { Engine.plan(p.name, p.pts) }
    fun playPause() { if (route == null) preset(Engine.PRESETS[0]) else { if (!driving && engine.along > engine.route!!.length - 5) engine.seek(0.0); setDrive(!driving) } }
    fun navRoute() { followNav = false; radio.send(11) }
    fun pair() { if (!radio.running || !phone.running) say("Włącz oba ekrany") else radio.send(10) }
    fun say(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    fun shot(d: Device) {
        val bmp = (if (d.running) try { d.view.getBitmap(d.w, d.h) } catch (_: Exception) { null } else null) ?: return say("Najpierw włącz ten ekran")
        lifecycleScope.launch(Dispatchers.IO) {
            val name = "${d.title}-${java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())}.png"
            val u = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CAR OS Emulator")
            })
            u?.let { contentResolver.openOutputStream(it)?.use { o -> bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o) } }
            withContext(Dispatchers.Main) { say(if (u != null) "Zapisano w Obrazy/CAR OS Emulator" else "Nie zapisano zrzutu") }
        }
    }

    fun share(text: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Wyślij opis awarii"))

    override fun onResume() { super.onResume(); Apps.resumed(); Apps.check(self = !pc); listOf(radio, phone).forEach { if (it.running) it.send(13) } }

    override fun onDestroy() { radio.stop(); phone.stop(); elm.stop(); super.onDestroy() }

    /** Klawiatura komputera pisze na ekranie, którego dotknięto ostatnio. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val d = Device.last
        if (d == null || !d.running || !d.view.isFocused || e.keyCode in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN)) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) {
            val c = e.unicodeChar
            when {
                e.keyCode == KeyEvent.KEYCODE_BACK || e.keyCode == KeyEvent.KEYCODE_ESCAPE -> d.back()
                e.keyCode == KeyEvent.KEYCODE_DEL || e.keyCode == KeyEvent.KEYCODE_ENTER -> d.key(e.keyCode)
                c >= 32 && c and android.view.KeyCharacterMap.COMBINING_ACCENT == 0 -> d.text(String(Character.toChars(c)))
                else -> return super.dispatchKeyEvent(e)
            }
        }
        return true
    }

    /** Próba automatyczna (GitHub Actions): oba ekrany, parowanie, jazda. */
    private fun auto() = lifecycleScope.launch {
        delay(1500); radio.start(); phone.start()
        delay(45_000); pair()
        delay(5_000); radio.send(14)
        delay(3_000); choose("Miasto") { try { Engine.plan("Miasto", Engine.PRESETS[0].pts) } catch (_: Exception) { Engine.offline() } }
    }
}

/** Wskazania auta do pokazania. */
data class Dash(val speed: Int = 0, val rpm: Int = 0, val gear: Int = 0, val coolant: Int = 0, val oil: Int = 0, val volt: Float = 0f, val along: Double = 0.0)
