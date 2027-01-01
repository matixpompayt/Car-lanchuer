package pl.mati.carlauncher.data

import android.content.Context
import android.location.Location
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Własne prowadzenie CAR OS: manewry z trasy OSRM, baner ze strzałką i odległością,
 * komunikaty głosowe po polsku (syntezator mowy Androida).
 */
object Guidance {

    /** Manewr na trasie. [alongM] = odległość od startu trasy do manewru. */
    data class Step(
        val type: String,
        val modifier: String?,
        val name: String,
        val ref: String,
        val exit: Int?,
        val destinations: String,
        val lat: Double,
        val lon: Double,
        val alongM: Double,
        /** Rondo: kąt zjazdu względem wjazdu (0 = prosto, +90 = w prawo, -90 = w lewo, 180 = zawracanie). */
        val angle: Double? = null,
        /** Pasy ruchu przed manewrem (od lewej), gdy są w OpenStreetMap. */
        val lanes: List<Lane>? = null,
        /** Ile dróg schodzi się na skrzyżowaniu manewru (z OSRM). */
        val arms: Int = 0,
        /** Skrzyżowania z pasami ruchu po drodze do następnego manewru (jedziesz przez nie prosto). */
        val junctions: List<Junction> = emptyList(),
    )

    /** Skrzyżowanie po drodze: [alongM] – metry trasy, [lanes] – pasy (podświetlone te, którymi jedziesz dalej). */
    data class Junction(val alongM: Double, val lanes: List<Lane>)

    /**
     * Pas ruchu: strzałki na jezdni ([ind] – jak w OSRM: straight, left, slight right, uturn, none…),
     * [valid] – tym pasem da się wykonać manewr, [active] – strzałka do podświetlenia.
     */
    data class Lane(val ind: List<String>, val valid: Boolean, val active: String?)

    /** Co pokazuje baner. [kind] wybiera strzałkę. */
    data class State(
        val stepIndex: Int,
        val kind: String,
        val action: String,
        val street: String,
        val distanceM: Double,
        val exit: Int?,
        val thenKind: String?,
        val arrived: Boolean = false,
        /** Rondo: kąt zjazdu (do rysowania strzałki). */
        val angle: Double? = null,
        val thenAngle: Double? = null,
        /** Pasy ruchu do pokazania pod banerem (null = brak / jeszcze za daleko). */
        val lanes: List<Lane>? = null,
        /** Miejsce manewru. */
        val lat: Double = 0.0,
        val lon: Double = 0.0,
        /** Większe skrzyżowanie (rondo, dużo dróg lub pasów, zjazd) – kamera oddala się bardziej. */
        val big: Boolean = false,
        /** Na postoju: [lanes] to pasy skrzyżowania tuż przed tobą (nie manewru), [aheadM] – odległość do niego. */
        val lanesAhead: Boolean = false,
        val aheadM: Double? = null,
    )

    val state = MutableStateFlow<State?>(null)

    private val spoken = HashSet<String>()
    private var lastRerouteSaid = 0L
    private var lastRouteId = 0L
    private var arrivedSaid = false

    // ---------- kroki z OSRM ----------

