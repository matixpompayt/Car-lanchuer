package pl.mati.caros.core

import kotlin.math.max

/**
 * Alarmy auta z danych OBD: przegrzany silnik, przegrzany olej, brak ładowania, za wysokie ładowanie, brak doładowania.
 *
 * Czysta logika (bez Androida), wspólna dla CAR OS i Connect: radio wykrywa, telefon tylko pokazuje.
 * Najważniejsze jest, żeby nie straszyć bez powodu, dlatego:
 *  - liczą się tylko świeże odczyty (null = brak świeżego odczytu),
 *  - zła wartość musi się utrzymać kilka–kilkanaście sekund,
 *  - normalne ładowanie i doładowanie silnik poznaje z poprzednich jazd ([Learned]) – adaptery OBD potrafią zaniżać
 *    napięcie, a w nowych autach alternator sam schodzi z ładowaniem w czasie jazdy.
 */
object CarAlarm {

    /** Kolejność = ważność: pierwszy zajmuje cały ekran, reszta czeka na pasku. */
    enum class Kind(val id: String, val unit: String, val decimals: Int, val title: String, val hint: String, val voice: String) {
        HEAT(
            "heat", "°C", 0, "Silnik się przegrzewa",
            "Zatrzymaj się bezpiecznie i zgaś silnik. Nie odkręcaj korka płynu chłodniczego, jest gorący.",
            "Uwaga! Silnik się przegrzewa. Zatrzymaj się bezpiecznie i zgaś silnik.",
        ),
        OIL(
            "oil", "°C", 0, "Olej się przegrzewa",
            "Zwolnij i jedź na niskich obrotach. Jeśli temperatura nie spada, zatrzymaj się.",
            "Uwaga! Olej się przegrzewa. Zwolnij i jedź na niskich obrotach.",
        ),
        CHARGE(
            "charge", "V", 1, "Brak ładowania",
            "Auto jedzie na samym akumulatorze. Wyłącz, co zbędne, i jedź prosto do domu albo warsztatu. Pilnuj temperatury silnika.",
            "Uwaga! Brak ładowania akumulatora.",
        ),
        OVERCHARGE(
            "over", "V", 1, "Za wysokie ładowanie",
            "Może uszkodzić akumulator i elektronikę. Jedź prosto do warsztatu.",
            "Uwaga! Za wysokie napięcie ładowania.",
        ),
        BOOST(
            "boost", "bar", 1, "Brak doładowania",
            "Turbo nie buduje ciśnienia. Jedź spokojnie i odczytaj błędy. Jeśli auto mocno dymi, zatrzymaj się.",
            "Uwaga! Brak doładowania. Jedź spokojnie.",
        );

        companion object { fun of(id: String?): Kind? = entries.firstOrNull { it.id == id } }
    }

    /** Odczyt z jednej chwili; null = nie ma świeżej wartości. */
    data class Sample(
        val t: Long,
        val rpm: Int? = null, val speed: Int? = null, val coolant: Int? = null, val oil: Int? = null,
        val load: Int? = null, val pedal: Int? = null, val boost: Float? = null, val voltage: Float? = null,
    )

    /** Co wiadomo o aucie z poprzednich jazd. */
    data class Learned(
        /** Najwyższe utrzymane doładowanie (bar); 0 = jeszcze nie widziane – auto może nie mieć turbo. */
        val boost: Float = 0f,
        /** Najniższe utrzymane napięcie na jeździe z kilku ostatnich jazd (najnowsze pierwsze). */
        val lows: List<Float> = emptyList(),
        /** Typowe napięcie ładowania na tym adapterze (mediana z pomiarów), null = nieznane. */
        val charge: Float? = null,
    )

    data class Config(
        val coolantLimit: Int = 115,
        val oilLimit: Int = 135,
        val diesel: Boolean = true,
        /** Wolna linia K: odczyty przychodzą rzadziej, więc krótkie próby gazu się nie liczą. */
        val slow: Boolean = false,
        val on: Set<Kind> = Kind.entries.toSet(),
    )

    /** Trwający alarm: [value] – teraz, [worst] – najgorsza wartość, [limit] – granica, [since] – od kiedy. */
    data class Active(val kind: Kind, val value: Float, val worst: Float, val limit: Float, val since: Long)

    data class Step(val active: List<Active>, val started: List<Active> = emptyList(), val ended: List<Active> = emptyList())

    /** Granica braku ładowania i jak długo ma trwać: ostrzej tylko w autach, które zawsze ładują równo. */
    fun chargeLimit(l: Learned): Pair<Float, Long> {
        val steady = l.lows.size >= 5 && l.lows.min() >= 13.2f
        // adapter zaniża (np. pokazuje 13,1 V zamiast 14,1) – granica niżej o tyle samo; mediana poniżej 12,7 to już awaria, nie adapter
        val off = l.charge?.takeIf { it >= 12.7f }?.let { (13.7f - it).coerceIn(0f, 1f) } ?: 0f
        return if (steady) 12.9f to 25_000L else (12.4f - off) to 45_000L
    }

