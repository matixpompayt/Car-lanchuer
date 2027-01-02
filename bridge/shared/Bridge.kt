package pl.mati.emu

import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.app.Service
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.view.inputmethod.EditorInfo
import java.io.File

/**
 * Pełne wyłączenie aplikacji: usługi, powiadomienia, zadania i alarmy w tle, na końcu sam proces.
 * Dane, ustawienia i parowanie zostają. Wszystko wraca, gdy emulator znowu włączy ekran.
 */
object Off {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var ctx: Context
    private var step = 0
    @Volatile private var turn = 0
    @Volatile var going = false; private set

    private val run = object : Runnable {
        override fun run() {
            if (step == 0) background(false)
            val left = stopServices()
            // zatrzymana jazda potrafi jeszcze włączyć czuwanie, dlatego kilka podejść
            if (++step < 3 || (left > 0 && step < 8)) { h.postDelayed(this, 250); return }
            try { ctx.getSystemService(NotificationManager::class.java).cancelAll() } catch (_: Exception) {}
            android.util.Log.i("EMU", "off ${ctx.packageName}")
            kill()
        }
    }

    fun kill() = android.os.Process.killProcess(android.os.Process.myPid())

    fun start(c: Context) {
        ctx = c.applicationContext; going = true; step = 0; h.removeCallbacks(run); h.postDelayed(run, 200)
        // gdyby główny wątek utknął (np. na zamykaniu mapy), proces i tak się kończy
        val t = ++turn
        Thread { SystemClock.sleep(3000); if (going && t == turn) { android.util.Log.i("EMU", "off po czasie"); kill() } }.apply { isDaemon = true }.start()
    }

    fun cancel(c: Context) { ctx = c.applicationContext; going = false; turn++; h.removeCallbacks(run); background(true) }

    /** System obudził aplikację (alarm, widżet, start telefonu), a emulator jest wyłączony: zamyka się sama, zanim system ją zamrozi (ok. 10 s). */
    fun guard(c: Context) {
        h.postDelayed({ if (!BridgeService.alive && !going) { if (Screens.windows > 0) guard(c) else start(c) } }, 7_000)
    }

    @Suppress("DEPRECATION")
    private fun stopServices(): Int = try {
        val l = ctx.getSystemService(android.app.ActivityManager::class.java).getRunningServices(100).filter { it.service.packageName == ctx.packageName && it.started }
        l.forEach { try { ctx.stopService(Intent().setComponent(it.service)) } catch (_: Exception) {} }
        l.size
    } catch (_: Exception) { 0 }

    /** Odbiorniki (alarmy, start telefonu, Bluetooth auta) oraz dostęp do powiadomień i ułatwienia dostępu działają tylko przy włączonym emulatorze. */
    @Suppress("DEPRECATION")
    private fun background(on: Boolean) {
        try {
            val pm = ctx.packageManager
            val p = pm.getPackageInfo(ctx.packageName, PackageManager.GET_RECEIVERS or PackageManager.GET_SERVICES or PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS)
            val system = setOf("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", "android.permission.BIND_ACCESSIBILITY_SERVICE")
            val list: List<ComponentInfo> = p.receivers.orEmpty().filter { it.name.startsWith("pl.mati.") && it.metaData?.containsKey("android.appwidget.provider") != true } +
                p.services.orEmpty().filter { it.permission in system }
            val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            for (i in list) {
                val n = ComponentName(ctx, i.name)
                if (pm.getComponentEnabledSetting(n) != want) pm.setComponentEnabledSetting(n, want, PackageManager.DONT_KILL_APP)
            }
        } catch (e: Exception) { android.util.Log.w("EMU", "background $on: $e") }
        // zadania okresowe WorkManager sam odtworzy przy następnym starcie
        if (!on) try {
            val js = ctx.getSystemService(JobScheduler::class.java)
            if (Build.VERSION.SDK_INT >= 34) js.cancelInAllNamespaces() else js.cancelAll()
        } catch (_: Exception) {}
    }
}

