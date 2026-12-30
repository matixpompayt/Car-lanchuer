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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Jeden ekran emulatora (radio albo telefon) i połączenie z aplikacją, która na nim działa. */
@SuppressLint("ViewConstructor")
class Device(private val act: Activity, val title: String, val pkg: String, w0: Int, h0: Int, dpi0: Int) {
    var w by mutableStateOf(w0); private set
    var h by mutableStateOf(h0); private set
    var dpi by mutableStateOf(dpi0); private set
    var on by mutableStateOf(false); private set
    var running by mutableStateOf(false); private set
    var status by mutableStateOf("wyłączony"); private set
    var version by mutableStateOf(""); private set
    var crash by mutableStateOf<String?>(null)
    var onPayload: ((String) -> Unit)? = null
    var onRoute: ((DoubleArray) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var srv: Messenger? = null
    private var bound = false
    private var surface: Surface? = null
    private var launched = 0L

    private val inbox = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            val b = m.data
            when (m.what) {
                101 -> if (!b.getBoolean("running")) launch()
                100 -> {
                    version = b.getString("version").orEmpty()
                    b.getString("crash")?.let { crash = it }
                    val r = b.getBoolean("running")
                    if (running && !r) status = "aplikacja zamknięta"
                    running = r
                    val err = b.getString("error")
                    if (r) status = b.getString("status").orEmpty() else if (err != null) status = err
                }
                10 -> onPayload?.invoke(b.getString("text").orEmpty())
                11 -> onRoute?.invoke(b.getDoubleArray("pts") ?: DoubleArray(0))
            }
        }
    })

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) { srv = Messenger(b); attach() }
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
        override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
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

    fun start() { if (on) return; on = true; status = "łączenie"; bind() }
    fun stop() { on = false; send(7); unbind(); running = false; launched = 0; status = "wyłączony" }
    fun restart() { stop(); main.postDelayed({ start() }, 1500) }
    fun relaunch() { launched = 0; if (srv == null) { unbind(); bind() } else attach() }
    fun back() = send(4, Bundle().apply { putInt("code", android.view.KeyEvent.KEYCODE_BACK) })
    fun key(c: Int) = send(4, Bundle().apply { putInt("code", c) })
    fun text(t: String) = send(5, Bundle().apply { putString("text", t) })

    /** Czyste dane, jak po pierwszej instalacji. */
    fun wipe() { crash = null; send(8) }

    fun size(x: Int, y: Int, d: Int) {
        w = x; h = y; dpi = d
        view.surfaceTexture?.setDefaultBufferSize(x, y)
        attach()
    }

    companion object { var last: Device? = null }
}
