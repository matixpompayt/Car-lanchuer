package pl.mati.carlauncher.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Sklep z aplikacjami CAR OS: polecane do auta i dodatki (plik store.json – wbudowany + z GitHuba raz dziennie),
 * F-Droid (wyszukiwanie, wersje, APK z ich repozytorium), GitHub. Instalacja przez instalator systemu z kolejką
 * („Aktualizuj wszystko”), aktualizacje sprawdzane raz dziennie, instalacja zlecona z telefonu (CAR OS Connect).
 */
object Store {
    private const val REMOTE = "https://raw.githubusercontent.com/matixpompayt/Car-lanchuer/beta/app/src/main/assets/store.json"
    private const val ACTION_RESULT = "pl.mati.carlauncher.STORE_INSTALL"

    data class Cat(val id: String, val name: String, val emoji: String)

    data class App(
        val pkg: String,
        val name: String,
        val summary: String,
        val desc: String = "",
        val cat: String = "",
        val src: String = "fdroid",
        val badges: List<String> = emptyList(),
        val screens: List<String> = emptyList(),
        val icon: String? = null,
        val featured: Boolean = false,
        val curated: Boolean = false,
    ) {
        val addon get() = src.startsWith("addon:")
        val sourceName get() = when {
            addon -> "Dodatek CAR OS"
            src.startsWith("github:") -> "GitHub"
            else -> "F-Droid"
        }
    }

    /** Najnowsza wersja ze źródła. [code] null = nieznany (GitHub – porównanie po nazwie wersji). */
    data class Remote(val name: String, val code: Long?, val url: String, val size: Long, val notes: String?)

    /** Szczegóły ze strony źródła: ikona, opis, zrzuty ekranu. */
    data class Details(val icon: String?, val desc: String, val screens: List<String>)

    sealed class Op {
        data class Downloading(val progress: Float) : Op()
        object Installing : Op()
        data class Failed(val msg: String) : Op()
        object Queued : Op()
    }

    val cats = MutableStateFlow<List<Cat>>(emptyList())
    val catalog = MutableStateFlow<List<App>>(emptyList())
    /** Trwające operacje: pakiet → stan. */
    val ops = MutableStateFlow<Map<String, Op>>(emptyMap())
    /** Dostępne aktualizacje. */
    val updates = MutableStateFlow<List<Pair<App, Remote>>>(emptyList())
    val checking = MutableStateFlow(false)
    /** Zmiana listy zainstalowanych (po instalacji / usunięciu). */
    val installedTick = MutableStateFlow(0)
    val hidden = MutableStateFlow<Set<String>>(emptySet())

    private lateinit var app: Context
    private var started = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val installLock = Mutex()
    private val waiting = HashMap<Int, CompletableDeferred<Pair<Boolean, String?>>>()
    private val detailsCache = HashMap<String, Details>()
    private val remoteCache = HashMap<String, Pair<Remote, Long>>()

    private fun sp() = app.getSharedPreferences("store", Context.MODE_PRIVATE)

