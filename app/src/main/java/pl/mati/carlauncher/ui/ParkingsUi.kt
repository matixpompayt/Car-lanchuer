package pl.mati.carlauncher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.caros.core.Parkings
import pl.mati.carlauncher.data.Lang
import pl.mati.carlauncher.data.ParkNear
import pl.mati.carlauncher.data.RouteRepository

private val P_BLUE = Color(0xFF1F6FE0)
private val P_GREEN = Color(0xFF1E9E55)

fun parkColor(s: Parkings.Spot): Color = if (s.fee == false && !s.customers) P_GREEN else P_BLUE

/** Ikonka P jak znak „parking” – otwiera listę parkingów przy celu. */
@Composable
fun ParkButton(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(P_BLUE).clickable(onClickLabel = "Parkingi przy celu") { ParkNear.open() },
        contentAlignment = Alignment.Center,
    ) { Text("P", fontSize = (size.value * 0.56f).sp, lineHeight = (size.value * 0.6f).sp, fontWeight = FontWeight.Bold, color = Color.White) }
}

/** Opłata: „darmowy”, „płatny”, „płatny Mo-Fr 08:00-18:00”, „opłata nieznana”. */
fun feeText(s: Parkings.Spot): String = when {
    s.fee == false -> "darmowy"
    s.feeHours != null -> "płatny ${daysPl(s.feeHours!!)}"
    s.fee == true -> "płatny"
    else -> "opłata nieznana"
}

private fun daysPl(h: String): String {
    if (Lang.en) return h
    var t = h
    for ((a, b) in listOf("Mo" to "pn", "Tu" to "wt", "We" to "śr", "Th" to "cz", "Fr" to "pt", "Sa" to "sb", "Su" to "nd", "PH" to "święta")) t = t.replace(Regex("\\b$a\\b"), b)
    return t
}

private fun stayText(v: String): String {
    val m = Regex("^([0-9.]+) *(h|hour|hours|hr|min|minutes|day|days)$", RegexOption.IGNORE_CASE).find(v.trim()) ?: return v
    val n = m.groupValues[1]
    return when {
        m.groupValues[2].startsWith("h", true) -> "$n h"
        m.groupValues[2].startsWith("m", true) -> "$n min"
        else -> if (n == "1") "1 dzień" else "$n dni"
    }
}

/** Prawa strona ekranu nawigacji: lista parkingów (numery jak na pinezkach na mapie). */
@Composable
fun ColumnScope.ParkingsPanel(st: ParkNear.State) {
    val ctx = LocalContext.current
    val accent = LocalAccent.current
    val plan by RouteRepository.plan.collectAsState()
    val route by RouteRepository.route.collectAsState()
    val nowParking = if (plan != null) plan?.finalDest != null else route?.finalDest != null
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Parkingi przy celu", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Text(Lang.raw(st.target.name).orEmpty(), fontSize = 16.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoundIconButton(Icons.Rounded.Close, "Zamknij", 48.dp, { ParkNear.dismiss() })
    }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            st.loading -> Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Spinner(); Text("Szukam parkingów…", fontSize = 18.sp, color = CarColors.Text2)
            }
            st.error -> {
                Text("Nie udało się pobrać parkingów. Sprawdź internet.", fontSize = 18.sp, color = CarColors.Orange)
                SecondaryButton("Ponów", { ParkNear.retry() }, Modifier.fillMaxWidth(), height = 56.dp)
            }
            st.spots.isEmpty() -> Text("Na mapie nie ma parkingów do 2 km od celu", fontSize = 18.sp, color = CarColors.Text2)
            else -> {
                st.spots.forEachIndexed { i, s -> SpotRow(i + 1, s, s.id == st.selected, { ParkNear.select(s.id) }) { ParkNear.go(ctx, s) } }
                Text(
                    "Dane z OpenStreetMap. Nie widać, ile miejsc jest teraz wolnych.",
                    fontSize = 14.sp, color = CarColors.Muted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }
    }
    if (nowParking) SecondaryButton("Jedź prosto do celu", { ParkNear.go(ctx, null) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Flag)
    else if (st.selected != null) st.spots.firstOrNull { it.id == st.selected }?.let { s ->
        PrimaryButton("Jedź na ten parking", { ParkNear.go(ctx, s) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Navigation)
    }
}

@Composable
private fun SpotRow(n: Int, s: Parkings.Spot, sel: Boolean, onSelect: () -> Unit, onGo: () -> Unit) {
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).carSurface(shape, CarColors.Card)
            .background(if (sel) accent.copy(alpha = 0.14f) else Color.Transparent)
            .border(2.dp, if (sel) accent else Color.Transparent, shape)
            .clickable(onClick = onSelect).padding(start = 12.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(parkColor(s)), contentAlignment = Alignment.Center) {
            Text("$n", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            val kind = ParkNear.kindName(s)
            Text(s.name.ifBlank { null }?.let { Lang.raw(it) } ?: kind, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${s.walkMin} min pieszo", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = CarColors.Text2, maxLines = 1)
                Text("·", fontSize = 15.sp, color = CarColors.Muted)
                Text(
                    feeText(s), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = when (s.fee) { false -> CarColors.Green; true -> CarColors.Orange; null -> CarColors.Muted },
                )
            }
            val more = listOfNotNull(
                kind.takeIf { s.name.isNotBlank() && it != "Parking" },
                "tylko dla klientów".takeIf { s.customers },
                s.capacity?.let { "miejsc: $it" },
                s.maxStay?.let { "postój do ${stayText(it)}" },
            ).joinToString(" · ")
            if (more.isNotBlank()) Text(more, fontSize = 14.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(accent).clickable(onClickLabel = "Jedź na ten parking", onClick = onGo),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Navigation, "Jedź na ten parking", tint = CarColors.Bg, modifier = Modifier.size(28.dp)) }
    }
}

/** Pinezki parkingów na mapę: numer jak na liście, zielona – darmowy, wybrany większy. */
object ParkPins {
    fun key(n: Int, free: Boolean, sel: Boolean) = "park_${n}_${if (free) "g" else "b"}${if (sel) "s" else ""}"

    fun bitmap(n: Int, free: Boolean, sel: Boolean, density: Float): Bitmap {
        val w = (if (sel) 50f else 38f) * density
        val h = w * 1.24f
        val b = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = w * 0.06f
        val box = RectF(m, m, w - m, w - m)
        val r = w * 0.26f
        fun shape(grow: Float) = Path().apply {
            addRoundRect(RectF(box.left - grow, box.top - grow, box.right + grow, box.bottom + grow), r + grow, r + grow, Path.Direction.CW)
            val t = Path().apply { moveTo(w * 0.34f - grow, w * 0.9f); lineTo(w * 0.66f + grow, w * 0.9f); lineTo(w / 2, h - m + grow); close() }
            op(t, Path.Op.UNION)
        }
        p.color = android.graphics.Color.WHITE
        c.drawPath(shape(m * 0.9f), p)
        p.color = if (sel) android.graphics.Color.rgb(232, 110, 20) else if (free) android.graphics.Color.rgb(30, 158, 85) else android.graphics.Color.rgb(31, 111, 224)
        c.drawPath(shape(0f), p)
        p.color = android.graphics.Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.isFakeBoldText = true
        p.textSize = w * 0.52f
        c.drawText("$n", w / 2, box.centerY() - (p.ascent() + p.descent()) / 2, p)
        return b
    }
}
