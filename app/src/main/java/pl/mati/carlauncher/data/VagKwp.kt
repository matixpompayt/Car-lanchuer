package pl.mati.carlauncher.data

import java.io.IOException

/**
 * Bloki pomiarowe VAG (jak „Measuring Blocks” w VCDS) przez ELM327: VW TP2.0 + KWP2000 na CAN 500k.
 * Każdy odczyt: otwarcie kanału do modułu → (sesja 10 89) → 21 [blok] → zamknięcie, potem powrót
 * ELM do zwykłego OBD2. Moduły: 0x01 silnik, 0x17 zegary.
 */
object VagKwp {

    /** Jedno pole bloku: wzór VAG + dwa bajty (a, b). */
    class Field(val formula: Int, val a: Int, val b: Int) {
        /** Temperatura w °C (wzory temperatury VAG), inaczej null. */
        val tempC: Double?
            get() = when (formula) {
                0x05 -> a * (b - 100) * 0.1
                0x1A -> (b - a).toDouble()
                else -> null
            }

        /** Wartość i jednostka jak w VCDS (najczęstsze wzory VAG); nieznany wzór – null. */
        fun decoded(): Pair<String, String>? {
            fun n(v: Double, dec: Int = 1) = String.format(java.util.Locale("pl"), "%.${dec}f", v)
            val A = a.toDouble()
            val B = b.toDouble()
            return when (formula) {
                0x01 -> n(A * B / 5, 0) to "/min"
                0x02 -> n(A * 0.002 * B) to "%"
                0x03 -> n(A * B * 0.002) to "°"
                0x04 -> n(kotlin.math.abs(B - 127) * 0.01 * A) to (if (b > 127) "° po GMP" else "° przed GMP")
                0x05 -> n(A * (B - 100) * 0.1) to "°C"
                0x06 -> n(A * B * 0.001, 2) to "V"
                0x07 -> n(A * B * 0.01, 0) to "km/h"
                0x08 -> n(A * B * 0.1) to ""
                0x09 -> n((B - 127) * 0.02 * A) to "°"
                0x0A -> (if (b == 0) "zimny" else "ciepły") to ""
                0x0B -> n(0.0001 * A * (B - 128) + 1, 3) to ""
                0x0C -> n(A * B * 0.001, 3) to "Ω"
                0x0D -> n((B - 127) * 0.001 * A, 3) to "mm"
                0x0E -> n(A * B * 0.005, 3) to "bar"
                0x0F -> n(A * B * 0.01, 2) to "ms"
                0x10 -> Integer.toBinaryString(0x100 or (b and a)).substring(1) to ""
                0x11 -> "${a.toChar()}${b.toChar()}" to ""
                0x12 -> n(A * B * 0.04, 0) to "mbar"
                0x13 -> n(A * B * 0.01, 2) to "l"
                0x14 -> n(A * (B - 128) / 128) to "%"
                0x15 -> n(A * B * 0.001, 3) to "V"
                0x16 -> n(A * B * 0.001, 3) to "ms"
                0x17 -> n(B / 256 * A) to "%"
                0x18 -> n(A * B * 0.001, 3) to "A"
                0x19 -> n(B * 1.421 + A / 182, 2) to "g/s"
                0x1A -> n(B - A, 0) to "°C"
                0x1B -> n(kotlin.math.abs(B - 128) * 0.01 * A) to "°"
                0x1C -> n(B - A, 0) to ""
                0x1E -> n(B / 12 * A) to "°KW"
                0x1F -> n(B / 2560 * A) to "°C"
                0x21 -> n(if (a == 0) 100 * B else 100 * B / A) to "%"
                0x22 -> n((B - 128) * 0.01 * A, 2) to "kW"
                0x23 -> n(A * B * 0.01, 2) to "l/h"
                0x24 -> n(A * 2560 + B * 10, 0) to "km"
                0x27 -> n(B / 256 * A, 2) to "mg/h"
                0x2C -> "%d:%02d".format(a, b) to "h"
                0x36 -> (a * 256 + b).toString() to ""
                0x37 -> n(A * B / 200, 2) to "s"
                0x3C -> n((A * 256 + B) * 0.01, 2) to "s"
                else -> null
            }
        }

