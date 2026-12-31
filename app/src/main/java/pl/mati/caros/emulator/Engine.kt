package pl.mati.caros.emulator

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Auto: jazda po trasie, silnik, temperatury. Liczone 10 razy na sekundę. */
class Engine {
    class Route(val name: String, val lat: DoubleArray, val lon: DoubleArray, val kmh: DoubleArray) {
        val at = DoubleArray(lat.size).also { for (i in 1 until it.size) it[i] = it[i - 1] + dist(lat[i - 1], lon[i - 1], lat[i], lon[i]) }
        val length get() = at.lastOrNull() ?: 0.0
    }

    // sterowanie
    @Volatile var ignition = true
    @Volatile var driving = false
    @Volatile var manual = false
    @Volatile var wanted = 50.0
    @Volatile var fault = false
    @Volatile var overheat = false
    @Volatile var badAlternator = false
    @Volatile var outside = 4.0
    @Volatile var fuel = 60.0
    @Volatile var walking = false

    // stan
    @Volatile var speed = 0.0; private set
    @Volatile var rpm = 830.0; private set
    @Volatile var gear = 0; private set
    @Volatile var coolant = 60.0; private set
    @Volatile var oil = 52.0; private set
    @Volatile var load = 18.0; private set
    @Volatile var mapKpa = 100.0; private set
    @Volatile var volt = 14.2; private set
    @Volatile var runtime = 0.0; private set
    @Volatile var along = 0.0; private set
    @Volatile var bearing = 0.0; private set
    @Volatile var lat = 52.2256; private set
    @Volatile var lon = 20.9910; private set
    @Volatile var phoneLat = lat; private set
    @Volatile var phoneLon = lon; private set
    @Volatile var route: Route? = null; private set
    private var walkAngle = 0.7

    fun codes(): List<String> = (if (fault) listOf("0299") else emptyList()) + (if (overheat && coolant > 110) listOf("0217") else emptyList()) +
        (if (badAlternator) listOf("0562") else emptyList())

    fun use(r: Route) {
        if (r.lat.size < 2) return
        speed = 0.0; along = 0.0; route = r
        place()
    }

    /** Ten sam przebieg dalej: nawigacja CAR OS policzyła trasę od nowa w czasie jazdy. */
    fun swap(r: Route) {
        if (r.lat.size < 2) return
        var best = 0; var bd = Double.MAX_VALUE
        for (i in r.lat.indices) { val d = dist(lat, lon, r.lat[i], r.lon[i]); if (d < bd) { bd = d; best = i } }
        along = r.at[best]; route = r
    }

    /** Przeskok na trasie (pasek jazdy): 0 początek, 1 koniec. */
    fun seek(f: Double) {
        val r = route ?: return
        along = (r.length * f).coerceIn(0.0, r.length)
        speed = 0.0
        place()
        if (!walking) { phoneLat = lat; phoneLon = lon }
    }

    private fun place() {
        val r = route ?: return
        var i = r.at.binarySearch(along).let { if (it < 0) -it - 2 else it }.coerceIn(0, r.lat.size - 2)
        while (i < r.lat.size - 2 && r.at[i + 1] - r.at[i] < 0.01) i++
        val f = ((along - r.at[i]) / max(0.01, r.at[i + 1] - r.at[i])).coerceIn(0.0, 1.0)
        lat = r.lat[i] + (r.lat[i + 1] - r.lat[i]) * f
        lon = r.lon[i] + (r.lon[i + 1] - r.lon[i]) * f
        bearing = course(r.lat[i], r.lon[i], r.lat[i + 1], r.lon[i + 1])
    }

    /** Prędkość na trasie: z mapy, a przed zakrętem wolniej. */
    private fun limitAhead(r: Route): Double {
        var v = 130.0
        var i = r.at.binarySearch(along).let { if (it < 0) -it - 2 else it }.coerceIn(0, r.lat.size - 2)
        v = min(v, r.kmh[i])
        while (i < r.lat.size - 2 && r.at[i + 1] - along < 160) {
            val a = course(r.lat[i], r.lon[i], r.lat[i + 1], r.lon[i + 1]); val b = course(r.lat[i + 1], r.lon[i + 1], r.lat[i + 2], r.lon[i + 2])
            val t = abs((b - a + 540) % 360 - 180)
            val corner = when { t > 100 -> 12.0; t > 60 -> 20.0; t > 35 -> 35.0; t > 18 -> 60.0; else -> 200.0 }
            val d = max(0.0, r.at[i + 1] - along)
            // tyle można jechać teraz, żeby zdążyć zwolnić (2,2 m/s²)
            v = min(v, sqrt((corner / 3.6) * (corner / 3.6) + 2 * 2.2 * d) * 3.6)
            i++
        }
        return v
    }

