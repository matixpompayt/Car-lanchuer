package pl.mati.carlauncher.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.StayCurrentLandscape
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.mati.carlauncher.data.Store
import java.io.File
import kotlin.math.roundToInt

/** Plakietki „pod auto”. */
private data class Badge(val icon: ImageVector, val label: String)

private val BADGES = mapOf(
    "landscape" to Badge(Icons.Rounded.StayCurrentLandscape, "Działa w poziomie"),
    "big" to Badge(Icons.Rounded.TouchApp, "Duże przyciski"),
    "offline" to Badge(Icons.Rounded.CloudOff, "Bez internetu"),
    "steering" to Badge(Icons.Rounded.SportsMotorsports, "Przyciski kierownicy"),
)

/** Ekran sklepu: Polecane / Szukaj / Aktualizacje / Zainstalowane + strona aplikacji. */
@Composable
fun StoreScreen() {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf<Store.App?>(null) }
    val updates by Store.updates.collectAsState()
    BackHandler(open != null) { open = null }
    LaunchedEffect(Unit) {
        Store.start(ctx)
        Store.refreshCatalog()
        Store.checkUpdates()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (open != null) RoundIcon(Icons.Rounded.ArrowBack, "Wstecz") { open = null }
            Text(open?.name ?: "Sklep", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = CarColors.Text, modifier = Modifier.weight(1f))
            if (open == null) {
                CarChip("Polecane", tab == 0, { tab = 0 })
                CarChip("Szukaj", tab == 1, { tab = 1 }, icon = Icons.Rounded.Search)
                CarChip(if (updates.isEmpty()) "Aktualizacje" else "Aktualizacje (${updates.size})", tab == 2, { tab = 2 })
                CarChip("Zainstalowane", tab == 3, { tab = 3 })
            }
        }
        if (!Store.canInstall()) InstallPermissionBar()
        AnimatedContent(open to tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "store") { (o, t) ->
            if (o != null) AppPage(o) else when (t) {
                0 -> Featured { open = it }
                1 -> SearchTab { open = it }
                2 -> UpdatesTab { open = it }
                else -> InstalledTab { open = it }
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(Modifier.size(52.dp).clip(CircleShape).carSurface(CircleShape, CarColors.Card).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = CarColors.Text, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun InstallPermissionBar() {
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CarColors.Orange.copy(alpha = 0.18f)).clickable { Store.askInstallPermission(ctx) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Zezwól CAR OS na instalowanie aplikacji – dotknij (raz)", fontSize = 18.sp, color = CarColors.Text, modifier = Modifier.weight(1f))
    }
}

// ------------------------------------------------------------------ ikona aplikacji

/** Ikona: zainstalowana z systemu, inaczej z sieci, inaczej kolorowy kwadrat z literą. */
@Composable
fun StoreIcon(a: Store.App, size: Dp) {
    val ctx = LocalContext.current
    val tick by Store.installedTick.collectAsState()
    val local by produceState<ImageBitmap?>(null, a.pkg, tick) {
        value = withContext(Dispatchers.IO) {
            try { ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(160, 160).asImageBitmap() } catch (_: Exception) { null }
        }
    }
    val details by produceState<Store.Details?>(null, a.pkg) { value = if (local == null) Store.details(a) else null }
    val shape = RoundedCornerShape(size * 0.24f)
    val l = local
    when {
        l != null -> Image(l, null, Modifier.size(size).clip(shape))
        else -> NetImage(details?.icon ?: a.icon, 192, Modifier.size(size).clip(shape), ContentScale.Fit) {
            val hue = (a.pkg.hashCode().toUInt() % 360u).toFloat()
            Box(Modifier.size(size).background(Brush.linearGradient(listOf(Color.hsv(hue, 0.55f, 0.85f), Color.hsv((hue + 40) % 360, 0.65f, 0.6f)))), contentAlignment = Alignment.Center) {
                Text(a.name.take(1).uppercase(), fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

// ------------------------------------------------------------------ przycisk instalacji

@Composable
fun StoreAction(a: Store.App, big: Boolean = false) {
    val ctx = LocalContext.current
    val ops by Store.ops.collectAsState()
    val updates by Store.updates.collectAsState()
    @Suppress("UNUSED_VARIABLE") val tick by Store.installedTick.collectAsState()
    val op = ops[a.pkg]
    val installed = Store.isInstalled(a.pkg)
    val upd = updates.any { it.first.pkg == a.pkg }
    val h = if (big) 60.dp else 48.dp
    when (op) {
        is Store.Op.Downloading -> Column(Modifier.width(if (big) 260.dp else 150.dp)) {
            Text("Pobieram ${(op.progress * 100).roundToInt()} %", fontSize = 15.sp, color = CarColors.Muted)
            LinearProgressIndicator(progress = { op.progress }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = LocalAccent.current)
        }
        Store.Op.Installing -> Text("Instaluję – potwierdź na ekranie", fontSize = 16.sp, color = CarColors.Muted)
        Store.Op.Queued -> Text("W kolejce…", fontSize = 16.sp, color = CarColors.Muted)
        else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                upd -> PrimaryButton("Aktualizuj", { Store.install(a) }, Modifier.height(h))
                installed -> SecondaryButton("Otwórz", { Store.open(ctx, a.pkg) }, height = h)
                else -> PrimaryButton("Zainstaluj", { if (Store.canInstall()) Store.install(a) else Store.askInstallPermission(ctx) }, Modifier.height(h))
            }
            if (big && installed) SecondaryButton("Odinstaluj", { Store.uninstall(ctx, a.pkg) }, height = h)
        }
    }
    if (op is Store.Op.Failed) Text(op.msg, fontSize = 14.sp, color = CarColors.Orange, maxLines = 2)
}

@Composable
private fun BadgeRow(a: Store.App, compact: Boolean) {
    if (a.badges.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
        for (k in a.badges) {
            val b = BADGES[k] ?: continue
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(LocalAccent.current.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(b.icon, b.label, tint = LocalAccent.current, modifier = Modifier.size(if (compact) 16.dp else 20.dp))
                if (!compact) Text(b.label, fontSize = 15.sp, color = CarColors.Text)
            }
        }
    }
}

// ------------------------------------------------------------------ Polecane

@Composable
private fun Featured(onOpen: (Store.App) -> Unit) {
    val cats by Store.cats.collectAsState()
    val all by Store.catalog.collectAsState()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // na górze wyróżnione
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(all.filter { it.featured }, key = { it.pkg }) { a -> HeroCard(a) { onOpen(a) } }
            }
        }
        for (c in cats) {
            val list = all.filter { it.cat == c.id }
            if (list.isEmpty()) continue
            item(key = "c-${c.id}") { Text("${c.emoji}  ${c.name}", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text) }
            item(key = "r-${c.id}") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(list, key = { it.pkg }) { a -> AppCard(a) { onOpen(a) } }
                }
            }
        }
        item {
            Text(
                "Aplikacje z F-Droid są darmowe i otwarte. Polecane dobrane tak, żeby dobrze działały na radiu – lista aktualizuje się sama.",
                fontSize = 15.sp, color = CarColors.Muted, modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun HeroCard(a: Store.App, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(28.dp)
    Column(
        Modifier.width(440.dp).clip(shape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.55f), accent.copy(alpha = 0.15f))))
            .clickable(onClick = onClick).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StoreIcon(a, 76.dp)
            Column(Modifier.weight(1f)) {
                Text(a.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = CarColors.Text)
                Text(a.sourceName, fontSize = 15.sp, color = CarColors.Muted)
            }
        }
        Text(a.summary, fontSize = 18.sp, color = CarColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { BadgeRow(a, compact = true) }
            StoreAction(a)
        }
    }
}

