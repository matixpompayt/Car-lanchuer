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

    /**
     * Skrzynia 02Q (Touran / Golf V 2.0 TDI, 6 biegów, dwa przełożenia główne 3,389 i 2,750) na 205/55 R16:
     * km/h na 1000 obr/min. Liczy się tylko proporcja między biegami – rozmiar kół dopasowuje się sam.
     */
    private val DEFAULT = doubleArrayOf(9.05, 17.4, 27.1, 39.2, 49.0, 58.6)

    /** Bieg w tabeli: numer, km/h na 1000 obr, czy nauczony (a nie wyliczony z proporcji skrzyni). */
    data class Entry(val gear: Int, val ratio: Double, val learned: Boolean)

    /** Pełna tabela 6 biegów (nauczone + brakujące wyliczone) – do ustawień. */
    val table = MutableStateFlow<List<Entry>>(emptyList())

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
        table.value = emptyList()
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

        val ref = table.value.takeIf { learned.value.size >= 2 }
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

    /** Numer biegu dla stosunku [r]; [tab] – nauczona tabela (null = typowe wartości, mniejsza dokładność). */
    private fun gearFor(r: Double, tab: List<Entry>?): Int? {
        val t = tab ?: DEFAULT.mapIndexed { i, x -> Entry(i + 1, x, false) }
        val best = t.minByOrNull { abs(ln(r / it.ratio)) } ?: return null
        // nauczony bieg ±7 %, wyliczony ±9 % (połowa najmniejszego odstępu 5→6), bez nauki ±12 %
        val tol = when {
            tab == null -> 0.12
            best.learned -> 0.07
            else -> 0.09
        }
        return if (abs(ln(r / best.ratio)) < tol) best.gear else null
    }

    /**
     * Numeracja nauczonych biegów: sprawdza każde możliwe przypisanie szczytów do biegów 1–6 (po kolei)
     * i wybiera to, w którym proporcje między biegami najlepiej pasują do skrzyni 02Q – niezależnie od
     * rozmiaru kół. Biegi, na których jeszcze nie jeździłeś, są wyliczane z tych proporcji.
     */
    private fun fit(peaks: List<Double>): List<Entry> {
        val ld = DEFAULT.map { ln(it) }
        if (peaks.isEmpty()) return emptyList()
        val lp = peaks.map { ln(it) }
        val k = lp.size.coerceAtMost(ld.size)
        var best: IntArray? = null
        var bestErr = Double.MAX_VALUE
        var bestS = 0.0
        val idx = IntArray(k)
        fun rec(pos: Int, from: Int) {
            if (pos == k) {
                var s = 0.0
                for (i in 0 until k) s += lp[i] - ld[idx[i]]
                s /= k
                var err = 0.0
                for (i in 0 until k) { val e = lp[i] - ld[idx[i]] - s; err += e * e }
                // lekka preferencja typowego rozmiaru kół (rozstrzyga przy 1–2 nauczonych biegach)
                err += 0.3 * s * s
                if (err < bestErr) { bestErr = err; best = idx.clone(); bestS = s }
                return
            }
            for (g in from..(ld.size - (k - pos))) { idx[pos] = g; rec(pos + 1, g + 1) }
        }
        rec(0, 0)
        val b = best ?: return emptyList()
        return (ld.indices).map { g ->
            val at = b.indexOf(g)
            if (at >= 0) Entry(g + 1, peaks[at], true) else Entry(g + 1, kotlin.math.exp(ld[g] + bestS), false)
        }
    }

    /** Podpowiedź zmiany biegu – pokazuje się po 1,5 s utrzymującego się warunku. */
    private fun hint(g: Int?, n: Int, load: Int?, tab: List<Entry>?, now: Long): Pair<Int, Int?> {
        if (!Prefs.gearHint.value || g == null || tab == null) { hintKey = 0; return 0 to null }
        val table = tab.associate { it.gear to it.ratio }
        val cur = table[g]
        var want = 0
        var target: Int? = null
        if (cur != null) {
            val up = table[g + 1]
            val down = table[g - 1]
            val upAt = Prefs.gearUpRpm.value
            val downAt = Prefs.gearDownRpm.value
            // wyższy: od progu (domyślnie 2500 obr/min)
            if (up != null && n >= upAt) { want = 1; target = g + 1 }
            // niższy: od progu w dół (domyślnie 1800), ale tylko gdy po redukcji obroty nie dojdą do progu „w górę”
            // – inaczej strzałki skakałyby góra–dół na niskich biegach
            else if (down != null && n <= downAt && n * cur / down < upAt - 100) { want = -1; target = g - 1 }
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
            if (samples % 40 == 0) setLearned(peaks())
        }
    }

    /** Wyraźne szczyty histogramu = biegi (co najmniej 14 % od siebie). */
    private fun setLearned(p: List<Double>) {
        learned.value = p
        table.value = fit(p)
    }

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
        val out = ArrayList<Pair<Double, Float>>()
        for (i in 0 until BINS) {
            if (sm[i] < minCount) continue
            var isMax = true
            for (k in -7..7) {
                val j = i + k
                if (k != 0 && j in 0 until BINS && (sm[j] > sm[i] || (sm[j] == sm[i] && j < i))) { isMax = false; break }
            }
            if (isMax) out += exp(LMIN + (i + 0.5) * STEP) to sm[i]
        }
        // najwyżej 6 biegów – najsilniejsze szczyty (przypadkowe, np. ślizgające się sprzęgło, odpadają)
        return out.sortedByDescending { it.second }.take(6).map { it.first }.sorted()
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
        setLearned(peaks())
    }
}