    fun overLimit(l: Learned): Float = max(15.0f, (l.charge ?: 0f) + 0.6f).coerceAtMost(15.6f)

    /** Poniżej tego ciśnienia przy gazie do końca turbo nie działa. */
    fun boostLimit(l: Learned): Float = (l.boost * 0.3f).coerceIn(0.15f, 0.45f)

    /** Auto ma turbo: widać to po doładowaniu z poprzednich jazd. */
    fun hasTurbo(l: Learned): Boolean = l.boost >= 0.4f

    class Engine(var learned: Learned = Learned()) {
        private val active = LinkedHashMap<Kind, Active>()
        /** Od kiedy trwa zła (albo znów dobra) wartość. */
        private val bad = HashMap<Kind, Long>()
        private val good = HashMap<Kind, Long>()
        private val seen = HashMap<Kind, Long>()
        private var lastT = 0L
        private var runningSince = 0L

        // gaz do końca: początek, najwyższe doładowanie i ile takich prób z rzędu się nie udało
        private var pullAt = 0L
        private var pullPeak = 0f
        private var pullReads = 0
        private var failedPulls = 0
        private var failedAt = 0L
        private var lastBoost = 0f
        private var softAt = 0L

        // najniższe napięcie tej jazdy (średnia z ok. 20 s)
        private val volts = ArrayDeque<Pair<Long, Float>>()
        /** Najniższe utrzymane napięcie na tej jeździe – po jeździe dopisywane do [Learned.lows]. */
        var low: Float? = null
            private set

        fun current(): List<Active> = active.values.sortedBy { it.kind.ordinal }

        fun reset() { active.clear(); bad.clear(); good.clear(); seen.clear(); runningSince = 0L; pullAt = 0L; failedPulls = 0; softAt = 0L; volts.clear() }

        /** Nowa jazda: napięcie liczone od nowa. */
        fun newDrive() { low = null; volts.clear() }

        fun step(s: Sample, c: Config = Config()): Step {
            // długa przerwa w odczytach (uśpienie radia) – czasy trwania od nowa
            if (lastT > 0 && s.t - lastT > 15_000) { bad.clear(); good.clear(); runningSince = 0L; pullAt = 0L; softAt = 0L; volts.clear() }
            lastT = s.t
            val started = ArrayList<Active>()
            val ended = ArrayList<Active>()

            val running = s.rpm != null && s.rpm >= 500
            if (running) { if (runningSince == 0L) runningSince = s.t } else if (s.rpm != null) runningSince = 0L
            val runFor = if (runningSince == 0L) 0L else s.t - runningSince
            val stopped = s.rpm != null && s.rpm < 300

            /** Zła wartość przez [hold] ms → alarm; dobra przez [back] ms → koniec; brak odczytu przez [lost] ms → koniec. */
            fun check(k: Kind, v: Float?, isBad: Boolean, isGood: Boolean, limit: Float, hold: Long, back: Long, lost: Long, higherIsWorse: Boolean) {
                val a = active[k]
                if (k !in c.on) { a?.let { active.remove(k); ended += it }; bad.remove(k); good.remove(k); return }
                if (v == null) {
                    if (a != null && s.t - (seen[k] ?: s.t) > lost) { active.remove(k); ended += a; good.remove(k) }
                    if (a == null && s.t - (seen[k] ?: 0L) > hold.coerceAtLeast(10_000L)) bad.remove(k)
                    return
                }
                seen[k] = s.t
                if (a == null) {
                    if (!isBad) { bad.remove(k); return }
                    val from = bad.getOrPut(k) { s.t }
                    if (s.t - from >= hold) {
                        val n = Active(k, v, v, limit, s.t)
                        active[k] = n; started += n; good.remove(k)
                    }
                    return
                }
                val worst = if (higherIsWorse) maxOf(a.worst, v) else minOf(a.worst, v)
                active[k] = a.copy(value = v, worst = worst)
                if (!isGood) { good.remove(k); return }
                val from = good.getOrPut(k) { s.t }
                if (s.t - from >= back) { active.remove(k); bad.remove(k); good.remove(k); ended += a.copy(value = v, worst = worst) }
            }

            // ---- temperatury (odczyty poza zakresem to błąd czujnika) ----
            val cool = s.coolant?.takeIf { it in -40..150 }?.toFloat()
            check(Kind.HEAT, cool, cool != null && cool >= c.coolantLimit, cool != null && cool <= c.coolantLimit - 5, c.coolantLimit.toFloat(), 8_000, 3_000, 60_000, true)
            val oil = s.oil?.takeIf { it in -40..190 }?.toFloat()
            check(Kind.OIL, oil, oil != null && oil >= c.oilLimit, oil != null && oil <= c.oilLimit - 5, c.oilLimit.toFloat(), 25_000, 3_000, 120_000, true)

            // ---- ładowanie: silnik pracuje co najmniej minutę ----
            val v = s.voltage?.takeIf { it in 6f..18f }
            val (cl, ch) = chargeLimit(learned)
            // na wolnych obrotach (świece, ogrzewanie szyb) napięcie potrafi spaść też w sprawnym aucie
            val idle = s.rpm != null && s.rpm < 1100
            val lim = if (idle) cl - 0.3f else cl
            val judge = running && runFor >= 60_000
            if (stopped) for (k in listOf(Kind.CHARGE, Kind.OVERCHARGE)) { active.remove(k)?.let { ended += it }; bad.remove(k) }
            if (judge || v == null) check(Kind.CHARGE, v, v != null && v < lim, v != null && v >= cl + 0.4f, cl, if (idle) maxOf(ch, 60_000L) else ch, 10_000, 60_000, false)
            val ol = overLimit(learned)
            if (judge || v == null) check(Kind.OVERCHARGE, v, v != null && v > ol, v != null && v <= ol - 0.3f, ol, 20_000, 10_000, 60_000, true)
            if (judge && v != null && !idle) {
                volts.addLast(s.t to v)
                while (volts.isNotEmpty() && s.t - volts.first().first > 20_000) volts.removeFirst()
                if (volts.size >= 5 && s.t - volts.first().first >= 15_000) {
                    val avg = volts.map { it.second }.average().toFloat()
                    low = minOf(low ?: avg, avg)
                }
            }

            boost(s, c, running, stopped, started, ended)
            return Step(current(), started, ended)
        }

