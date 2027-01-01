package pl.mati.caros.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Strefy ekologiczne z OpenStreetMap (boundary=low_emission_zone). Aplikacja pobiera je sama dla okolicy / trasy
 * i trzyma miesiąc (kratki 1° × 1°). Strefy zniesione i brakujące w OSM poprawia plik docs/abroad.json.
 */
object Zones {
    /** [rings] – obrysy: lat, lon, lat, lon…; [approx] – tylko środek i promień (strefy, których nie ma w OSM). */
    class Zone(val id: String, val iso: String, val name: String, val rings: List<DoubleArray>, val approx: Abroad.Extra? = null) {
        val minLat: Double; val minLon: Double; val maxLat: Double; val maxLon: Double
        init {
            var a = 90.0; var b = 180.0; var c = -90.0; var d = -180.0
            if (approx != null) {
                val dy = approx.r / 110_540.0; val dx = approx.r / (111_320.0 * cos(Math.toRadians(approx.lat)))
                a = approx.lat - dy; c = approx.lat + dy; b = approx.lon - dx; d = approx.lon + dx
            } else for (r in rings) for (i in r.indices step 2) {
                if (r[i] < a) a = r[i]; if (r[i] > c) c = r[i]; if (r[i + 1] < b) b = r[i + 1]; if (r[i + 1] > d) d = r[i + 1]
            }
            minLat = a; minLon = b; maxLat = c; maxLon = d
        }

        fun contains(lat: Double, lon: Double): Boolean {
            if (lat < minLat || lat > maxLat || lon < minLon || lon > maxLon) return false
            approx?.let { return Geo.dist(lat, lon, it.lat, it.lon) < it.r }
            // parzystość po wszystkich pierścieniach – dziury (drogi wyłączone ze strefy) też działają
            var inside = false
            for (r in rings) {
                val n = r.size / 2
                var j = n - 1
                for (i in 0 until n) {
                    val yi = r[i * 2]; val xi = r[i * 2 + 1]; val yj = r[j * 2]; val xj = r[j * 2 + 1]
                    if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
                    j = i
                }
            }
            return inside
        }

        /** Krótka nazwa: „Umweltzone Berlin” → „Berlin”. */
        val place: String get() = name.replace(Regex("(?i)^(grüne |gruene )?umweltzone( |:|-)*|^strefa czystego transportu( |:|-|w )*|\\(.*\\)"), "").trim().ifBlank { name }
    }

    /** Wjazd do strefy na trasie (m od startu). */
    class Entry(val zone: Zone, val atM: Double)

    // ---------- odczyt z OSM ----------

    private fun d(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val k = cos(Math.toRadians((aLat + bLat) / 2))
        return hypot((aLat - bLat) * 110_540.0, (aLon - bLon) * 111_320.0 * k)
    }

    /** Skleja kawałki granicy w zamknięte pierścienie (kawałki w dowolnej kolejności i kierunku). */
    internal fun rings(parts: List<List<DoubleArray>>): List<List<DoubleArray>> {
        fun same(a: DoubleArray, b: DoubleArray) = abs(a[0] - b[0]) < 1e-7 && abs(a[1] - b[1]) < 1e-7
        val segs = parts.filter { it.size >= 2 }.map { ArrayList(it) }.toMutableList()
        val out = ArrayList<List<DoubleArray>>()
        while (segs.isNotEmpty()) {
            var cur: List<DoubleArray> = segs.removeAt(0)
            while (!same(cur.first(), cur.last())) {
                var hit = -1
                for (i in segs.indices) {
                    val s = segs[i]
                    cur = when {
                        same(s.first(), cur.last()) -> cur + s.drop(1)
                        same(s.last(), cur.last()) -> cur + s.reversed().drop(1)
                        same(s.last(), cur.first()) -> s.dropLast(1) + cur
                        same(s.first(), cur.first()) -> s.reversed().dropLast(1) + cur
                        else -> continue
                    }
                    hit = i
                    break
                }
                if (hit < 0) break
                segs.removeAt(hit)
            }
            if (!same(cur.first(), cur.last())) {
                // mała szpara (błąd na mapie) – domykamy, duża – to nie jest obrys
                if (d(cur.first()[0], cur.first()[1], cur.last()[0], cur.last()[1]) > 500) continue
                cur = cur + cur.first()
            }
            if (cur.size >= 4) out += cur
        }
        return out
    }

