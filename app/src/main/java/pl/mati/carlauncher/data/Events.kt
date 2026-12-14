package pl.mati.carlauncher.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Eventy CAR OS / CAR OS Connect: definicje z pliku events.json (wbudowany w aplikację + zdalny z GitHuba,
 * pobierany raz dziennie – nowy event bez aktualizacji), reguły dat (stałe, Wielkanoc, zmiana czasu, wakacje,
 * daty osobiste) i wyzwalacze (pierwszy śnieg, okrągły przebieg, sezon oponiarski, pierwsza jazda w roku).
 * Część zależna od aplikacji (ustawienia, pogoda, przebieg) – w [Host].
 */
object Events {

    /** To, co każda aplikacja musi dać silnikowi. */
    interface Host {
        fun asset(): String?
        fun cacheRead(): String?
        fun cacheWrite(s: String)
        fun getString(k: String): String?
        fun putString(k: String, v: String?)
        fun weatherCode(): Int?
        fun outsideTemp(): Int?
        fun speedKmh(): Int
        fun odometerKm(): Int?
        fun firstInstall(): Long
        fun userName(): String
    }

    data class Fall(val items: List<String>, val mode: String, val density: Float, val tap: Boolean, val night: Boolean)

    data class Def(
        val id: String,
        val name: String,
        val emoji: String,
        val date: String,
        val days: Int,
        val before: Int,
        val fall: Fall?,
        val ground: List<String>,
        val runner: String?,
        val accent: Long?,
        val lights: List<Long>,
        val badge: String?,
        val banner: String?,
        val burst: List<String>,
        val special: String?,
        val texts: List<String>,
        val quiet: Boolean,
        val desc: String?,
    ) {
        val isTrigger get() = date.startsWith("trigger:")
        /** Eventy z własnymi efektami gdzie indziej (zima, Nowy Rok) – tylko na liście. */
        val external get() = special == "winter" || special == "newyear"
    }

    /** Wszystkie eventy (z pliku). */
    val all = MutableStateFlow<List<Def>>(emptyList())
    /** Trwające teraz (włączone). */
    val active = MutableStateFlow<List<Def>>(emptyList())
    /** Event, którego efekty widać (podgląd albo najważniejszy trwający). */
    val primary = MutableStateFlow<Def?>(null)
    /** Banery do pokazania (raz dziennie na event). */
    val banners = MutableStateFlow<List<Def>>(emptyList())
    /** Wybuch (konfetti itp.) do odpalenia. */
    val burstNow = MutableStateFlow<Pair<List<String>, Long>?>(null)
    val source = MutableStateFlow("wbudowany")
    val enabledAll = MutableStateFlow(true)
    /** Kolor akcentu eventu na całym interfejsie (można wyłączyć). */
    val accentOn = MutableStateFlow(true)
    val off = MutableStateFlow<Set<String>>(emptySet())

    private var preview: Pair<String, Long>? = null
    private lateinit var host: Host
    private var started = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    const val URL_REMOTE = "https://raw.githubusercontent.com/matixpompayt/Car-lanchuer/beta/app/src/main/assets/events.json"

    fun start(h: Host) {
        if (started) return
        started = true
        host = h
        enabledAll.value = h.getString("ev_on") != "0"
        accentOn.value = h.getString("ev_accent") != "0"
        off.value = h.getString("ev_off")?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
        load(h.cacheRead()?.takeIf { parse(it) != null } ?: h.asset(), if (h.cacheRead() != null) "zdalny (zapisany)" else "wbudowany")
        scope.launch {
            delay(8_000)
            while (true) {
                if (System.currentTimeMillis() - (h.getString("ev_fetch")?.toLongOrNull() ?: 0L) > 20 * 3_600_000L) refresh()
                delay(3_600_000L)
            }
        }
        scope.launch {
            while (true) {
                try { triggers(); tick() } catch (_: Exception) {}
                delay(20_000)
            }
        }
    }