    /** [hideVias] – punkty pośrednie tylko kształtują trasę (bez „Dotarłeś…”/„Ruszaj” po drodze). */
    fun parseSteps(route: JSONObject, pts: List<org.osmdroid.util.GeoPoint>, cum: DoubleArray, hideVias: Boolean = false): List<Step> {
        val out = ArrayList<Step>()
        val legs = route.optJSONArray("legs") ?: return out
        var from = 0
        for (li in 0 until legs.length()) {
            val steps = legs.getJSONObject(li).optJSONArray("steps") ?: continue
            for (si in 0 until steps.length()) {
                val s = steps.getJSONObject(si)
                val m = s.optJSONObject("maneuver") ?: continue
                if (hideVias) {
                    val t = m.optString("type")
                    if (t == "arrive" && li < legs.length() - 1) continue
                    if (t == "depart" && li > 0) continue
                }
                val loc = m.optJSONArray("location") ?: continue
                val lon = loc.getDouble(0)
                val lat = loc.getDouble(1)
                // najbliższy punkt trasy (szukamy do przodu – trasa może wracać tą samą drogą)
                fun nearest(la: Double, lo: Double): Int {
                    var best = Double.MAX_VALUE
                    var idx = from
                    val end = minOf(pts.size, from + 4000)
                    for (k in from until end) {
                        val d = RouteRepository.dist(la, lo, pts[k].latitude, pts[k].longitude)
                        if (d < best) { best = d; idx = k }
                        if (best < 3 && d > 200) break
                    }
                    return idx
                }
                val idx = nearest(lat, lon)
                from = idx
                // skrzyżowania po drodze (za manewrem, przed następnym) – pasy do pokazania na postoju
                val junctions = ArrayList<Junction>()
                val inter = s.optJSONArray("intersections")
                if (inter != null) for (k in 1 until inter.length()) {
                    val o = inter.optJSONObject(k) ?: continue
                    val lanes = try { parseLaneArray(o.optJSONArray("lanes"), null) } catch (_: Exception) { null } ?: continue
                    val jl = o.optJSONArray("location") ?: continue
                    val ji = nearest(jl.getDouble(1), jl.getDouble(0))
                    junctions += Junction(cum[ji], lanes)
                }
                out += Step(
                    type = m.optString("type"),
                    modifier = m.optString("modifier").ifBlank { null },
                    name = s.optString("name"),
                    ref = s.optString("ref"),
                    exit = if (m.has("exit")) m.optInt("exit") else null,
                    destinations = s.optString("destinations"),
                    lat = lat, lon = lon,
                    alongM = cum[idx],
                    angle = if (m.optString("type") in setOf("roundabout", "rotary", "roundabout turn")) roundaboutAngle(s, m) else null,
                    lanes = try { parseLanes(s, m.optString("modifier").ifBlank { null }) } catch (_: Exception) { null },
                    arms = s.optJSONArray("intersections")?.optJSONObject(0)?.optJSONArray("bearings")?.length() ?: 0,
                    junctions = junctions,
                )
            }
        }
        return out
    }

    // ---------- pasy ruchu ----------

    /** Kąt strzałki pasa (0 = prosto, + w prawo); zawracanie w lewo (ruch prawostronny). */
    private fun laneAngle(ind: String): Double = when (ind) {
        "slight right" -> 45.0
        "right" -> 90.0
        "sharp right" -> 135.0
        "slight left" -> -45.0
        "left" -> -90.0
        "sharp left" -> -135.0
        "uturn" -> -180.0
        else -> 0.0
    }

    /** Pasy z pierwszego skrzyżowania kroku (= miejsce manewru). Tylko gdy coś mówią: nie wszystkie pasy pasują. */
    private fun parseLanes(step: JSONObject, mod: String?): List<Lane>? =
        parseLaneArray(step.optJSONArray("intersections")?.optJSONObject(0)?.optJSONArray("lanes"), mod)

