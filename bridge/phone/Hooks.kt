package pl.mati.emu

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import pl.mati.carosconnect.DriveService
import pl.mati.carosconnect.Link
import pl.mati.carosconnect.MainActivity
import pl.mati.carosconnect.Store

/** CAR OS Connect (telefon): parowanie bez aparatu, Bluetooth radia. */
object Hooks {
    val main = MainActivity::class.java
    private const val MAC = "02:00:00:00:00:01"

    fun permissions(): List<String> = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) +
        (if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()) +
        (if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList())

    private var wasBt = false

    fun apply(ctx: Context, b: Bundle) {
        val bt = b.getBoolean("bt") && Store.pairing.value != null
        if (bt == wasBt) return
        wasBt = bt
        if (bt) {
            Store.setCar(MAC, Store.pairing.value?.btName?.ifBlank { null } ?: "CAR OS (emulator)")
            Store.linked.value = true
            if (!DriveService.running) DriveService.start(ctx)
        } else {
            Store.linked.value = false
            if (DriveService.running) ctx.startService(Intent(ctx, DriveService::class.java).setAction(DriveService.ACTION_GONE))
        }
    }

    @Suppress("UNUSED_PARAMETER") fun power(ctx: Context, on: Boolean) {}
    @Suppress("UNUSED_PARAMETER") fun skip(ctx: Context) {}
    fun clusterOn() = false
    @Suppress("UNUSED_PARAMETER") fun cluster(on: Boolean) {}
    fun payload(): String = ""
    fun route() = DoubleArray(0)

    /** Ta sama ścieżka, co po zeskanowaniu kodu QR aparatem. */
    fun pair(ctx: Context, text: String) {
        val a = Screens.main as? MainActivity
        try {
            MainActivity::class.java.getDeclaredMethod("onScanned", String::class.java).apply { isAccessible = true }.invoke(a!!, text)
        } catch (_: Exception) {
            Store.init(ctx)
            Link.parse(text)?.let { Store.setPairing(it) }
        }
    }

    fun status(): String = if (Store.pairing.value == null) "niesparowany" else if (DriveService.running) "sparowany, jazda" else "sparowany"
}