    /** Uproszczenie obrysu (Douglas-Peucker, [tol] m). */
    internal fun simplify(r: List<DoubleArray>, tol: Double = 12.0): List<DoubleArray> {
        if (r.size < 5) return r
        val k = cos(Math.toRadians(r[0][0]))
        val x = DoubleArray(r.size) { r[it][1] * 111_320.0 * k }
        val y = DoubleArray(r.size) { r[it][0] * 110_540.0 }
        val keep = BooleanArray(r.size)
        val far = r.indices.maxByOrNull { hypot(x[it] - x[0], y[it] - y[0]) } ?: 0
        keep[0] = true; keep[far] = true; keep[r.size - 1] = true
        val st = ArrayDeque(listOf(0 to far, far to r.size - 1))
        while (st.isNotEmpty()) {
            val (a, b) = st.removeLast()
            if (b - a < 2) continue
            val dx = x[b] - x[a]; val dy = y[b] - y[a]
            val len = hypot(dx, dy)
            var m = 0.0; var mi = -1
            for (i in a + 1 until b) {
                val px = x[i] - x[a]; val py = y[i] - y[a]
                val q = if (len > 1) abs(px * dy - py * dx) / len else hypot(px, py)
                if (q > m) { m = q; mi = i }
            }
            if (m > tol && mi > 0) { keep[mi] = true; st += a to mi; st += mi to b }
        }
        return r.filterIndexed { i, _ -> keep[i] }
    }

    private fun area(r: List<DoubleArray>): Double {
        val k = cos(Math.toRadians(r[0][0]))
        var s = 0.0
        for (i in 1 until r.size) s += r[i - 1][1] * k * r[i][0] - r[i][1] * k * r[i - 1][0]
        return abs(s) / 2 * 111_320.0 * 110_540.0
    }