        override fun toString() = "f%02X a=%d b=%d".format(formula, a, b) + (decoded()?.let { (v, u) -> " = $v $u".trimEnd() } ?: "")
    }

    private class Frame(val id: Int, val d: IntArray)

    /** Wynik odczytu bloku w otwartym kanale. */
    sealed class Read {
        class Ok(val fields: List<Field>) : Read()
        /** Moduł odpowiedział, ale takiego bloku nie ma (odmowa KWP 7F). */
        class Missing(val code: Int) : Read()
        /** Brak odpowiedzi / kanał zerwany – trzeba otworzyć od nowa. */
        object Fail : Read()
    }

    /**
     * Otwarty kanał TP2.0 do jednego modułu – wiele bloków po kolei bez ponownego łączenia
     * (ok. 0,2 s na blok zamiast ok. 1 s). Na koniec [close] – wraca ELM do zwykłego OBD2.
     */
    internal class Session private constructor(
        private val io: ObdManager.ElmIo,
        val module: Int,
        private val rx: Int,
        private val log: (String) -> Unit,
    ) {
        private var seq = 0
        private var closed = false

        private suspend fun request(kwp: IntArray, expectLen: Int): IntArray? {
            val frame = intArrayOf(0x10 or seq, 0, kwp.size) + kwp
            seq = (seq + 1) and 0x0F
            // ACK modułu + ramki odpowiedzi (pierwsza: 2 bajty długości + 5 danych, kolejne po 7)
            val expect = 1 + (expectLen + 2 + 6) / 7
            val got = frames(io.cmd(hex(frame) + "%X".format(expect.coerceAtMost(15)), 2500)).filter { it.id == rx }
            val res = collect(got)
            if (res.ackSeq >= 0) {
                // potwierdzenie ostatniej ramki modułu (inaczej moduł zamknie kanał)
                try { io.cmd("%02X".format(0xB0 or ((res.ackSeq + 1) and 0x0F)), 1000) } catch (_: IOException) {}
            }
            return res.data
        }

        suspend fun read(group: Int): Read {
            if (closed) return Read.Fail
            val r = try { request(intArrayOf(0x21, group), 14) } catch (e: IOException) {
                log("moduł %02X: ${e.message}".format(module)); null
            } ?: run { log("moduł %02X blok %03d: brak odpowiedzi".format(module, group)); return Read.Fail }
            if (r.size >= 3 && r[0] == 0x7F) return Read.Missing(r[2])
            if (r.size < 2 || r[0] != 0x61 || r[1] != group) {
                log("moduł %02X blok %03d: odpowiedź %s".format(module, group, hex(r)))
                return Read.Missing(-1)
            }
            val fields = ArrayList<Field>()
            var i = 2
            while (i + 2 < r.size) {
                fields += Field(r[i], r[i + 1], r[i + 2])
                i += 3
            }
            return Read.Ok(fields)
        }

        suspend fun close() {
            if (closed) return
            closed = true
            try { io.cmd("A81", 500) } catch (_: Exception) {}
            restoreObd(io)
        }

        companion object {
            /** Otwiera kanał do modułu (adres VCDS: 01 silnik, 17 zegary…); null = moduł nie odpowiada. */
            suspend fun open(io: ObdManager.ElmIo, module: Int, log: (String) -> Unit): Session? {
                var ok = false
                try {
                    // TP2.0 działa tylko na CAN 11 bit / 500 kbit (protokół 6)
                    val dp = io.cmd("ATDPN").uppercase()
                    if (!dp.contains("6")) { log("protokół $dp – nie CAN 500k, pomijam"); return null }
                    io.cmd("ATH1")
                    io.cmd("ATCAF0")
                    io.cmd("ATSH200")
                    io.cmd("ATCRA%03X".format(0x200 + module))
                    // kanał: [moduł] C0, nadajemy dowolnie (00 10 = „wybierz”), odbieramy na 0x300, KWP (01)
                    val setup = frames(io.cmd("%02XC00010000301".format(module) + "1", 1500))
                        .firstOrNull { it.id == 0x200 + module && it.d.size >= 6 && it.d[1] == 0xD0 }
                        ?: run { log("moduł %02X: brak kanału TP2.0".format(module)); return null }
                    val rx = setup.d[2] or ((setup.d[3] and 0x07) shl 8)
                    val tx = setup.d[4] or ((setup.d[5] and 0x07) shl 8)
                    io.cmd("ATSH%03X".format(tx))
                    io.cmd("ATCRA%03X".format(rx))
                    frames(io.cmd("A00F8AFF32FF1", 1000)).firstOrNull { it.id == rx && it.d.isNotEmpty() && it.d[0] == 0xA1 }
                        ?: run { log("moduł %02X: brak parametrów kanału".format(module)); return null }
                    val s = Session(io, module, rx, log)
                    // sesja diagnostyczna (jak VCDS); brak zgody nie przeszkadza w odczycie bloków
                    s.request(intArrayOf(0x10, 0x89), 2)
                    ok = true
                    return s
                } catch (e: IOException) {
                    log("moduł %02X: ${e.message}".format(module))
                    return null
                } finally {
                    if (!ok) {
                        try { io.cmd("A81", 500) } catch (_: Exception) {}
                        restoreObd(io)
                    }
                }
            }
        }
    }