    // ------------------------------------------------------------------ plik

    private fun load(json: String?, src: String) {
        val list = json?.let { parse(it) } ?: return
        all.value = list
        source.value = src
        tick()
    }

    /** Pobierz plik eventów z GitHuba (ręcznie z ustawień albo raz dziennie). */
    fun refresh(onDone: (Boolean) -> Unit = {}) {
        scope.launch {
            val ok = try {
                val c = URL(URL_REMOTE).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 15_000
                try {
                    if (c.responseCode != 200) false else {
                        val s = c.inputStream.bufferedReader().use { it.readText() }
                        if (parse(s) == null) false else {
                            host.cacheWrite(s)
                            host.putString("ev_fetch", System.currentTimeMillis().toString())
                            load(s, "zdalny (GitHub)")
                            true
                        }
                    }
                } finally {
                    c.disconnect()
                }
            } catch (_: Exception) {
                false
            }
            onDone(ok)
        }
    }

    private fun parse(s: String): List<Def>? = try {
        val arr = JSONObject(s).getJSONArray("events")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            if (o.optBoolean("disabled")) return@mapNotNull null
            fun strs(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
            fun color(v: String?) = v?.removePrefix("#")?.toLongOrNull(16)?.let { if (v.length <= 7) it or 0xFF000000L else it }
            val f = o.optJSONObject("fall")?.let { fo ->
                val items = fo.optJSONArray("items")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
                if (items.isEmpty()) null else Fall(items, fo.optString("mode", "fall"), fo.optDouble("density", 0.5).toFloat(), fo.optBoolean("tap"), fo.optBoolean("night"))
            }
            Def(
                id = o.getString("id"),
                name = o.optString("name", o.getString("id")),
                emoji = o.optString("emoji", "✨"),
                date = o.optString("date"),
                days = o.optInt("days", 1).coerceAtLeast(1),
                before = o.optInt("before", 0),
                fall = f,
                ground = strs("ground"),
                runner = o.optString("runner").takeIf { it.isNotBlank() },
                accent = color(o.optString("accent").takeIf { it.isNotBlank() }),
                lights = strs("lights").mapNotNull { color(it) },
                badge = o.optString("badge").takeIf { it.isNotBlank() },
                banner = o.optString("banner").takeIf { it.isNotBlank() },
                burst = strs("burst"),
                special = o.optString("special").takeIf { it.isNotBlank() },
                texts = strs("texts"),
                quiet = o.optBoolean("quiet"),
                desc = o.optString("desc").takeIf { it.isNotBlank() },
            )
        }
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------------ daty

    /** Wielkanoc (algorytm Meeusa/Jonesa/Butchera). */
    fun easter(y: Int): LocalDate {
        val a = y % 19; val b = y / 100; val c = y % 100; val d = b / 4; val e = b % 4
        val f = (b + 8) / 25; val g = (b - f + 1) / 3; val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4; val k = c % 4; val l = (32 + 2 * e + 2 * i - h - k) % 7; val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31; val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(y, month, day)
    }

    /** "YYYY-MM-DD" albo "MM-DD" → (rok lub null, data w roku [y]). */
    private fun personal(key: String, y: Int): Pair<Int?, LocalDate>? {
        val s = host.getString(key)?.takeIf { it.isNotBlank() } ?: return null
        val p = s.split('-').mapNotNull { it.toIntOrNull() }
        return try {
            when (p.size) {
                3 -> p[0] to safeDate(y, p[1], p[2])
                2 -> null to safeDate(y, p[0], p[1])
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun safeDate(y: Int, m: Int, d: Int): LocalDate = if (m == 2 && d == 29 && !java.time.Year.isLeap(y.toLong())) LocalDate.of(y, 2, 28) else LocalDate.of(y, m, d)

    /** Początek eventu w roku [y] (null = nie da się policzyć, np. brak daty urodzin). */
    fun startIn(d: Def, y: Int): LocalDate? = try {
        val r = d.date
        when {
            Regex("""\d{2}-\d{2}""").matches(r) -> safeDate(y, r.substring(0, 2).toInt(), r.substring(3).toInt())
            r.startsWith("easter") -> easter(y).plusDays(r.removePrefix("easter").ifBlank { "0" }.replace("+", "").toLong())
            r == "dst-spring" -> LocalDate.of(y, 3, 31).with(TemporalAdjusters.lastInMonth(DayOfWeek.SUNDAY)).minusDays(1)
            r == "dst-autumn" -> LocalDate.of(y, 10, 31).with(TemporalAdjusters.lastInMonth(DayOfWeek.SUNDAY)).minusDays(1)
            // koniec roku szkolnego: ostatni piątek czerwca → wakacje od soboty
            r == "summer-start" -> LocalDate.of(y, 6, 30).with(TemporalAdjusters.lastInMonth(DayOfWeek.FRIDAY)).plusDays(1)
            r == "birthday" -> personal("ev_birthday", y)?.second
            r == "nameday" -> personal("ev_nameday", y)?.second
            r == "car-birthday" -> personal("ev_car_birth", y)?.second
            r == "car-bought" -> personal("ev_car_bought", y)?.second
            r == "caros-anniv" -> host.firstInstall().takeIf { it > 0 }?.let {
                val d0 = java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                safeDate(y, d0.monthValue, d0.dayOfMonth)
            }
            r.startsWith("trigger:") -> host.getString("ev_trig_${d.id}")?.let { LocalDate.parse(it) }?.takeIf { it.year == y }
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    /** Ile lat (urodziny auta, rocznice) – dla {age}. */
    private fun age(d: Def, today: LocalDate): Int? {
        val key = when (d.date) {
            "birthday" -> "ev_birthday"; "car-birthday" -> "ev_car_birth"; "car-bought" -> "ev_car_bought"
            "caros-anniv" -> return host.firstInstall().takeIf { it > 0 }?.let {
                today.year - java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate().year
            }
            else -> return null
        }
        return personal(key, today.year)?.first?.let { today.year - it }
    }

    /** Czy trwa dziś (z uwzględnieniem eventów przechodzących przez Nowy Rok). */
    fun isOn(d: Def, today: LocalDate = LocalDate.now()): Boolean {
        for (y in listOf(today.year, today.year - 1)) {
            val s = startIn(d, y) ?: continue
            if (!today.isBefore(s) && today.isBefore(s.plusDays(d.days.toLong()))) {
                // rocznice: dopiero od pierwszej (nie w dniu zakupu / instalacji)
                if (d.date == "caros-anniv" || d.date == "car-bought" || d.date == "car-birthday") {
                    val a = age(d, today) ?: return d.date == "car-birthday"
                    if (a < 1) return false
                }
                return true
            }
        }
        return false
    }

    /** Najbliższy początek (dziś lub później). */
    fun next(d: Def, today: LocalDate = LocalDate.now()): LocalDate? {
        if (d.isTrigger) return null
        for (y in today.year..today.year + 1) {
            val s = startIn(d, y) ?: continue
            if (!s.isBefore(today)) return s
        }
        return null
    }

    fun daysTo(d: Def, today: LocalDate = LocalDate.now()): Long? = next(d, today)?.let { ChronoUnit.DAYS.between(today, it) }

    fun enabled(id: String) = enabledAll.value && id !in off.value

    fun setEnabledAll(v: Boolean) {
        enabledAll.value = v
        host.putString("ev_on", if (v) "1" else "0")
        tick()
    }

    fun setAccentOn(v: Boolean) {
        accentOn.value = v
        host.putString("ev_accent", if (v) "1" else "0")
    }

    fun setEnabled(id: String, v: Boolean) {
        off.value = if (v) off.value - id else off.value + id
        host.putString("ev_off", off.value.joinToString(","))
        tick()
    }

    /** Tekst banera z podstawionymi {year} {age} {km} {name}. */
    fun bannerText(d: Def, today: LocalDate = LocalDate.now()): String {
        val name = host.userName().trim()
        return (d.banner ?: d.name)
            .replace("{year}", today.year.toString())
            .replace("{age}", age(d, today)?.toString() ?: "kolejne")
            .replace("{km}", host.getString("ev_km_val") ?: "")
            .replace("{name}", if (name.isNotBlank()) ", $name" else "")
    }

    /** Podgląd z ustawień: efekty + baner na 30 s. */
    fun preview(id: String) {
        val d = all.value.firstOrNull { it.id == id } ?: return
        preview = id to System.currentTimeMillis() + 30_000L
        banners.value = banners.value.filter { it.id != id } + d
        if (d.burst.isNotEmpty() && !d.quiet) burstNow.value = d.burst to System.currentTimeMillis()
        tick()
    }

    /** Wybuch na żądanie (kafel, licznik). */
    fun burst(items: List<String>) { burstNow.value = items to System.currentTimeMillis() }

    fun bannerShown(d: Def) {
        banners.value = banners.value.filter { it.id != d.id }
    }

    /** Daty osobiste (ev_birthday, ev_nameday, ev_car_birth, ev_car_bought): "YYYY-MM-DD" albo "MM-DD". */
    fun personalGet(key: String): String? = if (::host.isInitialized) host.getString(key) else null

    fun personalSet(key: String, v: String?) {
        host.putString(key, v)
        tick()
    }

    /** "DD.MM" / "DD.MM.RRRR" → zapis (null = zły format, "" = pusto). */
    fun parseInput(s: String): String? {
        val t = s.trim()
        if (t.isEmpty()) return ""
        val p = t.split('.', '-', '/').map { it.trim() }.filter { it.isNotEmpty() }.map { it.toIntOrNull() ?: return null }
        return try {
            when (p.size) {
                2 -> { LocalDate.of(2024, p[1], p[0]); String.format(java.util.Locale.US, "%02d-%02d", p[1], p[0]) }
                3 -> { val y = if (p[2] < 100) 1900 + p[2] + (if (p[2] < 50) 100 else 0) else p[2]; LocalDate.of(y, p[1], p[0]).toString() }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Zapis → "DD.MM" / "DD.MM.RRRR" do pola tekstowego. */
    fun showInput(v: String?): String {
        val p = v?.split('-') ?: return ""
        return when (p.size) {
            3 -> "${p[2]}.${p[1]}.${p[0]}"
            2 -> "${p[1]}.${p[0]}"
            else -> ""
        }
    }

    /** Licznik (tłusty czwartek). */
    fun counter(d: Def): Int = host.getString("ev_cnt_${d.id}_${LocalDate.now().year}")?.toIntOrNull() ?: 0

    fun count(d: Def) {
        host.putString("ev_cnt_${d.id}_${LocalDate.now().year}", (counter(d) + 1).toString())
        burst(listOf(d.emoji))
        tick()
    }

    /** Co 20 s: trwające eventy, główny event, banery (raz dziennie). */
    @Synchronized
    fun tick() {
        if (!::host.isInitialized) return
        val today = LocalDate.now()
        val list = all.value
        val on = if (enabledAll.value) list.filter { it.id !in off.value && isOn(it, today) } else emptyList()
        active.value = on
        val pv = preview?.takeIf { it.second > System.currentTimeMillis() }?.first
        if (pv == null) preview = null
        // główny: podgląd, potem wyzwalacze i osobiste (najrzadsze), potem kalendarz; zima/Nowy Rok mają swoje efekty
        primary.value = list.firstOrNull { it.id == pv }
            ?: on.filter { !it.external && (it.fall != null || it.accent != null || it.ground.isNotEmpty() || it.special != null) }
                .maxByOrNull { if (it.isTrigger || it.date in PERSONAL) 2 else 1 }
        // banery: raz dziennie na event
        val stamp = today.toString()
        val fresh = on.filter { !it.external && it.banner != null && host.getString("ev_ban_${it.id}") != stamp }
        if (fresh.isNotEmpty()) {
            fresh.forEach { host.putString("ev_ban_${it.id}", stamp) }
            banners.value = banners.value + fresh.filter { f -> banners.value.none { it.id == f.id } }
            fresh.firstOrNull { it.burst.isNotEmpty() && !it.quiet }?.let { burstNow.value = it.burst to System.currentTimeMillis() }
        }
    }

    private val PERSONAL = setOf("birthday", "nameday", "car-birthday", "car-bought", "caros-anniv")

    // ------------------------------------------------------------------ wyzwalacze

    private fun fire(id: String, today: LocalDate) {
        host.putString("ev_trig_$id", today.toString())
    }

    private fun triggers() {
        val today = LocalDate.now()
        val m = today.monthValue
        // pierwszy śnieg w sezonie (październik–kwiecień); sezon = rok jesieni
        val season = if (m >= 7) today.year else today.year - 1
        val code = host.weatherCode()
        if ((m >= 10 || m <= 4) && code != null && code in SNOW && host.getString("ev_snow_season") != season.toString()) {
            host.putString("ev_snow_season", season.toString())
            fire("pierwszy-snieg", today)
        }
        // średnia temperatura z dnia (do sezonu oponiarskiego)
        host.outsideTemp()?.let { t ->
            val key = "ev_temp_${today}"
            val prev = host.getString(key)?.split('/')
            val sum = (prev?.getOrNull(0)?.toDoubleOrNull() ?: 0.0) + t
            val n = (prev?.getOrNull(1)?.toIntOrNull() ?: 0) + 1
            if (n <= 300) host.putString(key, "$sum/$n")
        }
        fun mean(day: LocalDate): Double? = host.getString("ev_temp_$day")?.split('/')?.let { p ->
            val s = p.getOrNull(0)?.toDoubleOrNull(); val n = p.getOrNull(1)?.toIntOrNull()
            if (s != null && n != null && n >= 3) s / n else null
        }
        val last = (1..4).map { mean(today.minusDays(it.toLong())) }
        if (last.all { it != null }) {
            if (m in 9..12 && last.all { it!! < 7.0 } && host.getString("ev_tires_a") != today.year.toString()) {
                host.putString("ev_tires_a", today.year.toString()); fire("opony-jesien", today)
            }
            if (m in 3..5 && last.all { it!! > 7.0 } && host.getString("ev_tires_s") != today.year.toString()) {
                host.putString("ev_tires_s", today.year.toString()); fire("opony-wiosna", today)
            }
        }
        // stare średnie (ponad 10 dni) wyrzucamy
        host.putString("ev_temp_${today.minusDays(11)}", null)
        // pierwsza jazda w nowym roku (styczeń)
        if (m == 1 && host.speedKmh() >= 10 && host.getString("ev_drive_year") != today.year.toString()) {
            host.putString("ev_drive_year", today.year.toString())
            fire("pierwsza-jazda", today)
        }
        // okrągły przebieg: co 10 000 km
        host.odometerKm()?.takeIf { it > 1000 }?.let { km ->
            val step = 10_000
            val reached = km / step * step
            val done = host.getString("ev_km_done")?.toIntOrNull()
            if (done == null) host.putString("ev_km_done", reached.toString())
            else if (reached > done) {
                host.putString("ev_km_done", reached.toString())
                host.putString("ev_km_val", String.format(java.util.Locale("pl"), "%,d", reached).replace(',', ' ').replace(' ', ' '))
                fire("przebieg", today)
            }
        }
    }

    private val SNOW = setOf(71, 73, 75, 77, 85, 86)
}
