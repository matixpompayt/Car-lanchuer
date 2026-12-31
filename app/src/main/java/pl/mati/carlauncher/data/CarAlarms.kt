package pl.mati.carlauncher.data

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import pl.mati.caros.core.CarAlarm
import pl.mati.caros.core.CarAlarm.Kind
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Alarmy auta w CAR OS: co sekundę świeże odczyty z adaptera OBD → [CarAlarm.Engine] → czerwony ekran na 10 s,
 * potem pasek, sygnał i głos, wiadomość do CAR OS Connect i wpis w historii. Pracuje w tle, także gdy na ekranie
 * jest inna aplikacja (wtedy alarm otwiera się nad nią i sam znika).
 */
object CarAlarms {

    /** Alarm na ekranie; [demo] = próbny z ustawień. */
    data class Shown(val kind: Kind, val value: Float, val worst: Float, val limit: Float, val since: Long, val demo: Boolean = false)

    /** Wpis historii – to, co mechanik chce wiedzieć. */
    data class Entry(
        val time: Long, val kind: Kind, val worst: Float, val limit: Float, val seconds: Int,
        val speed: Int?, val rpm: Int?, val coolant: Int?, val voltage: Float?, val boost: Float?, val odo: Int?,
    ) {
        fun toJson(): JSONObject = JSONObject().put("t", time).put("k", kind.id).put("w", worst.toDouble()).put("l", limit.toDouble()).put("d", seconds).also { o ->
            speed?.let { o.put("s", it) }; rpm?.let { o.put("r", it) }; coolant?.let { o.put("c", it) }
            voltage?.let { o.put("v", it.toDouble()) }; boost?.let { o.put("b", it.toDouble()) }; odo?.let { o.put("o", it) }
        }

        companion object {
            fun from(o: JSONObject): Entry? {
                fun i(k: String) = if (o.has(k)) o.optInt(k) else null
                fun f(k: String) = if (o.has(k)) o.optDouble(k).toFloat() else null
                return Entry(
                    o.optLong("t"), Kind.of(o.optString("k")) ?: return null, f("w") ?: return null, f("l") ?: 0f, o.optInt("d"),
                    i("s"), i("r"), i("c"), f("v"), f("b"), i("o"),
                )
            }
        }
    }

    const val FULL_MS = 10_000L
    /** Ten sam alarm nie zajmuje całego ekranu częściej niż co 10 min (przegrzanie – co 2 min, dopóki trwa). */
    private const val QUIET_MS = 10 * 60_000L
    private const val HOT_AGAIN_MS = 2 * 60_000L

    /** Trwające alarmy, od najważniejszego. */
    val active = MutableStateFlow<List<Shown>>(emptyList())
    /** Alarm na cały ekran (null = zwinięty do paska albo nic się nie dzieje). */
    val full = MutableStateFlow<Shown?>(null)
    val fullUntil = MutableStateFlow(0L)
    val history = MutableStateFlow<List<Entry>>(emptyList())
    /** Czego się nauczył (do ustawień). */
    val learned = MutableStateFlow(CarAlarm.Learned())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var app: Context? = null
    private var started = false
    private val engine = CarAlarm.Engine()
    private val lastFull = HashMap<Kind, Long>()
    private val lastFullValue = HashMap<Kind, Float>()
    private val queue = LinkedHashSet<Kind>()
    @Volatile private var demo: Shown? = null
    @Volatile private var demoUntil = 0L
    private var savedAt = 0L
    private var savedBoost = 0f
    private var lastRun = 0L
    private var chargeFault = false

    fun start(ctx: Context) {
        if (started) return
        started = true
        app = ctx.applicationContext
        load()
        scope.launch {
            while (isActive) {
                try { tick() } catch (e: Exception) { Diag.log("Alarmy auta: $e") }
                delay(1000)
            }
        }
    }

    private fun on(k: Kind) = Prefs.alarmsOn.value && k.id !in Prefs.alarmsOff.value

    /** Adapter ma częściej pytać o gaz i obciążenie (tylko gdy alarm doładowania jest włączony). */
    fun wantsPedal(): Boolean = started && on(Kind.BOOST)

