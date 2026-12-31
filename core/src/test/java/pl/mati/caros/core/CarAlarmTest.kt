package pl.mati.caros.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.mati.caros.core.CarAlarm.Kind
import pl.mati.caros.core.CarAlarm.Learned
import pl.mati.caros.core.CarAlarm.Sample

/** Alarmy auta: wykrywają awarię i nie straszą w normalnej jeździe. */
class CarAlarmTest {

    private class Sim(l: Learned = Learned(boost = 1.2f, lows = List(6) { 13.8f }, charge = 14.2f), val c: CarAlarm.Config = CarAlarm.Config()) {
        val e = CarAlarm.Engine(l)
        var t = 1_000_000L
        val started = ArrayList<Pair<Kind, Long>>()
        val ended = ArrayList<Kind>()
        /** [sec] sekund z odczytem co sekundę. */
        fun run(sec: Int, s: (Int) -> Sample) {
            for (i in 0 until sec) {
                t += 1000
                val r = e.step(s(i).copy(t = t), c)
                r.started.forEach { started += it.kind to t }
                r.ended.forEach { ended += it.kind }
            }
        }
        val kinds get() = started.map { it.first }
        val now get() = e.current().map { it.kind }
    }

    private fun ok(rpm: Int = 1900, speed: Int = 90, coolant: Int = 90, volt: Float = 14.1f, load: Int = 35, boost: Float = 0.4f) =
        Sample(0, rpm = rpm, speed = speed, coolant = coolant, oil = 95, load = load, boost = boost, voltage = volt)

    @Test fun normalDriveIsQuiet() {
        val s = Sim()
        s.run(1800) { i ->
            when {
                i % 60 < 5 -> ok(rpm = 2600, load = 95, boost = if (i % 60 < 1) 0.2f else 1.1f)      // wyprzedzanie, turbo z opóźnieniem
                i % 60 in 5..6 -> ok(rpm = 2100, load = 0, boost = 0f)                                 // zmiana biegu
                i % 300 in 100..140 -> ok(rpm = 820, speed = 0, volt = 13.4f, load = 25, boost = 0f)   // światła
                else -> ok(coolant = 88 + i % 12)
            }
        }
        assertEquals(emptyList<Kind>(), s.kinds)
        assertTrue(s.e.low!! > 13.2f)
    }

    @Test fun overheating() {
        val s = Sim()
        s.run(120) { ok() }
        s.run(60) { i -> ok(coolant = 100 + i / 2) }      // 100 → 129
        assertEquals(listOf(Kind.HEAT), s.kinds)
        assertEquals(129f, s.e.current().first().worst, 0.1f)
        // stygnie: koniec dopiero 5 stopni poniżej granicy
        s.run(5) { ok(coolant = 113) }
        assertEquals(listOf(Kind.HEAT), s.now)
        s.run(5) { ok(coolant = 108) }
        assertEquals(emptyList<Kind>(), s.now)
    }

    @Test fun sensorGlitchIsIgnored() {
        val s = Sim()
        s.run(120) { ok() }
        s.run(4) { ok(coolant = 140) }      // pojedynczy błędny odczyt
        s.run(10) { ok() }
        s.run(60) { ok(coolant = 215) }     // FF – czujnik odłączony
        assertEquals(emptyList<Kind>(), s.kinds)
    }

    @Test fun staleReadingEndsAlarm() {
        val s = Sim()
        s.run(30) { ok(coolant = 120) }
        assertEquals(listOf(Kind.HEAT), s.now)
        s.run(70) { Sample(0) }             // adapter rozłączony
        assertEquals(emptyList<Kind>(), s.now)
    }

    @Test fun alternatorDies() {
        val s = Sim()
        s.run(120) { ok() }
        s.run(60) { ok(volt = 12.5f) }
        assertEquals(listOf(Kind.CHARGE), s.kinds)
        assertTrue(s.started[0].second - 1_120_000L <= 30_000)
        s.run(3) { Sample(0, rpm = 0, speed = 0, voltage = 12.3f) }   // zgaszony
        assertEquals(emptyList<Kind>(), s.now)
    }

    @Test fun alternatorDiesInUnknownCar() {
        val s = Sim(Learned())
        s.run(120) { ok() }
        s.run(300) { i -> ok(volt = 12.6f - i * 0.003f) }
        assertEquals(listOf(Kind.CHARGE), s.kinds)
    }

    @Test fun smartAlternatorIsQuiet() {
        // nowe auto: ładowanie schodzi do 12,6 V na minuty, wraca przy hamowaniu do 15,1 V na chwilę
        val s = Sim(Learned(boost = 1.0f, lows = List(6) { 12.6f }, charge = 14.0f))
        s.run(1200) { i -> ok(volt = when { i % 200 < 120 -> 12.6f; i % 200 < 130 -> 15.1f; else -> 14.2f }) }
        assertEquals(emptyList<Kind>(), s.kinds)
    }

