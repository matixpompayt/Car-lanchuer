package pl.mati.carlauncher.data

import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Calendar

/**
 * Zimowy event: śnieg na całym ekranie, zaśnieżona mapa, lampki, sanie, odliczanie, fajerwerki.
 * Przełącznik w ustawieniach: Auto (1 grudnia – 6 stycznia), Zawsze, Wyłączony.
 */
object Winter {
    val active = MutableStateFlow(false)
    /** Pokaz fajerwerków (o północy w Sylwestra albo z ustawień): do kiedy (ms). */
    val fireworksUntil = MutableStateFlow(0L)
    /** Sanie nad mapą: zwiększ, żeby puścić od razu (z ustawień). */
    val sleighNow = MutableStateFlow(0)

    fun compute(c: Calendar = Calendar.getInstance()): Boolean = when (Prefs.winter.value) {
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

    /** Co minutę: stan eventu i fajerwerki o północy 1 stycznia (pierwsze 2 minuty roku). */
    fun tick() {
        val c = Calendar.getInstance()
        active.value = compute(c)
        if (active.value && c.get(Calendar.MONTH) == Calendar.JANUARY && c.get(Calendar.DAY_OF_MONTH) == 1 &&
            c.get(Calendar.HOUR_OF_DAY) == 0 && c.get(Calendar.MINUTE) < 2
        ) {
            val end = c.clone() as Calendar
            end.set(Calendar.MINUTE, 2); end.set(Calendar.SECOND, 0)
            if (fireworksUntil.value < end.timeInMillis) fireworksUntil.value = end.timeInMillis
        }
    }

    fun showFireworks(seconds: Int = 25) {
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
