package pl.mati.carlauncher.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.math.roundToInt

/**
 * ELM327 po Bluetooth Classic (SPP). Odpytuje standardowe PIDy OBD2 (mode 01).
 * Pod 2.0 TDI BKD: prędkość, obroty, MAP (doładowanie), płyn, obciążenie, baro, napięcie (AT RV).
 */
@SuppressLint("MissingPermission")
object ObdManager {

    enum class Status { OFF, CONNECTING, CONNECTED, ERROR }

    data class ObdData(
        val speed: Int? = null,
        val rpm: Int? = null,
        val coolant: Int? = null,
        val load: Int? = null,
        val mapKpa: Int? = null,
        val baroKpa: Int? = null,
        val voltage: Float? = null,
        /** Temperatura oleju: PID 5C albo blok pomiarowy VAG (zegary / silnik). */
        val oil: Int? = null,
        // tylko z radia (dekoder CAN)
        val outside: Int? = null,
        val fuelPct: Int? = null,
        val rangeKm: Int? = null,
        val odoKm: Int? = null,
        val fuelL: Int? = null,
    ) {
        /** Doładowanie względne w barach: MAP - ciśnienie atmosferyczne (domyślnie 101 kPa). */
        val boostBar: Float?
            get() = mapKpa?.let { ((it - (baroKpa ?: 101)) / 100f).coerceAtLeast(0f) }
    }

    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    val status = MutableStateFlow(Status.OFF)
    val data = MutableStateFlow(ObdData())
    val message = MutableStateFlow<String?>(null)
    /** Skąd jest temperatura oleju (opis do ustawień), null = jeszcze nie wiadomo. */
    val oilSource = MutableStateFlow<String?>(null)

    // ---------- podgląd danych z adaptera ----------

    /** Adapter: wersja (ATI) i protokół auta (ATDP). */
    data class AdapterInfo(val version: String? = null, val protocol: String? = null)
    val info = MutableStateFlow(AdapterInfo())
    /** PIDy mode 01, które auto obsługuje (z map 0100/0120/…). */
    val supported = MutableStateFlow<List<Int>>(emptyList())
    /** Podgląd otwarty: odpytuj wszystkie obsługiwane PIDy i zapisuj konsolę. */
    val explore = MutableStateFlow(false)
    /** Ostatnie surowe bajty każdego PID-u (do podglądu) i czas odczytu. */
    class PidRaw(val bytes: IntArray, val at: Long)
    val pidValues = MutableStateFlow<Map<Int, PidRaw>>(emptyMap())
    /** Konsola: ostatnie komendy i odpowiedzi ELM (tylko przy otwartym podglądzie). */
    val console = MutableStateFlow<List<String>>(emptyList())

    /** Ręczny odczyt bloku VAG z podglądu: moduł, blok, czy co chwilę (na żywo). */
    data class VagReq(val module: Int, val group: Int, val live: Boolean)
    class VagRead(val module: Int, val group: Int, val fields: List<VagKwp.Field>?, val error: String?, val at: Long)
    val vagReq = MutableStateFlow<VagReq?>(null)
    val vagResult = MutableStateFlow<VagRead?>(null)
    /** Wszystkie odczytane bloki w tym połączeniu („moduł/blok” → pola), także z szukania oleju. */
    val vagSeen = MutableStateFlow<Map<Pair<Int, Int>, List<VagKwp.Field>>>(emptyMap())

    private fun seen(module: Int, group: Int, f: List<VagKwp.Field>) {
        vagSeen.value = vagSeen.value + ((module to group) to f)
    }

    private fun addConsole(cmd: String, resp: String) {
        val r = resp.replace("\r", " ").replace('\r', ' ').replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        val t = String.format(java.util.Locale.US, "%tT", System.currentTimeMillis())
        console.value = (console.value + "$t  > $cmd   < ${r.ifEmpty { "(nic)" }}").takeLast(120)
    }

