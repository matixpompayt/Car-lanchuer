package pl.mati.carlauncher.data

import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Calendar

/**
 * Zimowy event: śnieg na całym ekranie, zaśnieżona mapa, lampki, sanie, odliczanie, fajerwerki.
 * Przełącznik w ustawieniach: Auto (1 grudnia – 6 stycznia), Zawsze, Wyłączony.
 */
object Winter {
    /** Świąteczny event z kalendarza: lampki, sanie, odliczanie, fajerwerki. */
    val active = MutableStateFlow(false)
    /**
     * Śnieg w okolicy – z pogody, przez cały rok: pada albo leży (≥ 1 cm). Zaśnieżona mapa i budynki,
     * śnieg na aucie i czapy śniegu na kartach. „Zawsze” – zawsze, „Wyłączona” – nigdy.
     */
    val snowy = MutableStateFlow(Prefs.store?.getBoolean("snowy_last", false) ?: false)
    /** Kiedy ostatnio padało (ms) – po opadach śnieg leży jeszcze kilka godzin, nawet gdy model nie podaje grubości. */
    private var lastFall = 0L

    fun computeSnowy(): Boolean = when (Prefs.winter.value) {
        "on" -> true
        "off" -> false
        else -> {
            val w = WeatherRepository
            if (w.temperature.value == null) {
                snowy.value // pogoda jeszcze niewczytana – zostaje ostatni stan
            } else {
                val now = System.currentTimeMillis()
                if (w.snowing.value) lastFall = now
                val depth = w.snowDepthCm.value
                // histereza: znika dopiero przy < 0,5 cm, żeby nie mrugało
                val lying = depth != null && depth >= (if (snowy.value) 0.5f else 1f)
                val afterFall = lastFall > 0 && now - lastFall < 3 * 3_600_000L && (w.temperature.value ?: 0) <= 4
                w.snowing.value || lying || afterFall
            }
        }
    }

    fun updateSnow() {
        val v = computeSnowy()
        if (v != snowy.value) {
            snowy.value = v
            Prefs.store?.edit()?.putBoolean("snowy_last", v)?.apply()
        }
    }
    /** Pokaz petard i fajerwerków (Nowy Rok albo podgląd z ustawień): do kiedy (ms). */
    val fireworksUntil = MutableStateFlow(0L)
    /** Sanie nad mapą: zwiększ, żeby puścić od razu (z ustawień). */
    val sleighNow = MutableStateFlow(0)

    fun compute(c: Calendar = Calendar.getInstance()): Boolean = if (!Events.enabled("zima")) false else when (Prefs.winter.value) {
        "on" -> true
        "off" -> false
        else -> inSeason(c)
    }

    /** 1 grudnia – 6 stycznia (Trzech Króli). */
    fun inSeason(c: Calendar = Calendar.getInstance()): Boolean {
        val m = c.get(Calendar.MONTH)
        val d = c.get(Calendar.DAY_OF_MONTH)
        return m == Calendar.DECEMBER || (m == Calendar.JANUARY && d <= 6)
    }

    /**
     * Co minutę (równo z pełną minutą) i po każdym włączeniu ekranu: stan eventu i noworoczny pokaz.
     * Pokaz raz w roku: o północy 1 stycznia, a jeśli radio było wtedy wyłączone – przy pierwszym
     * włączeniu po tej chwili (do końca stycznia). W czasie jazdy czeka na postój.
     */
    fun tick() {
        val c = Calendar.getInstance()
        active.value = compute(c)
        updateSnow()
        val y = c.get(Calendar.YEAR)
        // y ≥ 2027: radio po starcie bywa ze złą datą, zanim złapie czas z GPS / sieci
        if (Prefs.winter.value != "off" && Events.enabled("nowy-rok") && y >= 2027 && c.get(Calendar.MONTH) == Calendar.JANUARY &&
            Prefs.newYearShown.value < y && (Vehicle.data.value.speed ?: 0) <= 5
        ) {
            Prefs.setNewYearShown(y)
            showFireworks(30)
        }
    }

    fun showFireworks(seconds: Int = 30) {
        fireworksUntil.value = System.currentTimeMillis() + seconds * 1000L
    }

    /** Odliczanie na kafel: (podpis, wartość, jednostka). */
    fun countdown(now: Calendar = Calendar.getInstance()): Triple<String, String, String> {
        val y = now.get(Calendar.YEAR)
        val m = now.get(Calendar.MONTH)
        val d = now.get(Calendar.DAY_OF_MONTH)
        fun daysTo(month: Int, day: Int, year: Int): Long {
            val t = Calendar.getInstance().apply { clear(); set(year, month, day) }
            val today = Calendar.getInstance().apply { clear(); set(y, m, d) }
            return (t.timeInMillis - today.timeInMillis) / 86_400_000L
        }
        return when {
            m == Calendar.JANUARY && d <= 6 -> Triple("Szczęśliwego Nowego Roku", "$y", "")
            m == Calendar.DECEMBER && d in 24..26 -> Triple("Wesołych Świąt!", if (d == 24) "Wigilia" else "${d - 24}. dzień", "")
            m == Calendar.DECEMBER && d == 31 -> {
                val left = Calendar.getInstance().apply { clear(); set(y + 1, Calendar.JANUARY, 1) }.timeInMillis - now.timeInMillis
                val h = left / 3_600_000L
                if (h >= 1) Triple("Do Nowego Roku", "$h", "godz.") else Triple("Do Nowego Roku", "${left / 60_000L}", "min")
            }
            m == Calendar.DECEMBER && d > 26 -> Triple("Do Sylwestra", "${daysTo(Calendar.DECEMBER, 31, y)}", "dni")
            else -> {
                val year = if (m == Calendar.DECEMBER && d > 24) y + 1 else y
                val n = daysTo(Calendar.DECEMBER, 24, year)
                Triple("Do Wigilii", "$n", if (n == 1L) "dzień" else "dni")
            }
        }
    }
}