    // ---------------- wykrywanie ----------------

    private fun sample(now: Long): CarAlarm.Sample {
        val m = ObdManager
        if (m.status.value != ObdManager.Status.CONNECTED) return CarAlarm.Sample(now)
        val d = m.data.value
        val k = m.isKline()
        return CarAlarm.Sample(
            now, rpm = d.rpm, speed = d.speed,
            coolant = d.coolant?.takeIf { m.fresh("05", 30_000) },
            // olej z bloków VAG na linii K czytany co 5 min
            oil = d.oil?.takeIf { m.fresh("5C", if (k) 330_000 else 60_000) },
            load = d.load?.takeIf { m.fresh("04", if (k) 3_500 else 2_000) },
            pedal = m.pedal?.takeIf { m.fresh("49", 2_000) },
            boost = d.boostBar?.takeIf { m.fresh("0B", if (k) 4_000 else 2_000) },
            voltage = d.voltage?.takeIf { m.fresh("RV", 20_000) },
        )
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val s = sample(now)
        // nowa jazda po co najmniej 5 minutach bez pracy silnika
        if ((s.rpm ?: 0) >= 500) {
            if (lastRun > 0 && now - lastRun > 5 * 60_000L) rollDrive()
            lastRun = now
        }
        engine.learned = engine.learned.copy(charge = usualCharge())
        val cfg = CarAlarm.Config(
            coolantLimit = Prefs.alarmCoolant.value, oilLimit = Prefs.alarmOil.value, diesel = Prefs.profile.value.isDiesel,
            slow = ObdManager.isKline(), on = Kind.entries.filter { on(it) }.toSet(),
        )
        val r = engine.step(s, cfg)
        learned.value = engine.learned
        for (a in r.started) begin(a, s, now)
        for (a in r.ended) finish(a, now)
        // przegrzanie dalej rośnie albo trwa – przypomnij jeszcze raz na całym ekranie
        r.active.firstOrNull { it.kind == Kind.HEAT }?.let { a ->
            val running = (s.rpm ?: 0) > 300
            val grew = a.value >= (lastFullValue[Kind.HEAT] ?: a.value) + 5
            if (running && full.value?.kind != Kind.HEAT && (grew || now - (lastFull[Kind.HEAT] ?: now) > HOT_AGAIN_MS)) queue += Kind.HEAT
        }
        if (demo != null && now > demoUntil) demo = null
        val list = r.active.map { Shown(it.kind, it.value, it.worst, it.limit, it.since) }
        active.value = if (list.isEmpty()) listOfNotNull(demo) else list
        showNext(now)
        saveLearned(now)
    }

    /** Kto ma teraz cały ekran: najważniejszy z czekających, ważniejszy przerywa mniej ważnego. */
    private fun showNext(now: Long) {
        val cur = full.value
        val live = active.value
        if (cur != null) {
            val same = live.firstOrNull { it.kind == cur.kind && it.demo == cur.demo }
            if (same == null || now >= fullUntil.value) full.value = null else if (same != cur) full.value = same
        }
        queue.removeAll { k -> live.none { it.kind == k } }
        val next = queue.minByOrNull { it.ordinal } ?: return
        val now1 = full.value
        if (now1 != null && (now1.kind == next || now1.kind.ordinal < next.ordinal)) { if (now1.kind == next) queue.remove(next); return }
        if (now1 != null) queue += now1.kind
        queue.remove(next)
        live.firstOrNull { it.kind == next }?.let { open(it, now, sound = true) }
    }

    private fun open(a: Shown, now: Long, sound: Boolean) {
        fullUntil.value = now + FULL_MS
        full.value = a
        if (!a.demo) { lastFull[a.kind] = now; lastFullValue[a.kind] = a.value }
        if (sound) alert(a.kind)
        overOtherApp()
    }

