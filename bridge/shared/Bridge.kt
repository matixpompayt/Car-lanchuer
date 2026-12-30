package pl.mati.emu

import android.app.Activity
import android.app.ActivityOptions
import android.app.Application
import android.app.Service
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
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

/** Start razem z procesem: dziennik awarii, przełącznik internetu, lista ekranów aplikacji. */
class EmuInit : ContentProvider() {
    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        Net.install()
        val file = File(ctx.filesDir, "emu_crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { file.writeText("Wątek: ${t.name}\n" + android.util.Log.getStackTraceString(e)) } catch (_: Throwable) {}
            prev?.uncaughtException(t, e)
        }
        (ctx.applicationContext as? Application)?.registerActivityLifecycleCallbacks(Screens)
        return true
    }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

object Screens : Application.ActivityLifecycleCallbacks {
    val all = ArrayList<Activity>()
    @Volatile var display: VirtualDisplay? = null
    val displayId: Int get() = display?.display?.displayId ?: -1

    @Suppress("DEPRECATION")
    fun idOf(a: Activity): Int = a.windowManager.defaultDisplay.displayId
    fun mine() = all.filter { idOf(it) == displayId }

    override fun onActivityCreated(a: Activity, b: Bundle?) { if (a !is StartActivity) all += a }
    override fun onActivityDestroyed(a: Activity) { all -= a }
    override fun onActivityStarted(a: Activity) {}
    override fun onActivityResumed(a: Activity) {}
    override fun onActivityPaused(a: Activity) {}
    override fun onActivityStopped(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
}

/** Pyta o zgody na ekranie telefonu, a potem otwiera aplikację na ekranie emulatora. */
class StartActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val miss = Hooks.permissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (miss.isEmpty() || b != null) go() else requestPermissions(miss.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) = go()

    private var gone = false
    private fun go() {
        if (gone) return
        gone = true
        val id = Screens.displayId
        if (id > 0) {
            try {
                startActivity(
                    Intent(this, Hooks.main).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle(),
                )
            } catch (e: Exception) {
                BridgeService.startError = e.toString()
                android.util.Log.e("EMU", "start", e)
            }
        } else BridgeService.startError = "Brak ekranu emulatora"
        finish()
    }
}

class BridgeService : Service() {
    companion object {
        const val ATTACH = 1; const val DETACH = 2; const val TOUCH = 3; const val KEY = 4; const val TEXT = 5
        const val STATE = 6; const val STOP = 7; const val WIPE = 8; const val PAIR = 9; const val PAYLOAD = 10; const val ROUTE = 11; const val POWER = 12
        const val INFO = 100; const val READY = 101
        var startError: String? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            try { handle(m) } catch (e: Exception) { android.util.Log.e("EMU", "msg ${m.what}", e) }
        }
    })

    override fun onBind(i: Intent?): IBinder = messenger.binder

    override fun onUnbind(i: Intent?): Boolean { shutdown(); return false }

    private fun shutdown() {
        Screens.all.toList().forEach { try { it.finishAndRemoveTask() } catch (_: Exception) {} }
        val d = Screens.display
        // najpierw zamknięcie ekranów, żeby system nie przeniósł aplikacji na ekran telefonu
        main.postDelayed({ if (Screens.display === d) { d?.release(); Screens.display = null } }, 700)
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
                    d.surface = null
                    d.resize(w, h, dpi)
                    d.surface = s
                }
                reply(m, READY, Bundle().apply { putBoolean("running", Screens.mine().isNotEmpty()) })
            }
            DETACH -> Screens.display?.surface = null
            TOUCH -> touch(b)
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
        if (Screens.mine().isNotEmpty()) Hooks.apply(this, b)
    }

    private fun info() = Bundle().apply {
        val pi = packageManager.getPackageInfo(packageName, 0)
        putString("version", pi.versionName)
        putBoolean("running", Screens.mine().isNotEmpty())
        putBoolean("elsewhere", Screens.all.any { Screens.idOf(it) != Screens.displayId })
        putString("status", Hooks.status())
        startError?.let { putString("error", it) }
        val f = File(filesDir, "emu_crash.txt")
        if (f.exists()) { putString("crash", f.readText().take(12_000)); f.delete() }
    }

    // ---------- dotyk ----------

    private fun roots(): List<View> {
        val id = Screens.displayId
        if (Build.VERSION.SDK_INT < 29) return Screens.mine().map { it.window.decorView }
        return WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow && it.visibility == View.VISIBLE && it.display?.displayId == id }
    }

    private fun flags(v: View) = (v.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0
    private fun top(): View? = roots().lastOrNull { flags(it) and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0 }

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
        if (ic != null) { ic.commitText(t, 1); return }
        KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(t.toCharArray())?.forEach { r.dispatchKeyEvent(it) }
    }
}
