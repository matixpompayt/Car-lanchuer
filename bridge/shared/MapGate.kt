package pl.mati.emu

import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * MapLibre wywraca całą aplikację (SIGSEGV), gdy zapytać mapę o obiekty, zanim powstanie jej powierzchnia, albo po jej zniknięciu.
 * Pytamy dopiero po pierwszej klatce i tylko, gdy mapa jest na ekranie.
 */
object MapGate {
    private class E(v: MapView) { val view = WeakReference(v); @Volatile var frame = false }
    private val all = Collections.synchronizedMap(WeakHashMap<MapLibreMap, E>())

    @JvmStatic fun track(m: MapLibreMap, v: MapView) {
        val e = E(v)
        all[m] = e
        v.addOnWillStartRenderingFrameListener { e.frame = true }
    }

    @JvmStatic fun ok(m: MapLibreMap): Boolean {
        val e = all[m] ?: return false
        return e.frame && e.view.get()?.isAttachedToWindow == true
    }
}
