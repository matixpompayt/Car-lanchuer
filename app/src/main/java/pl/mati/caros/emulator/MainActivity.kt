package pl.mati.caros.emulator

import android.content.ContentValues
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.EditText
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
    var routeName by mutableStateOf<String?>(null)
    var busy by mutableStateOf<String?>(null)
    var line by mutableStateOf("")
    /** Emulator na komputerze: aplikacje instaluje program na Windows. */
    var pc = false
    private var followNav = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        pc = intent.getBooleanExtra("pc", false)
        if (pc) androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        radio = Device(this, "Radio", "pl.mati.carlauncher.emu", 1280, 720, 160)
        phone = Device(this, "Telefon", "pl.mati.carosconnect.emu", 1080, 2340, 420)
        radio.onPayload = { t ->
            if (t.contains("#caros1.")) { phone.send(9, Bundle().apply { putString("text", t) }); say("Kod parowania przekazany do telefonu") }
            else say("CAR OS nie podał kodu. Dokończ najpierw przywitanie na radiu")
        }
        radio.onRoute = { p ->
            if (p.size >= 4) {
                val r = Engine.fromPoints(p)
                if (followNav && driving) engine.swap(r) else engine.use(r)
                followNav = true; routeName = r.name; setDrive(true)
            } else if (!followNav) say("Najpierw uruchom nawigację na radiu")
        }
        engine.use(Engine.offline()); routeName = null
        elm.start()
        lifecycleScope.launch(Dispatchers.Default) {
            var t = System.nanoTime()
            while (true) { delay(100); val n = System.nanoTime(); engine.tick(((n - t) / 1e9).coerceIn(0.01, 1.0)); t = n }
        }
        lifecycleScope.launch {
            while (true) {
                push(radio, engine.lat, engine.lon, engine.speed, 4f)
                push(phone, engine.phoneLat, engine.phoneLon, if (walking) 1.4 * 3.6 else engine.speed, if (walking) 7f else 5f)
                if (driving && !engine.driving) { driving = false; say("Koniec trasy") }
                fuel = engine.fuel.toFloat()
                line = "%d km/h   %d obr   bieg %s   %d °C   olej %d °C   %.1f V".format(engine.speed.toInt(), engine.rpm.toInt(), if (engine.gear == 0) "N" else engine.gear, engine.coolant.toInt(), engine.oil.toInt(), engine.volt)
                radio.fixSize(); phone.fixSize()
                delay(1000)
            }
        }
        if (!pc) Setup.check()
        setContent { Ui(this) }
        if (intent.getBooleanExtra("auto", false)) auto()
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
                followNav = false; engine.use(r); routeName = r.name; setDrive(true)
            } catch (e: Exception) { say("Trasa: ${e.message}") }
            busy = null
        }
    }

    fun navRoute() { followNav = false; radio.send(11) }
    fun pair() { if (!radio.running || !phone.running) say("Włącz oba ekrany") else radio.send(10) }
    fun say(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    fun shot(d: Device) {
        val bmp = try { d.view.getBitmap(d.w, d.h) } catch (_: Exception) { null } ?: return say("Ekran jest wyłączony")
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

    override fun onResume() { super.onResume(); Setup.tick++; listOf(radio, phone).forEach { if (it.running) it.send(13) } }

    override fun onDestroy() { radio.stop(); phone.stop(); super.onDestroy() }

    /** Klawiatura komputera pisze na ekranie, którego dotknięto ostatnio. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val d = Device.last
        if (d == null || !d.running || currentFocus is EditText || !d.view.isFocused || e.keyCode in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN)) return super.dispatchKeyEvent(e)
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
        delay(3_000); choose("Miasto") { try { Engine.plan("Miasto", Engine.PRESETS[0].second) } catch (_: Exception) { Engine.offline() } }
    }
}
