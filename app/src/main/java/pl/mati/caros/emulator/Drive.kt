package pl.mati.caros.emulator

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.max

fun km(m: Double): String = if (m < 1000) "${(m / 10).toInt() * 10} m" else String.format(Locale("pl"), if (m < 100_000) "%.1f km" else "%.0f km", m / 1000)

/** Pasek jazdy: odtwarzanie trasy jak filmu. Wykres to prędkość na trasie, przeciągnięcie przenosi auto. */
@Composable
fun DriveBar(a: MainActivity, wide: Boolean, low: Boolean) {
    val d = a.dash; val r = a.route
    Row(Modifier.fillMaxWidth().background(C.Panel).padding(horizontal = 14.dp, vertical = if (low) 6.dp else 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(
            Modifier.size(if (low) 46.dp else 56.dp).clip(CircleShape).background(if (a.driving) C.Hot else C.Accent)
                .clickable(enabled = a.busy == null, onClickLabel = if (a.driving) "Zatrzymaj auto" else "Jedź", role = Role.Button) { a.playPause() }, Alignment.Center,
        ) { Glyph(if (a.driving) R.drawable.i_pause else R.drawable.i_play_arrow, C.OnAccent, 32.dp) }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                T(a.busy?.let { "Wyznaczam trasę: $it" } ?: r?.name ?: "Jedź po Warszawie albo wybierz trasę", 14, w = FontWeight.Medium, modifier = Modifier.weight(1f), lines = 1)
                if (r != null) T("${km(d.along)} z ${km(r.length)}", 13, C.Dim, lines = 1)
            }
            Profile(a, r, if (low) 24 else 38)
        }
        Column(horizontalAlignment = Alignment.End) { Num("${d.speed}", if (low) 28 else 38); if (!low) T("km/h", 12, C.Dim) }
        if (wide) {
            Spacer(Modifier.width(6.dp))
            Read("Obroty", "${d.rpm}"); Read("Bieg", if (d.gear == 0) "N" else "${d.gear}")
            Read("Płyn", "${d.coolant}°", d.coolant > 110); Read("Olej", "${d.oil}°", d.oil > 125)
            Read("Napięcie", String.format(Locale("pl"), "%.1f V", d.volt), d.volt < 12.2f); Read("Paliwo", "${a.fuel.toInt()}%", a.fuel < 8)
        }
    }
}

@Composable
private fun Read(t: String, v: String, bad: Boolean = false) = Column(Modifier.widthIn(min = 62.dp)) { T(t, 12, C.Dim, lines = 1); Num(v, 21, if (bad) C.Hot else C.Ink) }

@Composable
private fun Profile(a: MainActivity, r: Engine.Route?, h: Int) {
    var drag by remember { mutableStateOf<Float?>(null) }
    // 240 słupków wystarczy na każdą szerokość; najwyższa prędkość z odcinka
    val bars = remember(r) {
        if (r == null) null else FloatArray(240).also { o -> for (i in r.lat.indices) { val k = (r.at[i] / max(1.0, r.length) * 239).toInt().coerceIn(0, 239); o[k] = max(o[k], r.kmh[i].toFloat()) }; for (i in 1 until 240) if (o[i] == 0f) o[i] = o[i - 1] }
    }
    Canvas(
        Modifier.fillMaxWidth().height(h.dp).padding(top = 4.dp)
            .pointerInput(r) { if (r != null) detectTapGestures { p -> a.engine.seek(p.x / size.width.toDouble()) } }
            .pointerInput(r) {
                if (r != null) detectHorizontalDragGestures(onDragStart = { drag = it.x / size.width }, onDragEnd = { drag?.let { f -> a.engine.seek(f.toDouble()) }; drag = null }, onDragCancel = { drag = null }) { c, _ -> c.consume(); drag = (c.position.x / size.width).coerceIn(0f, 1f) }
            },
    ) {
        val base = size.height - 1.dp.toPx()
        if (bars == null) { drawLine(C.Edge, Offset(0f, base), Offset(size.width, base), 2.dp.toPx()); return@Canvas }
        val top = max(60f, bars.max()) * 1.1f
        val p = Path().apply {
            moveTo(0f, base)
            for (i in bars.indices) { val y = base - bars[i] / top * base; lineTo(size.width * i / 240f, y); lineTo(size.width * (i + 1) / 240f, y) }
            lineTo(size.width, base); close()
        }
        val x = size.width * (drag ?: (a.dash.along / max(1.0, r!!.length)).toFloat())
        drawPath(p, C.Raised)
        clipRect(right = x) { drawPath(p, C.Accent.copy(alpha = .55f)) }
        drawPath(p, C.Edge, style = Stroke(1.dp.toPx()))
        drawRect(C.Ink, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        drawCircle(C.Ink, 5.dp.toPx(), Offset(x, base - 3.dp.toPx()))
    }
}