    /** Jeden blok: otwórz kanał, odczytaj, zamknij. */
    internal suspend fun readGroup(io: ObdManager.ElmIo, module: Int, group: Int, log: (String) -> Unit): List<Field>? {
        val s = Session.open(io, module, log) ?: return null
        try {
            return (s.read(group) as? Read.Ok)?.fields
        } finally {
            s.close()
        }
    }

    /** Z powrotem zwykłe OBD2. */
    private suspend fun restoreObd(io: ObdManager.ElmIo) {
        for (c in listOf("ATCAF1", "ATH0", "ATSH7DF", "ATAR")) try { io.cmd(c) } catch (_: Exception) {}
    }

    private class Collected(val data: IntArray?, val last: Boolean, val ackSeq: Int)

    /** Skleja ramki danych TP2.0 w jedną wiadomość KWP (pomija ACK i parametry). */
    private fun collect(frames: List<Frame>): Collected {
        val out = ArrayList<Int>()
        var need = -1
        var last = false
        var ackSeq = -1
        for (f in frames) {
            if (f.d.isEmpty()) continue
            val op = f.d[0] shr 4
            if (op > 3) continue // B/9 = potwierdzenia, A = parametry
            var start = 1
            if (need < 0) {
                if (f.d.size < 3) continue
                need = (f.d[1] shl 8) or f.d[2]
                start = 3
            }
            for (k in start until f.d.size) out += f.d[k]
            // 0x/1x – moduł czeka na nasze potwierdzenie
            if (op == 0 || op == 1) ackSeq = f.d[0] and 0x0F
            if (op == 1 || op == 3) { last = true; break }
        }
        val data = if (last && need >= 0 && out.size >= need) out.take(need).toIntArray() else null
        return Collected(data, last, ackSeq)
    }

    private fun frames(raw: String): List<Frame> =
        raw.uppercase().split('\r', '\n')
            .map { it.replace(" ", "").trim() }
            .filter { it.length >= 5 && it.length % 2 == 1 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
            .map { l -> Frame(l.substring(0, 3).toInt(16), IntArray((l.length - 3) / 2) { k -> l.substring(3 + k * 2, 5 + k * 2).toInt(16) }) }

    private fun hex(b: IntArray) = b.joinToString("") { "%02X".format(it) }
}
