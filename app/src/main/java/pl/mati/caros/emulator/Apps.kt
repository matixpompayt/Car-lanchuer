package pl.mati.caros.emulator

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import kotlin.concurrent.thread

enum class Kind(val key: String, val title: String, val base: String) {
    CAR("car", "CAR OS", "pl.mati.carlauncher"), PHONE("phone", "CAR OS Connect", "pl.mati.carosconnect")
}

/** Oficjalna i beta to osobne aplikacje z osobnymi danymi, więc przełączanie nic nie kasuje. */
enum class Channel(val key: String, val label: String, val suffix: String) { STABLE("stable", "Oficjalna", ".emu"), BETA("beta", "Beta", ".emubeta") }

/** Wersje CAR OS i Connect do emulatora: lista z GitHuba, pobieranie pojedynczo, wybór kanału. */
object Apps {
    class Pack(val version: String, val code: Long, val url: String, val size: Long, val sha: String)

    /** Stany w [progress]: poniżej 1 pobieranie, RETRY czeka na zasięg, OPEN czeka na potwierdzenie w okienku Androida. */
    const val RETRY = 3f; const val OPEN = 2f

    private const val REPO = "https://github.com/matixpompayt/Car-lanchuer/releases/download/emulator-aplikacje/"
    private val LISTS = listOf(
        REPO + "wersje.json",
        "https://raw.githubusercontent.com/matixpompayt/Car-lanchuer/emulator-lista/wersje.json",
        "https://cdn.jsdelivr.net/gh/matixpompayt/Car-lanchuer@emulator-lista/wersje.json",
    )
    private const val API = "https://api.github.com/repos/matixpompayt/Car-lanchuer/releases?per_page=40"
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences

    var packs by mutableStateOf<Map<Pair<Kind, Channel>, Pack>>(emptyMap()); private set
    val channel = mutableStateMapOf<Kind, Channel>()
    val progress = mutableStateMapOf<Kind, Float>()
    var checking by mutableStateOf(false); private set
    var note by mutableStateOf<String?>(null)
    /** Dlaczego nie udało się sprawdzić wersji. Lista wbudowana w emulator działa mimo to. */
    var offline by mutableStateOf<String?>(null); private set
    /** Instalator był już otwarty i nic z tego nie wyszło: pokaż inne sposoby. */
    val failed = mutableStateMapOf<Kind, Boolean>()
    /** Zmienia się po każdej instalacji, żeby ekran odczytał wersje na nowo. */
    var tick by mutableStateOf(0)
    var onInstalled: ((Kind) -> Unit)? = null

    /** Nowsza wersja samego emulatora (na komputerze pilnuje jej program na Windows). */
    var emulator by mutableStateOf<Pack?>(null); private set
    var emulatorProgress by mutableStateOf<Float?>(null); private set

