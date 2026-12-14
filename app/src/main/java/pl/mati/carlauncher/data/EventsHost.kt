package pl.mati.carlauncher.data

import android.content.Context
import java.io.File
import kotlin.math.roundToInt

/** Eventy w CAR OS: ustawienia, pogoda, przebieg z licznika serwisowego, prędkość z auta. */
class EventsHost(ctx: Context) : Events.Host {
    private val app = ctx.applicationContext
    private val sp = app.getSharedPreferences("events", Context.MODE_PRIVATE)
    private val cache = File(app.filesDir, "events.json")

    override fun asset(): String? = try { app.assets.open("events.json").bufferedReader().use { it.readText() } } catch (_: Exception) { null }
    override fun cacheRead(): String? = try { if (cache.exists()) cache.readText() else null } catch (_: Exception) { null }
    override fun cacheWrite(s: String) { try { cache.writeText(s) } catch (_: Exception) {} }
    override fun getString(k: String): String? = sp.getString(k, null)
    override fun putString(k: String, v: String?) { sp.edit().apply { if (v == null) remove(k) else putString(k, v) }.apply() }
    override fun weatherCode(): Int? = WeatherRepository.code.value
    override fun outsideTemp(): Int? = OutsideTemp.pick(Vehicle.data.value.outside, WeatherRepository.temperature.value)
    override fun speedKmh(): Int = Vehicle.data.value.speed ?: LocationRepository.gpsSpeed.value ?: 0
    override fun odometerKm(): Int? = if (ServiceRepository.odometerSet.value) ServiceRepository.odometerKm.value.roundToInt() else null
    override fun firstInstall(): Long = try { app.packageManager.getPackageInfo(app.packageName, 0).firstInstallTime } catch (_: Exception) { 0L }
    override fun userName(): String = Prefs.profile.value.name
}