    private fun begin(a: CarAlarm.Active, s: CarAlarm.Sample, now: Long) {
        Diag.log("ALARM: ${a.kind.title} – ${format(a.kind, a.value)} (granica ${format(a.kind, a.limit)})")
        if (a.kind == Kind.CHARGE) chargeFault = true
        demo = null
        if (full.value?.demo == true) full.value = null
        val again = now - (lastFull[a.kind] ?: 0L) < QUIET_MS
        if (!again || a.kind == Kind.HEAT || a.kind == Kind.OIL) queue += a.kind
        val old = history.value.firstOrNull { it.kind == a.kind }
        // ten sam alarm wrócił po chwili – jeden wpis, jedno powiadomienie
        if (old == null || now - (old.time + old.seconds * 1000L) > QUIET_MS) {
            val odo = if (ServiceRepository.odometerSet.value) ServiceRepository.odometerKm.value.roundToInt() else null
            history.value = (listOf(Entry(now, a.kind, a.value, a.limit, 0, s.speed, s.rpm, s.coolant, s.voltage, s.boost, odo)) + history.value).take(50)
            saveHistory()
            ConnectRepository.publishAlarm(a, s.speed)
        }
    }

    private fun finish(a: CarAlarm.Active, now: Long) {
        Diag.log("Koniec alarmu: ${a.kind.title} – najgorzej ${format(a.kind, a.worst)}")
        val i = history.value.indexOfFirst { it.kind == a.kind }
        if (i < 0) return
        val e = history.value[i]
        val worst = if (a.kind == Kind.CHARGE || a.kind == Kind.BOOST) min(e.worst, a.worst) else maxOf(e.worst, a.worst)
        history.value = history.value.toMutableList().also { it[i] = e.copy(worst = worst, seconds = ((now - e.time) / 1000).toInt()) }
        saveHistory()
    }

    // ---------------- z ekranu ----------------

    /** Zwiń do paska. */
    fun collapse() { full.value = null }

    /** Pasek dotknięty – znowu cały ekran. */
    fun expand(k: Kind) {
        val a = active.value.firstOrNull { it.kind == k } ?: return
        fullUntil.value = System.currentTimeMillis() + FULL_MS
        full.value = a
    }

    /** Próbny alarm z ustawień: bez historii i bez powiadomienia w telefonie. */
    fun preview(k: Kind) {
        if (active.value.any { !it.demo }) return
        val l = learned.value
        val (v, lim) = when (k) {
            Kind.HEAT -> Prefs.alarmCoolant.value + 4f to Prefs.alarmCoolant.value.toFloat()
            Kind.OIL -> Prefs.alarmOil.value + 3f to Prefs.alarmOil.value.toFloat()
            Kind.CHARGE -> 11.9f to CarAlarm.chargeLimit(l).first
            Kind.OVERCHARGE -> 15.8f to CarAlarm.overLimit(l)
            Kind.BOOST -> 0.1f to CarAlarm.boostLimit(l)
        }
        val now = System.currentTimeMillis()
        val a = Shown(k, v, v, lim, now, demo = true)
        demo = a
        demoUntil = now + FULL_MS + 5_000
        active.value = listOf(a)
        open(a, now, sound = true)
    }

    fun clearHistory() { history.value = emptyList(); saveHistory() }

    /** „118 °C”, „11,9 V”, „0,1 bar”. */
    fun format(k: Kind, v: Float): String = String.format(Lang.locale, "%.${k.decimals}f", v) + " " + k.unit

    // ---------------- nad inną aplikacją ----------------

    private fun overOtherApp() {
        val c = app ?: return
        if (ShadeGuard.launcherResumed || !Settings.canDrawOverlays(c)) return
        try {
            c.startActivity(
                Intent(c, pl.mati.carlauncher.AlarmActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),
            )
        } catch (e: Exception) {
            Diag.log("Alarm nad inną aplikacją: ${e.message}")
        }
    }

    // ---------------- dźwięk ----------------

    private fun alert(k: Kind) {
        if (!Prefs.alarmVoice.value) return
        val inCall = CallState.state.value.inCall
        scope.launch {
            beep(if (k == Kind.HEAT || k == Kind.OIL) 3 else 2)
            // w czasie rozmowy sam sygnał
            if (!inCall) { app?.let { NavVoice.init(it) }; NavVoice.say(k.voice, force = true) }
        }
    }

