package pl.mati.carlauncher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import pl.mati.carlauncher.BuildConfig

/**
 * Lista zmian (assets/changelog.txt – dołączona do CAR OS, działa bez internetu)
 * i okno „Co nowego” pokazywane raz po aktualizacji.
 * Wersja z Google Play ma własną historię (src/play/assets/changelog.txt): bez bet, w dwóch językach,
 * a nowości liczy po numerze wersji (2.0.5), nie po numerze builda.
 */
object Changelog {

    data class Entry(
        val version: String, val date: String?, val title: String?, val points: List<String>,
        val titleEn: String? = null, val pointsEn: List<String> = emptyList(),
    ) {
        /** Tekst w języku aplikacji; historia z tłumaczeniem omija słownik. */
        val shownTitle: String? get() = if (Lang.en && titleEn != null) Lang.raw(titleEn) else title
        val shownPoints: List<String> get() = if (Lang.en && pointsEn.size == points.size) pointsEn.map { Lang.raw(it) ?: it } else points
    }

    val entries = MutableStateFlow<List<Entry>>(emptyList())

    /** Nowości do pokazania: karty i cała historia; [fresh] pierwszych wpisów doszło od ostatnio widzianej wersji. [browse] = otwarte z Ustawień. */
    data class News(val highlights: List<Highlights.Item>, val entries: List<Entry>, val fresh: Int = entries.size, val browse: Boolean = false)

    val whatsNew = MutableStateFlow<News?>(null)

    private var loaded = false

    fun init(ctx: Context) {
        if (loaded) return
        loaded = true
        val text = try { ctx.assets.open("changelog.txt").bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
        val list = parse(text).filter { it.version != "next" }
        entries.value = list
        val sp = Prefs.store ?: return
        val seen = sp.getInt("cl_seen_code", 0)
        if (seen == 0 && !Prefs.profile.value.setupDone) {
            // nowa instalacja – bez okna
            markSeen()
        } else if (BuildConfig.PLAY) {
            // 2.0 nie zapisywała numeru wersji, tylko numer builda
            val ver = sp.getString("cl_seen_ver", null) ?: "2.0"
            if (!newer(BuildConfig.VERSION_NAME, ver)) return
            val fresh = list.count { newer(it.version, ver) }
            val cards = Highlights.sinceVersion(ver)
            if (cards.isEmpty() && fresh == 0) markSeen() else whatsNew.value = News(cards, list, fresh)
        } else if (BuildConfig.VERSION_CODE > seen) {
            // aktualizacja (także z wersji sprzed listy zmian)
            val fresh = entriesSince(list, seen).size
            val news = News(Highlights.since(seen), list, fresh)
            if (news.highlights.isEmpty() && fresh == 0) markSeen() else whatsNew.value = news
        }
    }

    /** 2.0.10 > 2.0.5 > 2.0 */
    internal fun newer(a: String, b: String): Boolean {
        fun n(v: String) = v.substringBefore('–').split('.').map { it.toIntOrNull() ?: 0 }
        val x = n(a); val y = n(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** Ustawienia → Aktualizacje → Co nowego: karty i cała historia. */
    fun showAll() { whatsNew.value = News(Highlights.ALL, entries.value, fresh = 0, browse = true) }

    /** Wpisy nowsze niż wersja o kodzie [seen]; numer bety i versionCode rosną razem, więc różnica jest stała. */
    private fun entriesSince(list: List<Entry>, seen: Int): List<Entry> {
        fun beta(v: String) = Regex("""-beta\.(\d+)$""").find(v)?.groupValues?.get(1)?.toIntOrNull()
        val mine = beta(BuildConfig.VERSION_NAME)
        val out = if (mine != null && seen > 0) list.filter { e -> beta(e.version)?.let { it > mine - (BuildConfig.VERSION_CODE - seen) } == true }
        else emptyList()
        return out.ifEmpty { list.take(1) }
    }

    fun markSeen() {
        whatsNew.value = null
        Prefs.store?.edit()?.putInt("cl_seen_code", BuildConfig.VERSION_CODE)?.putString("cl_seen_ver", BuildConfig.VERSION_NAME)?.apply()
    }

    /** „## 1.57 · 2026-11-01”, potem tytuł i punkty „- …”, każda linia może mieć tłumaczenie: „polski ¦ angielski”. Linie z # (komentarze) pomijane. */
    fun parse(text: String): List<Entry> {
        val out = ArrayList<Entry>()
        var ver: String? = null
        var date: String? = null
        var title: String? = null
        var titleEn: String? = null
        val points = ArrayList<String>()
        val pointsEn = ArrayList<String>()
        fun flush() {
            val v = ver ?: return
            out += Entry(v, date, title, points.toList(), titleEn, pointsEn.toList())
        }
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.startsWith("## ")) {
                flush()
                val h = line.removePrefix("## ").split("·").map { it.trim() }
                ver = h[0]
                date = h.getOrNull(1)?.ifBlank { null }
                title = null
                titleEn = null
                points.clear()
                pointsEn.clear()
                continue
            }
            if (line.isBlank() || line.startsWith("#") || ver == null) continue
            val pl = line.substringBefore(" ¦ ")
            val en = line.substringAfter(" ¦ ", "").ifBlank { null }
            val point = pl.startsWith("- ") || pl.startsWith("• ")
            if (!point && title == null) {
                title = pl
                titleEn = en
            } else {
                points += if (point) pl.drop(2).trim() else pl
                if (en != null) pointsEn += en
            }
        }
        flush()
        return out
    }

    /** Opis wydania z GitHub (tytuł + punkty) bez stopek commitów. */
    fun fromBody(version: String, body: String): Entry? {
        val lines = body.lines().map { it.trim() }.filter {
            it.isNotBlank() && !it.startsWith("Co-Authored-By") && !it.startsWith("Claude-Session") &&
                !it.startsWith("🤖") && !it.startsWith("https://claude.ai")
        }
        if (lines.isEmpty()) return null
        return parse("## $version\n" + lines.joinToString("\n")).firstOrNull()
    }
}
