package pl.mati.carlauncher.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * Wrzucony bieg – liczony z obrotów (OBD) i prędkości, jak wskazanie biegu w nowych autach.
 * Skrzynia nie podaje biegu, więc CAR OS uczy się przełożeń w czasie jazdy: przy równej jeździe
 * (sprzęgło puszczone) stosunek km/h na 1000 obr/min układa się w kilka wyraźnych wartości – to biegi.
 * Do tego podpowiedź zmiany biegu (↑ / ↓) jak w VW.
 */
object Gear {
    /**
     * [gear] „1”…„7”, „N” (luz / postój), „R” (wsteczny), „–” (sprzęgło / brak danych);
     * [hint] +1 = zmień na wyższy, −1 = na niższy, 0 = nic; [target] – zalecany bieg.
     */
    data class State(val gear: String = "–", val hint: Int = 0, val target: Int? = null, val learning: Boolean = true)

    val state = MutableStateFlow(State())
    /** Nauczone biegi: km/h na 1000 obr/min (rosnąco) – do ustawień. */
    val learned = MutableStateFlow<List<Double>>(emptyList())

    // histogram ln(km/h na 1000 obr) w krokach 2 % – od 3 do 80 km/h/1000
    private const val LMIN = 1.0986 // ln 3
    private const val STEP = 0.02
    private const val BINS = 165
    private val hist = FloatArray(BINS)
    private var samples = 0
    private var total = 0f

    /** Typowa skrzynia 6-biegowa diesla (km/h na 1000 obr) – tylko do numeracji nauczonych biegów. */
    private val DEFAULT = doubleArrayOf(7.6, 13.8, 21.8, 30.5, 39.0, 47.5)

    private var lastT = 0L
    private var lastR = 0.0
    private var hintSince = 0L
    private var hintKey = 0
    private var saveAt = 0L
    private var started = false