    fun tick(dt: Double) {
        val r = route
        val moving = ignition && driving && r != null
        var goal = 0.0
        if (moving) {
            goal = if (manual) wanted else limitAhead(r!!)
            val left = r!!.length - along
            goal = min(goal, sqrt(2 * 1.8 * max(0.0, left - 2)) * 3.6)
            if (left < 3) { driving = false; goal = 0.0 }
        }
        val a = if (goal > speed) 2.0 * (1 - speed / 260) else -3.0
        val before = speed
        speed = if (abs(goal - speed) < abs(a) * 3.6 * dt) goal else speed + a * 3.6 * dt
        speed = speed.coerceIn(0.0, 220.0)
        if (r != null && speed > 0) { along = min(r.length, along + speed / 3.6 * dt); place() }

        val acc = (speed - before) / 3.6 / dt
        val k = doubleArrayOf(0.0, 128.0, 70.0, 44.0, 32.0, 25.5, 21.0)
        if (speed < 3) gear = if (speed > 0.5) 1 else 0 else {
            if (gear == 0) gear = 1
            if (gear < 6 && speed * k[gear] > (if (acc > 0.8) 2700 else 2150)) gear++
            if (gear > 1 && speed * k[gear] < 1250) gear--
        }
        val target = if (!ignition) 0.0 else max(830.0, speed * k[max(gear, 0)])
        rpm += (target - rpm) * min(1.0, dt * 5)
        if (!ignition && rpm < 40) rpm = 0.0
        val wantLoad = if (!ignition) 0.0 else (18 + speed * 0.22 + max(0.0, acc) * 26).coerceIn(0.0, 100.0)
        load += (wantLoad - load) * min(1.0, dt * 3)
        mapKpa = 100 + max(0.0, load - 25) * (if (fault) 0.25 else 1.5) * min(1.0, rpm / 1700)
        val hot = if (!ignition) outside else if (overheat) 124.0 else 90.0
        coolant += (hot - coolant) * dt / (if (ignition) 100 else 2400)
        oil += ((if (!ignition) outside else if (overheat) 134.0 else 94 + load * 0.12) - oil) * dt / (if (ignition) 170 else 3000)
        volt = if (!ignition) 12.5 else if (badAlternator) max(11.3, volt - dt * 0.02) else 14.2 - load * 0.002
        if (ignition) { runtime += dt; fuel = max(0.0, fuel - (0.0002 + speed / 3600 * 0.06 / 55 * 100) * dt) } else runtime = 0.0

        if (!walking) { phoneLat = lat; phoneLon = lon } else if (dist(lat, lon, phoneLat, phoneLon) < 320) {
            // pieszo od auta, 5 km/h, lekko zmieniając kierunek
            walkAngle += (Math.random() - 0.5) * 0.08
            phoneLat += cos(walkAngle) * 1.4 * dt / 111_320; phoneLon += sin(walkAngle) * 1.4 * dt / (111_320 * cos(phoneLat * PI / 180))
        }
    }

    companion object {
        fun dist(a: Double, b: Double, c: Double, d: Double): Double {
            val y = (c - a) * 111_320; val x = (d - b) * 111_320 * cos((a + c) / 2 * PI / 180)
            return sqrt(x * x + y * y)
        }

        fun course(a: Double, b: Double, c: Double, d: Double): Double =
            (atan2((d - b) * cos(a * PI / 180), c - a) * 180 / PI + 360) % 360

        class Preset(val name: String, val about: String, val pts: DoubleArray)

        /** Trasy na próbę: skąd, dokąd. */
        val PRESETS = listOf(
            Preset("Miasto", "Warszawa, skrzyżowania i ograniczenia do 50", doubleArrayOf(52.2056, 21.0175, 52.2392, 20.9871)),
            Preset("Zakopianka", "Góry, zakręty i podjazdy", doubleArrayOf(49.6120, 19.9640, 49.4180, 20.0010)),
            Preset("Autostrada A2", "Długa prosta, do 140 km/h", doubleArrayOf(52.3353, 14.6420, 52.3420, 15.5200)),
            Preset("Droga krajowa", "Gorzów Wielkopolski, Kostrzyn, tereny zabudowane", doubleArrayOf(52.7330, 15.2400, 52.5890, 14.6500)),
        )

        private fun get(u: String): String {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "CarOS-Emulator/0.1 (pl.mati.caros.emulator)")
            try {
                if (c.responseCode !in 200..299) throw java.io.IOException("Serwer tras: HTTP ${c.responseCode}")
                return c.inputStream.bufferedReader().use { it.readText() }
            } finally { c.disconnect() }
        }

        fun plan(name: String, p: DoubleArray): Route {
            val u = String.format(Locale.US, "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&annotations=speed", p[1], p[0], p[3], p[2])
            val r = JSONObject(get(u)).getJSONArray("routes").getJSONObject(0)
            val g = r.getJSONObject("geometry").getJSONArray("coordinates")
            val s = r.getJSONArray("legs").getJSONObject(0).getJSONObject("annotation").getJSONArray("speed")
            val n = g.length()
            return Route(
                name, DoubleArray(n) { g.getJSONArray(it).getDouble(1) }, DoubleArray(n) { g.getJSONArray(it).getDouble(0) },
                DoubleArray(n) { (s.optDouble(min(it, s.length() - 1), 13.0) * 3.6 * 1.12).coerceIn(15.0, 140.0) },
            )
        }

        fun find(q: String): DoubleArray {
            val a = JSONArray(get("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&accept-language=pl&q=" + URLEncoder.encode(q, "UTF-8")))
            if (a.length() == 0) throw java.io.IOException("Nie znaleziono: $q")
            return a.getJSONObject(0).let { doubleArrayOf(it.getString("lat").toDouble(), it.getString("lon").toDouble()) }
        }

        fun fromPoints(p: DoubleArray) = Route(
            "Trasa z CAR OS", DoubleArray(p.size / 2) { p[it * 2] }, DoubleArray(p.size / 2) { p[it * 2 + 1] }, DoubleArray(p.size / 2) { 55.0 },
        )

        /** Bez internetu: pętla po prostych odcinkach w Warszawie. */
        fun offline(): Route {
            val la = doubleArrayOf(52.2256, 52.2287, 52.2330, 52.2318, 52.2270, 52.2256); val lo = doubleArrayOf(20.9910, 21.0034, 21.0010, 20.9850, 20.9790, 20.9910)
            return Route("Bez internetu", la, lo, DoubleArray(6) { 50.0 })
        }
    }
}
