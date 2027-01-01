package pl.mati.caros.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar

class AbroadTest {
    private fun text() = listOf("src/main/assets/abroad.json", "core/src/main/assets/abroad.json", "/home/claude/car-lanchuer/core/src/main/assets/abroad.json").map { File(it) }.first { it.exists() }.readText()
    private val rules = Abroad.parse(text())
    private fun day(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 12, 0) }.timeInMillis
    private fun date(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { "%d-%02d-%02d".format(it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH)) }

    @Test fun `13 krajow z kompletem danych`() {
        assertEquals(setOf("PL", "DE", "CZ", "SK", "AT", "HU", "SI", "HR", "IT", "CH", "RO", "BG", "LT"), rules.countries.keys)
        for (c in rules.countries.values) {
            val l = c.limits()
            assertEquals(c.iso, 50, l.urban)
            assertTrue(c.iso, l.rural!! in 80..100)
            assertNotNull(c.iso, l.motorway)
            assertNotNull(c.iso + ": opłaty albo winieta", c.vignette ?: c.toll)
            c.vignette?.let { assertTrue(it.url.startsWith("https://") && it.url.contains(it.shop.substringBefore("/").removePrefix("www."))) }
        }
        assertEquals(setOf("CZ", "SK", "AT", "HU", "SI", "CH", "RO", "BG"), rules.countries.values.filter { it.vignette != null }.map { it.iso }.toSet())
        // ostrzeganie o fotoradarach zabronione
        assertEquals(setOf("DE", "CH"), rules.countries.values.filter { !it.cams }.map { it.iso }.toSet())
    }

    @Test fun `Niemcy bez limitu na autostradzie, Litwa zima`() {
        assertEquals(0, rules.countries["DE"]!!.limits().motorway)
        assertEquals(130, rules.countries["DE"]!!.limits().rec)
        val lt = rules.countries["LT"]!!
        assertEquals(110, lt.limits(day(2027, 1, 5)).motorway)
        assertEquals(110, lt.limits(day(2027, 3, 31)).motorway)
        assertEquals(130, lt.limits(day(2027, 4, 1)).motorway)
        assertEquals(130, lt.limits(day(2027, 10, 31)).motorway)
        assertEquals(110, lt.limits(day(2027, 11, 1)).motorway)
    }

    /** Trasa na wschód: 0–100 km PL, 100–101 km „wyskok”, do 200 km PL, dalej CZ do 300, potem AT. */
    @Test fun `kraje na trasie i granica co do 100 m`() {
        val n = 401
        val lats = DoubleArray(n) { 50.0 }
        val lons = DoubleArray(n) { it * 0.014 }
        val cum = Geo.cumulative(lats, lons)
        fun at(@Suppress("UNUSED_PARAMETER") la: Double, lo: Double): String? {
            val s = Geo.dist(50.0, 0.0, 50.0, lo)
            return when { s < 100_000 -> "PL"; s < 101_000 -> "DE"; s < 200_000 -> "PL"; s < 300_000 -> "CZ"; s < 310_000 -> null; else -> "AT" }
        }
        val legs = Abroad.legs(lats, lons, cum, ::at)
        assertEquals(listOf("PL", "CZ", "AT"), legs.map { it.iso })
        assertEquals(200_000.0, legs[0].toM, 400.0)
        assertEquals(310_000.0, legs[2].fromM, 400.0)
        assertEquals(cum.last(), legs.last().toM, 1.0)
        val cz = rules.countries["CZ"]!!
        assertEquals(Abroad.Need.YES, Abroad.need(cz, legs[1], listOf(190_000.0..210_000.0)))
        assertEquals(Abroad.Need.AVOIDED, Abroad.need(cz, legs[1], listOf(0.0..190_000.0)))
        assertEquals(Abroad.Need.MAYBE, Abroad.need(cz, legs[1], null))
        assertEquals(Abroad.Need.NONE, Abroad.need(rules.countries["DE"]!!, legs[1], null))
        assertEquals(Abroad.Need.YES, Abroad.need(rules.countries["RO"]!!, legs[1], emptyList()))
    }

    @Test fun `numery drog z winieta`() {
        fun v(iso: String) = rules.countries[iso]!!.vignette!!
        assertTrue(v("CZ").roadNeeds("D1")); assertFalse(v("CZ").roadNeeds("I/35")); assertFalse(v("CZ").roadNeeds(""))
        assertTrue(v("AT").roadNeeds("S 6")); assertFalse(v("AT").roadNeeds("B17"))
        assertTrue(v("SK").roadNeeds("E 75;D3")); assertTrue(v("HU").roadNeeds("M1"))
    }

    @Test fun `waznosc winiety`() {
        val at = rules.countries["AT"]!!.vignette!!
        val o = Abroad.validity(at, day(2027, 7, 10))
        assertEquals("2027-07-10", date(o.first { it.days == 1 }.until))
        assertEquals("2027-07-19", date(o.first { it.days == 10 }.until))
        assertEquals(listOf("2028-01-31"), o.filter { it.days == 0 }.map { date(it.until) })
        assertEquals(listOf("2027-01-31", "2028-01-31"), Abroad.validity(at, day(2027, 1, 1)).filter { it.days == 0 }.map { date(it.until) })
        assertEquals(listOf("2028-01-31", "2029-01-31"), Abroad.validity(at, day(2027, 12, 5)).filter { it.days == 0 }.map { date(it.until) })
    }

    // ---------- strefy ----------

    private fun way(vararg p: Pair<Double, Double>) = """{"type":"way","ref":1,"role":"outer","geometry":[${p.joinToString(",") { """{"lat":${it.first},"lon":${it.second}}""" }}]}"""
    private val zonesJs = JSONObject(
        """{"elements":[
        {"type":"relation","id":1,"tags":{"boundary":"low_emission_zone","name":"Umweltzone Berlin"},"members":[
          ${way(52.0 to 13.0, 52.0 to 13.1, 52.0 to 13.2)},${way(52.1 to 13.0, 52.1 to 13.2)},${way(52.1 to 13.0, 52.0 to 13.0)},${way(52.0 to 13.2, 52.1 to 13.2)}]},
        {"type":"relation","id":2,"tags":{"boundary":"low_emission_zone","name":"Umweltzone Mainz"},"members":[${way(50.0 to 8.2, 50.0 to 8.3, 50.1 to 8.3, 50.0 to 8.2)}]},
        {"type":"relation","id":3,"tags":{"boundary":"low_emission_zone","name":"Lkw-Fahrverbot","hgv":"no"},"members":[${way(51.0 to 8.2, 51.0 to 8.3, 51.1 to 8.3, 51.0 to 8.2)}]},
        {"type":"relation","id":4,"tags":{"boundary":"low_emission_zone","name":"Otwarta"},"members":[${way(51.0 to 9.2, 51.0 to 9.3, 51.1 to 9.3)}]}
        ]}""",
    )

    @Test fun `strefy z OSM - sklejanie, zniesione, tylko ciezarowki`() {
        val z = Zones.parse(zonesJs) { _, _ -> "DE" }
        assertEquals(listOf("r1", "r2"), z.map { it.id })
        val b = z[0]
        assertEquals("Berlin", b.place)
        assertTrue(b.contains(52.05, 13.1)); assertFalse(b.contains(52.05, 13.25)); assertFalse(b.contains(51.99, 13.1))
        val f = Zones.fix(z, rules)
        assertTrue(f.any { it.id == "r1" }); assertFalse(f.any { it.id == "r2" })
        assertTrue(f.any { it.name == "Wuppertal" && it.approx != null })
        assertTrue(f.first { it.name == "Wuppertal" }.contains(51.256, 7.15))
    }

    @Test fun `wjazd do strefy na trasie`() {
        val z = Zones.parse(zonesJs) { _, _ -> "DE" }
        // z zachodu na wschód przez środek strefy, punkty rzadko (co ~7 km)
        val lons = DoubleArray(6) { 12.8 + it * 0.1 }
        val lats = DoubleArray(6) { 52.05 }
        val cum = Geo.cumulative(lats, lons)
        val e = Zones.entries(z, lats, lons, cum)
        assertEquals(1, e.size)
        assertEquals(Geo.dist(52.05, 12.8, 52.05, 13.0), e[0].atM, 80.0)
        // start w strefie – to nie wjazd
        assertEquals(0, Zones.entries(z, doubleArrayOf(52.05, 52.05), doubleArrayOf(13.1, 13.5), Geo.cumulative(doubleArrayOf(52.05, 52.05), doubleArrayOf(13.1, 13.5))).size)
    }

    // ---------- parkingi ----------

    private fun park(id: Int, lat: Double, lon: Double, tags: String, type: String = "way") =
        if (type == "node") """{"type":"node","id":$id,"lat":$lat,"lon":$lon,"tags":{"amenity":"parking",$tags}}"""
        else """{"type":"way","id":$id,"center":{"lat":$lat,"lon":$lon},"tags":{"amenity":"parking",$tags}}"""

    @Test fun `parkingi - darmowe i bliskie na gorze, prywatne pominiete`() {
        val js = JSONObject(
            """{"elements":[
            ${park(1, 52.5010, 13.4000, "\"access\":\"private\"")},
            ${park(2, 52.5012, 13.4000, "\"fee\":\"yes\",\"parking\":\"underground\",\"name\":\"Garaż A\",\"capacity\":\"200\"")},
            ${park(3, 52.5020, 13.4000, "\"fee\":\"no\",\"parking\":\"surface\"")},
            ${park(4, 52.5008, 13.4010, "\"access\":\"customers\"")},
            ${park(5, 52.5005, 13.4010, "\"parking\":\"street_side\",\"capacity\":\"3\"")},
            ${park(6, 52.5060, 13.4000, "\"fee\":\"Mo-Fr 08:00-18:00\",\"park_ride\":\"yes\",\"maxstay\":\"2 hours\"", "node")},
            ${park(7, 52.5012, 13.4001, "\"fee\":\"yes\",\"name\":\"Garaż A\"", "node")},
            {"type":"node","id":9,"lat":52.5014,"lon":13.4004,"tags":{"amenity":"parking_entrance"}}
            ]}""",
        )
        val l = Parkings.parse(js, 52.5, 13.4)
        assertEquals(listOf("w3", "w2", "w4", "n6"), l.map { it.id })
        val a = l[1]
        assertEquals(true, a.fee); assertEquals(Parkings.Kind.UNDERGROUND, a.kind); assertEquals(200, a.capacity)
        // prowadzi do wjazdu, a nie na środek garażu
        assertEquals(52.5014, a.lat, 1e-9)
        assertEquals(170, a.walkM)
        assertTrue(l[2].customers)
        assertEquals("Mo-Fr 08:00-18:00", l[3].feeHours); assertEquals("2 hours", l[3].maxStay); assertTrue(l[3].ride)
        assertNull(l[2].fee)
        assertEquals("płatny", Parkings.feeText(l[3]))
        assertEquals("pn-pt 08:00-18:00 · postój do 2 h", Parkings.details(l[3], false))
        assertEquals("Mo-Fr 08:00-18:00 · postój do 2 h", Parkings.details(l[3], true))
        assertEquals("Parking podziemny · miejsc: 200", Parkings.details(a, false))
        assertEquals(0, Parkings.parse(JSONObject("{}"), 52.5, 13.4).size)
    }
}
