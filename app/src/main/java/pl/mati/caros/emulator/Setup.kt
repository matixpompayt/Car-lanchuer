package pl.mati.caros.emulator

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Instalacja dwóch aplikacji z wnętrza emulatora i aktualizacje z GitHuba. */
object Setup {
    class Part(val name: String, val pkg: String, val file: String, val version: String, val code: Long)
    class Update(val tag: String, val url: String, val size: Long, val notes: String)

    var message by mutableStateOf<String?>(null)
    var tick by mutableStateOf(0)
    var update by mutableStateOf<Update?>(null)
    var checking by mutableStateOf<String?>(null)
    var progress by mutableStateOf<Int?>(null)

    fun parts(ctx: Context): List<Part> = try {
        val a = JSONArray(ctx.assets.open("apps.json").bufferedReader().use { it.readText() })
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Part(it.getString("name"), it.getString("pkg"), it.getString("file"), it.getString("version"), it.getLong("code")) } }
    } catch (_: Exception) { emptyList() }

    fun installed(ctx: Context, pkg: String): Long = try { ctx.packageManager.getPackageInfo(pkg, 0).longVersionCode } catch (_: Exception) { 0 }
    fun missing(ctx: Context) = parts(ctx).filter { installed(ctx, it.pkg) < it.code }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()
    fun askInstall(ctx: Context) = ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))

    fun install(ctx: Context, p: Part) {
        message = "Przygotowuję ${p.name}"
        thread { try { session(ctx, ctx.assets.open(p.file)); message = null } catch (e: Exception) { message = "Instalacja: ${e.message}" } }
    }

    private fun session(ctx: Context, src: InputStream) {
        val pi = ctx.packageManager.packageInstaller
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        pi.openSession(id).use { s ->
            src.use { i -> s.openWrite("base", 0, -1).use { o -> i.copyTo(o, 1 shl 16); s.fsync(o) } }
            val f = PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java), f).intentSender)
        }
    }

    private var checked = 0L
    /** Co godzinę samo, a na żądanie z odpowiedzią. */
    fun check(ask: Boolean = false) {
        if (!ask && System.currentTimeMillis() - checked < 3_600_000) return
        checked = System.currentTimeMillis()
        if (ask) checking = "Sprawdzam"
        thread {
        try {
            val a = JSONArray(open("https://api.github.com/repos/matixpompayt/Car-lanchuer/releases?per_page=40").inputStream.bufferedReader().use { it.readText() })
            (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { r ->
                val n = Regex("^emulator-(\\d+)$").find(r.optString("tag_name"))?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                val f = r.getJSONArray("assets").let { x -> (0 until x.length()).map { x.getJSONObject(it) } }.firstOrNull { it.optString("name").endsWith("telefon.apk") } ?: return@mapNotNull null
                n to Update(r.getString("tag_name"), f.getString("browser_download_url"), f.optLong("size"), r.optString("body"))
            }.maxByOrNull { it.first }?.takeIf { it.first > BuildConfig.VERSION_CODE }?.let { update = it.second }
            checking = if (!ask) null else if (update != null) "Jest nowa wersja" else "Masz najnowszą wersję"
        } catch (e: Exception) {
            checking = if (ask) "Nie udało się sprawdzić: ${e.message}" else null
        }
        }
    }

    private fun open(u: String): HttpURLConnection = (URL(u).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 30_000; setRequestProperty("User-Agent", "CarOS-Emulator")
    }

    fun download(ctx: Context) {
        val u = update ?: return
        if (progress != null) return
        progress = 0
        thread {
            try {
                val f = java.io.File(ctx.cacheDir, "update.apk")
                open(u.url).inputStream.use { i -> f.outputStream().use { o ->
                    val buf = ByteArray(1 shl 16); var n = 0L
                    while (true) { val k = i.read(buf); if (k < 0) break; o.write(buf, 0, k); n += k; if (u.size > 0) progress = (n * 100 / u.size).toInt() }
                } }
                session(ctx, f.inputStream())
            } catch (e: Exception) { message = "Aktualizacja: ${e.message}" }
            progress = null
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (val s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -99)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> { Setup.message = null; Setup.tick++ }
            PackageInstaller.STATUS_FAILURE_ABORTED -> { Setup.message = "Instalacja anulowana"; Setup.tick++ }
            else -> { Setup.message = "Instalacja nie wyszła ($s): " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE); Setup.tick++ }
        }
    }
}
