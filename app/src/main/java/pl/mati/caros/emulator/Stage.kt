package pl.mati.caros.emulator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

enum class Shown(val label: String, val icon: Int) { CLUSTER("Licznik", R.drawable.i_speed), RADIO("Radio", R.drawable.i_radio), PHONE("Telefon", R.drawable.i_smartphone) }

private class Spot(val x: Float, val y: Float, val w: Float, val h: Float)

private const val GAP = 14f
private const val CLUSTER = 1920f / 720f

private fun bezel(s: Shown) = when (s) { Shown.CLUSTER -> 9f; Shown.RADIO -> 8f; Shown.PHONE -> 6f }

/** Miejsce każdego ekranu (dp): jak największe, w prawdziwych proporcjach. Licznik nad radiem, telefon obok albo pod spodem. */
private fun plan(w: Float, h: Float, on: Set<Shown>, ratio: (Shown) -> Float, cap: Float): Map<Shown, Spot> {
    fun hOf(s: Shown, fw: Float) = cap + (fw - 2 * bezel(s)) / ratio(s) + 2 * bezel(s)
    fun wOf(s: Shown, fh: Float) = (fh - cap - 2 * bezel(s)) * ratio(s) + 2 * bezel(s)
    val col = listOf(Shown.CLUSTER, Shown.RADIO).filter { it in on }; val phone = Shown.PHONE in on
    fun colH(cw: Float) = col.sumOf { hOf(it, cw).toDouble() }.toFloat() + GAP * (col.size - 1)
    fun colW(ch: Float): Float {
        val fixed = col.sumOf { (cap + 2 * bezel(it) - 2 * bezel(it) / ratio(it)).toDouble() }.toFloat() + GAP * (col.size - 1)
        return (ch - fixed) / col.sumOf { (1 / ratio(it)).toDouble() }.toFloat()
    }
    val out = HashMap<Shown, Spot>()
    fun put(x: Float, y0: Float, cw: Float) { var y = y0; col.forEach { val fh = hOf(it, cw); out[it] = Spot(x, y, cw, fh); y += fh + GAP } }
    if (col.isEmpty()) { val pw = minOf(w, wOf(Shown.PHONE, h)); val ph = hOf(Shown.PHONE, pw); out[Shown.PHONE] = Spot((w - pw) / 2, (h - ph) / 2, pw, ph); return out }
    if (!phone) { val cw = minOf(w, colW(h)); put((w - cw) / 2, (h - colH(cw)) / 2, cw); return out }
    if (w > h) {
        val pw = minOf(wOf(Shown.PHONE, h), w * .36f); val cw = minOf(colW(h), w - pw - GAP * 1.5f); val x = (w - cw - pw - GAP * 1.5f) / 2; val ph = hOf(Shown.PHONE, pw)
        put(x, (h - colH(cw)) / 2, cw); out[Shown.PHONE] = Spot(x + cw + GAP * 1.5f, (h - ph) / 2, pw, ph)
    } else {
        val cw = minOf(w, colW(h * .58f)); val ch = colH(cw); val pw = minOf(w, wOf(Shown.PHONE, h - ch - GAP)); val ph = hOf(Shown.PHONE, pw); val y = (h - ch - GAP - ph) / 2
        put((w - cw) / 2, y, cw); out[Shown.PHONE] = Spot((w - pw) / 2, y + ch + GAP, pw, ph)
    }
    return out
}

@Composable
fun Stage(a: MainActivity, m: Modifier) = BoxWithConstraints(m) {
    val cap = if (maxHeight < 330.dp) 0f else 34f
    // przy otwartej klawiaturze zostaje tylko ekran, na którym się pisze
    val on = if (a.typing) setOf(if (Device.last === a.phone) Shown.PHONE else Shown.RADIO) else a.focus?.let { setOf(it) } ?: a.shown
    val spots = plan(maxWidth.value, maxHeight.value, on, { when (it) { Shown.CLUSTER -> CLUSTER; Shown.RADIO -> a.radio.w.toFloat() / a.radio.h; Shown.PHONE -> a.phone.w.toFloat() / a.phone.h } }, cap)
    // kolejność i miejsce w drzewie stałe: ukryty ekran działa dalej poza widokiem
    Shown.entries.forEach { s -> key(s) { Frame(a, s, spots[s], cap) } }
}