    private fun parseLaneArray(arr: org.json.JSONArray?, mod: String?): List<Lane>? {
        if (arr == null || arr.length() < 2) return null
        val target = when (mod) { "uturn" -> -180.0; null -> 0.0; else -> modAngle(mod) ?: 0.0 }
        val out = ArrayList<Lane>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: return null
            val ia = o.optJSONArray("indications")
            val ind = buildList { if (ia != null) for (k in 0 until ia.length()) add(ia.optString(k)) }.filter { it.isNotBlank() }.ifEmpty { listOf("none") }
            val valid = o.optBoolean("valid", false)
            val active = if (!valid) null else {
                val marked = ind.filter { it != "none" }
                // pas bez strzałek – podświetl kierunek manewru
                if (marked.isEmpty()) (mod?.takeIf { it != "uturn" } ?: "straight")
                else marked.minByOrNull { kotlin.math.abs(laneAngle(it) - target) }
            }
            out += Lane(ind, valid, active)
        }
        val v = out.count { it.valid }
        return if (v in 1 until out.size) out else null
    }

    private val NUM_GEN = listOf("", "jednego", "dwóch", "trzech", "czterech", "pięciu", "sześciu")
    private val ORD_NOM = listOf("", "pierwszy", "drugi", "trzeci", "czwarty", "piąty", "szósty")

    /** „Zajmij prawy pas”, „Zajmij jeden z dwóch lewych pasów”, „Zajmij drugi pas od prawej”… */
    fun laneHint(lanes: List<Lane>?): String? {
        if (lanes == null) return null
        val n = lanes.size
        val v = lanes.indices.filter { lanes[it].valid }
        if (n < 2 || v.isEmpty() || v.size == n) return null
        if (v.last() - v.first() + 1 != v.size) return null
        val k = v.size
        val left = v.first() == 0
        val right = v.last() == n - 1
        return when {
            left && k == 1 -> "Zajmij lewy pas"
            right && k == 1 -> "Zajmij prawy pas"
            left && k < NUM_GEN.size -> "Zajmij jeden z ${NUM_GEN[k]} lewych pasów"
            right && k < NUM_GEN.size -> "Zajmij jeden z ${NUM_GEN[k]} prawych pasów"
            left -> "Zajmij lewe pasy"
            right -> "Zajmij prawe pasy"
            k == 1 && n == 3 -> "Zajmij środkowy pas"
            k == 1 -> {
                val fromLeft = v[0] + 1
                val fromRight = n - v[0]
                if (fromRight <= fromLeft && fromRight < ORD_NOM.size) "Zajmij ${ORD_NOM[fromRight]} pas od prawej"
                else if (fromLeft < ORD_NOM.size) "Zajmij ${ORD_NOM[fromLeft]} pas od lewej"
                else "Zajmij środkowy pas"
            }
            else -> "Zajmij środkowe pasy"
        }
    }

    // ---------- teksty po polsku ----------

    /** Kąt kierunku z „modifier” OSRM. */
    private fun modAngle(mod: String?): Double? = when (mod) {
        "straight" -> 0.0
        "slight right" -> 45.0
        "right" -> 90.0
        "sharp right" -> 135.0
        "uturn" -> 180.0
        "sharp left" -> -135.0
        "left" -> -90.0
        "slight left" -> -45.0
        else -> null
    }

    /**
     * Kąt zjazdu z ronda: kierunek drogi wyjazdowej (z „intersections” – n-te skrzyżowanie,
     * z którego da się zjechać) względem kierunku wjazdu. Gdy się nie da albo wynik przeczy
     * „modifier” z OSRM – kąt z „modifier”.
     */
    private fun roundaboutAngle(step: JSONObject, m: JSONObject): Double {
        val mod = modAngle(m.optString("modifier").ifBlank { null })
        val before = m.optDouble("bearing_before", Double.NaN)
        val ex = m.optInt("exit", 0)
        var rel: Double? = null
        val ints = step.optJSONArray("intersections")
        if (ints != null && ex >= 1 && !before.isNaN()) {
            var count = 0
            for (k in 1 until ints.length()) {
                val it = ints.getJSONObject(k)
                val entry = it.optJSONArray("entry") ?: continue
                var outs = 0
                for (e in 0 until entry.length()) if (entry.optBoolean(e)) outs++
                if (outs < 2) continue
                count++
                if (count == ex) {
                    val b = it.optJSONArray("bearings")
                    val o = it.optInt("out", -1)
                    if (b != null && o in 0 until b.length()) {
                        var d = b.getDouble(o) - before
                        while (d > 180) d -= 360
                        while (d <= -180) d += 360
                        rel = d
                    }
                    break
                }
            }
        }
        if (rel != null && mod != null) {
            var diff = kotlin.math.abs(rel - mod) % 360.0
            if (diff > 180) diff = 360 - diff
            if (diff > 70) rel = mod
        }
        return rel ?: mod ?: 0.0
    }

    private fun dirPl(mod: String?): String = when (mod) {
        "left" -> "w lewo"
        "right" -> "w prawo"
        "slight left" -> "lekko w lewo"
        "slight right" -> "lekko w prawo"
        "sharp left" -> "ostro w lewo"
        "sharp right" -> "ostro w prawo"
        "uturn" -> "zawróć"
        else -> "prosto"
    }

    private val ORD = listOf("", "pierwszym", "drugim", "trzecim", "czwartym", "piątym", "szóstym", "siódmym", "ósmym")

    /** Czy manewr wymaga komunikatu (jazda prosto / zmiana nazwy ulicy – nie). */
    /** Większe skrzyżowanie: rondo, 5+ dróg, 3+ pasy, 4 drogi z kilkoma pasami, rozwidlenie lub zjazd. */
    fun isBig(s: Step): Boolean {
        val lanes = s.lanes?.size ?: 0
        return s.type == "roundabout" || s.type == "rotary" || s.type == "fork" || s.type == "off ramp" ||
            s.arms >= 5 || lanes >= 3 || (s.arms >= 4 && lanes >= 2)
    }

    fun silent(s: Step): Boolean =
        (s.type == "use lane" && laneHint(s.lanes) == null) ||
        s.type == "depart" || s.type == "new name" || s.type == "notification" ||
            s.type == "exit roundabout" || s.type == "exit rotary" ||
            ((s.type == "continue" || s.type == "turn") && (s.modifier == null || s.modifier == "straight"))

    fun kind(s: Step): String = when (s.type) {
        "arrive" -> "arrive"
        "roundabout", "rotary" -> "roundabout"
        "merge" -> "merge"
        "fork" -> if (s.modifier?.contains("left") == true) "fork left" else "fork right"
        "on ramp", "off ramp" -> if (s.modifier?.contains("left") == true) "ramp left" else "ramp right"
        else -> when (s.modifier) {
            "uturn" -> "uturn"
            null, "straight" -> "straight"
            else -> s.modifier
        }
    }

    /** Krótka nazwa czynności (baner + głos). */
    fun action(s: Step): String {
        val d = dirPl(s.modifier)
        return when (s.type) {
            "arrive" -> when (s.modifier) {
                "left" -> "Cel po lewej"
                "right" -> "Cel po prawej"
                else -> "Jesteś na miejscu"
            }
            "roundabout", "rotary", "roundabout turn" ->
                if (s.exit != null && s.exit in 1..8) "Na rondzie zjedź ${ORD[s.exit]} zjazdem" else "Na rondzie jedź $d"
            "merge" -> "Włącz się do ruchu" + if (s.modifier?.contains("left") == true) " z lewej" else ""
            "fork" -> if (s.modifier?.contains("left") == true) "Trzymaj się lewej" else "Trzymaj się prawej"
            "on ramp" -> "Wjedź " + d.removePrefix("lekko ")
            "off ramp" -> "Zjedź " + d.removePrefix("lekko ")
            "end of road" -> "Na końcu drogi skręć $d"
            "use lane" -> laneHint(s.lanes) ?: "Jedź prosto"
            else -> if (s.modifier == "uturn") "Zawróć" else if (s.modifier == null || s.modifier == "straight") "Jedź prosto" else "Skręć $d"
        }
    }

    fun street(s: Step): String {
        val ref = s.ref.split(";").firstOrNull()?.trim().orEmpty()
        return when {
            (s.type == "on ramp" || s.type == "off ramp") && s.destinations.isNotBlank() -> s.destinations.split(",").first().trim()
            s.name.isNotBlank() && ref.isNotBlank() && !s.name.contains(ref) -> "$ref · ${s.name}"
            s.name.isNotBlank() -> s.name
            else -> ref
        }
    }

    private fun spokenStreet(s: Step): String {
        val st = street(s).substringBefore(" · ")
        if (st.isBlank() || s.type == "arrive") return ""
        if (Lang.en) return when (s.type) {
            "off ramp" -> " towards $st"
            "roundabout", "rotary" -> ", $st"
            else -> " onto $st"
        }
        return when (s.type) {
            "on ramp" -> " na $st"
            "off ramp" -> " w kierunku $st"
            "roundabout", "rotary" -> " w $st"
            else -> " w $st"
        }
    }

    /** „300 metrów”, „kilometr”, „półtora kilometra”, „2 kilometry”, „5 kilometrów”. */
    fun distancePl(m: Double): String {
        if (m < 950) {
            val r = if (m < 100) ((m / 10).roundToInt() * 10) else ((m / 50).roundToInt() * 50)
            return "${r.coerceAtLeast(10)} metrów"
        }
        val km = (m / 500).roundToInt() / 2.0
        return when {
            km == 1.0 -> "kilometr"
            km == 1.5 -> "półtora kilometra"
            km % 1.0 != 0.0 -> "${km.toString().replace('.', ',')} kilometra"
            km.toInt() in 2..4 -> "${km.toInt()} kilometry"
            else -> "${km.toInt()} kilometrów"
        }
    }

    private fun low(action: String) = Lang.tr(action).replaceFirstChar { it.lowercase() }
    private fun inDist(m: Double) = (if (Lang.en) "In " else "Za ") + Lang.tr(distancePl(m)) + " "

    fun distanceShort(m: Double): String =
        if (m < 1000) "${((m / 10).roundToInt() * 10).coerceAtLeast(0)} m"
        else String.format(Lang.locale, "%.1f km", m / 1000)

    // ---------- prowadzenie ----------

    /** Start nowej trasy (także po przeliczeniu). */
    fun begin(ctx: Context, r: RouteRepository.Route, rerouted: Boolean) {
        NavVoice.init(ctx)
        if (r.id != lastRouteId) {
            lastRouteId = r.id
            spoken.clear()
            arrivedSaid = false
        }
        if (rerouted) {
            val now = System.currentTimeMillis()
            if (now - lastRerouteSaid > 60_000) NavVoice.say("Wyznaczono nową trasę")
            lastRerouteSaid = now
        }
        else NavVoice.say(
            "Trasa do ${r.dest.name}. ${distancePl(r.distanceM)}, przyjazd około ${
                java.text.SimpleDateFormat("H:mm", Lang.locale).format(java.util.Date(System.currentTimeMillis() + (r.durationS * 1000).toLong()))
            }",
        )
    }

    fun end() {
        state.value = null
        spoken.clear()
        lastRouteId = 0L
    }

    /** Co sekundę: [along] = przejechane metry trasy. */
    fun update(r: RouteRepository.Route, along: Double, loc: Location) {
        val steps = r.steps
        if (steps.isEmpty()) {
            state.value = null
            return
        }
        val i = steps.indexOfFirst { it.alongM > along + 4 && it.type != "depart" }
        if (i < 0 || steps[i].type == "arrive" && steps[i].alongM - along < 25) {
            val park = r.finalDest != null
            state.value = State(steps.lastIndex, "arrive", if (park) "Jesteś na parkingu" else "Jesteś na miejscu", r.dest.name, 0.0, null, null, arrived = true)
            if (!arrivedSaid) {
                arrivedSaid = true
                NavVoice.say(if (park) "Jesteś na parkingu" else "Jesteś na miejscu")
            }
            return
        }
        // pomiń „ciche” manewry (prosto, zmiana nazwy) przy wyborze tego, co pokazać
        var shown = i
        while (shown < steps.lastIndex && silent(steps[shown])) shown++
        val s = steps[shown]
        val dist = (s.alongM - along).coerceAtLeast(0.0)
        val next = steps.getOrNull(shown + 1)?.takeIf { !silent(it) && it.alongM - s.alongM < 150 }
        val v = if (loc.hasSpeed()) loc.speed.toDouble().coerceAtLeast(8.0) else 13.0
        // pasy: na szybkiej drodze z daleka (zjazdy), w mieście tuż przed skrzyżowaniem
        val lanesOn = Prefs.navLanes.value && s.lanes != null
        // na postoju (np. światła) – pasy manewru widać z dalszej odległości
        val stopped = loc.hasSpeed() && loc.speed < 1.2f
        val laneShowM = if (v > 19.0) 1600.0 else if (stopped) 1000.0 else 550.0
        // na postoju przed skrzyżowaniem, przez które jedziesz prosto – jego pasy (którymi jechać dalej)
        val ahead = if (stopped && Prefs.navLanes.value && i > 0) {
            steps.subList(maxOf(0, i - 1), shown).asSequence().flatMap { it.junctions.asSequence() }
                .firstOrNull { it.alongM - along in 3.0..130.0 && it.alongM < s.alongM - 15 }
                ?.takeIf { dist > 150 || s.lanes == null }
        } else null
        state.value = State(
            shown, kind(s), action(s), street(s), dist, s.exit, next?.let { kind(it) }, angle = s.angle, thenAngle = next?.angle,
            lanes = ahead?.lanes ?: if (lanesOn && dist <= laneShowM) s.lanes else null,
            lat = s.lat, lon = s.lon, big = isBig(s),
            lanesAhead = ahead != null, aheadM = ahead?.let { it.alongM - along },
        )

        // głos
        val far = (v * 25).coerceIn(350.0, 1500.0)
        val near = (v * 8).coerceIn(90.0, 320.0)
        val now = (v * 3 + 15).coerceIn(25.0, 80.0)
        val then = next?.let { (if (Lang.en) ", then " else ", a potem ") + low(action(it)) } ?: ""
        // „Zajmij prawy pas” po zapowiedzi (nie przy samym manewrze – wtedy już za późno)
        val lane = if (lanesOn && s.type != "use lane") laneHint(s.lanes)?.let { ". " + Lang.tr(it) } ?: "" else ""
        val key = "${r.id}:$shown"
        when {
            dist <= now -> if (spoken.add("$key:now")) NavVoice.say(Lang.tr(action(s)) + spokenStreet(s) + then)
            dist <= near -> if (spoken.add("$key:near")) NavVoice.say(inDist(dist) + low(action(s)) + spokenStreet(s) + lane)
            dist <= far && dist > near + 150 && s.alongM - (steps.getOrNull(shown - 1)?.alongM ?: 0.0) > near + 200 ->
                if (spoken.add("$key:far")) NavVoice.say(inDist(dist) + low(action(s)) + spokenStreet(s) + lane)
        }
    }
}