    fun init(ctx: Context) {
        app = ctx.applicationContext
        prefs = app.getSharedPreferences("aplikacje", Context.MODE_PRIVATE)
        Kind.entries.forEach { k -> channel[k] = Channel.entries.firstOrNull { it.key == prefs.getString(k.key, null) } ?: Channel.STABLE }
        // lista z budowania emulatora, a potem ostatnio pobrana: zawsze jest co zainstalować
        val own = try { parse(app.assets.open("wersje.json").bufferedReader().use { it.readText() }) } catch (_: Exception) { emptyMap() }
        val got = try { prefs.getString("lista", null)?.let { parse(it) }.orEmpty() } catch (_: Exception) { emptyMap() }
        packs = newest(own, got)
        val f = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply { addDataScheme("package") }
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { Kind.entries.firstOrNull { pkg(it) == i.data?.schemeSpecificPart }?.let { result(it, true, null) } }
        }, f, ContextCompat.RECEIVER_EXPORTED)
        // sieć wróciła, a listy jeszcze nie ma
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { ui.postDelayed({ if (offline != null) { last = 0; check(selfToo) } }, 1500) }
        })
    }

    private fun newest(a: Map<Pair<Kind, Channel>, Pack>, b: Map<Pair<Kind, Channel>, Pack>) = (a.keys + b.keys).associateWith { k -> listOfNotNull(a[k], b[k]).maxByOrNull { it.code }!! }

    fun pkg(k: Kind) = k.base + channel.getValue(k).suffix
    private fun info(p: String) = try { app.packageManager.getPackageInfo(p, 0) } catch (_: Exception) { null }
    fun version(k: Kind): String? = info(pkg(k))?.versionName
    fun has(k: Kind) = info(pkg(k)) != null

    /** Wersja do pobrania w wybranym kanale: brak aplikacji albo starsza. */
    fun waiting(k: Kind): Pack? = packs[k to channel.getValue(k)]?.takeIf { it.code > (info(pkg(k))?.longVersionCode ?: 0) }

    fun choose(k: Kind, c: Channel) {
        if (channel[k] == c) return
        channel[k] = c
        prefs.edit().putString(k.key, c.key).apply()
        tick++
        if (has(k)) onInstalled?.invoke(k)
    }

    private fun parse(t: String): Map<Pair<Kind, Channel>, Pack> {
        val o = JSONObject(t); val abi = if (Build.SUPPORTED_ABIS.first().startsWith("x86")) "x86_64" else "arm64-v8a"
        val out = HashMap<Pair<Kind, Channel>, Pack>()
        for (k in Kind.entries) for (c in Channel.entries) {
            val e = o.optJSONObject(k.key)?.optJSONObject(c.key) ?: continue
            val f = e.getJSONObject("pliki").optJSONObject(abi) ?: continue
            out[k to c] = Pack(e.getString("wersja"), e.getLong("kod"), REPO + f.getString("plik"), f.getLong("rozmiar"), f.getString("sha256"))
        }
        return out
    }

    private var last = 0L
    private var selfToo = false
    /** Co pół godziny samo, a na żądanie z odpowiedzią. */
    fun check(self: Boolean, ask: Boolean = false) {
        if (checking || (!ask && offline == null && System.currentTimeMillis() - last < 1_800_000)) return
        last = System.currentTimeMillis(); checking = true; selfToo = self; if (ask) note = null
        thread {
            var err: Exception? = null; var got: Map<Pair<Kind, Channel>, Pack>? = null
            loop@ for (round in 0..1) for (u in LISTS) try {
                val t = open(u).inputStream.bufferedReader().use { it.readText() }
                got = parse(t).takeIf { it.isNotEmpty() } ?: throw IOException("Pusta lista wersji")
                prefs.edit().putString("lista", t).apply()
                break@loop
            } catch (e: Exception) { if (err == null) err = e; Thread.sleep(700) }
            if (self) try { self() } catch (_: Exception) {}
            ui.post {
                checking = false
                val g = got
                offline = if (g == null) why(err) else null
                if (g != null) packs = newest(packs, g)
                if (ask) note = if (g == null || Kind.entries.any { waiting(it) != null } || emulator != null) null else "Masz najnowsze wersje"
            }
        }
    }

    class Http(val code: Int) : IOException("HTTP $code")

    /** Powód po ludzku, a w nawiasie to, co zgłosił Android. */
    fun why(e: Exception?): String = when (e) {
        is UnknownHostException -> "Telefon nie może połączyć się z GitHubem. Sprawdź internet albo blokadę reklam"
        is SocketTimeoutException -> "GitHub nie odpowiada, pewnie słaby zasięg"
        is Http -> if (e.code == 403 || e.code == 429) "GitHub chwilowo ogranicza pobieranie z tej sieci" else "GitHub odpowiedział błędem"
        else -> "Połączenie z GitHubem się urwało"
    } + " (${e?.javaClass?.simpleName}: ${e?.message?.take(90)})"

    private fun self() {
        val a = JSONArray(open(API).inputStream.bufferedReader().use { it.readText() })
        val best = (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { r ->
            val n = Regex("^emulator-(\\d+)$").find(r.optString("tag_name"))?.groupValues?.get(1)?.toLongOrNull() ?: return@mapNotNull null
            val f = r.getJSONArray("assets").let { x -> (0 until x.length()).map { x.getJSONObject(it) } }.firstOrNull { it.optString("name").endsWith("telefon.apk") } ?: return@mapNotNull null
            Pack(r.optString("name").substringAfterLast(' '), n, f.getString("browser_download_url"), f.optLong("size"), "")
        }.maxByOrNull { it.code }?.takeIf { it.code > BuildConfig.VERSION_CODE }
        ui.post { emulator = best }
    }

    private fun open(u: String, from: Long = 0): HttpURLConnection = (URL(u).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 30_000; setRequestProperty("User-Agent", "CarOS-Emulator")
        if (from > 0) { setRequestProperty("Range", "bytes=$from-"); setRequestProperty("Accept-Encoding", "identity") }
        if (responseCode !in 200..299) throw Http(responseCode)
    }

    private fun file(p: Pack) = File(File(app.cacheDir, "paczki").apply { mkdirs() }, "${p.sha.take(16).ifEmpty { "emulator-${p.code}" }}.apk")

    /** Paczka już pobrana i sprawdzona. */
    fun ready(p: Pack) = file(p).let { it.exists() && it.length() == p.size }

    /** Pobiera i sprawdza. Zerwane połączenie wznawia od miejsca, w którym stanęło. */
    private fun fetch(p: Pack, step: (Float) -> Unit): File {
        val out = file(p)
        if (ready(p)) return out
        out.parentFile?.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 172_800_000L }?.forEach { it.delete() }
        val part = File(out.path + ".part"); var fails = 0
        while (part.length() < p.size) {
            try {
                val c = open(p.url, part.length()); val append = c.responseCode == 206
                var n = if (append) part.length() else 0L; val start = n; var shown = -1
                c.inputStream.use { i -> FileOutputStream(part, append).use { o ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val k = i.read(buf); if (k < 0) break
                        o.write(buf, 0, k); n += k
                        if (n - start > 500_000) fails = 0
                        val pc = (n * 100 / maxOf(1, p.size)).toInt(); if (pc != shown) { shown = pc; ui.post { step((pc / 100f).coerceAtMost(1f)) } }
                    }
                } }
                if (n < p.size) throw IOException("Połączenie przerwane")
            } catch (e: Exception) {
                if (e is Http && e.code == 416) part.delete()
                if (++fails > 8 || (e is Http && e.code in listOf(401, 404, 410))) throw e
                ui.post { step(RETRY) }
                Thread.sleep(minOf(15_000L, 1500L * fails))
            }
        }
        if (p.sha.isNotEmpty()) {
            val md = MessageDigest.getInstance("SHA-256")
            part.inputStream().use { i -> val buf = ByteArray(1 shl 16); while (true) { val k = i.read(buf); if (k < 0) break; md.update(buf, 0, k) } }
            if (md.digest().joinToString("") { "%02x".format(it) } != p.sha) { part.delete(); throw IOException("Pobrany plik był uszkodzony") }
        }
        if (!part.renameTo(out)) throw IOException("Brak miejsca w pamięci")
        return out
    }

    // ---------- instalowanie ----------

    fun allowed(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()
    fun askAllowed(ctx: Context) = ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))

    fun install(k: Kind, other: Boolean = false) {
        val p = waiting(k) ?: return
        if (progress[k].let { it != null && it != OPEN }) return
        progress[k] = 0f; note = null
        thread {
            try {
                val f = fetch(p) { progress[k] = it }
                if (other) session(f, k)
                ui.post { progress[k] = OPEN; if (!other) installer(f) }
            } catch (e: Exception) { ui.post { progress.remove(k); note = "${k.title}: ${why(e)}" } }
        }
    }

    /** Zwykły instalator Androida, tak samo jak w CAR OS i Connect. Na Xiaomi pewniejszy niż PackageInstaller w tle. */
    @Suppress("DEPRECATION")
    private fun installer(f: File) = try {
        app.startActivity(
            Intent(Intent.ACTION_INSTALL_PACKAGE).setData(FileProvider.getUriForFile(app, app.packageName + ".files", f))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: Exception) { note = "Instalator się nie otworzył: ${e.message}" }

    /** Ostatnia deska ratunku: przeglądarka pobiera, a plik otwiera się z powiadomienia. */
    fun browser(k: Kind) {
        val p = waiting(k) ?: return
        try { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { note = "Brak przeglądarki" }
    }

    /** Powrót do emulatora: instalacja wyszła albo okienko zostało zamknięte. Paczka zostaje, więc drugi raz się nie pobiera. */
    fun resumed() {
        tick++
        Kind.entries.filter { progress[it] == OPEN }.forEach { k ->
            ui.postDelayed({ if (progress[k] == OPEN && waiting(k) != null) { progress.remove(k); failed[k] = true } else if (waiting(k) == null) progress.remove(k) }, 2500)
        }
    }

    fun installEmulator() {
        val p = emulator ?: return
        if (emulatorProgress != null) return
        emulatorProgress = 0f
        thread {
            try { val f = fetch(p) { emulatorProgress = it.coerceAtMost(1f) }; ui.post { installer(f) } } catch (e: Exception) { ui.post { note = "Emulator: ${why(e)}" } }
            ui.post { emulatorProgress = null }
        }
    }

    private fun session(f: File, k: Kind?) {
        val pi = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            f.inputStream().use { i -> s.openWrite("base", 0, f.length()).use { o -> i.copyTo(o, 1 shl 16); s.fsync(o) } }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java).putExtra("kind", k?.key), flags).intentSender)
        }
    }

    fun result(k: Kind?, ok: Boolean, text: String?) {
        if (k != null) { progress.remove(k); if (ok) failed.remove(k) else failed[k] = true }
        tick++
        if (text != null) note = text
        if (ok && k != null) { val now = System.currentTimeMillis(); if (now - (done[k] ?: 0) > 5000) { done[k] = now; onInstalled?.invoke(k) } }
    }
    private val done = HashMap<Kind, Long>()
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val k = Kind.entries.firstOrNull { it.key == i.getStringExtra("kind") }; val name = k?.title ?: "Emulator"
        when (val s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -99)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Apps.result(k, true, null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> Apps.result(k, false, "$name: instalacja anulowana")
            PackageInstaller.STATUS_FAILURE_STORAGE -> Apps.result(k, false, "$name: za mało miejsca w pamięci")
            else -> Apps.result(k, false, "$name: instalacja nie wyszła ($s). " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty())
        }
    }
}