@Composable
private fun AppCard(a: Store.App, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.width(280.dp).clip(shape).carSurface(shape, CarColors.Card).clickable(onClick = onClick).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            StoreIcon(a, 60.dp)
            Column(Modifier.weight(1f)) {
                Text(a.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BadgeRow(a, compact = true)
            }
        }
        Text(a.summary, fontSize = 16.sp, color = CarColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.height(44.dp))
        StoreAction(a)
    }
}

/** Wiersz listy (szukaj, aktualizacje). */
@Composable
private fun AppRow(a: Store.App, sub: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).carSurface(shape, CarColors.Card).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StoreIcon(a, 56.dp)
        Column(Modifier.weight(1f)) {
            Text(a.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 15.sp, color = CarColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        StoreAction(a)
    }
}

// ------------------------------------------------------------------ Szukaj

@Composable
private fun SearchTab(onOpen: (Store.App) -> Unit) {
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Store.App>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val all by Store.catalog.collectAsState()
    LaunchedEffect(q) {
        val t = q.trim()
        if (t.length < 2) { results = emptyList(); err = null; return@LaunchedEffect }
        delay(500)
        busy = true
        err = null
        results = try { Store.searchFdroid(t) } catch (e: Exception) { err = "Brak połączenia z F-Droid"; emptyList() }
        busy = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CarTextField(q, { q = it }, "Szukaj aplikacji (F-Droid i polecane)", Modifier.fillMaxWidth())
        val local = if (q.trim().length >= 2) all.filter { it.name.contains(q.trim(), true) || it.summary.contains(q.trim(), true) } else emptyList()
        val merged = (local + results.filter { r -> local.none { it.pkg == r.pkg } })
        when {
            busy && merged.isEmpty() -> Text("Szukam…", fontSize = 18.sp, color = CarColors.Muted)
            err != null && merged.isEmpty() -> Text(err ?: "", fontSize = 18.sp, color = CarColors.Orange)
            q.trim().length >= 2 && merged.isEmpty() && !busy -> Text("Nic nie znaleziono", fontSize = 18.sp, color = CarColors.Muted)
            q.isBlank() -> Text("Wpisz nazwę, np. „muzyka”, „radio”, „mapy”, „OBD”.", fontSize = 18.sp, color = CarColors.Muted)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(merged, key = { it.pkg }) { a -> AppRow(a, (if (a.curated) "Polecane · " else "F-Droid · ") + a.summary) { onOpen(a) } }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

// ------------------------------------------------------------------ Aktualizacje

@Composable
private fun UpdatesTab(onOpen: (Store.App) -> Unit) {
    val updates by Store.updates.collectAsState()
    val checking by Store.checking.collectAsState()
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                when {
                    checking -> "Sprawdzam aktualizacje…"
                    updates.isEmpty() -> "Wszystko aktualne"
                    else -> "${updates.size} do aktualizacji"
                },
                fontSize = 22.sp, color = CarColors.Text, modifier = Modifier.weight(1f),
            )
            SecondaryButton("Sprawdź", { scope.launch { Store.checkUpdates() } }, height = 52.dp, icon = Icons.Rounded.Refresh)
            if (updates.isNotEmpty()) PrimaryButton("Aktualizuj wszystko", { Store.updateAll() }, Modifier.height(52.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(updates, key = { it.first.pkg }) { (a, r) ->
                val inst = Store.installedVersion(a.pkg)?.first ?: "?"
                AppRow(a, "$inst → ${r.name}" + (r.notes?.lines()?.firstOrNull { it.isNotBlank() }?.let { " · $it" } ?: "")) { onOpen(a) }
            }
            item {
                Text(
                    "Sklep sprawdza aktualizacje raz dziennie: polecane, dodatki CAR OS i apki zainstalowane ze sklepu. Przy każdej instalacji Android pyta o potwierdzenie.",
                    fontSize = 15.sp, color = CarColors.Muted, modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }
    }
}

// ------------------------------------------------------------------ Zainstalowane (zarządzanie)

private data class Inst(val pkg: String, val label: String, val version: String, val sizeMb: Float, val icon: ImageBitmap?, val launchable: Boolean)

@Composable
private fun InstalledTab(onOpen: (Store.App) -> Unit) {
    val ctx = LocalContext.current
    val tick by Store.installedTick.collectAsState()
    val hidden by Store.hidden.collectAsState()
    val catalog by Store.catalog.collectAsState()
    val list by produceState<List<Inst>?>(null, tick) {
        value = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            pm.getInstalledApplications(0)
                .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 || it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0 }
                .filter { it.packageName != ctx.packageName }
                .mapNotNull { ai ->
                    try {
                        val pi = pm.getPackageInfo(ai.packageName, 0)
                        Inst(
                            ai.packageName, pm.getApplicationLabel(ai).toString(), pi.versionName ?: "",
                            (File(ai.sourceDir).length() / 1_048_576f), pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap(),
                            pm.getLaunchIntentForPackage(ai.packageName) != null,
                        )
                    } catch (_: PackageManager.NameNotFoundException) {
                        null
                    }
                }
                .sortedBy { it.label.lowercase() }
        }
    }
    val l = list
    if (l == null) { Text("Wczytuję…", fontSize = 18.sp, color = CarColors.Muted); return }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("${l.size} aplikacji · ${String.format(PL, "%.0f", l.sumOf { it.sizeMb.toDouble() })} MB", fontSize = 18.sp, color = CarColors.Muted) }
        items(l, key = { it.pkg }) { i ->
            val shape = RoundedCornerShape(22.dp)
            val isHidden = i.pkg in hidden
            val cat = catalog.firstOrNull { it.pkg == i.pkg }
            Row(
                Modifier.fillMaxWidth().clip(shape).carSurface(shape, CarColors.Card).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (i.icon != null) Image(i.icon, null, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f).clickable(enabled = cat != null) { cat?.let(onOpen) }) {
                    Text(i.label, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${i.version} · ${String.format(PL, "%.1f", i.sizeMb)} MB" + if (isHidden) " · ukryta" else "",
                        fontSize = 14.sp, color = CarColors.Muted, maxLines = 1,
                    )
                }
                if (i.launchable) SecondaryButton("Otwórz", { Store.open(ctx, i.pkg) }, height = 48.dp)
                if (i.launchable) SecondaryButton(if (isHidden) "Pokaż" else "Ukryj", { Store.setHidden(i.pkg, !isHidden) }, height = 48.dp)
                SecondaryButton("Dane", { Store.appInfo(ctx, i.pkg) }, height = 48.dp)
                SecondaryButton("Odinstaluj", { Store.uninstall(ctx, i.pkg) }, height = 48.dp)
            }
        }
        item {
            Text(
                "„Ukryj” chowa apkę z listy aplikacji CAR OS (nie usuwa jej). „Dane” otwiera ustawienia aplikacji: wyczyść dane i pamięć, uprawnienia, wymuś zatrzymanie.",
                fontSize = 15.sp, color = CarColors.Muted, modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ strona aplikacji

@Composable
private fun AppPage(a: Store.App) {
    val details by produceState<Store.Details?>(null, a.pkg) { value = Store.details(a) }
    val remote by produceState<Store.Remote?>(null, a.pkg) { value = Store.remote(a) }
    var zoom by remember { mutableStateOf<String?>(null) }
    @Suppress("UNUSED_VARIABLE") val tick by Store.installedTick.collectAsState()
    val inst = Store.installedVersion(a.pkg)
    Box {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    StoreIcon(a, 110.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(a.summary, fontSize = 20.sp, color = CarColors.Text)
                        Text(
                            a.sourceName + (remote?.let { " · wersja ${it.name}" } ?: "") + (inst?.let { " · masz ${it.first}" } ?: "") +
                                (remote?.size?.takeIf { it > 0 }?.let { " · ${String.format(PL, "%.1f", it / 1_048_576f)} MB" } ?: ""),
                            fontSize = 16.sp, color = CarColors.Muted,
                        )
                        BadgeRow(a, compact = false)
                    }
                    StoreAction(a, big = true)
                }
            }
            val shots = details?.screens.orEmpty()
            if (shots.isNotEmpty()) item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (s in shots) NetImage(s, 720, Modifier.height(300.dp).width(170.dp).clip(RoundedCornerShape(18.dp)).clickable { zoom = s }, ContentScale.Crop)
                }
            }
            item {
                val d = details
                Text(
                    d?.desc ?: "Wczytuję opis…",
                    fontSize = 18.sp, color = CarColors.Text, lineHeight = 26.sp,
                )
            }
            remote?.notes?.takeIf { it.isNotBlank() }?.let { n ->
                item {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).carSurface(RoundedCornerShape(20.dp), CarColors.Card).padding(18.dp)) {
                        Text("Co nowego", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = LocalAccent.current)
                        Text(n.replace(Regex("[#*`]"), "").trim(), fontSize = 16.sp, color = CarColors.Text, maxLines = 12, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item { Text("Pakiet: ${a.pkg}", fontSize = 14.sp, color = CarColors.Muted, modifier = Modifier.padding(bottom = 24.dp)) }
        }
        // powiększony zrzut
        zoom?.let { z ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)).clickable { zoom = null }, contentAlignment = Alignment.Center) {
                NetImage(z, 1280, Modifier.fillMaxSize().padding(16.dp), ContentScale.Fit)
                Icon(Icons.Rounded.Fullscreen, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp))
            }
        }
    }
}