/** Głos nawigacji: syntezator mowy Androida po polsku, muzyka przyciszana na czas komunikatu. */
object NavVoice : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var appCtx: Context? = null
    private var focus: AudioFocusRequest? = null
    private var pending: String? = null
    private var pendingForce = false

    /** Problem z głosem (np. brak polskiego) – do pokazania w ustawieniach. */
    val problem = MutableStateFlow<String?>(null)

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun init(ctx: Context) {
        if (tts != null) return
        appCtx = ctx.applicationContext
        tts = TextToSpeech(ctx.applicationContext, this)
    }

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            problem.value = "Syntezator mowy nie działa – zainstaluj „Usługi mowy Google” ze Sklepu Play"
            return
        }
        val r = t.setLanguage(Lang.locale)
        ready = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        problem.value = if (ready) null else if (Lang.en) "No English voice – Android settings → Text-to-speech → install English"
            else "Brak polskiego głosu – Ustawienia Androida → Zamiana tekstu na mowę → zainstaluj polski"
        t.setAudioAttributes(attrs)
        t.setSpeechRate(1.05f)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = release()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = release()
        })
        pending?.let { pending = null; say(it, pendingForce) }
    }

    /** Po zmianie języka aplikacji – głos w tym samym języku. */
    fun languageChanged() {
        if (tts != null) onInit(TextToSpeech.SUCCESS)
    }

    fun say(text: String, force: Boolean = false) {
        if (!force && !Prefs.navVoice.value) return
        val t = tts
        if (t == null || !ready) {
            pending = text
            pendingForce = force
            return
        }
        val am = appCtx?.getSystemService(AudioManager::class.java)
        if (am != null) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
            focus = req
            try { am.requestAudioFocus(req) } catch (_: Exception) {}
        }
        t.speak(Lang.tr(text), TextToSpeech.QUEUE_FLUSH, Bundle(), "nav${System.nanoTime()}")
    }

    private fun release() {
        val am = appCtx?.getSystemService(AudioManager::class.java) ?: return
        focus?.let { try { am.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
        focus = null
    }
}
