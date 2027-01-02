package pl.mati.caros.emulator

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Jeden ekran emulatora (radio albo telefon) i połączenie z aplikacją, która na nim działa. */
@SuppressLint("ViewConstructor")
class Device(private val act: Activity, val title: String, pkg0: String, w0: Int, h0: Int, dpi0: Int) {
    var pkg = pkg0; private set
    var w by mutableStateOf(w0); private set
    var h by mutableStateOf(h0); private set
    var dpi by mutableStateOf(dpi0); private set
    var on by mutableStateOf(false); private set
    var running by mutableStateOf(false); private set
    var status by mutableStateOf("wyłączony"); private set
    var version by mutableStateOf(""); private set
    /** CAR OS pokazuje teraz widok licznika (mapa na pełnym ekranie). */
    var cluster by mutableStateOf(false); private set
    var crash by mutableStateOf<String?>(null)
    /** Drugi obraz tego samego ekranu (licznik). */
    var mirror: View? = null
    var onPayload: ((String) -> Unit)? = null
    var onRoute: ((DoubleArray) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var srv: Messenger? = null
    private var bound = false
    private var surface: Surface? = null
    private var launched = 0L

    private val inbox = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            // spóźniona odpowiedź z wyłączanej aplikacji nie może jej pokazać jako działającej
            if (!on) return
            val b = m.data
            when (m.what) {
                101 -> if (!b.getBoolean("running")) launch()
                100 -> {
                    version = b.getString("version").orEmpty()
                    b.getString("crash")?.let { crash = it }
                    val r = b.getBoolean("running")
                    if (running && !r) status = "aplikacja zamknięta"
                    running = r
                    cluster = b.getBoolean("cluster")
                    val err = b.getString("error")
                    if (r) status = b.getString("status").orEmpty() else if (err != null) status = err
                }
                102 -> keyboard(b.getBoolean("on"))
                10 -> onPayload?.invoke(b.getString("text").orEmpty())
                11 -> onRoute?.invoke(b.getDoubleArray("pts") ?: DoubleArray(0))
            }
        }
    })

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) { link = b; srv = Messenger(b); attach() }
        override fun onServiceDisconnected(n: ComponentName?) {
            srv = null; running = false; launched = 0
            if (on) {
                status = "aplikacja się zamknęła, uruchamiam ponownie"
                // po kilku awariach pod rząd Android sam już jej nie podnosi
                main.postDelayed({ if (on && srv == null) { unbind(); bind() } }, 4000)
            }
        }
        override fun onBindingDied(n: ComponentName?) { onServiceDisconnected(n); if (on) { unbind(); main.postDelayed({ if (on) bind() }, 1500) } }
    }

    val view: TextureView = object : TextureView(act), TextureView.SurfaceTextureListener {
        init { surfaceTextureListener = this; isOpaque = true; isClickable = true; isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false }
        override fun onSurfaceTextureAvailable(t: SurfaceTexture, x: Int, y: Int) { t.setDefaultBufferSize(this@Device.w, this@Device.h); surface = Surface(t); attach(); main.postDelayed({ fixSize() }, 60); main.postDelayed({ fixSize() }, 400) }
        override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, x: Int, y: Int) { t.setDefaultBufferSize(this@Device.w, this@Device.h) }
        override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { surface = null; send(2); return true }
        override fun onSurfaceTextureUpdated(t: SurfaceTexture) { mirror?.postInvalidateOnAnimation() }
        override fun onCheckIsTextEditor() = editing
        override fun onCreateInputConnection(o: EditorInfo): InputConnection? {
            if (!editing) return null
            o.inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            o.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            return Typing(this)
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) { parent?.requestDisallowInterceptTouchEvent(true); requestFocus() }
            if (width == 0 || height == 0) return true
            val sx = this@Device.w / width.toFloat(); val sy = this@Device.h / height.toFloat(); val n = e.pointerCount
            send(3, Bundle().apply {
                putInt("action", e.action); putLong("down", e.downTime); putLong("at", e.eventTime)
                putIntArray("ids", IntArray(n) { e.getPointerId(it) })
                putFloatArray("x", FloatArray(n) { e.getX(it) * sx }); putFloatArray("y", FloatArray(n) { e.getY(it) * sy })
            })
            last = this@Device
            return true
        }
    }

    /** TextureView po powrocie z tła sam przestawia bufor na rozmiar widoku, a obraz ma mieć rozmiar ekranu radia / telefonu. */
    fun fixSize() { view.surfaceTexture?.setDefaultBufferSize(w, h) }

    private var editing = false

    /** Dotknięte pole tekstowe w aplikacji na ekranie: pokazuje klawiaturę telefonu. */
    private fun keyboard(on: Boolean) {
        val imm = act.getSystemService(InputMethodManager::class.java)
        editing = on
        view.requestFocus()
        imm.restartInput(view)
        if (on) imm.showSoftInput(view, 0) else imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    /** Klawiatura telefonu pisze w polu aplikacji: tekst jeszcze podkreślany poprawia znak po znaku. */
    private inner class Typing(v: View) : BaseInputConnection(v, false) {
        private var draft = ""
        private fun put(t: String) {
            var same = 0; while (same < draft.length && same < t.length && draft[same] == t[same]) same++
            repeat(draft.length - same) { key(android.view.KeyEvent.KEYCODE_DEL) }
            if (t.length > same) text(t.substring(same))
        }
        override fun setComposingText(t: CharSequence, p: Int): Boolean { put(t.toString()); draft = t.toString(); return true }
        override fun commitText(t: CharSequence, p: Int): Boolean { put(t.toString()); draft = ""; return true }
        override fun finishComposingText(): Boolean { draft = ""; return true }
        override fun deleteSurroundingText(b: Int, a: Int): Boolean { repeat(b) { key(android.view.KeyEvent.KEYCODE_DEL) }; return true }
        override fun sendKeyEvent(e: android.view.KeyEvent): Boolean {
            if (e.action == android.view.KeyEvent.ACTION_DOWN) { if (e.unicodeChar >= 32) text(String(Character.toChars(e.unicodeChar))) else key(e.keyCode) }
            return true
        }
        override fun performEditorAction(a: Int): Boolean { key(android.view.KeyEvent.KEYCODE_ENTER); keyboard(false); return true }
    }

    /** Inny kanał albo świeżo zainstalowana wersja. */
    fun use(p: String) {
        if (p == pkg && !on) return
        val was = on
        stop(); pkg = p; version = ""
        if (was) start()
    }

    private fun attach() {
        val s = surface ?: return
        send(1, Bundle().apply { putParcelable("surface", s); putInt("w", w); putInt("h", h); putInt("dpi", dpi) })
    }

    fun send(what: Int, b: Bundle = Bundle()) {
        try { srv?.send(Message.obtain(null, what).apply { data = b; replyTo = inbox }) } catch (_: Exception) {}
    }

    private fun launch() {
        val now = System.currentTimeMillis()
        if (now - launched < 4000) return
        launched = now
        status = "uruchamianie"
        try { act.startActivity(Intent().setClassName(pkg, "pl.mati.emu.StartActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) } catch (e: Exception) { status = "nie uruchomiono: ${e.message}" }
    }

    private fun bind() {
        var f = Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
        if (Build.VERSION.SDK_INT >= 34) f = f or Context.BIND_ALLOW_ACTIVITY_STARTS
        bound = act.bindService(Intent().setClassName(pkg, "pl.mati.emu.BridgeService"), conn, f)
        if (!bound) status = "brak aplikacji"
    }

    private fun unbind() { if (bound) try { act.unbindService(conn) } catch (_: Exception) {}; bound = false; srv = null }

    private var link: IBinder? = null
    private var old: IBinder? = null
    /** Proces wyłączonej aplikacji już się zakończył. */
    val gone get() = old?.isBinderAlive != true

    /** Zaraz po wyłączeniu aplikacja jeszcze zamyka usługi, więc nowy start czeka, aż jej proces zniknie. */
    fun start() {
        if (on) return
        on = true; status = "łączenie"
        val limit = android.os.SystemClock.elapsedRealtime() + LIMIT
        fun go() { if (on && !bound) { if (gone || android.os.SystemClock.elapsedRealtime() > limit) bind() else main.postDelayed({ go() }, 150) } }
        go()
    }
    /** Wyłącza aplikację całkowicie: po rozłączeniu mostek zamyka jej usługi i proces. */
    fun stop() {
        if (on) old = link
        on = false; cluster = false; if (editing) keyboard(false)
        send(7); unbind(); running = false; launched = 0; status = "wyłączony"
    }
    fun restart() { stop(); start() }
    fun relaunch() { launched = 0; if (srv == null) { unbind(); bind() } else attach() }
    fun back() = send(4, Bundle().apply { putInt("code", android.view.KeyEvent.KEYCODE_BACK) })
    fun key(c: Int) = send(4, Bundle().apply { putInt("code", c) })
    fun text(t: String) = send(5, Bundle().apply { putString("text", t) })

    private var where = ""
    /** Położenie ekranu w oknie, dla prób na GitHubie. */
    fun spot(t: String) { if (t != where) { where = t; android.util.Log.i("EMU-RECT", "$title $t") } }

    /** Czyste dane, jak po pierwszej instalacji. */
    fun wipe() { crash = null; send(8) }
    fun clusterView(v: Boolean) = send(15, Bundle().apply { putBoolean("on", v) })

    fun size(x: Int, y: Int, d: Int) {
        w = x; h = y; dpi = d
        view.surfaceTexture?.setDefaultBufferSize(x, y)
        attach()
    }

    companion object {
        var last: Device? = null
        /** Najdłuższe czekanie, aż wyłączona aplikacja zakończy proces. */
        const val LIMIT = 4000L
    }
}

/** Licznik w aucie dostaje obraz radia i rozciąga go na swój ekran. Rysuje tę samą teksturę drugi raz, bez kopiowania. */
@SuppressLint("ViewConstructor")
class MirrorView(act: Activity, private val d: Device) : View(act) {
    override fun onAttachedToWindow() { super.onAttachedToWindow(); d.mirror = this }
    override fun onDetachedFromWindow() { if (d.mirror === this) d.mirror = null; super.onDetachedFromWindow() }
    override fun onDraw(c: android.graphics.Canvas) {
        val v = d.view
        if (!v.isAvailable || v.width == 0 || v.height == 0 || !c.isHardwareAccelerated) return
        c.save()
        c.scale(width / v.width.toFloat(), height / v.height.toFloat())
        v.draw(c)
        c.restore()
    }
}