        /**
         * Turbo oceniamy tylko wtedy, gdy powinno dmuchać: gaz (prawie) do końca przy 2000+ obr/min.
         * Alarm: 4 s bez ciśnienia albo dwie krótsze próby z rzędu; w dieslu też 8 s przy połowie obciążenia
         * (w trybie awaryjnym sterownik nie pozwala na pełne).
         */
        private fun boost(s: Sample, c: Config, running: Boolean, stopped: Boolean, started: MutableList<Active>, ended: MutableList<Active>) {
            val k = Kind.BOOST
            val a = active[k]
            fun end(x: Active) { active.remove(k); ended += x; failedPulls = 0; pullAt = 0L; softAt = 0L }
            if (k !in c.on || stopped) { a?.let { end(it) }; pullAt = 0L; softAt = 0L; return }
            val b = s.boost?.takeIf { it in 0f..4f }
            if (b != null) {
                // nauka: ciśnienie utrzymane w dwóch odczytach
                val held = minOf(b, lastBoost)
                if (running && held > learned.boost) learned = learned.copy(boost = held.coerceAtMost(3.5f))
                lastBoost = b
            }
            val limit = boostLimit(learned)
            if (a != null) {
                if (b != null) active[k] = a.copy(value = b, worst = minOf(a.worst, b))
                val ok = b != null && b >= max(0.3f, learned.boost * 0.5f)
                if (ok || s.t - failedAt > 90_000) { end(active[k] ?: a); return }
            }
            if (!hasTurbo(learned)) return
            val rpmOk = s.rpm != null && s.rpm in 2000..(if (c.diesel) 4200 else 6000)
            val warm = s.coolant == null || s.coolant >= 50
            val moving = s.speed == null || s.speed >= 20
            val base = running && rpmOk && warm && moving
            val full = base && ((s.pedal ?: 0) >= 75 || (s.load ?: 0) >= 75)

            fun alarm(value: Float) {
                failedAt = s.t
                if (active[k] == null) {
                    val n = Active(k, value, value, limit, s.t)
                    active[k] = n; started += n
                }
                failedPulls = 0
            }

            if (full && b != null) {
                if (pullAt == 0L) { pullAt = s.t; pullPeak = 0f; pullReads = 0 }
                pullPeak = maxOf(pullPeak, b); pullReads++
                if (s.t - pullAt >= (if (c.slow) 5_500 else 4_000) && pullReads >= 3 && pullPeak < limit) { alarm(b); pullAt = s.t; pullPeak = 0f; pullReads = 0 }
            } else if (!full && pullAt > 0L) {
                val len = s.t - pullAt
                if (pullPeak >= limit) failedPulls = 0
                else if (len >= (if (c.slow) 4_000 else 2_500) && pullReads >= 2) {
                    failedPulls = if (s.t - failedAt < 180_000) failedPulls + 1 else 1
                    failedAt = s.t
                    if (failedPulls >= 2) alarm(b ?: pullPeak)
                }
                pullAt = 0L
            }

            // diesel w trybie awaryjnym: obciążenie nie dochodzi do pełnego, a ciśnienia dalej nie ma
            val soft = c.diesel && base && learned.boost >= 0.6f && (s.load ?: 0) >= 50 && b != null && b < 0.12f
            if (soft) {
                if (softAt == 0L) softAt = s.t
                if (s.t - softAt >= 8_000) { alarm(b ?: 0f); softAt = s.t }
            } else if (b != null || !base) softAt = 0L
        }
    }
}
