package pl.mati.emu

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

/** Dane z emulatora zamiast prawdziwego GPS i Bluetooth (tylko w wersji „emu” aplikacji). */
object Sim {
    @Volatile private var last: Location? = null
    /** Czy „radio” jest połączone z telefonem przez Bluetooth. */
    @Volatile var bt = false
    private val listeners = CopyOnWriteArraySet<LocationListener>()

    @JvmStatic fun fix(): Location? = last?.let { Location(it) }

    /** Zamiast LocationManager.requestLocationUpdates. */
    @Suppress("UNUSED_PARAMETER")
    @JvmStatic fun req(lm: LocationManager?, provider: String, ms: Long, m: Float, l: LocationListener, looper: Looper) {
        if (provider == LocationManager.GPS_PROVIDER) listeners.add(l)
    }

    @SuppressLint("MissingPermission")
    @JvmStatic fun stop(lm: LocationManager?, l: LocationListener) { listeners.remove(l) }

    fun push(l: Location) {
        last = l
        for (x in listeners) x.onLocationChanged(Location(l))
    }
}