    /** Miejsce temperatury oleju w blokach VAG: moduł (adres VCDS), blok, pole (1–4). */
    private data class OilSrc(val module: Int, val group: Int, val field: Int) {
        fun key() = "%02X:%d:%d".format(module, group, field)
        fun label() = when (module) {
            0x17 -> "zegary (17)"
            0x01 -> "silnik (01)"
            else -> "moduł %02X".format(module)
        } + " · blok %03d, pole %d".format(group, field)

        companion object {
            fun parse(s: String?): OilSrc? = try {
                s?.split(':')?.takeIf { it.size == 3 }?.let { OilSrc(it[0].toInt(16), it[1].toInt(), it[2].toInt()) }
            } catch (_: Exception) { null }
        }
    }

    /**
     * Gdzie szukać, po kolei: zegary (czujnik poziomu/temperatury oleju G266 jest podłączony do zegarów
     * w PQ35 – Touran/Golf 5), potem bloki silnika z temperaturą oleju w innych sterownikach.
     */
    private val OIL_CANDIDATES = listOf(
        OilSrc(0x17, 50, 3),
        OilSrc(0x17, 3, 3),
        OilSrc(0x01, 29, 1),
        OilSrc(0x01, 134, 1),
        OilSrc(0x01, 7, 2),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile
    private var socket: BluetoothSocket? = null

    fun start(mac: String) {
        stop()
        job = scope.launch { runLoop(mac) }
    }

    fun stop() {
        job?.cancel()
        job = null
        closeSocket()
        status.value = Status.OFF
        message.value = null
        oilSource.value = null
        info.value = AdapterInfo()
        supported.value = emptyList()
        pidValues.value = emptyMap()
        vagSeen.value = emptyMap()
        vagResult.value = null
        data.value = ObdData()
    }

    private suspend fun runLoop(mac: String) {
        while (currentCoroutineContext().isActive) {
            try {
                status.value = Status.CONNECTING
                message.value = "Łączenie z ELM327…"
                val s = connect(mac)
                socket = s
                val io = ElmIo(s.inputStream, s.outputStream)
                io.tap = { c, r -> if (explore.value) addConsole(c, r) }
                initElm(io)
                status.value = Status.CONNECTED
                message.value = null
                poll(io)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status.value = Status.ERROR
                message.value = e.message ?: e.javaClass.simpleName
                data.value = ObdData()
            } finally {
                closeSocket()
            }
            delay(5000)
        }
    }

    private fun connect(mac: String): BluetoothSocket {
        @Suppress("DEPRECATION")
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: throw IOException("Brak Bluetooth")
        if (!adapter.isEnabled) throw IOException("Bluetooth wyłączony")
        val device = adapter.getRemoteDevice(mac)
        adapter.cancelDiscovery()

        val factories = listOf<() -> BluetoothSocket>(
            { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            {
                // Fallback dla chińskich klonów ELM327
                device.javaClass
                    .getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    .invoke(device, 1) as BluetoothSocket
            },
        )
        var last: Exception? = null
        for (factory in factories) {
            var s: BluetoothSocket? = null
            try {
                s = factory()
                s.connect()
                return s
            } catch (e: Exception) {
                last = e
                try { s?.close() } catch (_: Exception) {}
            }
        }
        throw IOException("Nie można połączyć z ELM327", last)
    }

    private fun closeSocket() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }

    private suspend fun initElm(io: ElmIo) {
        io.cmd("ATZ", 4000)
        delay(500)
        for (c in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP0")) {
            io.cmd(c)
        }
        // Pierwsze zapytanie wymusza wykrycie protokołu (SEARCHING...)
        val r = io.cmd("0100", 15000)
        val first = pidBytes(r, "00") ?: throw IOException("ECU nie odpowiada – włącz zapłon")
        // do podglądu: wersja adaptera, protokół, obsługiwane PIDy (mapy 0100, 0120, 0140…)
        try {
            info.value = AdapterInfo(
                io.cmd("ATI").lines().map { it.trim() }.lastOrNull { it.isNotEmpty() },
                io.cmd("ATDP").lines().map { it.trim() }.lastOrNull { it.isNotEmpty() },
            )
        } catch (_: IOException) {
        }
        val pids = ArrayList<Int>()
        var map = first
        var base = 0
        while (true) {
            for (i in 0 until 32) {
                val byte = map.getOrNull(i / 8) ?: 0
                if (byte and (0x80 shr (i % 8)) != 0) pids += base + i + 1
            }
            val next = base + 0x20
            if (next > 0xC0 || !pids.contains(next)) break
            map = try { pidBytes(io.cmd("01%02X".format(next)), "%02X".format(next)) } catch (_: IOException) { null } ?: break
            base = next
        }
        supported.value = pids.filter { it % 0x20 != 0 }
    }

    private suspend fun poll(io: ElmIo) {
        val failures = HashMap<String, Int>()
        var timeouts = 0
        var cycle = 0
        var d = ObdData()

        val raws = HashMap<Int, PidRaw>()
        var exploreIdx = 0
        var vagNext = 0L

        suspend fun query(pid: String): IntArray? {
            if ((failures[pid] ?: 0) >= 3) return null // PID nieobsługiwany – pomijamy
            return try {
                val bytes = pidBytes(io.cmd("01$pid"), pid)
                timeouts = 0
                failures[pid] = if (bytes == null) (failures[pid] ?: 0) + 1 else 0
                if (bytes != null && explore.value) raws[pid.toInt(16)] = PidRaw(bytes, System.currentTimeMillis())
                bytes
            } catch (e: IOException) {
                if (++timeouts >= 3) throw e
                null
            }
        }

        // temperatura oleju z bloków VAG (gdy auto nie ma PID 5C) – co 20 s, odczyt trwa ok. 1 s
        var oilSrc = OilSrc.parse(Prefs.obdOil.value)
        var oilSearched = false
        var oilFails = 0
        var oilAt = System.currentTimeMillis() + 3_000
        fun vlog(m: String) = Diag.log("OBD olej: $m")

        suspend fun vagOil(): Int? {
            val src = oilSrc
            if (src != null) {
                val t = VagKwp.readGroup(io, src.module, src.group) { if (oilFails == 0) vlog(it) }
                    ?.also { seen(src.module, src.group, it) }
                    ?.getOrNull(src.field - 1)?.tempC?.takeIf { it in -40.0..170.0 }
                if (t != null) {
                    oilFails = 0
                    oilSource.value = src.label()
                    return t.roundToInt()
                }
                if (++oilFails >= 5) {
                    // zapisane miejsce przestało działać – poszukaj od nowa
                    vlog("${src.label()} nie odpowiada – szukam od nowa")
                    oilSrc = null
                    Prefs.setObdOil(null)
                }
                return null
            }
            if (oilSearched) return null
            oilSearched = true
            oilSource.value = "szukam…"
            for (c in OIL_CANDIDATES) {
                val fields = VagKwp.readGroup(io, c.module, c.group) { vlog(it) } ?: continue
                seen(c.module, c.group, fields)
                vlog(c.label() + " → " + fields.joinToString(" | "))
                val t = fields.getOrNull(c.field - 1)?.tempC?.takeIf { it in -40.0..170.0 } ?: continue
                oilSrc = c
                Prefs.setObdOil(c.key())
                oilSource.value = c.label()
                Diag.log("OBD: temperatura oleju – ${c.label()} (${t.roundToInt()} °C)")
                return t.roundToInt()
            }
            oilSource.value = "nie znaleziono w zegarach ani w silniku"
            Diag.log("OBD: temperatury oleju nie znaleziono (szczegóły wyżej w dzienniku)")
            return null
        }

        while (currentCoroutineContext().isActive) {
            query("0D")?.let { d = d.copy(speed = it[0]) }
            query("0C")?.let { if (it.size >= 2) d = d.copy(rpm = (it[0] * 256 + it[1]) / 4) }
            query("0B")?.let { d = d.copy(mapKpa = it[0]) }

            if (cycle % 5 == 0) {
                query("05")?.let { d = d.copy(coolant = it[0] - 40) }
                query("04")?.let { d = d.copy(load = it[0] * 100 / 255) }
                try {
                    val rv = io.cmd("ATRV")
                    Regex("""\d+[.,]\d+""").find(rv)?.value
                        ?.replace(',', '.')?.toFloatOrNull()
                        ?.let { d = d.copy(voltage = it) }
                } catch (_: IOException) {
                }
            }
            if (cycle % 50 == 0) {
                query("33")?.let { d = d.copy(baroKpa = it[0]) }
            }
            // olej: najpierw standardowy PID 5C; gdy auto go nie ma – bloki VAG (jak w VCDS)
            if (cycle % 25 == 0 && (failures["5C"] ?: 0) < 3) {
                query("5C")?.let { d = d.copy(oil = it[0] - 40); oilSource.value = "OBD2 (PID 5C)" }
            } else if ((failures["5C"] ?: 0) >= 3 && System.currentTimeMillis() >= oilAt) {
                val t = vagOil()
                if (t != null) d = d.copy(oil = t)
                oilAt = System.currentTimeMillis() + 20_000
            }

            // podgląd: po kolei pozostałe obsługiwane PIDy (2 na obieg), żeby widzieć wszystko z auta
            if (explore.value) {
                val all = supported.value.filter { it !in REGULAR }
                repeat(minOf(2, all.size)) {
                    val p = all[exploreIdx++ % all.size]
                    query("%02X".format(p))
                }
                pidValues.value = HashMap(raws)
                // ręczny odczyt bloku VAG
                val vr = vagReq.value
                if (vr != null && System.currentTimeMillis() >= vagNext) {
                    var err: String? = null
                    val f = VagKwp.readGroup(io, vr.module, vr.group) { err = it }
                    if (f != null) seen(vr.module, vr.group, f)
                    vagResult.value = VagRead(vr.module, vr.group, f, if (f == null) (err ?: "brak odpowiedzi") else null, System.currentTimeMillis())
                    if (!vr.live) { if (vagReq.value == vr) vagReq.value = null } else vagNext = System.currentTimeMillis() + 1500
                }
            } else if (raws.isNotEmpty()) {
                raws.clear()
            }

            data.value = d
            cycle++
            delay(40)
        }
    }

    /** Wyciąga bajty danych z odpowiedzi "41 xx AA BB ..." (spacje wyłączone przez ATS0). */
    private fun pidBytes(raw: String, pid: String): IntArray? {
        val up = raw.uppercase()
        if (listOf("NO DATA", "ERROR", "UNABLE", "STOPPED", "?").any { up.contains(it) }) return null
        val header = "41$pid"
        val lines = up.replace("SEARCHING...", "")
            .split('\r', '\n')
            .map { it.replace(" ", "").trim() }
            .filter { it.isNotEmpty() }
        for (line in lines) {
            val i = line.indexOf(header)
            if (i < 0) continue
            val hex = line.substring(i + header.length).filter { it in '0'..'9' || it in 'A'..'F' }
            val n = hex.length / 2
            if (n == 0) continue
            return IntArray(n) { hex.substring(it * 2, it * 2 + 2).toInt(16) }
        }
        return null
    }

    /** PIDy odpytywane zawsze (reszta tylko w podglądzie). */
    private val REGULAR = setOf(0x0D, 0x0C, 0x0B, 0x05, 0x04, 0x33, 0x5C)

    internal class ElmIo(private val input: InputStream, private val output: OutputStream) {
        /** Podgląd komend i odpowiedzi (konsola). */
        var tap: ((String, String) -> Unit)? = null

        suspend fun cmd(command: String, timeoutMs: Long = 2500): String {
            try {
                val r = raw(command, timeoutMs)
                tap?.invoke(command, r)
                return r
            } catch (e: IOException) {
                tap?.invoke(command, "!! ${e.message}")
                throw e
            }
        }

        private suspend fun raw(command: String, timeoutMs: Long): String {
            while (input.available() > 0) input.read()
            output.write("$command\r".toByteArray(Charsets.US_ASCII))
            output.flush()
            val sb = StringBuilder()
            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                if (input.available() > 0) {
                    val b = input.read()
                    if (b < 0) throw IOException("Połączenie zerwane")
                    val ch = b.toChar()
                    if (ch == '>') return sb.toString()
                    sb.append(ch)
                } else {
                    delay(5)
                }
            }
            throw IOException("Brak odpowiedzi na $command")
        }
    }
}
