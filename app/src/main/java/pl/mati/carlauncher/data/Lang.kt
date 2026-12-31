package pl.mati.carlauncher.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.Locale

/**
 * Język aplikacji. Teksty w kodzie są po polsku; po angielsku każdy napis przechodzi przez [tr],
 * które szuka go w słowniku assets/en.json (klucz = polski tekst, {0}, {1}… = wstawiane wartości).
 * Czego nie ma w słowniku, zostaje po polsku.
 */
object Lang {
    var en by mutableStateOf(false)
        private set

    val locale: Locale get() = if (en) Locale.UK else Locale("pl", "PL")

    /** [numbers] – za krótki tekst („{0} z {1}”), pasuje tylko między liczbami; [flat] – wzór bez „ · ”. */
    private class Template(val probe: String, val re: Regex, val out: String, val numbers: Boolean, val flat: Boolean)

    private var exact: Map<String, String> = emptyMap()
    private var upper: Map<String, String> = emptyMap()
    private var templates: List<Template> = emptyList()
    /** Zwroty z co najmniej 2 słów wg pierwszego słowa – do napisów sklejanych z kawałków. */
    private var phrases: Map<String, List<String>> = emptyMap()
    private val cache = object : LinkedHashMap<String, String>(512, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 1500
    }

    /** Znacznik „nie tłumacz” (tytuł utworu, nazwa kontaktu, ulica…). */
    private const val RAW = '\u2060'
    fun raw(s: String?): String? = if (s.isNullOrEmpty()) s else RAW + s

    fun init(ctx: Context) {
        val on = Prefs.store?.getString("lang", "pl") == "en"
        if (on) loadFrom(ctx)
        en = on && exact.isNotEmpty()
    }

    fun set(ctx: Context, code: String) {
        if (code == "en") loadFrom(ctx)
        en = code == "en" && exact.isNotEmpty()
        Prefs.store?.edit()?.putString("lang", if (en) "en" else "pl")?.apply()
        NavVoice.languageChanged()
    }

    private fun loadFrom(ctx: Context) {
        if (exact.isNotEmpty()) return
        try { load(ctx.assets.open("en.json").bufferedReader().use { it.readText() }) } catch (_: Exception) {}
    }

    private val HOLE = Regex("""\{(\d+)\}""")
    private const val EDGE = " ·–:,."

    internal fun off() { en = false }

    private fun load(json: String) {
        val o = JSONObject(json)
        load(o.keys().asSequence().associateWith { o.getString(it) })
    }

    internal fun load(o: Map<String, String>, on: Boolean = false) {
        val ex = HashMap<String, String>(4096)
        val tp = ArrayList<Template>()
        fun add(pl: String, eng: String) {
            if (HOLE.containsMatchIn(pl)) {
                val lits = pl.split(HOLE)
                val probe = lits.maxByOrNull { it.length } ?: return
                val few = probe.count { it.isLetter() } < 2
                if (few && probe.none { it.isLetter() }) return
                val order = HOLE.findAll(pl).map { it.groupValues[1].toInt() }.toList()
                val re = Regex("^" + lits.joinToString("(.+?)") { Regex.escape(it) } + "$", RegexOption.DOT_MATCHES_ALL)
                // {n} → numer grupy w wyrażeniu
                val out = HOLE.replace(eng) { m -> "{" + (order.indexOf(m.groupValues[1].toInt()) + 1) + "}" }
                tp += Template(probe, re, out, few, " · " !in pl && "\n" !in pl)
            } else ex.putIfAbsent(pl, eng)
        }
        val keys = o.keys
        keys.forEach { add(it, o.getValue(it)) }
        // „· do pełna”, „Teraz:”… – ten sam tekst bez znaków łączących na brzegach
        keys.forEach { k ->
            val a = k.trim { it in EDGE }
            if (a.length > 2 && a != k) add(a, o.getValue(k).trim { it in EDGE })
        }
        exact = ex
        upper = ex.entries.associate { it.key.uppercase(Locale("pl")) to it.value.uppercase(Locale.UK) }
        templates = tp.sortedByDescending { it.re.pattern.length }
        phrases = ex.keys.filter { ' ' in it }.groupBy { it.substringBefore(' ') }.mapValues { (_, v) -> v.sortedByDescending { it.length } }
        synchronized(cache) { cache.clear() }
        if (on) en = true
    }

    fun tr(s: String): String {
        if (s.isNotEmpty() && s[0] == RAW) return s.substring(1)
        if (!en || s.none { it.isLetter() }) return s
        synchronized(cache) { cache[s]?.let { return it } }
        val core = s.trim()
        val out = if (core.isEmpty()) s else {
            val i = s.indexOf(core)
            s.substring(0, i) + (known(core, 0) ?: split(core, 0) ?: glue(core)) + s.substring(i + core.length)
        }
        synchronized(cache) { cache[s] = out }
        return out
    }

    private fun known(s: String, depth: Int): String? {
        exact[s]?.let { return it }
        upper[s]?.let { return it }
        // ta sama nazwa małą literą („zmiana popołudniowa”)
        if (s[0].isLowerCase()) exact[s.replaceFirstChar { it.uppercase() }]?.let { return it.replaceFirstChar { c -> c.lowercase() } }
        for (t in templates) {
            if (!s.contains(t.probe)) continue
            // napis z kilku części tłumaczymy po kawałku, nie jednym wzorem
            if (t.flat && (" · " in s || "\n" in s)) continue
            val m = t.re.find(s) ?: continue
            if (t.numbers && m.groupValues.drop(1).any { !it.trimStart().first().isDigit() }) continue
            return HOLE.replace(t.out) { h ->
                val g = m.groupValues.getOrElse(h.groupValues[1].toInt()) { "" }
                if (depth < 3) piece(g, depth + 1) else g
            }
        }
        return null
    }

    private fun piece(s: String, depth: Int): String {
        if (s.isNotEmpty() && s[0] == RAW) return s.substring(1)
        val c = s.trim()
        if (c.none { it.isLetter() }) return s
        return s.replace(c, known(c, depth) ?: split(c, depth) ?: glue(c))
    }

    /** Napis z kilku części: „pas wykryty · odstęp OK”, „Teraz: brak danych”. */
    private fun split(s: String, depth: Int): String? {
        if (depth > 4) return null
        for (sep in arrayOf("\n", " · ", " – ", " (", ": ", ". ", ", ")) {
            if (!s.contains(sep)) continue
            val parts = s.split(sep)
            val done = parts.map { piece(it, depth + 1) }
            if (done != parts) return done.joinToString(sep)
        }
        return null
    }

    /** Ostatnia próba: znane zwroty (2+ słowa) w środku sklejonego napisu, najdłuższe najpierw. */
    private fun glue(s: String): String {
        val b = StringBuilder()
        var i = 0
        var start = true
        while (i < s.length) {
            if (start) {
                var e = i
                while (e < s.length && s[e] != ' ' && s[e] != '\n') e++
                val hit = phrases[s.substring(i, e)]?.firstOrNull { s.startsWith(it, i) && (i + it.length == s.length || !s[i + it.length].isLetterOrDigit()) }
                if (hit != null) {
                    b.append(exact[hit])
                    i += hit.length
                    start = false
                    continue
                }
            }
            start = !s[i].isLetterOrDigit()
            b.append(s[i++])
        }
        return b.toString()
    }
}
