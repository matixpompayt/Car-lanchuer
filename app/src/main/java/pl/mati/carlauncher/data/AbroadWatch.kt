package pl.mati.carlauncher.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pl.mati.caros.core.Abroad
import pl.mati.caros.core.Countries
import pl.mati.caros.core.Zones
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Za granicą: kraje na trasie, karta przed granicą (limity, winieta), ostrzeżenie przed strefą ekologiczną
 * i przypomnienie o kończącej się winiecie. Kraj auta ([countryAt]) służy też limitom z przepisów i fotoradarom.
 */
object AbroadWatch {
    /** Obcy kraj na trasie. */
    class Stop(val country: Abroad.Country, val leg: Abroad.Leg, val need: Abroad.Need)
    class RouteInfo(val stops: List<Stop>, val zones: List<Zones.Entry>)

    sealed class Card {
        /** Granica: [distM] – ile do niej (null – już w kraju albo podgląd). */
        data class Border(val iso: String, val distM: Int?, val need: Abroad.Need) : Card()
        data class Zone(val id: String, val iso: String, val name: String, val distM: Int) : Card()
        /** Winieta kończy się [until]. */
        data class Ends(val iso: String, val until: Long) : Card()
    }

    val card = MutableStateFlow<Card?>(null)
    /** Kraj, w którym jest auto. */
    val here = MutableStateFlow<String?>(null)
    /** Kraje i strefy dla tras (planowanych i aktywnej), po id trasy. */
    val routes = MutableStateFlow<Map<Long, RouteInfo>>(emptyMap())
    /** Data przepisów – do ustawień. */
    val updated = MutableStateFlow("")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ctx: Context? = null
    private val busy = HashSet<Long>()
    private val shown = HashMap<String, Long>()

    fun start(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        scope.launch {
            updated.value = Abroad.rules(c).updated
            while (isActive) {
                try { tick() } catch (_: Exception) {}
                delay(2000)
            }
        }
        scope.launch {
            delay(25_000)
            while (isActive) {
                if (Abroad.refresh(c)) { updated.value = Abroad.rules(c).updated; routes.value = emptyMap() }
                delay(6 * 3600_000L)
            }
        }
    }

    fun country(iso: String?): Abroad.Country? = ctx?.let { Abroad.country(it, iso) }

    /** Kraj kierowcy – tu nic nie przypominamy. */
    fun home(): String {
        val p = Prefs.profile.value
        val c = ctx
        if (c != null && p.homeLat != null && p.homeLon != null) countryAt(p.homeLat, p.homeLon)?.let { return it }
        return "PL"
    }

    // ---------- kraj dla punktu (z pamięcią – wołane co sekundę) ----------

    private var cLat = 999.0
    private var cLon = 999.0
    private var cIso: String? = null

    @Synchronized
    fun countryAt(lat: Double, lon: Double): String? {
        val c = ctx ?: return null
        if (Math.abs(lat - cLat) < 0.0012 && Math.abs(lon - cLon) < 0.0018) return cIso
        cIso = try { Countries.at(c, lat, lon) } catch (_: Exception) { null }
        cLat = lat; cLon = lon
        return cIso
    }

    /** Czy tu (albo tuż za granicą, ~400 m) ostrzeganie o fotoradarach jest zabronione; zwraca kraj. */
    fun camsBlocked(lat: Double, lon: Double): String? {
        val c = ctx ?: return null
        val dy = 0.0036
        val dx = dy / cos(Math.toRadians(lat))
        for ((a, b) in listOf(0.0 to 0.0, dy to 0.0, -dy to 0.0, 0.0 to dx, 0.0 to -dx)) {
            val iso = Countries.at(c, lat + a, lon + b)
            if (country(iso)?.cams == false) return iso
        }
        return null
    }

    // ---------- kraje na trasie ----------

    /** Liczy w tle (raz na trasę); wynik w [routes]. */
    fun prepare(r: RouteRepository.Route) {
        val c = ctx ?: return
        synchronized(busy) { if (r.id in busy || r.id in routes.value) return; busy += r.id }
        scope.launch(Dispatchers.IO) {
            try {
                val n = r.points.size
                val lats = DoubleArray(n) { r.points[it].latitude }
                val lons = DoubleArray(n) { r.points[it].longitude }
                val home = home()
                val legs = Abroad.legs(c, lats, lons, r.cumulative)
                val stops = legs.filter { it.iso != home }.mapNotNull { l ->
                    val k = Abroad.country(c, l.iso) ?: return@mapNotNull null
                    val v = k.vignette
                    val roads = if (r.roads.isEmpty() || v == null) null else r.roads.filter { it.motorway || v.roadNeeds(it.ref) }.map { it.fromM..it.toM }
                    Stop(k, l, Abroad.need(k, l, roads))
                }
                put(r.id, RouteInfo(stops, emptyList()))
                // strefy dociągają się z internetu – osobno, żeby nie czekać z krajami
                if (Prefs.abroadZones.value) {
                    val z = Zones.entries(Zones.along(c, lats, lons, r.cumulative), lats, lons, r.cumulative)
                    if (z.isNotEmpty()) put(r.id, RouteInfo(stops, z))
                }
            } catch (_: Exception) {
            } finally {
                synchronized(busy) { busy -= r.id }
            }
        }
    }