    @Test fun adapterReadingLowIsQuiet() {
        // tani adapter zaniża o 1 V: zdrowe auto pokazuje 13,0 V na jeździe i 12,3 V na światłach
        val s = Sim(Learned(charge = 13.0f, lows = List(6) { 12.8f }))
        s.run(900) { i -> if (i % 120 < 30) ok(rpm = 800, speed = 0, volt = 12.3f, boost = 0f) else ok(volt = 13.0f) }
        assertEquals(emptyList<Kind>(), s.kinds)
        s.run(120) { ok(volt = 11.4f) }
        assertEquals(listOf(Kind.CHARGE), s.kinds)
    }

    @Test fun afterStartVoltageMayBeLow() {
        val s = Sim()
        s.run(55) { ok(rpm = 900, speed = 0, volt = 12.2f, boost = 0f) }   // świece i rozruch
        s.run(60) { ok() }
        assertEquals(emptyList<Kind>(), s.kinds)
    }

    @Test fun regulatorDies() {
        val s = Sim()
        s.run(120) { ok() }
        s.run(40) { ok(volt = 15.6f) }
        assertEquals(listOf(Kind.OVERCHARGE), s.kinds)
        s.run(20) { ok() }
        assertEquals(emptyList<Kind>(), s.now)
    }

    @Test fun turboHoseOff() {
        val s = Sim()
        s.run(120) { ok() }
        s.run(6) { ok(rpm = 2600, load = 90, boost = 0.02f) }
        assertEquals(listOf(Kind.BOOST), s.kinds)
        // sam znika, gdy nie ma kolejnych prób, i wraca przy następnej
        s.run(100) { ok(rpm = 1500, load = 30, boost = 0f) }
        assertEquals(emptyList<Kind>(), s.now)
        s.run(6) { ok(rpm = 2600, load = 90, boost = 0.02f) }
        assertEquals(2, s.kinds.size)
    }

    @Test fun twoShortPulls() {
        val s = Sim()
        repeat(2) {
            s.run(3) { ok(rpm = 2600, load = 90, boost = 0.03f) }
            s.run(10) { ok(rpm = 1700, load = 20, boost = 0f) }
        }
        assertEquals(listOf(Kind.BOOST), s.kinds)
    }

    @Test fun limpModeDiesel() {
        val s = Sim()
        s.run(12) { ok(rpm = 2500, load = 58, boost = 0.03f) }
        assertEquals(listOf(Kind.BOOST), s.kinds)
        val petrol = Sim(c = CarAlarm.Config(diesel = false))
        petrol.run(60) { ok(rpm = 2500, load = 58, boost = 0.03f) }   // benzyna na przymkniętej przepustnicy – normalne
        assertEquals(emptyList<Kind>(), petrol.kinds)
    }

    @Test fun noTurboNoAlarm() {
        val s = Sim(Learned())
        s.run(120) { ok(rpm = 3500, load = 100, boost = 0.01f) }
        assertEquals(emptyList<Kind>(), s.kinds)
    }

    @Test fun learnsBoost() {
        val s = Sim(Learned())
        s.run(5) { ok(rpm = 2600, load = 90, boost = 1.15f) }
        assertEquals(1.15f, s.e.learned.boost, 0.01f)
        s.run(1) { ok(boost = 3.0f) }                 // jeden błędny odczyt niczego nie uczy
        s.run(5) { ok() }
        assertEquals(1.15f, s.e.learned.boost, 0.01f)
    }

    @Test fun switchedOffKindStops() {
        val s = Sim()
        s.run(20) { ok(coolant = 120) }
        assertEquals(listOf(Kind.HEAT), s.now)
        s.t += 1000
        val r = s.e.step(ok(coolant = 120).copy(t = s.t), CarAlarm.Config(on = setOf(Kind.BOOST)))
        assertEquals(Kind.HEAT, r.ended.single().kind)
    }

    @Test fun heatIsMostImportant() {
        val s = Sim()
        s.run(100) { ok() }
        s.run(60) { ok(volt = 12.0f) }
        s.run(20) { ok(volt = 12.0f, coolant = 121) }
        assertEquals(listOf(Kind.HEAT, Kind.CHARGE), s.now)
    }

    @Test fun ids() {
        for (k in Kind.entries) assertEquals(k, Kind.of(k.id))
        assertNull(Kind.of("nowy"))
        assertNotNull(Kind.of("heat"))
    }
}