/** Start razem z procesem: dziennik awarii, przełącznik internetu, lista ekranów aplikacji. */
class EmuInit : ContentProvider() {
    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        Net.install()
        val file = File(ctx.filesDir, "emu_crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            if (Off.going) Off.kill()
            try { file.writeText("Wątek: ${t.name}\n" + android.util.Log.getStackTraceString(e)) } catch (_: Throwable) {}
            prev?.uncaughtException(t, e)
        }
        if (Build.VERSION.SDK_INT >= 30) Thread { nativeCrash(ctx, file) }.start()
        (ctx.applicationContext as? Application)?.registerActivityLifecycleCallbacks(Screens)
        Off.guard(ctx)
        return true
    }
    /** Awaria w bibliotece natywnej (np. mapa) albo zawieszenie: opis od systemu, bo zwykły dziennik ich nie łapie. */
    @androidx.annotation.RequiresApi(30)
    private fun nativeCrash(ctx: Context, file: File) {
        try {
            val e = ctx.getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(ctx.packageName, 0, 1).firstOrNull() ?: return
            val seen = File(ctx.filesDir, "emu_exit.txt")
            if (seen.exists() && seen.readText() == e.timestamp.toString()) return
            seen.writeText(e.timestamp.toString())
            val what = when (e.reason) {
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "Awaria w bibliotece natywnej"
                android.app.ApplicationExitInfo.REASON_ANR -> "Aplikacja się zawiesiła"
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "Zabrakło pamięci, system zamknął aplikację"
                else -> return
            }
            val trace = if (e.reason == android.app.ApplicationExitInfo.REASON_ANR) e.traceInputStream?.bufferedReader()?.use { it.readText().substringAfter("\"main\"").take(6000) }.orEmpty() else ""
            if (!file.exists()) file.writeText("$what\n${e.description.orEmpty()}\n$trace")
        } catch (_: Exception) {
        }
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

/**
 * Ekran emulatora. Android nie pozwala zwykłej aplikacji otworzyć ekranu (Activity) na własnym wyświetlaczu wirtualnym,
 * więc MainActivity działa jako osadzona (ActivityGroup), a jej okno jest dodane wprost do tego wyświetlacza.
 */
@Suppress("DEPRECATION")
object Screens : Application.ActivityLifecycleCallbacks {
    @Volatile var display: VirtualDisplay? = null
    var group: StartActivity? = null
    var main: Activity? = null
    private var root: View? = null
    val displayId: Int get() = display?.display?.displayId ?: -1
    val running get() = main != null && root != null

    /** Kontekst wyświetlacza emulatora: rozmiar i gęstość radia albo telefonu, nie prawdziwego ekranu. */
    @JvmStatic fun wrap(base: Context): Context {
        val d = display?.display ?: return base
        val m = android.util.DisplayMetrics().also { d.getRealMetrics(it) }
        val c = android.content.res.Configuration(base.resources.configuration)
        c.densityDpi = m.densityDpi
        c.screenWidthDp = (m.widthPixels / m.density).toInt(); c.screenHeightDp = (m.heightPixels / m.density).toInt()
        c.smallestScreenWidthDp = minOf(c.screenWidthDp, c.screenHeightDp)
        c.orientation = if (m.widthPixels > m.heightPixels) 2 else 1
        c.screenLayout = 0; c.fontScale = 1f
        return base.createDisplayContext(d).createConfigurationContext(c)
    }

    private fun wm(ctx: Context): WindowManager? = display?.display?.let { ctx.applicationContext.createDisplayContext(it).getSystemService(WindowManager::class.java) }
    @JvmStatic fun service(ctx: Context, name: String): Any? = if (name == Context.WINDOW_SERVICE) wm(ctx) else null

    /** Okna dialogowe (Compose) też trafiają na wyświetlacz emulatora. Wywołanie dokłada budowanie. */
    @JvmStatic fun dialog(d: android.app.Dialog) { if (display != null) d.window?.setType(TYPE_PRIVATE_PRESENTATION) }
    const val TYPE_PRIVATE_PRESENTATION = 2030

    @JvmStatic fun toast(c: Context, t: CharSequence?, len: Int): android.widget.Toast = android.widget.Toast.makeText(c.applicationContext, t, len)

    fun open(g: StartActivity) {
        close()
        group = g
        val w = g.localActivityManager.startActivity("main", Intent(g, Hooks.main).setAction(Intent.ACTION_MAIN))
        val a = g.localActivityManager.getActivity("main") ?: throw IllegalStateException("Aplikacja się nie otworzyła")
        main = a
        val v = w.decorView
        val p = WindowManager.LayoutParams()
        p.copyFrom(w.attributes)
        p.type = TYPE_PRIVATE_PRESENTATION; p.token = null
        p.width = WindowManager.LayoutParams.MATCH_PARENT; p.height = WindowManager.LayoutParams.MATCH_PARENT
        p.flags = p.flags or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
        v.visibility = View.VISIBLE
        wm(g)!!.addView(v, p)
        root = v
    }

    fun close() {
        val v = root; val g = group
        root = null; main = null; group = null
        try { g?.localActivityManager?.destroyActivity("main", true) } catch (_: Exception) {}
        if (v != null) try { wm(v.context)?.removeViewImmediate(v) } catch (_: Exception) {}
        try { g?.finishAndRemoveTask() } catch (_: Exception) {}
    }

    /** Powrót do emulatora z innego ekranu (zgoda, aparat, ustawienia): aplikacja odświeża się jak zwykle. */
    fun resume() {
        val m = group?.localActivityManager ?: return
        try { m.dispatchPause(false); m.dispatchResume() } catch (_: Exception) {}
    }

    override fun onActivityCreated(a: Activity, b: Bundle?) {}
    override fun onActivityDestroyed(a: Activity) { if (a === main) { main = null } }
    /** Ile okien aplikacji jest otwartych, także poza emulatorem (np. udostępnianie z Map). */
    var windows = 0; private set
    override fun onActivityStarted(a: Activity) { windows++ }
    override fun onActivityResumed(a: Activity) {}
    override fun onActivityPaused(a: Activity) {}
    override fun onActivityStopped(a: Activity) { windows-- }
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
}

/** Pyta o zgody na ekranie telefonu, otwiera aplikację na ekranie emulatora i chowa się pod nim. */
@Suppress("DEPRECATION")
class StartActivity : android.app.ActivityGroup(true) {
    private val h = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // po odtworzeniu przez system emulator sam uruchomi aplikację od nowa
        if (b != null) { finish(); return }
        val miss = Hooks.permissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (miss.isEmpty()) h.post { go() } else requestPermissions(miss.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { h.post { go() } }

    private var gone = false
    private fun go() {
        if (gone || isFinishing) return
        gone = true
        if (Screens.displayId > 0) {
            try {
                Screens.open(this)
                BridgeService.startError = null
            } catch (e: Throwable) {
                BridgeService.startError = e.toString()
                android.util.Log.e("EMU", "start", e)
                Screens.close(); return
            }
            moveTaskToBack(true)
        } else { BridgeService.startError = "Brak ekranu emulatora"; finish() }
    }

    // ta aktywność jest schowana, ale aplikacja w środku ma działać dalej
    override fun onPause() { super.onPause(); awake() }
    override fun onStop() { super.onStop(); awake() }
    private fun awake() { h.post { if (Screens.group === this) try { localActivityManager.dispatchResume() } catch (_: Exception) {} } }
    override fun onDestroy() { if (Screens.group === this) Screens.close(); super.onDestroy() }
}

class BridgeService : Service() {
    companion object {
        const val ATTACH = 1; const val DETACH = 2; const val TOUCH = 3; const val KEY = 4; const val TEXT = 5
        const val STATE = 6; const val STOP = 7; const val WIPE = 8; const val PAIR = 9; const val PAYLOAD = 10; const val ROUTE = 11; const val POWER = 12; const val RESUME = 13; const val SKIP = 14; const val CLUSTER = 15
        const val INFO = 100; const val READY = 101; const val EDIT = 102
        var startError: String? = null
        /** Emulator jest połączony. */
        @Volatile var alive = false
    }

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            try { handle(m) } catch (e: Exception) { android.util.Log.e("EMU", "msg ${m.what}", e) }
        }
    })

    override fun onBind(i: Intent?): IBinder { alive = true; Off.cancel(this); return messenger.binder }

    // emulator wyłączył ten ekran albo sam się zamknął: aplikacja nie zostaje w tle
    override fun onUnbind(i: Intent?): Boolean { alive = false; Off.start(this); shutdown(); return false }

    private fun shutdown() {
        Screens.close()
        Screens.display?.release(); Screens.display = null
    }

    private fun reply(m: Message, what: Int, b: Bundle) {
        try { m.replyTo?.send(Message.obtain(null, what).apply { data = b }) } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    private fun handle(m: Message) {
        val b = m.data
        b.classLoader = javaClass.classLoader
        when (m.what) {
            ATTACH -> {
                val s = b.getParcelable<Surface>("surface") ?: return
                val w = b.getInt("w"); val h = b.getInt("h"); val dpi = b.getInt("dpi")
                val d = Screens.display
                if (d == null) {
                    startError = null
                    Screens.display = getSystemService(DisplayManager::class.java).createVirtualDisplay("caros-emu", w, h, dpi, s, 0)
                } else {
                    val m = android.util.DisplayMetrics().also { d.display.getRealMetrics(it) }
                    if (m.widthPixels != w || m.heightPixels != h || m.densityDpi != dpi) {
                        // inna rozdzielczość: aplikacja startuje na niej od nowa
                        Screens.close(); d.surface = null; d.resize(w, h, dpi)
                    }
                    d.surface = s
                }
                reply(m, READY, Bundle().apply { putBoolean("running", Screens.running) })
            }
            DETACH -> Screens.display?.surface = null
            TOUCH -> {
                touch(b)
                // po puszczeniu palca: czy zaznaczone jest pole tekstowe (emulator pokazuje wtedy klawiaturę)
                if (b.getInt("action") == MotionEvent.ACTION_UP) { val to = m.replyTo; root.postDelayed({ editing(to) }, 250) }
            }
            KEY -> top()?.let { r ->
                val k = b.getInt("code"); val t = SystemClock.uptimeMillis()
                r.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0))
                r.dispatchKeyEvent(KeyEvent(t, t + 20, KeyEvent.ACTION_UP, k, 0))
            }
            TEXT -> text(b.getString("text").orEmpty())
            STATE -> {
                state(b)
                reply(m, INFO, info())
            }
            STOP -> shutdown()
            WIPE -> getSystemService(android.app.ActivityManager::class.java).clearApplicationUserData()
            PAIR -> Hooks.pair(this, b.getString("text").orEmpty())
            PAYLOAD -> reply(m, PAYLOAD, Bundle().apply { putString("text", Hooks.payload()) })
            ROUTE -> reply(m, ROUTE, Bundle().apply { putDoubleArray("pts", Hooks.route()) })
            RESUME -> Screens.resume()
            SKIP -> Hooks.skip(this)
            CLUSTER -> Hooks.cluster(b.getBoolean("on"))
            POWER -> Hooks.power(this, b.getBoolean("on"))
        }
    }

    private fun state(b: Bundle) {
        Net.setOff(!b.getBoolean("net", true))
        Sim.bt = b.getBoolean("bt")
        if (b.getBoolean("gps") && b.containsKey("lat")) {
            Sim.push(Location(LocationManager.GPS_PROVIDER).apply {
                latitude = b.getDouble("lat"); longitude = b.getDouble("lon")
                speed = b.getFloat("speed"); bearing = b.getFloat("bearing"); accuracy = b.getFloat("acc", 4f); altitude = 80.0
                time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            })
        }
        if (Screens.running) Hooks.apply(this, b)
    }

    private fun info() = Bundle().apply {
        val pi = packageManager.getPackageInfo(packageName, 0)
        putString("version", pi.versionName)
        putBoolean("running", Screens.running)
        putString("status", Hooks.status())
        putBoolean("cluster", Hooks.clusterOn())
        startError?.let { putString("error", it) }
        val f = File(filesDir, "emu_crash.txt")
        if (f.exists()) { putString("crash", f.readText().take(12_000)); f.delete() }
    }

    // ---------- dotyk ----------

    private fun roots(): List<View> {
        val id = Screens.displayId
        if (Build.VERSION.SDK_INT < 29) return emptyList()
        return WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow && it.visibility == View.VISIBLE && it.display?.displayId == id }
    }

    private fun flags(v: View) = (v.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0
    private fun top(): View? = roots().lastOrNull { flags(it) and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0 }

    private val root = Handler(Looper.getMainLooper())
    private var edit = false
    private fun editing(to: Messenger?) {
        val now = try { top()?.findFocus()?.onCheckIsTextEditor() == true } catch (_: Exception) { false }
        if (now == edit && !now) return
        edit = now
        try { to?.send(Message.obtain(null, EDIT).apply { data = Bundle().apply { putBoolean("on", now) } }) } catch (_: Exception) {}
    }

    private var target: View? = null

    private fun touch(b: Bundle) {
        val action = b.getInt("action"); val ids = b.getIntArray("ids") ?: return
        val xs = b.getFloatArray("x") ?: return; val ys = b.getFloatArray("y") ?: return
        val down = b.getLong("down"); val at = b.getLong("at")
        val n = ids.size
        val props = Array(n) { i -> MotionEvent.PointerProperties().apply { id = ids[i]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(n) { i -> MotionEvent.PointerCoords().apply { x = xs[i]; y = ys[i]; pressure = 1f; size = 1f } }
        fun send(v: View, act: Int) {
            val o = IntArray(2); v.getLocationOnScreen(o)
            val e = MotionEvent.obtain(down, at, act, n, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            e.offsetLocation(-o[0].toFloat(), -o[1].toFloat())
            try { v.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        if (action == MotionEvent.ACTION_DOWN) {
            target = null
            for (v in roots().asReversed()) {
                val f = flags(v)
                if (f and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0) continue
                val o = IntArray(2); v.getLocationOnScreen(o)
                val inside = xs[0] >= o[0] && ys[0] >= o[1] && xs[0] < o[0] + v.width && ys[0] < o[1] + v.height
                val modal = f and (WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0
                if (inside || modal) { target = v; break }
                if (f and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH != 0) send(v, MotionEvent.ACTION_OUTSIDE)
            }
        }
        target?.let { if (it.isAttachedToWindow) send(it, action) }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) target = null
    }

    private fun text(t: String) {
        val r = top() ?: return
        val f = r.findFocus()
        val ic = try { f?.onCreateInputConnection(EditorInfo()) } catch (_: Exception) { null }
        if (ic != null) { ic.beginBatchEdit(); ic.commitText(t, 1); ic.endBatchEdit(); return }
        KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(t.toCharArray())?.forEach { r.dispatchKeyEvent(it) }
    }
}