    /** Dwutonowy sygnał jak kontrolka w zegarach, przez kanał nawigacji (radio samo ścisza muzykę). */
    private suspend fun beep(times: Int) {
        val rate = 44_100
        val tone = 0.13
        val gap = 0.05
        val one = ((tone * 2 + gap * 4) * rate).toInt()
        val pcm = ShortArray(one * times)
        for (i in 0 until times) for ((j, hz) in listOf(1245.0, 988.0).withIndex()) {
            val from = i * one + (j * (tone + gap) * rate).toInt()
            val n = (tone * rate).toInt()
            for (x in 0 until n) {
                val t = x / rate.toDouble()
                // łagodny początek i koniec – bez trzasków
                val env = min(1.0, min(x, n - x) / (0.012 * rate))
                val w = sin(2 * PI * hz * t) * 0.72 + sin(4 * PI * hz * t) * 0.2 + sin(6 * PI * hz * t) * 0.08
                pcm[from + x] = (w * env * 0.85 * Short.MAX_VALUE).toInt().toShort()
            }
        }
        try {
            val tr = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
            try {
                tr.write(pcm, 0, pcm.size)
                tr.play()
                delay(pcm.size * 1000L / rate + 60)
            } finally {
                tr.release()
            }
        } catch (_: Exception) {
        }
    }

    // ---------------- pamięć ----------------

    /** Typowe ładowanie z ostatnich pomiarów akumulatora (mediana) – pokazuje też, o ile adapter zaniża. */
    private fun usualCharge(): Float? {
        val c = CarCare.batteryHistory.value.mapNotNull { it.charge }.filter { it in 12.7f..15.5f }.take(10).sorted()
        return if (c.size < 2) null else c[c.size / 2]
    }

    private fun load() {
        val sp = Prefs.store ?: return
        val lows = (sp.getString("al_lows", "") ?: "").split(';').mapNotNull { it.toFloatOrNull() }
        savedBoost = sp.getFloat("al_boost", 0f)
        engine.learned = CarAlarm.Learned(savedBoost, lows, usualCharge())
        rollDrive()
        history.value = try {
            val a = JSONArray(sp.getString("al_hist", "[]"))
            (0 until a.length()).mapNotNull { Entry.from(a.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Poprzednia jazda skończona: jej najniższe napięcie do pamięci, zapamiętane doładowanie minimalnie w dół (turbo się starzeje). */
    private fun rollDrive() {
        val sp = Prefs.store ?: return
        val low = sp.getFloat("al_low", 0f)
        var l = engine.learned
        if (low in 11f..15f) l = l.copy(lows = (listOf(low) + l.lows).take(10), boost = l.boost * 0.98f)
        engine.learned = l
        engine.newDrive()
        chargeFault = false
        savedBoost = l.boost
        sp.edit().remove("al_low").putFloat("al_boost", l.boost).putString("al_lows", l.lows.joinToString(";")).apply()
    }

    private fun saveLearned(now: Long) {
        if (now - savedAt < 30_000) return
        val sp = Prefs.store ?: return
        val low = engine.low
        val boost = engine.learned.boost
        val old = sp.getFloat("al_low", 0f)
        val ed = sp.edit()
        var any = false
        if (boost > savedBoost + 0.02f) { ed.putFloat("al_boost", boost); savedBoost = boost; any = true }
        // jazda z zepsutym ładowaniem niczego nie uczy
        if (chargeFault) { if (old != 0f) { ed.remove("al_low"); any = true } } else if (low != null && (old == 0f || low < old - 0.03f)) { ed.putFloat("al_low", low); any = true }
        if (any) { savedAt = now; ed.apply() }
    }

    private fun saveHistory() {
        val a = JSONArray()
        history.value.forEach { a.put(it.toJson()) }
        Prefs.store?.edit()?.putString("al_hist", a.toString())?.apply()
    }
}
