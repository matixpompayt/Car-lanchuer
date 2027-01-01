package pl.mati.caros.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

/**
 * Za granicą: limity prędkości, winiety, opłaty i strefy ekologiczne w krajach, do których jeździmy.
 * Dane z pliku docs/abroad.json (GitHub) – da się je poprawić bez nowej wersji aplikacji; kopia jest w assets,
 * więc działa też bez internetu. Dotyczy aut osobowych do 3,5 t.
 */
object Abroad {
    private const val URL_JSON = "https://raw.githubusercontent.com/matixpompayt/Car-lanchuer/main/docs/abroad.json"

    class Txt(private val pl: String, private val en: String) {
        fun get(english: Boolean) = if (english && en.isNotBlank()) en else pl
    }

    /** Limity (km/h). [motorway] = 0 – bez limitu, [rec] – prędkość zalecana na autostradzie; null – nie podajemy. */
    data class Limits(val urban: Int?, val rural: Int?, val express: Int?, val motorway: Int?, val rec: Int? = null, val living: Int? = null)

    /** [national] – winieta potrzebna też na drogach krajowych; [valid] – okresy w dniach (0 = roczna do 31 stycznia). */
    class Vignette(val national: Boolean, val shop: String, val url: String, val valid: List<Int>, refs: String) {
        private val rx = if (refs.isBlank()) null else Regex(refs)
        /** Numer drogi, na której obowiązuje winieta (np. „D1”, „S6”) – gdy trasa nie mówi wprost, że to autostrada. */
        fun roadNeeds(ref: String) = rx != null && ref.split(';', ',').any { rx.containsMatchIn(it.trim()) }
    }

    private class Season(val from: Int, val to: Int, val express: Int?, val motorway: Int?)

    class Country internal constructor(
        val iso: String, val sign: String, private val base: Limits, private val winter: Any?,
        /** Niższe limity w deszczu (Włochy): droga ekspresowa, autostrada. */
        val rainExpress: Int?, val rainMotorway: Int?,
        val vignette: Vignette?, val toll: Txt?, val zone: Txt?,
        /** Czy wolno ostrzegać o fotoradarach. */
        val cams: Boolean,
        /** Plakietka do stref, np. „green”. */
        val sticker: String?,
    ) {
        /** Limity na dany dzień (Litwa ma zimą niższe). */
        fun limits(at: Long = System.currentTimeMillis()): Limits {
            val w = winter as? Season ?: return base
            val c = Calendar.getInstance().apply { timeInMillis = at }
            val d = (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
            val on = if (w.from <= w.to) d in w.from..w.to else d >= w.from || d <= w.to
            return if (on) base.copy(express = w.express ?: base.express, motorway = w.motorway ?: base.motorway) else base
        }
    }

    class Extra(val iso: String, val name: String, val lat: Double, val lon: Double, val r: Double)

    class Rules(val updated: String, val countries: Map<String, Country>, val lifted: Map<String, List<String>>, val extra: List<Extra>)

    // ---------- wczytywanie ----------

    private fun JSONObject.int(k: String): Int? = if (has(k) && !isNull(k)) optInt(k) else null
    private fun txt(o: JSONObject?): Txt? = o?.let { Txt(it.optString("pl"), it.optString("en")) }
    private fun md(s: String): Int = s.split('-').let { (it.getOrNull(0)?.toIntOrNull() ?: 1) * 100 + (it.getOrNull(1)?.toIntOrNull() ?: 1) }
    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

    /** Zły plik → wyjątek (zostaje poprzedni). */
    fun parse(text: String): Rules {
        val o = JSONObject(text)
        require(o.optInt("v") == 1) { "nieznana wersja pliku" }
        val cs = o.getJSONObject("countries")
        val m = LinkedHashMap<String, Country>()
        for (iso in cs.keys()) {
            val c = cs.getJSONObject(iso)
            val l = c.getJSONObject("limits")
            val v = c.optJSONObject("vignette")?.let { q ->
                val days = q.optJSONArray("valid")
                Vignette(
                    q.optString("scope") == "national", q.optString("shop"), q.optString("url"),
                    if (days == null) listOf(365) else (0 until days.length()).map { days.getInt(it) }, q.optString("refs"),
                )
            }
            val w = c.optJSONObject("winter")?.let { Season(md(it.optString("from")), md(it.optString("to")), it.int("express"), it.int("motorway")) }
            val rain = c.optJSONObject("rain")
            m[iso] = Country(
                iso, c.optString("sign", iso), Limits(l.int("urban"), l.int("rural"), l.int("express"), l.int("motorway"), l.int("rec"), l.int("living")), w,
                rain?.int("express"), rain?.int("motorway"), v, txt(c.optJSONObject("toll")), txt(c.optJSONObject("zone")),
                c.optBoolean("cams", true), c.optString("sticker").ifBlank { null },
            )
        }
        require(m.size >= 10) { "za mało krajów" }
        val lifted = HashMap<String, List<String>>()
        o.optJSONObject("zonesLifted")?.let { z -> for (k in z.keys()) lifted[k] = strings(z.optJSONArray(k)) }
        val ex = o.optJSONArray("zonesExtra")
        val extra = if (ex == null) emptyList() else (0 until ex.length()).map { ex.getJSONObject(it) }
            .map { Extra(it.optString("c"), it.optString("n"), it.getDouble("lat"), it.getDouble("lon"), it.optDouble("r", 2000.0)) }
        return Rules(o.optString("updated"), m, lifted, extra)
    }

    @Volatile private var rules: Rules? = null
    private var lastFetch = 0L
    private fun cache(ctx: Context) = File(ctx.filesDir, "abroad.json")

    /** Przepisy: nowsze z tych wbudowanych i ostatnio pobranych. */
    fun rules(ctx: Context): Rules {
        rules?.let { return it }
        synchronized(this) {
            rules?.let { return it }
            val own = try { parse(ctx.assets.open("abroad.json").bufferedReader().use { it.readText() }) } catch (_: Exception) { Rules("", emptyMap(), emptyMap(), emptyList()) }
            val got = try { cache(ctx).takeIf { it.exists() }?.readText()?.let { parse(it) } } catch (_: Exception) { null }
            return (if (got != null && got.updated >= own.updated) got else own).also { rules = it }
        }
    }

    fun country(ctx: Context, iso: String?): Country? = iso?.let { rules(ctx).countries[it] }

    /** Nowszy plik z GitHuba (najwyżej raz na dobę). Zwraca true, gdy przepisy się zmieniły. */
    suspend fun refresh(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastFetch < 24 * 3600_000L) return@withContext false
        val cur = rules(ctx)
        try {
            val c = URL(URL_JSON + "?t=" + now / 3_600_000).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 12000
            c.setRequestProperty("User-Agent", AlongRoute.userAgent)
            val text = try {
                if (c.responseCode !in 200..299) return@withContext false
                c.inputStream.bufferedReader().use { it.readText() }
            } finally { c.disconnect() }
            val n = parse(text)
            lastFetch = now
            if (n.updated <= cur.updated) return@withContext false
            cache(ctx).writeText(text)
            rules = n
            true
        } catch (_: Exception) {
            false
        }
    }