    private fun put(id: Long, i: RouteInfo) = synchronized(busy) {
        val m = LinkedHashMap(routes.value)
        m[id] = i
        while (m.size > 12) m.remove(m.keys.first())
        routes.value = m
    }

    // ---------- winiety i plakietka ----------

    /** Do kiedy ważna winieta (null – nie ma albo minęła). */
    fun valid(iso: String, at: Long = System.currentTimeMillis()): Long? = Prefs.vignettes.value[iso]?.takeIf { it >= at }

    fun zoneMuted(z: Zones.Zone) = z.id in Prefs.abroadMuted.value || (country(z.iso)?.sticker == "green" && Prefs.greenSticker.value)

    /** Z telefonu: winiety wpisane w CAR OS Connect (bierzemy późniejszą datę). */
    fun mergeVignettes(o: org.json.JSONObject) {
        for (k in o.keys()) {
            val t = o.optLong(k)
            if (k.length == 2 && t > (Prefs.vignettes.value[k] ?: 0L)) Prefs.setVignette(k, t)
        }
    }

    // ---------- co 2 sekundy ----------

    private var lastLat = 999.0
    private var lastLon = 999.0
    private var cand: String? = null
    private var candN = 0
    private var zones: List<Zones.Zone> = emptyList()
    private var zLat = 999.0
    private var zLon = 999.0
    private var zBusy = false
    private var endsDay = -1

    /** Nie częściej niż raz na [gap] (pamięta też po wyłączeniu radia). */
    private fun once(key: String, gap: Long): Boolean {
        val now = System.currentTimeMillis()
        val at = shown[key] ?: Prefs.store?.getLong("ab_s_$key", 0L) ?: 0L
        if (now - at < gap) return false
        shown[key] = now
        Prefs.store?.edit()?.putLong("ab_s_$key", now)?.apply()
        return true
    }

    private fun tick() {
        val r = RouteRepository.route.value
        if (r != null) prepare(r)
        val l = LocationRepository.location.value ?: return
        val moved = if (lastLat > 900) 9999.0 else RouteRepository.dist(l.latitude, l.longitude, lastLat, lastLon)
        if (moved > 120) {
            lastLat = l.latitude; lastLon = l.longitude
            val iso = countryAt(l.latitude, l.longitude)
            // przejazd przez granicę dopiero po ~400 m w nowym kraju (granice są uproszczone)
            if (iso != null && iso != here.value) {
                if (iso == cand) candN++ else { cand = iso; candN = 1 }
                if (here.value == null || candN >= 3) {
                    val first = here.value == null
                    here.value = iso
                    if (!first && Prefs.abroadOn.value) border(iso, null, needHere(r, iso), voice = true)
                }
            } else { cand = null; candN = 0 }
        }
        if (Prefs.abroadOn.value) ahead(r)
        if (Prefs.abroadZones.value) zone(r, l)
        vignetteEnds(r)
    }

    private fun needHere(r: RouteRepository.Route?, iso: String): Abroad.Need {
        r?.let { routes.value[it.id] }?.stops?.firstOrNull { it.country.iso == iso }?.let { return it.need }
        val v = country(iso)?.vignette ?: return Abroad.Need.NONE
        return if (v.national) Abroad.Need.YES else Abroad.Need.MAYBE
    }

    /** Granica na trasie bliżej niż 10 km. */
    private fun ahead(r: RouteRepository.Route?) {
        val i = routes.value[r?.id ?: return] ?: return
        val along = RouteRepository.alongNow.value
        val s = i.stops.firstOrNull { it.leg.fromM > along + 50 } ?: return
        val d = s.leg.fromM - along
        if (d <= 10_000) border(s.country.iso, d.roundToInt(), s.need, voice = true)
    }

    private fun border(iso: String, dist: Int?, need: Abroad.Need, voice: Boolean) {
        val c = country(iso) ?: return
        if (iso == home() || iso in Prefs.abroadMuted.value) return
        val missing = need != Abroad.Need.NONE && need != Abroad.Need.AVOIDED && valid(iso) == null
        // bez winiety do załatwienia wystarczy raz na dwa tygodnie (np. codzienne dojazdy za granicę)
        if (!once("b_$iso", if (missing) 6 * 3600_000L else 14 * 86_400_000L)) return
        card.value = Card.Border(iso, dist, need)
        if (voice && Prefs.abroadVoice.value) NavVoice.say(borderVoice(c, dist, need, missing), force = true)
    }

