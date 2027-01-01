package pl.mati.caros.core

import org.json.JSONObject
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Parkingi przy celu (OpenStreetMap): najbliższe, darmowe na górze, prywatne pominięte.
 * Wolnych miejsc na żywo nie ma (brak darmowego źródła), a opłata bywa niewpisana – wtedy [Spot.fee] = null.
 */
object Parkings {
    enum class Kind { SURFACE, GARAGE, UNDERGROUND, STREET, ROOF }

    /** [lat]/[lon] – wjazd, jeśli jest na mapie, inaczej środek parkingu; [walkM] – pieszo do celu (w przybliżeniu). */
    data class Spot(
        val id: String, val name: String, val lat: Double, val lon: Double, val walkM: Int,
        val fee: Boolean?, val kind: Kind, val capacity: Int?, val maxStay: String?,
        /** Tylko dla klientów (np. sklepu). */
        val customers: Boolean,
        /** Parkuj i jedź (P+R). */
        val ride: Boolean,
        /** Opłata tylko w tych godzinach (zapis z OSM), np. „Mo-Fr 08:00-18:00”. */
        val feeHours: String?,
    ) {
        val walkMin: Int get() = (walkM / 75.0).roundToInt().coerceAtLeast(1)
    }

    // ---------- napisy wspólne dla radia i telefonu ----------

    fun kindName(s: Spot) = when (s.kind) {
        Kind.UNDERGROUND -> "Parking podziemny"
        Kind.GARAGE -> "Parking piętrowy"
        Kind.ROOF -> "Parking na dachu"
        Kind.STREET -> "Parking przy ulicy"
        Kind.SURFACE -> if (s.ride) "Parking P+R" else "Parking"
    }

    /** „darmowy”, „płatny”, „płatny pn-pt 08:00-18:00”, „opłata nieznana”. */
    fun feeText(s: Spot, english: Boolean): String = when {
        s.fee == false -> "darmowy"
        s.feeHours != null -> "płatny " + if (english) s.feeHours else DAYS.fold(s.feeHours) { t, (a, b) -> t.replace(Regex("\\b$a\\b"), b) }
        s.fee == true -> "płatny"
        else -> "opłata nieznana"
    }

    private val DAYS = listOf("Mo" to "pn", "Tu" to "wt", "We" to "śr", "Th" to "cz", "Fr" to "pt", "Sa" to "sb", "Su" to "nd", "PH" to "święta")

    private fun stayText(v: String): String {
        val m = Regex("^([0-9.]+) *(h|hour|hours|hr|min|minutes|day|days)$", RegexOption.IGNORE_CASE).find(v.trim()) ?: return v
        val n = m.groupValues[1]
        val u = m.groupValues[2].lowercase(Locale.ROOT)
        return if (u.startsWith("h")) "$n h" else if (u.startsWith("m")) "$n min" else if (n == "1") "1 dzień" else "$n dni"
    }

    /** Druga linijka: rodzaj (gdy parking ma nazwę), dla klientów, liczba miejsc, najdłuższy postój. */
    fun details(s: Spot): String = listOfNotNull(
        kindName(s).takeIf { s.name.isNotBlank() && it != "Parking" },
        "tylko dla klientów".takeIf { s.customers },
        s.capacity?.let { "miejsc: $it" },
        s.maxStay?.let { "postój do ${stayText(it)}" },
    ).joinToString(" · ")

    private val PRIVATE = setOf("private", "no", "permit", "residents", "employees", "delivery", "emergency", "military", "forestry", "agricultural")
    private val STREET = setOf("street_side", "lane", "on_kerb", "half_on_kerb", "shoulder")

    private fun q(lat: Double, lon: Double, r: Int) = String.format(
        Locale.US,
        "[out:json][timeout:20];(nwr[\"amenity\"=\"parking\"](around:%1\$d,%2\$.6f,%3\$.6f);node[\"amenity\"=\"parking_entrance\"](around:%1\$d,%2\$.6f,%3\$.6f););out center tags qt 600;",
        r, lat, lon,
    )

    /** Najlepsze parkingi do przejścia pieszo (najpierw do ~800 m, a gdy pusto – do 2 km). Rzuca IOException, gdy nic nie odpowiada. */
    suspend fun near(lat: Double, lon: Double, limit: Int = 12): List<Spot> {
        var l = parse(AlongRoute.race(q(lat, lon, 800), AlongRoute.placeMirrors), lat, lon, limit)
        if (l.size < 3) l = parse(AlongRoute.race(q(lat, lon, 2000), AlongRoute.placeMirrors), lat, lon, limit)
        return l
    }

