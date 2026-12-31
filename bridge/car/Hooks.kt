package pl.mati.emu

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import pl.mati.carlauncher.MainActivity
import pl.mati.carlauncher.data.AutostartManager
import pl.mati.carlauncher.data.CanRepository
import pl.mati.carlauncher.data.ConnectRepository
import pl.mati.carlauncher.data.ObdManager
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.Profile
import pl.mati.carlauncher.data.RouteRepository
import pl.mati.carlauncher.ui.Phase
import pl.mati.carlauncher.ui.UiState

/** CAR OS (radio): OBD przez TCP do emulatora, dane z CAN, kod parowania. */
object Hooks {
    val main = MainActivity::class.java
    private const val ELM = "tcp:127.0.0.1:35000"

    fun permissions(): List<String> = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) +
        if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()

    @Suppress("UNUSED_PARAMETER")
    fun apply(ctx: Context, b: Bundle) {
        if (Prefs.store == null) return
        val on = b.getBoolean("obd")
        if (on) {
            if (Prefs.obdMac.value != ELM) Prefs.setObdMac(ELM)
            if (ObdManager.status.value == ObdManager.Status.OFF) ObdManager.start(ELM)
        } else if (ObdManager.status.value != ObdManager.Status.OFF) ObdManager.stop()
        CanRepository.values.value = CanRepository.values.value +
            mapOf(CanRepository.Field.FUEL to b.getDouble("fuel"), CanRepository.Field.OUTSIDE to b.getDouble("outside"))
    }

    /** Zapłon: to samo, co radio dostaje przy włączeniu i zgaszeniu ekranu. */
    fun power(ctx: Context, on: Boolean) =
        AutostartManager.screenReceiver.onReceive(ctx, Intent(if (on) Intent.ACTION_SCREEN_ON else Intent.ACTION_SCREEN_OFF))

    /** Pomija przywitanie i ustawia przykładowe auto. */
    @Suppress("UNUSED_PARAMETER")
    fun skip(ctx: Context) {
        if (Prefs.store == null) return
        if (!Prefs.profile.value.setupDone) Prefs.setProfile(Profile("Test", "Volkswagen", "Touran", "2.0 TDI", "2005", setupDone = true))
        UiState.phase.value = Phase.MAIN
    }

    fun clusterOn() = UiState.mapFull.value

    /** Widok licznika (mapa na pełnym ekranie), od razu ściśnięty tak, żeby na 1920×720 miał normalne proporcje. */
    fun cluster(on: Boolean) {
        if (Prefs.store == null) return
        if (on && Prefs.clusterStretch.value <= 1.01f) Prefs.setClusterStretch(1.5f)
        UiState.mapFull.value = on
    }

    fun payload(): String = ConnectRepository.payload()
    @Suppress("UNUSED_PARAMETER") fun pair(ctx: Context, text: String) {}

    fun route(): DoubleArray {
        val p = RouteRepository.route.value?.points ?: return DoubleArray(0)
        val step = maxOf(1, p.size / 6000)
        val q = p.filterIndexed { i, _ -> i % step == 0 || i == p.lastIndex }
        return DoubleArray(q.size * 2) { if (it % 2 == 0) q[it / 2].latitude else q[it / 2].longitude }
    }

    fun status(): String = when (ObdManager.status.value) {
        ObdManager.Status.CONNECTED -> "OBD połączone"
        ObdManager.Status.CONNECTING -> "OBD: łączenie"
        ObdManager.Status.ERROR -> "OBD: " + (ObdManager.message.value ?: "błąd")
        else -> "OBD wyłączone"
    }
}