    fun borderVoice(c: Abroad.Country, dist: Int?, need: Abroad.Need, missing: Boolean): String {
        val name = Countries.name(c.iso)
        val l = c.limits()
        val b = StringBuilder()
        if (dist == null) b.append("$name. ")
        else { val km = (dist / 1000.0).roundToInt().coerceAtLeast(1); b.append("Za ${km} ${km(km)} granica: $name. ") }
        if (missing) b.append(
            when {
                c.vignette?.national == true -> "Potrzebna winieta, także na drogach krajowych. "
                need == Abroad.Need.YES -> "Na Twojej trasie potrzebna winieta. "
                else -> "Na autostradach potrzebna winieta. "
            },
        )
        b.append("Limity: w mieście ${l.urban}, poza miastem ${l.rural}, ")
        b.append(if (l.motorway == 0) "na autostradzie bez limitu." else "na autostradzie ${l.motorway}.")
        return b.toString()
    }

    private fun km(n: Int) = if (n == 1) "kilometr" else if (n % 10 in 2..4 && n % 100 !in 12..14) "kilometry" else "kilometrów"

    /** Strefa ekologiczna: na trasie ~1,5 km przed wjazdem, bez trasy – gdy auto jedzie prosto na nią. */
    private fun zone(r: RouteRepository.Route?, l: android.location.Location) {
        val along = RouteRepository.alongNow.value
        val e = r?.let { routes.value[it.id] }?.zones?.firstOrNull { it.atM > along - 50 }
        if (e != null) {
            val d = (e.atM - along).roundToInt().coerceAtLeast(0)
            if (d <= 1500 && !zoneMuted(e.zone)) zoneCard(e.zone, d)
            return
        }
        // strefy w okolicy (z pamięci; brakujące pobiera najwyżej raz na 30 dni)
        if (!zBusy && RouteRepository.dist(l.latitude, l.longitude, zLat, zLon) > 8000) {
            val c = ctx ?: return
            zBusy = true
            zLat = l.latitude; zLon = l.longitude
            val la = l.latitude; val lo = l.longitude
            scope.launch {
                try { zones = Zones.near(c, listOf(la to lo, la + 0.1 to lo, la - 0.1 to lo, la to lo + 0.16, la to lo - 0.16)) } catch (_: Exception) {} finally { zBusy = false }
            }
        }
        if (zones.isEmpty() || !l.hasBearing() || l.speed < 4f) return
        if (zones.any { it.contains(l.latitude, l.longitude) }) return
        val rad = Math.toRadians(l.bearing.toDouble())
        for (d in intArrayOf(300, 600, 900)) {
            val la = l.latitude + d * cos(rad) / 110_540.0
            val lo = l.longitude + d * sin(rad) / (111_320.0 * cos(Math.toRadians(l.latitude)))
            val z = zones.firstOrNull { it.contains(la, lo) } ?: continue
            if (!zoneMuted(z)) zoneCard(z, d)
            return
        }
    }

    private fun zoneCard(z: Zones.Zone, d: Int) {
        if (!once("z_${z.id}", 12 * 3600_000L)) return
        card.value = Card.Zone(z.id, z.iso, z.place, d)
        if (!Prefs.abroadVoice.value) return
        val m = ((d / 100.0).roundToInt() * 100)
        val head = if (m < 100) "Strefa ekologiczna" else if (m < 1000) "Za $m metrów strefa ekologiczna" else "Za kilometr strefa ekologiczna"
        NavVoice.say(head + if (country(z.iso)?.sticker == "green") ". Potrzebna zielona plakietka." else ". Sprawdź, czy możesz wjechać.", force = true)
    }

    /** Raz dziennie: winieta (co najmniej tygodniowa) kończy się za 1–3 dni, a auto jest w tym kraju albo ma go na trasie. */
    private fun vignetteEnds(r: RouteRepository.Route?) {
        val day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        if (!Prefs.abroadOn.value || card.value != null) return
        val now = System.currentTimeMillis()
        for ((iso, until) in Prefs.vignettes.value) {
            if (until < now || until - now > 3 * 86_400_000L) continue
            val onWay = here.value == iso || r?.let { routes.value[it.id] }?.stops?.any { it.country.iso == iso } == true
            if (!onWay || endsDay == day) continue
            if (!once("e_$iso", 20 * 3600_000L)) { endsDay = day; continue }
            card.value = Card.Ends(iso, until)
            return
        }
    }

    /** Podgląd karty (ustawienia). */
    fun preview(iso: String) {
        val need = if (country(iso)?.vignette == null) Abroad.Need.NONE else if (country(iso)?.vignette?.national == true) Abroad.Need.YES else Abroad.Need.MAYBE
        card.value = Card.Border(iso, null, need)
    }
}
