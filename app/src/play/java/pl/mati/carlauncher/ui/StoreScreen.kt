package pl.mati.carlauncher.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.mati.carlauncher.data.Lang
import pl.mati.carlauncher.data.Store

/** Ikony kategorii (kolejność = kolejność na ekranie). */
private val CATS: List<Triple<String, String, ImageVector>> = listOf(
    Triple("music", "Muzyka i radio", Icons.Rounded.MusicNote),
    Triple("nav", "Nawigacja i mapy", Icons.Rounded.Navigation),
    Triple("car", "Auto i OBD", Icons.Rounded.DirectionsCar),
    Triple("tools", "Narzędzia", Icons.Rounded.Build),
)

/**
 * Wersja z Google Play: zamiast sklepu lista polecanych aplikacji. Nic nie pobiera ani nie instaluje,
 * przycisk otwiera stronę aplikacji w Google Play.
 */
@Composable
fun StoreScreen() {
    val ctx = LocalContext.current
    var cat by remember { mutableStateOf<String?>(null) }
    // po powrocie ze Sklepu Play sprawdź od nowa, co jest zainstalowane
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Polecane aplikacje", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = CarColors.Text, maxLines = 1, modifier = Modifier.weight(1f))
            CarChip("Wszystkie", cat == null, { cat = null })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CATS.forEach { (id, name, icon) -> CarChip(name, cat == id, { cat = if (cat == id) null else id }, icon = icon) }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            val order = CATS.map { it.first }
            val list = Store.RECOMMENDED.filter { cat == null || it.cat == cat }.sortedBy { order.indexOf(it.cat) }
            items(list, key = { it.pkg }) { a -> AppCard(ctx, a, tick) }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Przycisk otwiera stronę aplikacji w Google Play. To niezależne aplikacje innych twórców, wybrane jako przydatne w aucie. Obsługuj je na postoju.",
                    fontSize = 15.sp, color = CarColors.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun AppCard(ctx: Context, a: Store.Rec, tick: Int) {
    val shape = RoundedCornerShape(24.dp)
    val installed = remember(a.pkg, tick) { ctx.packageManager.getLaunchIntentForPackage(a.pkg) != null }
    Column(
        Modifier.fillMaxWidth().clip(shape).carSurface(shape, CarColors.Card).clickable { openPlay(ctx, a.pkg) }.padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AppIcon(a, tick, 58.dp)
            Column(Modifier.weight(1f)) {
                Text(Lang.raw(a.name).orEmpty(), fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (installed) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = CarColors.Green, modifier = Modifier.size(16.dp))
                    Text("Zainstalowana", fontSize = 14.sp, color = CarColors.Muted, maxLines = 1)
                } else Text(CATS.first { it.first == a.cat }.second, fontSize = 14.sp, color = CarColors.Muted, maxLines = 1)
            }
        }
        Text(a.summary, fontSize = 16.sp, lineHeight = 21.sp, color = CarColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.height(42.dp))
        if (installed) SecondaryButton("Otwórz", { ctx.packageManager.getLaunchIntentForPackage(a.pkg)?.let { Launch.start(ctx, it) } }, Modifier.fillMaxWidth(), height = 50.dp)
        else PrimaryButton("Zobacz w Google Play", { openPlay(ctx, a.pkg) }, Modifier.fillMaxWidth().height(50.dp))
    }
}

/** Ikona zainstalowanej aplikacji, a dla reszty kolorowy kwadrat z literą. */
@Composable
private fun AppIcon(a: Store.Rec, tick: Int, size: Dp) {
    val ctx = LocalContext.current
    val img by produceState<ImageBitmap?>(null, a.pkg, tick) {
        value = withContext(Dispatchers.IO) {
            try { ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(160, 160).asImageBitmap() } catch (_: Exception) { null }
        }
    }
    val shape = RoundedCornerShape(size * 0.24f)
    val i = img
    if (i != null) Image(i, null, Modifier.size(size).clip(shape))
    else {
        val hue = (a.pkg.hashCode().toUInt() % 360u).toFloat()
        Box(
            Modifier.size(size).clip(shape).background(Brush.linearGradient(listOf(Color.hsv(hue, 0.55f, 0.85f), Color.hsv((hue + 40) % 360, 0.65f, 0.6f)))),
            contentAlignment = Alignment.Center,
        ) { Text(Lang.raw(a.name.take(1)).orEmpty(), fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold, color = Color.White) }
    }
}

/** Strona aplikacji: Sklep Play, a bez niego przeglądarka. */
private fun openPlay(ctx: Context, pkg: String) {
    val store = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    for (i in listOf(store, web)) {
        try { ctx.startActivity(i); return } catch (_: ActivityNotFoundException) {} catch (_: SecurityException) {}
    }
    Launch.toast("Na tym radiu nie ma Sklepu Google Play")
}