    private fun geom(a: JSONArray?): List<DoubleArray> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { doubleArrayOf(it.optDouble("lat"), it.optDouble("lon")) } }.filter { !it[0].isNaN() && !it[1].isNaN() }
    }

    /** Odpowiedź Overpass („out geom”) → strefy. [iso] – kraj dla punktu. Pomija strefy tylko dla ciężarówek. */
    fun parse(js: JSONObject, iso: (Double, Double) -> String?): List<Zone> {
        val els = js.optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<Zone>()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val t = e.optJSONObject("tags") ?: JSONObject()
            val carTags = listOf("access", "motor_vehicle", "motorcar", "vehicle")
            if (t.has("hgv") && t.keys().asSequence().none { k -> carTags.any { k == it || k.startsWith("$it:") } }) continue
            val parts = if (e.optString("type") == "way") listOf(geom(e.optJSONArray("geometry")))
            else {
                val m = e.optJSONArray("members") ?: continue
                (0 until m.length()).map { m.getJSONObject(it) }.filter { it.optString("type") == "way" }.map { geom(it.optJSONArray("geometry")) }
            }
            val rs = rings(parts).filter { area(it) > 20_000 }.sortedByDescending { area(it) }.take(16)
            if (rs.isEmpty()) continue
            val b = rs[0]
            val c = iso(b.sumOf { it[0] } / b.size, b.sumOf { it[1] } / b.size) ?: iso(b[0][0], b[0][1]) ?: continue
            out += Zone(
                e.optString("type").take(1) + e.optLong("id"), c, t.optString("name").trim(),
                rs.map { r -> simplify(r).let { s -> DoubleArray(s.size * 2) { k -> s[k / 2][k % 2] } } },
            )
        }
        return out
    }

    // ---------- pamięć i pobieranie ----------

    private const val TTL = 30 * 86_400_000L
    private val lock = Mutex()
    private var loaded = false
    private val cells = HashMap<String, Long>()
    private val known = LinkedHashMap<String, Zone>()
    private val failed = HashMap<String, Long>()
    private fun file(ctx: Context) = File(ctx.filesDir, "zones.json")
    private fun cell(lat: Double, lon: Double) = "${floor(lat).toInt()}_${floor(lon).toInt()}"

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val o = JSONObject(file(ctx).takeIf { it.exists() }?.readText() ?: return)
            o.getJSONObject("cells").let { c -> for (k in c.keys()) cells[k] = c.getLong(k) }
            val z = o.getJSONArray("zones")
            for (i in 0 until z.length()) fromJson(z.getJSONObject(i)).let { known[it.id] = it }
        } catch (_: Exception) {
            cells.clear(); known.clear()
        }
    }

    private fun fromJson(o: JSONObject): Zone {
        val r = o.getJSONArray("r")
        return Zone(o.getString("id"), o.getString("c"), o.optString("n"), (0 until r.length()).map { i -> r.getJSONArray(i).let { a -> DoubleArray(a.length()) { a.getDouble(it) } } })
    }

    private fun save(ctx: Context) = try {
        val z = JSONArray()
        for (k in known.values) {
            val r = JSONArray()
            for (q in k.rings) r.put(JSONArray().also { a -> q.forEach { a.put(Math.round(it * 1e5) / 1e5) } })
            z.put(JSONObject().put("id", k.id).put("c", k.iso).put("n", k.name).put("r", r))
        }
        file(ctx).writeText(JSONObject().put("cells", JSONObject(cells as Map<*, *>)).put("zones", z).toString())
    } catch (_: Exception) {
    }

    /** Bez zniesionych, z dopisanymi – według aktualnych przepisów; tylko kraje, w których strefa dotyczy osobówek. */
    internal fun fix(list: Collection<Zone>, rules: Abroad.Rules): List<Zone> {
        val ok = list.filter { z ->
            rules.countries[z.iso]?.zone != null &&
                rules.lifted[z.iso].orEmpty().none { n -> Regex("(?<![\\p{L}-])" + Regex.escape(n) + "(?![\\p{L}])", RegexOption.IGNORE_CASE).containsMatchIn(z.name) }
        }
            // ta sama strefa jako relacja i jako zamknięta linia
            .sortedBy { if (it.id.startsWith("r")) 0 else 1 }
            .fold(ArrayList<Zone>()) { l, z ->
                fun near(a: Double, b: Double) = abs(a - b) < 0.002
                if (l.none { near(it.minLat, z.minLat) && near(it.maxLat, z.maxLat) && near(it.minLon, z.minLon) && near(it.maxLon, z.maxLon) }) l += z
                l
            }
        val add = rules.extra.filter { x -> ok.none { it.iso == x.iso && it.name.contains(x.name, true) } }
            .map { Zone("x" + it.name.lowercase(Locale.ROOT), it.iso, it.name, emptyList(), it) }
        return ok + add
    }

    /**
     * Strefy w kratkach wokół podanych punktów; brakujące kratki pobiera (gdy jest internet).
     * Przy błędzie zwraca to, co już zna, i próbuje ponownie najwcześniej po 10 minutach.
     */
    suspend fun near(ctx: Context, points: List<Pair<Double, Double>>): List<Zone> = withContext(Dispatchers.IO) {
        lock.withLock {
            load(ctx)
            val rules = Abroad.rules(ctx)
            val now = System.currentTimeMillis()
            val need = LinkedHashSet<String>()
            for ((la, lo) in points) {
                // kratka potrzebna tylko w krajach, gdzie są strefy dla osobówek
                if (Abroad.country(ctx, Countries.at(ctx, la, lo))?.zone == null) continue
                val c = cell(la, lo)
                if (now - (cells[c] ?: 0L) > TTL && now - (failed[c] ?: 0L) > 600_000) need += c
            }
            for (chunk in need.chunked(6)) {
                val q = StringBuilder("[out:json][timeout:25];(")
                for (c in chunk) {
                    val (a, b) = c.split('_').map { it.toInt() }
                    for (t in listOf("relation", "way")) q.append("$t[\"boundary\"=\"low_emission_zone\"]($a,$b,${a + 1},${b + 1});")
                }
                q.append(");out geom;")
                try {
                    val got = parse(AlongRoute.race(q.toString(), AlongRoute.placeMirrors)) { la, lo -> Countries.at(ctx, la, lo) }
                    // zniknęły z mapy → usuń, jeśli leżały w tych kratkach
                    known.values.removeAll { z -> cell((z.minLat + z.maxLat) / 2, (z.minLon + z.maxLon) / 2) in chunk }
                    got.forEach { known[it.id] = it }
                    chunk.forEach { cells[it] = now }
                    save(ctx)
                } catch (e: java.io.IOException) {
                    chunk.forEach { failed[it] = now }
                }
            }
            fix(known.values, rules)
        }
    }

    /** Strefy wzdłuż trasy. */
    suspend fun along(ctx: Context, lats: DoubleArray, lons: DoubleArray, cum: DoubleArray): List<Zone> {
        if (cum.size < 2) return emptyList()
        val pts = ArrayList<Pair<Double, Double>>()
        var next = 0.0
        for (i in cum.indices) if (cum[i] >= next || i == cum.size - 1) { pts += lats[i] to lons[i]; next = cum[i] + 15_000 }
        return near(ctx, pts)
    }

    /** Wjazdy do stref na trasie, po kolei. Start wewnątrz strefy to nie wjazd; muśnięcie krótsze niż 200 m pomijamy. */
    fun entries(zones: List<Zone>, lats: DoubleArray, lons: DoubleArray, cum: DoubleArray): List<Entry> {
        val n = cum.size
        if (n < 2) return emptyList()
        val out = ArrayList<Entry>()
        for (z in zones) {
            var was = z.contains(lats[0], lons[0])
            var since = -1.0
            loop@ for (i in 1 until n) {
                val aLat = lats[i - 1]; val aLon = lons[i - 1]; val bLat = lats[i]; val bLon = lons[i]
                // odcinek poza prostokątem strefy
                if (maxOf(aLat, bLat) < z.minLat || minOf(aLat, bLat) > z.maxLat || maxOf(aLon, bLon) < z.minLon || minOf(aLon, bLon) > z.maxLon) { was = false; since = -1.0; continue }
                val len = cum[i] - cum[i - 1]
                val steps = (len / 50).toInt().coerceIn(1, 4000)
                for (k in 1..steps) {
                    val t = k.toDouble() / steps
                    val s = cum[i - 1] + len * t
                    val ins = z.contains(aLat + (bLat - aLat) * t, aLon + (bLon - aLon) * t)
                    if (!ins) { was = false; since = -1.0 }
                    else if (!was) {
                        if (since < 0) since = s
                        if (s - since >= 200 || (i == n - 1 && k == steps)) { out += Entry(z, since); break@loop }
                    }
                }
            }
        }
        return out.sortedBy { it.atM }
    }
}
