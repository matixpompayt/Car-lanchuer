package pl.mati.caros.emulator

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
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

    private const val REPO = "https://github.com/matixpompayt/Car-lanchuer/releases/download/emulator-aplikacje/"
    private const val API = "https://api.github.com/repos/matixpompayt/Car-lanchuer/releases?per_page=40"
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences

    var packs by mutableStateOf<Map<Pair<Kind, Channel>, Pack>>(emptyMap()); private set
    val channel = mutableStateMapOf<Kind, Channel>()
    /** 0..1 pobieranie, 2 instalowanie. */
    val progress = mutableStateMapOf<Kind, Float>()
    var checking by mutableStateOf(false); private set
    var note by mutableStateOf<String?>(null)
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
        prefs.getString("lista", null)?.let { try { packs = parse(it) } catch (_: Exception) {} }
    }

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
    /** Co pół godziny samo, a na żądanie z odpowiedzią. */
    fun check(self: Boolean, ask: Boolean = false) {
        if (checking || (!ask && System.currentTimeMillis() - last < 1_800_000)) return
        last = System.currentTimeMillis(); checking = true; if (ask) note = null
        thread {
            var err: String? = null
            try {
                val t = open(REPO + "wersje.json").inputStream.bufferedReader().use { it.readText() }
                val p = parse(t)
                prefs.edit().putString("lista", t).apply()
                ui.post { packs = p }
            } catch (e: Exception) { err = e.message ?: e.toString() }
            if (self) try { self() } catch (e: Exception) { if (err == null) err = e.message }
            ui.post {
                checking = false
                if (err != null && (ask || packs.isEmpty())) note = "Nie udało się sprawdzić wersji. Sprawdź internet i spróbuj ponownie"
                else if (ask) note = if (Kind.entries.any { waiting(it) != null } || emulator != null) null else "Masz najnowsze wersje"
            }
        }
    }

    private fun self() {
        val a = JSONArray(open(API).inputStream.bufferedReader().use { it.readText() })
        val best = (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { r ->
            val n = Regex("^emulator-(\\d+)$").find(r.optString("tag_name"))?.groupValues?.get(1)?.toLongOrNull() ?: return@mapNotNull null
            val f = r.getJSONArray("assets").let { x -> (0 until x.length()).map { x.getJSONObject(it) } }.firstOrNull { it.optString("name").endsWith("telefon.apk") } ?: return@mapNotNull null
            Pack(r.optString("name").substringAfterLast(' '), n, f.getString("browser_download_url"), f.optLong("size"), "")
        }.maxByOrNull { it.code }?.takeIf { it.code > BuildConfig.VERSION_CODE }
        ui.post { emulator = best }
    }

    private fun open(u: String): HttpURLConnection = (URL(u).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 30_000; setRequestProperty("User-Agent", "CarOS-Emulator")
        if (responseCode !in 200..299) throw IOException("GitHub: HTTP $responseCode")
    }

    private fun fetch(p: Pack, name: String, step: (Float) -> Unit): File {
        val f = File(app.cacheDir, name); val md = MessageDigest.getInstance("SHA-256")
        open(p.url).inputStream.use { i -> f.outputStream().use { o ->
            val buf = ByteArray(1 shl 16); var n = 0L; var shown = -1
            while (true) {
                val k = i.read(buf); if (k < 0) break
                o.write(buf, 0, k); md.update(buf, 0, k); n += k
                val pc = (n * 100 / maxOf(1, p.size)).toInt(); if (pc != shown) { shown = pc; ui.post { step((pc / 100f).coerceAtMost(1f)) } }
            }
        } }
        val sum = md.digest().joinToString("") { "%02x".format(it) }
        if (p.sha.isNotEmpty() && sum != p.sha) { f.delete(); throw IOException("Pobrany plik jest uszkodzony") }
        return f
    }

    // ---------- instalowanie ----------

    fun allowed(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()
    fun askAllowed(ctx: Context) = ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))

    fun install(k: Kind) {
        val p = waiting(k) ?: return
        if (progress[k] != null) return
        progress[k] = 0f; note = null
        thread {
            try {
                val f = fetch(p, "${k.key}.apk") { progress[k] = it }
                ui.post { progress[k] = 2f }
                session(f, k)
            } catch (e: Exception) { ui.post { progress.remove(k); note = "${k.title}: ${e.message}" } }
        }
    }

    fun installEmulator() {
        val p = emulator ?: return
        if (emulatorProgress != null) return
        emulatorProgress = 0f
        thread {
            try { session(fetch(p, "emulator.apk") { emulatorProgress = it }, null) } catch (e: Exception) { ui.post { note = "Emulator: ${e.message}" } }
            ui.post { emulatorProgress = null }
        }
    }

    private fun session(f: File, k: Kind?) {
        val pi = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        // aktualizacja czegoś, co zainstalował emulator, idzie bez pytania
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            f.inputStream().use { i -> s.openWrite("base", 0, f.length()).use { o -> i.copyTo(o, 1 shl 16); s.fsync(o) } }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java).putExtra("kind", k?.key), flags).intentSender)
        }
        f.delete()
    }

    fun result(k: Kind?, ok: Boolean, text: String?) {
        if (k != null) progress.remove(k)
        tick++
        if (text != null) note = text
        if (ok && k != null) onInstalled?.invoke(k)
    }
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