    fun start(c: Context) {
        if (started) return
        started = true
        load()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            combine(Vehicle.data, TsCarBridge.reverse) { d, r -> d to r }.collect { (d, rev) -> update(d, rev) }
        }
    }

    /** Zapomnij nauczone przełożenia (np. inne auto / inna skrzynia). */
    fun reset() {
        synchronized(hist) { hist.fill(0f); samples = 0; total = 0f }
        learned.value = emptyList()
        Prefs.setGearHist(null)
        state.value = State()
    }

    private fun update(d: ObdManager.ObdData, reverse: Boolean) {
        val now = System.currentTimeMillis()
        val v = d.speed
        val n = d.rpm
        if (reverse) { state.value = State("R", learning = learned.value.isEmpty()); return }
        if (v == null || n == null) { state.value = State("–", learning = learned.value.isEmpty()); return }
        if (v < 3) {
            // postój z pracującym silnikiem – luz (albo wciśnięte sprzęgło)
            state.value = State(if (n > 400) "N" else "–", learning = learned.value.isEmpty())
            lastT = 0
            return
        }
        val r = v * 1000.0 / n.coerceAtLeast(1)
        // równa jazda: ten sam stosunek w kolejnych odczytach = sprzęgło puszczone, bieg załączony
        val steady = lastT != 0L && now - lastT in 150..2500 && abs(ln(r / lastR)) < 0.03 && v >= 8 && n in 1000..4800
        lastT = now
        lastR = r
        if (steady) learn(r)

        val peaks = learned.value
        val ref = if (peaks.size >= 2) peaks else null
        val g = gearFor(r, ref)
        val gearText = when {
            g != null -> g.toString()
            n < 1000 -> "N" // toczy się na luzie
            else -> "–" // sprzęgło / zmiana biegu
        }
        val (h, tgt) = hint(g, n, d.load, ref, now)
        state.value = State(gearText, h, tgt, ref == null)
        if (now > saveAt) { saveAt = now + 60_000; save() }
    }

    /** Numer biegu dla stosunku [r]; [peaks] – nauczone (null = typowe wartości, mniejsza dokładność). */
    private fun gearFor(r: Double, peaks: List<Double>?): Int? {
        val table = peaks?.let { numbered(it) } ?: DEFAULT.mapIndexed { i, x -> (i + 1) to x }
        val tol = if (peaks != null) 0.07 else 0.12
        val best = table.minByOrNull { abs(ln(r / it.second)) } ?: return null
        return if (abs(ln(r / best.second)) < tol) best.first else null
    }

    /** Nauczone przełożenia z numerami: dopasowane po kolei do typowej skrzyni (gdy któregoś biegu jeszcze nie było). */
    private fun numbered(peaks: List<Double>): List<Pair<Int, Double>> {
        if (peaks.size >= DEFAULT.size) return peaks.mapIndexed { i, p -> (i + 1) to p }
        val out = ArrayList<Pair<Int, Double>>()
        var from = 0
        for ((k, p) in peaks.withIndex()) {
            // zostaw miejsce na pozostałe nauczone biegi
            val last = DEFAULT.size - (peaks.size - k)
            var bi = from
            for (i in from..last) if (abs(ln(p / DEFAULT[i])) < abs(ln(p / DEFAULT[bi]))) bi = i
            out += (bi + 1) to p
            from = bi + 1
        }
        return out
    }

    /** Podpowiedź zmiany biegu – pokazuje się po 1,5 s utrzymującego się warunku. */
    private fun hint(g: Int?, n: Int, load: Int?, peaks: List<Double>?, now: Long): Pair<Int, Int?> {
        if (!Prefs.gearHint.value || g == null || peaks == null) { hintKey = 0; return 0 to null }
        val table = numbered(peaks).toMap()
        val cur = table[g]
        var want = 0
        var target: Int? = null
        if (cur != null) {
            val up = table[g + 1]
            val down = table[g - 1]
            // wyższy: wysokie obroty, a po zmianie silnik nie spadnie poniżej ~1400 obr (diesel)
            if (up != null && n > 2300 && (load == null || load < 80) && n * cur / up >= 1400) { want = 1; target = g + 1 }
            // niższy: silnik się „dusi”
            else if (down != null && n < 1100) { want = -1; target = g - 1 }
        }
        val key = want * 10 + (target ?: 0)
        if (key != hintKey) { hintKey = key; hintSince = now }
        return if (want != 0 && now - hintSince >= 1500) want to target else 0 to null
    }

    private fun learn(r: Double) {
        val b = ((ln(r) - LMIN) / STEP).toInt()
        if (b !in 0 until BINS) return
        synchronized(hist) {
            hist[b] += 1f
            samples++
            total += 1f
            // powolne zapominanie (np. po zmianie opon)
            if (samples % 3000 == 0) { for (i in hist.indices) hist[i] *= 0.9f; total *= 0.9f }
            if (samples % 40 == 0) learned.value = peaks()
        }
    }

    /** Wyraźne szczyty histogramu = biegi (co najmniej 14 % od siebie). */
    private fun peaks(): List<Double> {
        val sm = FloatArray(BINS)
        for (i in 0 until BINS) {
            var s = 0f
            var w = 0f
            for (k in -2..2) {
                val j = i + k
                if (j in 0 until BINS) { val wk = (3 - abs(k)).toFloat(); s += hist[j] * wk; w += wk }
            }
            sm[i] = s / w
        }
        // szczyt = co najmniej ok. 6 równych odczytów i 2,5 % wszystkich (wygładzanie dzieli przez ok. 3)
        val minCount = maxOf(6f, total * 0.025f) / 3f
        val out = ArrayList<Double>()
        for (i in 0 until BINS) {
            if (sm[i] < minCount) continue
            var isMax = true
            for (k in -7..7) {
                val j = i + k
                if (k != 0 && j in 0 until BINS && (sm[j] > sm[i] || (sm[j] == sm[i] && j < i))) { isMax = false; break }
            }
            if (isMax) out += exp(LMIN + (i + 0.5) * STEP)
        }
        return out.take(7)
    }

    private fun save() {
        val s = synchronized(hist) { hist.joinToString(",") { if (it < 0.05f) "0" else String.format(java.util.Locale.US, "%.1f", it) } }
        Prefs.setGearHist(s)
    }

    private fun load() {
        val s = Prefs.gearHist.value ?: return
        val parts = s.split(',')
        if (parts.size != BINS) return
        synchronized(hist) {
            for (i in 0 until BINS) hist[i] = parts[i].toFloatOrNull() ?: 0f
            total = hist.sum()
            samples = total.toInt()
        }
        learned.value = peaks()
    }
}
