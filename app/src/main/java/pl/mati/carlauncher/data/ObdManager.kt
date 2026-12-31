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
    /** Kiedy ostatnio przyszła odpowiedź na PID („05”, „0B”…) i napięcie („RV”) – [data] trzyma ostatnią wartość także po przerwie. */
    val readAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Pedał gazu w % (PID 49), tylko w aucie, które go podaje. */
    @Volatile var pedal: Int? = null

    /** Czy wartość [pid] ma najwyżej [ms] milisekund. */
    fun fresh(pid: String, ms: Long): Boolean = System.currentTimeMillis() - (readAt[pid] ?: 0L) <= ms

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

    /**
     * Odczyt bloków VAG z podglądu: moduł, bloki (po kolei w jednym kanale), [live] – w kółko
     * aż do zmiany, [scan] – przegląd wszystkich (pomija nieistniejące, pokazuje postęp).
     */
    data class VagReq(val module: Int, val groups: List<Int>, val live: Boolean, val scan: Boolean = false)
    /** Skanowanie: (zrobione, wszystkie, znalezione). */
    val vagProgress = MutableStateFlow<Triple<Int, Int, Int>?>(null)

    /** Dane auta z OBD2: VIN, nazwa sterownika, numery kalibracji, kody błędów (zapisane i oczekujące). */
    class CarInfo(
        val vin: String?, val ecu: String?, val calIds: List<String>,
        val dtc: List<String>, val pending: List<String>, val at: Long, val note: String? = null,
    )
    val carInfo = MutableStateFlow<CarInfo?>(null)
    /** 1 = odczytaj dane auta i błędy, 2 = skasuj błędy (OBD2 04) i odczytaj od nowa. */
    val infoReq = MutableStateFlow(0)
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
        // zegary PQ35 (Touran 1T, Golf V): blok 003 = płyn, paliwo, czujnik paliwa, olej
        OilSrc(0x17, 3, 4),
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
        vagProgress.value = null
        carInfo.value = null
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
                // w dzienniku: dlaczego rozłączyło (do diagnozy)
                Diag.log("OBD: rozłączono – ${e.message ?: e.javaClass.simpleName}" + (e.cause?.message?.let { " ($it)" } ?: ""))
            } finally {
                closeSocket()
            }
            delay(3000)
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
        // linia K: agresywne dopasowanie czasu odpowiedzi – krótsze czekanie na koniec odpowiedzi
        if (isKline()) try { io.cmd("ATAT2") } catch (_: IOException) {}
    }

    private suspend fun poll(io: ElmIo) {
        val failures = HashMap<String, Int>()
        var timeouts = 0
        var cycle = 0
        var d = ObdData()
        var speedAt = 0L
        var rpmAt = 0L

        val raws = HashMap<Int, PidRaw>()
        var exploreIdx = 0

        readAt.clear()
        pedal = null
        var busErrs = 0
        // „01xx1” – ELM wraca po pierwszej odpowiedzi zamiast czekać na kolejne sterowniki (dużo szybciej);
        // stare klony tego nie znają („?”) – wtedy zwykłe zapytania
        var single = true
        var recoverFails = 0
        var afterVag = false
        var vagBreaks = 0

        /**
         * ECU przestało odpowiadać (najczęściej linia K po odczycie bloków VAG albo zerwana sesja) –
         * zamiast od razu rozłączać Bluetooth: zamknij protokół i zainicjuj magistralę od nowa.
         */
        suspend fun recover(reason: String): Boolean {
            Diag.log("OBD: $reason – inicjuję ECU od nowa (bez rozłączania)")
            if (afterVag) vagBreaks++
            return try {
                delay(300)
                io.cmd("ATPC")
                delay(300)
                val ok = pidBytes(io.cmd("0100", 10_000), "00") != null
                if (ok) { recoverFails = 0; Diag.log("OBD: ECU znów odpowiada") }
                ok
            } catch (e: IOException) {
                if (e.message?.startsWith("Brak odpowiedzi") != true) throw e
                false
            }
        }

        suspend fun query(pid: String): IntArray? {
            // PID nieobsługiwany – pomijamy; prędkości i obrotów nigdy na stałe (chwilowe NO DATA po odczycie
            // bloków VAG / przy zrywaniu magistrali zamrażało prędkość na ostatniej wartości na całą jazdę)
            if ((failures[pid] ?: 0) >= 3 && pid !in CORE_PIDS) return null
            val raw = try {
                // linia K jest wolna, a po przerwie ELM sam robi inicjalizację magistrali – dłuższy czas
                val r = io.cmd(if (single) "01${pid}1" else "01$pid", if (isKline()) 4500 else 2500)
                if (single && r.trim().trimEnd('>').trim() == "?") { single = false; Diag.log("OBD: adapter bez skróconych zapytań"); io.cmd("01$pid", if (isKline()) 4500 else 2500) } else r
            } catch (e: IOException) {
                // zerwany Bluetooth – od razu łączymy od nowa; brak odpowiedzi – najpierw próba ratunku
                if (e.message?.startsWith("Brak odpowiedzi") != true) throw e
                if (++timeouts >= 2) {
                    timeouts = 0
                    if (!recover("brak odpowiedzi na 01$pid") && ++recoverFails >= 2) throw e
                }
                return null
            }
            timeouts = 0
            val bytes = pidBytes(raw, pid)
            if (bytes == null) {
                val up = raw.uppercase()
                // błąd magistrali to nie „PID nieobsługiwany” – nie wyłączaj prędkości / obrotów na stałe
                if (BUS_ERR.any { up.contains(it) } && !up.contains("NO DATA")) {
                    if (++busErrs >= 3) {
                        busErrs = 0
                        if (!recover("błąd magistrali (${up.replace(Regex("\\s+"), " ").trim().take(30)})") && ++recoverFails >= 2) throw IOException("ECU nie odpowiada")
                    }
                } else {
                    failures[pid] = (failures[pid] ?: 0) + 1
                }
                return null
            }
            failures[pid] = 0
            readAt[pid] = System.currentTimeMillis()
            busErrs = 0
            recoverFails = 0
            afterVag = false
            if (explore.value) raws[pid.toInt(16)] = PidRaw(bytes, System.currentTimeMillis())
            return bytes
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
            // jedno połączenie na sterownik (na linii K każde łączenie trwa kilka sekund)
            for ((module, cands) in OIL_CANDIDATES.groupBy { it.module }) {
                val sess = VagKwp.Session.open(io, module) { vlog(it) } ?: continue
                try {
                    for (c in cands) {
                        val fields = (sess.read(c.group) as? VagKwp.Read.Ok)?.fields ?: continue
                        seen(c.module, c.group, fields)
                        vlog(c.label() + " → " + fields.joinToString(" | "))
                        val t = fields.getOrNull(c.field - 1)?.tempC?.takeIf { it in -40.0..170.0 } ?: continue
                        oilSrc = c
                        Prefs.setObdOil(c.key())
                        oilSource.value = c.label()
                        Diag.log("OBD: temperatura oleju – ${c.label()} (${t.roundToInt()} °C)")
                        return t.roundToInt()
                    }
                } finally {
                    sess.close()
                }
            }
            oilSource.value = "nie znaleziono w zegarach ani w silniku"
            Diag.log("OBD: temperatury oleju nie znaleziono (szczegóły wyżej w dzienniku)")
            return null
        }

        while (currentCoroutineContext().isActive) {
            // prędkość i obroty w każdym obiegu (płynne wskazania), doładowanie co drugi
            query("0D")?.let { d = d.copy(speed = it[0]); speedAt = System.currentTimeMillis() }
            query("0C")?.let { if (it.size >= 2) { d = d.copy(rpm = (it[0] * 256 + it[1]) / 4); rpmAt = System.currentTimeMillis() } }
            // brak świeżej odpowiedzi – nie pokazuj starej wartości jako aktualnej (ADAS bierze wtedy GPS)
            val nowMs = System.currentTimeMillis()
            if (d.speed != null && nowMs - speedAt > STALE_MS) d = d.copy(speed = null)
            if (d.rpm != null && nowMs - rpmAt > STALE_MS) d = d.copy(rpm = null)
            data.value = d
            if (cycle % 2 == 0) {
                query("0B")?.let { d = d.copy(mapKpa = it[0]) }
                // alarm „brak doładowania”: gaz musi być z tej samej chwili co ciśnienie
                if (CarAlarms.wantsPedal() && (d.rpm ?: 0) >= 1900) {
                    if (!isKline() && 0x49 in supported.value) query("49")?.let { pedal = it[0] * 100 / 255 }
                    if (cycle % 5 != 0) query("04")?.let { d = d.copy(load = it[0] * 100 / 255) }
                }
            }

            if (cycle % 5 == 0) {
                query("05")?.let { d = d.copy(coolant = it[0] - 40) }
                query("04")?.let { d = d.copy(load = it[0] * 100 / 255) }
                try {
                    val rv = io.cmd("ATRV")
                    Regex("""\d+[.,]\d+""").find(rv)?.value
                        ?.replace(',', '.')?.toFloatOrNull()
                        ?.let { d = d.copy(voltage = it); readAt["RV"] = System.currentTimeMillis() }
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
                if (t != null) { d = d.copy(oil = t); readAt["5C"] = System.currentTimeMillis() }
                afterVag = true
                // linia K: każde połączenie ze sterownikiem to kilka sekund bez zwykłego OBD – co 5 min
                oilAt = System.currentTimeMillis() + if (isKline()) 300_000 else 20_000
                // gdy po odczycie oleju ECU dwa razy przestało odpowiadać – na tej jeździe bez oleju z VAG
                if (isKline() && vagBreaks >= 2) {
                    oilAt = Long.MAX_VALUE
                    oilSource.value = "wstrzymane – psuło połączenie na linii K"
                    Diag.log("OBD: odczyt oleju z VAG przerywał połączenie na linii K – wyłączony do następnego połączenia")
                }
            }

            // podgląd: po kolei pozostałe obsługiwane PIDy (2 na obieg), żeby widzieć wszystko z auta
            if (explore.value) {
                val all = supported.value.filter { it !in REGULAR }
                repeat(minOf(2, all.size)) {
                    val p = all[exploreIdx++ % all.size]
                    query("%02X".format(p))
                }
                pidValues.value = HashMap(raws)
                // dane auta i kody błędów (raz po otwarciu podglądu albo na żądanie)
                val ir = infoReq.value
                if (ir != 0 || carInfo.value == null) {
                    infoReq.value = 0
                    carInfo.value = readCarInfo(io, clear = ir == 2)
                }
                // bloki VAG – zwykłe OBD stoi, dopóki trwa odczyt / podgląd na żywo
                vagReq.value?.let { runVag(io, it) }
            } else if (raws.isNotEmpty()) {
                raws.clear()
            }

            data.value = d
            cycle++
            if (!isKline()) delay(20)
        }
    }

    /** Bloki VAG w jednym otwartym kanale (szybko); kanał zerwany – otwiera od nowa. */
    private suspend fun runVag(io: ElmIo, vr: VagReq) {
        var err: String? = null
        val log: (String) -> Unit = { err = it }
        fun alive() = vagReq.value == vr && explore.value
        var s = VagKwp.Session.open(io, vr.module, log)
        if (s == null) {
            vagResult.value = VagRead(vr.module, vr.groups.firstOrNull() ?: 0, null, err ?: "sterownik nie odpowiada", System.currentTimeMillis())
            if (vagReq.value == vr) vagReq.value = null
            return
        }
        var found = 0
        var fails = 0
        try {
            do {
                for ((i, g) in vr.groups.withIndex()) {
                    if (!alive()) return
                    if (vr.scan) vagProgress.value = Triple(i, vr.groups.size, found)
                    when (val r = s!!.read(g)) {
                        is VagKwp.Read.Ok -> {
                            fails = 0
                            if (r.fields.isNotEmpty()) { seen(vr.module, g, r.fields); found++ }
                            if (!vr.scan) vagResult.value = VagRead(vr.module, g, r.fields, null, System.currentTimeMillis())
                        }
                        is VagKwp.Read.Missing -> {
                            fails = 0
                            if (!vr.scan) vagResult.value = VagRead(vr.module, g, null, "sterownik nie ma bloku %03d".format(g), System.currentTimeMillis())
                        }
                        VagKwp.Read.Fail -> {
                            // kanał zerwany – otwórz od nowa (najwyżej 3 razy pod rząd)
                            s.close()
                            if (++fails > 3) {
                                vagResult.value = VagRead(vr.module, g, null, err ?: "sterownik przestał odpowiadać", System.currentTimeMillis())
                                return
                            }
                            s = VagKwp.Session.open(io, vr.module, log) ?: run {
                                vagResult.value = VagRead(vr.module, g, null, err ?: "sterownik nie odpowiada", System.currentTimeMillis())
                                return
                            }
                        }
                    }
                }
            } while (vr.live && alive())
            if (vr.scan) vagProgress.value = Triple(vr.groups.size, vr.groups.size, found)
        } finally {
            s?.close()
            if (!vr.live && vagReq.value == vr) vagReq.value = null
        }
    }

    /** Odpowiedzi ELM na zapytanie OBD2 – każda wiadomość osobno (także wieloramkowe „0: 1: 2:”). */
    private fun messages(raw: String): List<IntArray> {
        val up = raw.uppercase()
        if (listOf("NO DATA", "ERROR", "UNABLE", "STOPPED", "?").any { up.contains(it) }) return emptyList()
        val out = ArrayList<IntArray>()
        var cur: StringBuilder? = null
        fun flush() { cur?.let { if (it.length >= 2) out += hexBytes(it.toString()) }; cur = null }
        for (line in up.replace("SEARCHING...", "").split('\r', '\n').map { it.replace(" ", "").trim() }.filter { it.isNotEmpty() }) {
            val c = line.indexOf(':')
            when {
                c in 1..2 -> {
                    // ramka wieloramkowej odpowiedzi: „0:” zaczyna nową wiadomość
                    if (line.substring(0, c) == "0") flush()
                    if (cur == null) cur = StringBuilder()
                    cur!!.append(line.substring(c + 1))
                }
                line.length <= 3 -> flush() // sama długość przed ramkami (np. „014”)
                else -> { flush(); out += hexBytes(line) }
            }
        }
        flush()
        return out
    }

    private fun hexBytes(h: String): IntArray {
        val clean = h.filter { it in '0'..'9' || it in 'A'..'F' }
        return IntArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16) }
    }

    private fun ascii(b: List<Int>) = b.filter { it in 0x20..0x7E }.map { it.toChar() }.joinToString("").trim()

    /** Kod błędu OBD2 z dwóch bajtów (np. 01 33 → P0133). */
    private fun dtc(b0: Int, b1: Int) = "%c%d%X%02X".format("PCBU"[b0 shr 6], (b0 shr 4) and 3, b0 and 0xF, b1)

    private fun dtcs(msgs: List<IntArray>, mode: Int): List<String> {
        val out = LinkedHashSet<String>()
        for (m in msgs) {
            if (m.isEmpty() || m[0] != mode) continue
            // CAN: drugi bajt = liczba kodów
            val start = if (m.size >= 2 && (m.size - 2) == m[1] * 2) 2 else 1
            var i = start
            while (i + 1 < m.size) {
                if (m[i] != 0 || m[i + 1] != 0) out += dtc(m[i], m[i + 1])
                i += 2
            }
        }
        return out.toList()
    }

    private suspend fun readCarInfo(io: ElmIo, clear: Boolean): CarInfo {
        var note: String? = null
        if (clear) {
            note = try {
                if (io.cmd("04", 5000).uppercase().replace(" ", "").contains("44")) "Błędy skasowane" else "Sterownik nie skasował błędów (włącz zapłon, zgaś silnik)"
            } catch (e: IOException) { "Kasowanie: ${e.message}" }
        }
        suspend fun ask(c: String) = try { messages(io.cmd(c, 5000)) } catch (_: IOException) { emptyList() }
        val vin = ask("0902").firstOrNull { it.size > 3 && it[0] == 0x49 && it[1] == 0x02 }?.let { ascii(it.drop(3)).takeLast(17) }
        val ecu = ask("090A").firstOrNull { it.size > 3 && it[0] == 0x49 && it[1] == 0x0A }?.let { ascii(it.drop(3)).trim('-', ' ') }
        val cal = ask("0904").filter { it.size > 3 && it[0] == 0x49 && it[1] == 0x04 }
            .flatMap { m -> m.drop(3).chunked(16).map { ascii(it) } }.filter { it.isNotEmpty() }
        val stored = dtcs(ask("03"), 0x43)
        val pending = dtcs(ask("07"), 0x47)
        return CarInfo(vin?.ifEmpty { null }, ecu?.ifEmpty { null }, cal, stored, pending, System.currentTimeMillis(), note)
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

    /** Auto rozmawia po linii K (ISO 9141 / 14230), nie po CAN. */
    fun isKline(): Boolean = info.value.protocol?.let { it.contains("9141") || it.contains("14230") || it.contains("KWP") } == true

    /** Odpowiedzi ELM327 oznaczające chwilowy błąd magistrali (nie brak PIDu). */
    private val BUS_ERR = listOf("BUS INIT", "BUSERROR", "BUS ERROR", "CAN ERROR", "FB ERROR", "DATA ERROR", "ERROR", "STOPPED", "UNABLE", "BUS BUSY")
    private val CORE_PIDS = setOf("0D", "0C")
    /** po tylu ms bez odpowiedzi prędkość / obroty uznajemy za nieaktualne */
    private const val STALE_MS = 8000L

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