    fun start(ctx: Context) {
        if (started) return
        started = true
        app = ctx.applicationContext
        hidden.value = sp().getStringSet("hidden", emptySet())?.toSet() ?: emptySet()
        val cache = File(app.filesDir, "store.json")
        val local = try { if (cache.exists()) cache.readText() else null } catch (_: Exception) { null }
        load(local?.takeIf { parse(it) } ?: asset())
        ContextCompat.registerReceiver(app, resultReceiver, IntentFilter(ACTION_RESULT), ContextCompat.RECEIVER_NOT_EXPORTED)
        val pf = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                installedTick.value++
                val p = i.data?.schemeSpecificPart ?: return
                if (i.action != Intent.ACTION_PACKAGE_REMOVED) updates.value = updates.value.filter { it.first.pkg != p }
            }
        }, pf, ContextCompat.RECEIVER_EXPORTED)
        scope.launch {
            delay(30_000)
            while (true) {
                val last = sp().getLong("checked", 0)
                if (System.currentTimeMillis() - last > 20 * 3_600_000L) {
                    refreshCatalog()
                    checkUpdates(notify = true)
                }
                delay(3_600_000L)
            }
        }
        // instalacje zlecone z telefonu, które czekały (np. radio było wyłączone przy pobieraniu)
        scope.launch {
            delay(20_000)
            pending().forEach { (pkg, src) -> installFromPhone(pkg, src, null) }
        }
    }

    // ------------------------------------------------------------------ katalog

    private fun asset(): String? = try { app.assets.open("store.json").bufferedReader().use { it.readText() } } catch (_: Exception) { null }

    private fun parse(s: String): Boolean = try { JSONObject(s).getJSONArray("apps"); true } catch (_: Exception) { false }

    private fun load(s: String?) {
        val o = try { JSONObject(s ?: return) } catch (_: Exception) { return }
        cats.value = o.optJSONArray("cats")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Cat(it.getString("id"), it.optString("name"), it.optString("emoji")) } } ?: emptyList()
        val a = o.optJSONArray("apps") ?: JSONArray()
        catalog.value = (0 until a.length()).mapNotNull { i ->
            val j = a.getJSONObject(i)
            if (j.optBoolean("disabled")) return@mapNotNull null
            fun strs(k: String) = j.optJSONArray(k)?.let { x -> (0 until x.length()).map { x.getString(it) } } ?: emptyList()
            App(
                pkg = j.getString("pkg"), name = j.optString("name"), summary = j.optString("summary"), desc = j.optString("desc"),
                cat = j.optString("cat"), src = j.optString("src", "fdroid"), badges = strs("badges"), screens = strs("screens"),
                icon = j.optString("icon").takeIf { it.isNotBlank() }, featured = j.optBoolean("featured"), curated = true,
            )
        }
    }

    suspend fun refreshCatalog(): Boolean = withContext(Dispatchers.IO) {
        try {
            val s = get(REMOTE)
            if (!parse(s)) false else {
                File(app.filesDir, "store.json").writeText(s)
                load(s)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    // ------------------------------------------------------------------ zainstalowane

    fun installedVersion(pkg: String): Pair<String, Long>? = try {
        val pi = app.packageManager.getPackageInfo(pkg, 0)
        (pi.versionName ?: "?") to (if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong())
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    fun isInstalled(pkg: String) = installedVersion(pkg) != null

    fun open(ctx: Context, pkg: String) {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        try { ctx.startActivity(i) } catch (_: Exception) {}
    }

    fun uninstall(ctx: Context, pkg: String) {
        @Suppress("DEPRECATION")
        val i = Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) } catch (_: Exception) {
            try { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
    }

    /** Ustawienia aplikacji w systemie (wyczyść dane, uprawnienia, wymuś zatrzymanie). */
    fun appInfo(ctx: Context, pkg: String) {
        try { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    fun setHidden(pkg: String, h: Boolean) {
        hidden.value = if (h) hidden.value + pkg else hidden.value - pkg
        sp().edit().putStringSet("hidden", hidden.value).apply()
    }

    /** Apki zainstalowane ze sklepu (pakiet → źródło) – do aktualizacji spoza polecanych. */
    private fun fromStore(): Map<String, String> = sp().getStringSet("installed", emptySet())!!.mapNotNull { e ->
        e.split('|', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
    }.toMap()

    private fun rememberInstalled(pkg: String, src: String) {
        val m = fromStore() + (pkg to src)
        sp().edit().putStringSet("installed", m.map { "${it.key}|${it.value}" }.toSet()).apply()
    }

    // ------------------------------------------------------------------ źródła

    private fun get(url: String, accept: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "CarOS-Store")
        accept?.let { c.setRequestProperty("Accept", it) }
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Wyszukiwanie w F-Droid. */
    suspend fun searchFdroid(q: String): List<App> = withContext(Dispatchers.IO) {
        val s = get("https://search.f-droid.org/api/search_apps?q=" + URLEncoder.encode(q, "UTF-8"))
        val arr = try { JSONObject(s).optJSONArray("apps") } catch (_: Exception) { null } ?: try { JSONArray(s) } catch (_: Exception) { JSONArray() }
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("url")
            val pkg = o.optString("packageName").ifBlank { url.trimEnd('/').substringAfterLast('/') }
            if (pkg.isBlank() || !pkg.contains('.')) return@mapNotNull null
            val icon = o.optString("icon").takeIf { it.isNotBlank() }?.let { if (it.startsWith("/")) "https://f-droid.org$it" else it }
            catalog.value.firstOrNull { it.pkg == pkg }
                ?: App(pkg, o.optString("name").ifBlank { pkg }, o.optString("summary"), icon = icon, src = "fdroid")
        }.distinctBy { it.pkg }
    }

    /** Najnowsza wersja (z pamięcią na 30 min). */
    suspend fun remote(a: App, fresh: Boolean = false): Remote? = withContext(Dispatchers.IO) {
        remoteCache[a.pkg]?.takeIf { !fresh && System.currentTimeMillis() - it.second < 30 * 60_000L }?.let { return@withContext it.first }
        val r = try {
            when {
                a.addon -> addonRemote(a.src.removePrefix("addon:"))
                a.src.startsWith("github:") -> githubRemote(a.src.removePrefix("github:"))
                else -> fdroidRemote(a.pkg)
            }
        } catch (_: Exception) {
            null
        }
        if (r != null) remoteCache[a.pkg] = r to System.currentTimeMillis()
        r
    }

    private fun fdroidRemote(pkg: String): Remote? {
        val o = JSONObject(get("https://f-droid.org/api/v1/packages/$pkg"))
        val code = o.optLong("suggestedVersionCode")
        val pk = o.optJSONArray("packages") ?: return null
        val name = (0 until pk.length()).map { pk.getJSONObject(it) }.firstOrNull { it.optLong("versionCode") == code }?.optString("versionName")
            ?: pk.optJSONObject(0)?.optString("versionName") ?: "?"
        return Remote(name, code, "https://f-droid.org/repo/${pkg}_$code.apk", 0, null)
    }

    /** APK z wydania GitHuba: najlepiej pod architekturę radia, potem uniwersalny. */
    private fun pickApk(assets: JSONArray): JSONObject? {
        val list = (0 until assets.length()).map { assets.getJSONObject(it) }.filter { it.optString("name").endsWith(".apk") }
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: ""
        val key = when {
            abi.startsWith("arm64") -> "arm64"
            abi.startsWith("armeabi") -> "armeabi"
            abi.startsWith("x86_64") -> "x86_64"
            else -> abi
        }
        return list.firstOrNull { it.optString("name").contains(key, true) }
            ?: list.firstOrNull { it.optString("name").contains("universal", true) }
            ?: list.firstOrNull { n -> listOf("arm64", "armeabi", "x86").none { n.optString("name").contains(it, true) } }
            ?: list.firstOrNull()
    }

    private fun githubRemote(repo: String): Remote? {
        val o = JSONObject(get("https://api.github.com/repos/$repo/releases/latest", "application/vnd.github+json"))
        val a = pickApk(o.optJSONArray("assets") ?: return null) ?: return null
        return Remote(o.optString("tag_name").removePrefix("v"), null, a.optString("browser_download_url"), a.optLong("size"), o.optString("body").take(1500))
    }

    /** Dodatki CAR OS: numer builda z „<!-- code:N -->” w opisie wydania (także bety). */
    private fun addonRemote(repo: String): Remote? {
        val arr = JSONArray(get("https://api.github.com/repos/$repo/releases?per_page=15", "application/vnd.github+json"))
        var best: Remote? = null
        for (k in 0 until arr.length()) {
            val j = arr.getJSONObject(k)
            if (j.optBoolean("draft")) continue
            val body = j.optString("body")
            val code = Regex("""<!-- code:(\d+) -->""").find(body)?.groupValues?.get(1)?.toLongOrNull() ?: continue
            val a = pickApk(j.optJSONArray("assets") ?: continue) ?: continue
            if (best == null || code > (best.code ?: 0)) best = Remote(j.optString("tag_name").removePrefix("v"), code, a.optString("browser_download_url"), a.optLong("size"), body.replace(Regex("""<!--.*?-->"""), "").trim().take(1500))
        }
        return best
    }

    /** Opis, ikona i zrzuty ekranu ze strony F-Droid (albo z katalogu). */
    suspend fun details(a: App): Details = withContext(Dispatchers.IO) {
        detailsCache[a.pkg]?.let { return@withContext it }
        val base = Details(a.icon, a.desc.ifBlank { a.summary }, a.screens)
        val d = if (a.src != "fdroid") base else try {
            val html = get("https://f-droid.org/pl/packages/${a.pkg}/")
            fun abs(u: String) = if (u.startsWith("/")) "https://f-droid.org$u" else u
            val icon = Regex("""<img[^>]*package-icon[^>]*>""").find(html)?.value?.let { Regex("""src="([^"]+)"""").find(it)?.groupValues?.get(1) }?.let(::abs)
            val shots = Regex("""<img[^>]*screenshot[^>]*>""").findAll(html).mapNotNull { m -> Regex("""src="([^"]+)"""").find(m.value)?.groupValues?.get(1)?.let(::abs) }.distinct().take(8).toList()
            val descHtml = Regex("""<div class="package-description"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1) ?: ""
            val desc = descHtml.replace(Regex("<br ?/?>|</p>|</li>"), "\n").replace(Regex("<li>"), "• ").replace(Regex("<[^>]+>"), "")
                .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
                .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n").take(3000)
            Details(a.icon ?: icon, a.desc.ifBlank { desc.ifBlank { a.summary } }, a.screens.ifEmpty { shots })
        } catch (_: Exception) {
            base
        }
        detailsCache[a.pkg] = d
        d
    }

    // ------------------------------------------------------------------ instalacja

    private fun setOp(pkg: String, op: Op?) {
        ops.value = if (op == null) ops.value - pkg else ops.value + (pkg to op)
    }

    fun canInstall(): Boolean = app.packageManager.canRequestPackageInstalls()

    /** Zgoda na instalowanie z CAR OS (Android pyta raz). */
    fun askInstallPermission(ctx: Context) {
        try { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    /** Instaluj / aktualizuj (w kolejce – kolejny instalator otwiera się po poprzednim). */
    fun install(a: App) {
        if (ops.value[a.pkg] != null && ops.value[a.pkg] !is Op.Failed) return
        setOp(a.pkg, Op.Queued)
        scope.launch { doInstall(a) }
    }

    fun updateAll() {
        updates.value.forEach { install(it.first) }
    }

    private suspend fun doInstall(a: App): Boolean = installLock.withLock {
        val r = remote(a, fresh = true)
        if (r == null) { setOp(a.pkg, Op.Failed("Nie mogę pobrać informacji o wersji")); return@withLock false }
        val file = File(File(app.cacheDir, "store").apply { mkdirs() }, "${a.pkg}.apk")
        try {
            setOp(a.pkg, Op.Downloading(0f))
            val c = (URL(r.url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true; connectTimeout = 15_000; readTimeout = 30_000
                setRequestProperty("User-Agent", "CarOS-Store"); setRequestProperty("Accept", "application/octet-stream")
            }
            try {
                if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
                val total = if (c.contentLengthLong > 0) c.contentLengthLong else r.size
                c.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var last = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (total > 0 && now - last > 200) { last = now; setOp(a.pkg, Op.Downloading((done.toFloat() / total).coerceIn(0f, 1f))) }
                        }
                    }
                }
            } finally {
                c.disconnect()
            }
            setOp(a.pkg, Op.Installing)
            val (ok, msg) = commit(file, a.pkg)
            file.delete()
            if (ok) {
                rememberInstalled(a.pkg, a.src)
                clearPending(a.pkg)
                updates.value = updates.value.filter { it.first.pkg != a.pkg }
                setOp(a.pkg, null)
                installedTick.value++
                pl.mati.carlauncher.ui.Toaster.show("Zainstalowano: ${a.name}")
            } else {
                setOp(a.pkg, Op.Failed(msg ?: "Instalacja przerwana"))
            }
            ok
        } catch (e: Exception) {
            file.delete()
            setOp(a.pkg, Op.Failed("Pobieranie nie powiodło się: ${e.message}"))
            false
        }
    }

    /** Sesja instalatora systemu; czeka na wynik (zgoda użytkownika na ekranie). */
    private suspend fun commit(file: File, pkg: String): Pair<Boolean, String?> {
        val pi = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            setSize(file.length())
        }
        val id = pi.createSession(params)
        val done = CompletableDeferred<Pair<Boolean, String?>>()
        synchronized(waiting) { waiting[id] = done }
        pi.openSession(id).use { s ->
            s.openWrite("app.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val intent = PendingIntent.getBroadcast(app, id, Intent(ACTION_RESULT).setPackage(app.packageName), flags)
            s.commit(intent.intentSender)
        }
        // użytkownik ma 10 min na potwierdzenie
        return withTimeoutOrNull(10 * 60_000L) { done.await() } ?: (false to "Brak potwierdzenia instalacji")
    }

    private val resultReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val id = i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { c.startActivity(confirm) } catch (_: Exception) {}
                }
                else -> {
                    val ok = st == PackageInstaller.STATUS_SUCCESS
                    val msg = when (st) {
                        PackageInstaller.STATUS_SUCCESS -> null
                        PackageInstaller.STATUS_FAILURE_ABORTED -> "Anulowano"
                        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Inny podpis niż zainstalowana wersja – odinstaluj starą i spróbuj jeszcze raz"
                        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Aplikacja nie pasuje do tego radia"
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "Za mało miejsca"
                        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Instalacja zablokowana przez system"
                        else -> i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Błąd instalacji"
                    }
                    synchronized(waiting) { waiting.remove(id) }?.complete(ok to msg)
                }
            }
        }
    }

    // ------------------------------------------------------------------ aktualizacje

    private fun newer(r: Remote, installed: Pair<String, Long>): Boolean {
        r.code?.let { return it > installed.second }
        return compareVersions(r.name, installed.first) > 0
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.removePrefix("v").split('.', '-', '_').map { it.toIntOrNull() ?: 0 }
        val pb = b.removePrefix("v").split('.', '-', '_').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** Sprawdź aktualizacje: polecane i dodatki + apki zainstalowane ze sklepu. */
    suspend fun checkUpdates(notify: Boolean = false) = withContext(Dispatchers.IO) {
        if (checking.value) return@withContext
        checking.value = true
        try {
            val stored = fromStore()
            val list = (catalog.value.filter { isInstalled(it.pkg) } +
                stored.filter { (p, _) -> catalog.value.none { it.pkg == p } && isInstalled(p) }.map { (p, src) -> App(p, appLabel(p), "", src = src) })
            val out = ArrayList<Pair<App, Remote>>()
            for (a in list) {
                val inst = installedVersion(a.pkg) ?: continue
                // apki spoza sklepu z F-Droid tylko, gdy wyszły ze sklepu (inny podpis niż z Google Play)
                if (a.src == "fdroid" && a.pkg !in stored) continue
                val r = remote(a, fresh = true) ?: continue
                if (newer(r, inst)) out += a to r
            }
            val before = updates.value.map { it.first.pkg }.toSet()
            updates.value = out
            sp().edit().putLong("checked", System.currentTimeMillis()).apply()
            if (notify && out.isNotEmpty() && out.any { it.first.pkg !in before }) {
                NotificationRepository.postSystem(
                    "store-updates", "Sklep CAR OS: ${out.size} ${if (out.size == 1) "aktualizacja" else "aktualizacji"}",
                    out.joinToString(", ") { it.first.name }, null,
                )
            }
        } finally {
            checking.value = false
        }
    }

    fun appLabel(pkg: String): String = try {
        app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg
    }

    // ------------------------------------------------------------------ z telefonu

    private fun pending(): List<Pair<String, String>> = sp().getStringSet("pending", emptySet())!!.mapNotNull { e ->
        e.split('|', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
    }

    private fun clearPending(pkg: String) {
        sp().edit().putStringSet("pending", pending().filter { it.first != pkg }.map { "${it.first}|${it.second}" }.toSet()).apply()
    }

    /** Komenda z CAR OS Connect: zainstaluj w radiu. */
    fun installFromPhone(pkg: String, src: String, name: String?) {
        if (!started) return
        val a = catalog.value.firstOrNull { it.pkg == pkg } ?: App(pkg, name ?: pkg, "", src = src.ifBlank { "fdroid" })
        if (isInstalled(pkg) && updates.value.none { it.first.pkg == pkg }) { clearPending(pkg); return }
        sp().edit().putStringSet("pending", (pending().filter { it.first != pkg } + (pkg to a.src)).map { "${it.first}|${it.second}" }.toSet()).apply()
        pl.mati.carlauncher.ui.Toaster.show("Z telefonu: instaluję ${a.name}")
        if (!canInstall()) {
            pl.mati.carlauncher.ui.Toaster.show("Zezwól CAR OS na instalowanie aplikacji (Sklep)")
            return
        }
        install(a)
    }
}
