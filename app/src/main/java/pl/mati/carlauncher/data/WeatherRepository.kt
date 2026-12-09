package pl.mati.carlauncher.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/** Temperatura zewnętrzna i pogoda (kod WMO, dzień/noc) z Open-Meteo (bez klucza API), odświeżane co 15 min. */
object WeatherRepository {

    val temperature = MutableStateFlow<Int?>(null)
    /** Kod pogody WMO (0 bezchmurnie, 61 deszcz, 71 śnieg, 95 burza…) – do efektów pogody na ekranie. */
    val code = MutableStateFlow<Int?>(null)
    val isDay = MutableStateFlow(true)

    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            while (isActive) {
                val l = LocationRepository.location.value
                val ok = l != null && runCatching { fetch(l.latitude, l.longitude) }.isSuccess
                delay(if (ok) 15 * 60_000L else 30_000L)
            }
        }
    }

    private fun fetch(lat: Double, lon: Double) {
        val url = URL(
            String.format(
                Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code,is_day",
                lat, lon,
            ),
        )
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        try {
            val body = c.inputStream.bufferedReader().use { it.readText() }
            val cur = JSONObject(body).getJSONObject("current")
            temperature.value = cur.getDouble("temperature_2m").roundToInt()
            code.value = if (cur.has("weather_code")) cur.optInt("weather_code") else null
            isDay.value = cur.optInt("is_day", 1) == 1
        } finally {
            c.disconnect()
        }
    }
}