@Composable
private fun Frame(a: MainActivity, s: Shown, at: Spot?, cap: Float) {
    if (s == Shown.CLUSTER && at == null) return
    val d = a.device(s)
    val m = if (at == null) Modifier.offset((-3000).dp).size(320.dp, 180.dp) else Modifier.offset(at.x.dp, at.y.dp).size(at.w.dp, at.h.dp)
    val outer = RoundedCornerShape(when (s) { Shown.CLUSTER -> 30.dp; Shown.RADIO -> 12.dp; Shown.PHONE -> 24.dp })
    val inner = RoundedCornerShape(when (s) { Shown.CLUSTER -> 22.dp; Shown.RADIO -> 5.dp; Shown.PHONE -> 18.dp })
    Column(m) {
        if (cap > 0) Caption(a, s, d, at?.w ?: 0f)
        // ramka urządzenia: czarny plastik ze światłem od góry
        Box(Modifier.fillMaxSize().clip(outer).background(Color(0xFF0C0D0F)).border(1.dp, Brush.verticalGradient(listOf(Color(0xFF7C848E), Color(0xFF1B1E22))), outer).padding(bezel(s).dp).clip(inner).background(Color.Black)) {
            if (s == Shown.CLUSTER) {
                val act = LocalContext.current as MainActivity
                AndroidView({ MirrorView(act, d) }, Modifier.fillMaxSize())
            } else AndroidView({ d.view }, Modifier.fillMaxSize().onGloballyPositioned { c -> val r = c.boundsInWindow(); d.spot("%d %d %d %d".format(r.left.toInt(), r.top.toInt(), r.width.toInt(), r.height.toInt())) })
            if (!d.running) Off(a, s, d)
        }
    }
}

@Composable
private fun Caption(a: MainActivity, s: Shown, d: Device, w: Float) = Row(Modifier.fillMaxWidth().height(34.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    T(s.label, 15, w = FontWeight.SemiBold, lines = 1)
    if (w > 330 && s != Shown.CLUSTER) T(d.version, 13, C.Dim, modifier = Modifier.padding(start = 8.dp), lines = 1)
    Spacer(Modifier.weight(1f))
    if (s == Shown.CLUSTER) {
        val go = { d.clusterView(!d.cluster) }
        T(if (d.cluster) "Wróć do radia" else "Widok licznika", 14, C.Accent, FontWeight.Medium, Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = d.running, onClick = go).padding(horizontal = 10.dp, vertical = 6.dp), 1)
    } else {
        IconBtn(R.drawable.i_arrow_back, "Wstecz", 34.dp, C.Dim, d.running) { d.back() }
        IconBtn(R.drawable.i_photo_camera, "Zrób zrzut", 34.dp, C.Dim, d.running) { a.shot(d) }
        if (w > 230) IconBtn(R.drawable.i_restart_alt, "Uruchom od nowa", 34.dp, C.Dim, d.on) { d.restart() }
    }
    IconBtn(if (a.focus == s) R.drawable.i_fullscreen_exit else R.drawable.i_fullscreen, if (a.focus == s) "Pokaż wszystkie ekrany" else "Powiększ", 34.dp, C.Dim) { a.focus = if (a.focus == s) null else s }
}

@Composable
private fun Off(a: MainActivity, s: Shown, d: Device) = Column(
    Modifier.fillMaxSize().background(Color(0xFF111316)).clickable(quiet(), null) { if (d.on) d.relaunch() else d.start() }.padding(12.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Glyph(if (s == Shown.CLUSTER) R.drawable.i_speed else R.drawable.i_power_settings_new, C.Dim, 28.dp)
    T(if (s == Shown.CLUSTER) "Pokazuje obraz z radia" else if (d.on) d.status.replaceFirstChar { it.uppercase() } else "Dotknij, żeby włączyć", 14, C.Dim, align = TextAlign.Center)
}