    /** Odpowiedź Overpass → lista od najlepszego. */
    fun parse(js: JSONObject, lat: Double, lon: Double, limit: Int = 12): List<Spot> {
        val els = js.optJSONArray("elements") ?: return emptyList()
        class E(val id: String, val la: Double, val lo: Double, val t: JSONObject)
        val parks = ArrayList<E>()
        val doors = ArrayList<E>()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val c = e.optJSONObject("center")
            val la = if (e.has("lat")) e.optDouble("lat") else c?.optDouble("lat") ?: Double.NaN
            val lo = if (e.has("lon")) e.optDouble("lon") else c?.optDouble("lon") ?: Double.NaN
            if (la.isNaN() || lo.isNaN()) continue
            val t = e.optJSONObject("tags") ?: continue
            val x = E(e.optString("type").take(1) + e.optLong("id"), la, lo, t)
            if (t.optString("amenity") == "parking_entrance") doors += x else if (t.optString("amenity") == "parking") parks += x
        }
        class S(val score: Double, val la: Double, val lo: Double, val spot: Spot)
        val scored = ArrayList<S>()
        val garages = parks.filter { it.t.optString("parking") in setOf("underground", "multi-storey", "garage") }
        for (p in parks) {
            val t = p.t
            val access = t.optString("access").ifBlank { t.optString("motor_vehicle") }
            if (access in PRIVATE || t.optString("motorcar") == "no" || t.optString("hgv") == "designated") continue
            val kind = when (t.optString("parking")) {
                "underground" -> Kind.UNDERGROUND
                "multi-storey", "garage", "garages", "carports" -> Kind.GARAGE
                "rooftop" -> Kind.ROOF
                in STREET -> Kind.STREET
                else -> Kind.SURFACE
            }
            if (t.optString("parking") in setOf("garages", "carports", "sheds")) continue
            val cap = t.optString("capacity").toIntOrNull()?.takeIf { it > 0 }
            // pojedyncze miejsca przy ulicy i same miejsca dla niepełnosprawnych to nie parking do nawigowania
            if (kind == Kind.STREET && (cap ?: 0) < 8) continue
            if (cap != null && cap < 4) continue
            val dis = t.optString("capacity:disabled").toIntOrNull()
            if (cap != null && dis != null && dis >= cap) continue
            val fee = fee(t)
            val customers = access == "customers"
            val ride = t.optString("park_ride").let { it.isNotBlank() && it != "no" }
            // garaż z wjazdem narysowanym osobno – nawigacja prowadzi do wjazdu (o ile to wjazd właśnie do niego)
            val door = if (kind != Kind.UNDERGROUND && kind != Kind.GARAGE) null else doors
                .filter { e -> Geo.dist(p.la, p.lo, e.la, e.lo) < 120 && e.t.optString("access") !in PRIVATE && garages.minByOrNull { Geo.dist(it.la, it.lo, e.la, e.lo) } === p }
                .minByOrNull { Geo.dist(p.la, p.lo, it.la, it.lo) }
            val walk = ((Geo.dist(p.la, p.lo, lat, lon) * 1.3) / 10).roundToInt() * 10
            var score = walk.toDouble()
            when (fee) { false -> score -= 250; true -> score += 120; null -> Unit }
            if (customers) score += 350
            if (kind == Kind.STREET) score += 120
            if (cap != null) score -= ln(cap.toDouble()) * 25
            val name = t.optString("name").trim().ifBlank { t.optString("operator").trim().takeIf { it.length in 2..28 }.orEmpty() }
            if (name.isNotBlank()) score -= 40
            val stay = t.optString("maxstay").trim().takeIf { it.isNotBlank() && it != "no" && it != "none" && it != "unlimited" }
            val spot = Spot(
                p.id, name, door?.la ?: p.la, door?.lo ?: p.lo, walk.coerceAtLeast(10), fee, kind, cap, stay, customers, ride,
                feeHours(t),
            )
            scored += S(score, p.la, p.lo, spot)
        }
        val out = ArrayList<S>()
        for (s in scored.sortedBy { it.score }) {
            // ten sam parking jako punkt i obszar albo kilka kawałków o tej samej nazwie
            fun m(o: S) = Geo.dist(o.la, o.lo, s.la, s.lo)
            if (out.any { m(it) < 30 || (s.spot.name.isNotBlank() && it.spot.name == s.spot.name && m(it) < 150) }) continue
            out += s
            if (out.size >= limit) break
        }
        return out.map { it.spot }
    }

    /** Godziny płatności: „fee=Mo-Fr 08:00-18:00” albo „fee:conditional=yes @ (…)”. */
    private fun feeHours(t: JSONObject): String? {
        val f = t.optString("fee").trim()
        if (Regex("[0-9]{1,2}:[0-9]{2}").containsMatchIn(f)) return f.take(60)
        return Regex("yes *@ *\\(?([^);]*)").find(t.optString("fee:conditional"))?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }?.take(60)
    }

    private fun fee(t: JSONObject): Boolean? {
        val f = t.optString("fee").trim().lowercase(Locale.ROOT)
        return when {
            f == "no" || f == "free" -> false
            f.isNotBlank() && f != "unknown" -> true
            t.optString("charge").isNotBlank() || t.optString("fee:conditional").startsWith("yes") -> true
            else -> null
        }
    }
}