    // ---------- kraje na trasie ----------

    /** Odcinek trasy w jednym kraju (m od startu). */
    data class Leg(val iso: String, val fromM: Double, val toM: Double)

    private fun pointAt(s: Double, lats: DoubleArray, lons: DoubleArray, cum: DoubleArray): Pair<Double, Double> {
        var lo = 0; var hi = cum.size - 1
        while (hi - lo > 1) { val mid = (lo + hi) / 2; if (cum[mid] <= s) lo = mid else hi = mid }
        val len = cum[hi] - cum[lo]
        val t = if (len < 1e-6) 0.0 else ((s - cum[lo]) / len).coerceIn(0.0, 1.0)
        return lats[lo] + (lats[hi] - lats[lo]) * t to lons[lo] + (lons[hi] - lons[lo]) * t
    }

    /**
     * Kraje po kolei na trasie, granica z dokładnością ~100 m. Krótkie „wyskoki” (droga wzdłuż granicznej rzeki,
     * uproszczone granice) są pomijane. [at] – kraj dla punktu (Countries.at).
     */
    fun legs(lats: DoubleArray, lons: DoubleArray, cum: DoubleArray, at: (Double, Double) -> String?): List<Leg> {
        val n = cum.size
        if (n < 2) return emptyList()
        val total = cum[n - 1]
        val step = (total / 900).coerceIn(700.0, 2500.0)
        fun iso(s: Double) = pointAt(s, lats, lons, cum).let { at(it.first, it.second) }
        val out = ArrayList<Leg>()
        var prevS = 0.0
        var cur = iso(0.0)
        var from = 0.0
        var s = step
        while (true) {
            val x = minOf(s, total)
            val c = iso(x) ?: cur
            if (cur == null) cur = c
            else if (c != null && c != cur) {
                var a = prevS; var b = x
                while (b - a > 100) { val m = (a + b) / 2; if ((iso(m) ?: cur) == cur) a = m else b = m }
                out += Leg(cur, from, b)
                from = b
                cur = c
            }
            prevS = x
            if (x >= total) break
            s += step
        }
        if (cur != null) out += Leg(cur, from, total)
        // wyskok A–B–A krótszy niż 3 km to nie jest przejazd przez kraj
        var i = 1
        while (i < out.size - 1) {
            if (out[i].toM - out[i].fromM < 3000 && out[i - 1].iso == out[i + 1].iso) {
                out[i - 1] = Leg(out[i - 1].iso, out[i - 1].fromM, out[i + 1].toM)
                out.removeAt(i); out.removeAt(i)
                i = maxOf(1, i - 1)
            } else i++
        }
        return out
    }

