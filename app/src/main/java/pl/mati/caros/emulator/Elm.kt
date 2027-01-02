package pl.mati.caros.emulator

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Udawany adapter ELM327: odpowiada na te same komendy, co prawdziwy (127.0.0.1:35000). */
class Elm(private val e: Engine) {
    @Volatile private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null

    fun start() {
        if (server != null) return
        thread(name = "elm", isDaemon = true) {
            while (!off) {
                try {
                    val s = ServerSocket(35000, 1, InetAddress.getByName("127.0.0.1")); server = s
                    while (true) {
                        val c = s.accept()
                        try { client?.close() } catch (_: Exception) {}
                        client = c
                        thread(isDaemon = true) { try { talk(c) } catch (_: Exception) {} finally { try { c.close() } catch (_: Exception) {} } }
                    }
                } catch (_: Exception) {
                    if (!off) Thread.sleep(3000)
                }
            }
        }
    }

    @Volatile private var off = false
    fun stop() { off = true; drop(); try { server?.close() } catch (_: Exception) {} }

    /** Wyjęty adapter: połączenie znika w środku rozmowy. */
    fun drop() { try { client?.close() } catch (_: Exception) {} }

    private fun talk(c: Socket) {
        c.tcpNoDelay = true
        val i = c.getInputStream(); val o = c.getOutputStream()
        var echo = true
        val sb = StringBuilder()
        while (true) {
            val b = i.read(); if (b < 0) return
            if (b != 13) { if (b > 31) sb.append(b.toChar()); continue }
            val raw = sb.toString(); sb.setLength(0)
            val cmd = raw.uppercase().replace(" ", "")
            if (cmd == "ATZ") echo = true
            // prawdziwy adapter po Bluetooth też nie odpowiada natychmiast
            Thread.sleep(if (cmd.startsWith("AT")) 10 else 35)
            val r = answer(cmd)
            o.write(((if (echo) "$raw\r" else "") + r.joinToString("\r") + "\r\r>").toByteArray(Charsets.US_ASCII)); o.flush()
            if (cmd == "ATE0") echo = false
        }
    }

    fun answer(cmd: String): List<String> {
        if (cmd.startsWith("AT")) return listOf(
            when (cmd) {
                "ATZ", "ATI" -> "ELM327 v1.5"
                "ATDP" -> "AUTO, ISO 15765-4 (CAN 11/500)"
                "ATDPN" -> "A6"
                "ATRV" -> String.format(Locale.US, "%.1fV", e.volt)
                else -> "OK"
            },
        )
        if (cmd.isEmpty() || cmd.any { it !in '0'..'9' && it !in 'A'..'F' }) return listOf("?")
        if (!e.ignition) return listOf("UNABLE TO CONNECT")
        val codes = e.codes()
        return when {
            cmd.startsWith("01") && cmd.length >= 4 -> pid(cmd.substring(2, 4).toInt(16))?.let { listOf("41" + cmd.substring(2, 4) + it) } ?: listOf("NO DATA")
            cmd == "03" -> listOf("43%02X".format(codes.size) + codes.joinToString(""))
            cmd == "07" -> listOf("4700")
            cmd == "04" -> { e.fault = false; listOf("44") }
            cmd == "0902" -> multi("490201" + hex("WVGZZZ1TZ5W123456"))
            cmd == "090A" -> multi("490A01" + hex("ECM-EmulatorCAROS".padEnd(20, '-')))
            else -> listOf("NO DATA")
        }
    }

    private fun hex(s: String) = s.map { "%02X".format(it.code) }.joinToString("")

    private fun multi(h: String): List<String> {
        val out = arrayListOf("%03X".format(h.length / 2), "0:" + h.take(12))
        h.drop(12).chunked(14).forEachIndexed { i, p -> out += "%X:%s".format((i + 1) and 15, p.padEnd(14, '0')) }
        return out
    }

    private val pids = listOf(0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x1C, 0x1F, 0x20, 0x2F, 0x33, 0x40, 0x42, 0x46, 0x5C)

    private fun pid(p: Int): String? {
        fun b(v: Double) = "%02X".format(v.roundToInt().coerceIn(0, 255))
        fun w(v: Double) = "%04X".format(v.roundToInt().coerceIn(0, 65535))
        if (p % 0x20 == 0 && (p == 0 || p in pids)) {
            var m = 0L
            for (x in pids) if (x in p + 1..p + 32) m = m or (1L shl (32 - (x - p)))
            return "%08X".format(m)
        }
        if (p !in pids) return null
        return when (p) {
            0x04 -> b(e.load * 2.55); 0x05 -> b(e.coolant + 40); 0x0B -> b(e.mapKpa); 0x0C -> w(e.rpm * 4); 0x0D -> b(e.speed)
            0x0F -> b(e.outside + 52); 0x10 -> w(e.rpm / 2000 * e.mapKpa * 45); 0x11 -> b(e.load * 2.2); 0x1C -> "06"; 0x1F -> w(e.runtime)
            0x2F -> b(e.fuel * 2.55); 0x33 -> "64"; 0x42 -> w(e.volt * 1000); 0x46 -> b(e.outside + 40); 0x5C -> b(e.oil + 40)
            else -> null
        }
    }
}