    fun legs(ctx: Context, lats: DoubleArray, lons: DoubleArray, cum: DoubleArray): List<Leg> = legs(lats, lons, cum) { la, lo -> Countries.at(ctx, la, lo) }

    enum class Need { NONE, AVOIDED, MAYBE, YES }

    /** Czy na tym odcinku potrzebna jest winieta. [motorway] – odcinki autostrad na trasie (m od startu), null – nie wiadomo. */
    fun need(c: Country, leg: Leg, motorway: List<ClosedFloatingPointRange<Double>>?): Need {
        val v = c.vignette ?: return Need.NONE
        if (v.national) return Need.YES
        if (motorway == null) return Need.MAYBE
        val m = motorway.sumOf { (minOf(it.endInclusive, leg.toM) - maxOf(it.start, leg.fromM)).coerceAtLeast(0.0) }
        return if (m >= 300) Need.YES else Need.AVOIDED
    }

    // ---------- „mam winietę” ----------

    /** Okres ważności do wyboru: [days] dni albo 0 – roczna do 31 stycznia roku [year]. */
    data class Validity(val days: Int, val until: Long, val year: Int = 0)

    /** [ok] – wszystko w porządku, [missing] – trzeba kupić; w pozostałych przypadkach tylko informacja. */
    class VigText(val text: String, val ok: Boolean, val missing: Boolean)

    fun dayText(t: Long): String = java.text.SimpleDateFormat("d.MM.yyyy", java.util.Locale.ROOT).format(java.util.Date(t))

    fun vigText(c: Country, need: Need, until: Long?, now: Long = System.currentTimeMillis()): VigText {
        val v = c.vignette
        return when {
            v == null -> VigText("Bez winiety", ok = true, missing = false)
            until != null && until >= now -> VigText("Winieta ważna do ${dayText(until)}", ok = true, missing = false)
            need == Need.AVOIDED -> VigText("Trasa omija drogi z winietą", ok = false, missing = false)
            until != null -> VigText("Winieta skończyła się ${dayText(until)}", ok = false, missing = true)
            v.national -> VigText("Winieta potrzebna też na drogach krajowych", ok = false, missing = true)
            need == Need.YES -> VigText("Potrzebna winieta na Twojej trasie", ok = false, missing = true)
            else -> VigText("Winieta potrzebna na autostradach", ok = false, missing = true)
        }
    }

    fun validLabel(v: Validity): String = when (v.days) {
        0 -> "Roczna do ${dayText(v.until)}"
        1 -> "Dziś"
        365 -> "Rok"
        else -> "${v.days} dni"
    }

    private fun endOfDay(c: Calendar): Long {
        c.set(Calendar.HOUR_OF_DAY, 23); c.set(Calendar.MINUTE, 59); c.set(Calendar.SECOND, 59); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun validity(v: Vignette, now: Long = System.currentTimeMillis()): List<Validity> = v.valid.flatMap { d ->
        if (d > 0) listOf(Validity(d, endOfDay(Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, if (d == 1) 0 else d - 1) })))
        else {
            // roczna na rok kalendarzowy: w styczniu działa jeszcze zeszłoroczna, od grudnia już przyszłoroczna
            val c = Calendar.getInstance().apply { timeInMillis = now }
            val y = c.get(Calendar.YEAR)
            val years = when (c.get(Calendar.MONTH)) { Calendar.JANUARY -> listOf(y, y + 1); Calendar.DECEMBER -> listOf(y + 1, y + 2); else -> listOf(y + 1) }
            years.map { yy -> Validity(0, endOfDay(Calendar.getInstance().apply { timeInMillis = now; set(yy, Calendar.JANUARY, 31) }), yy) }
        }
    }
}
