package pl.mati.carlauncher.ui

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
            val kind = Parkings.kindName(s)
            Text(s.name.ifBlank { null }?.let { Lang.raw(it) } ?: kind, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${s.walkMin} min pieszo", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = CarColors.Text2, maxLines = 1)
                Text("·", fontSize = 15.sp, color = CarColors.Muted)
                Text(
                    Parkings.feeText(s, Lang.en), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = when (s.fee) { false -> CarColors.Green; true -> CarColors.Orange; null -> CarColors.Muted },
                )
            }
            val more = Parkings.details(s)
            if (more.isNotBlank()) Text(more, fontSize = 14.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(accent).clickable(onClickLabel = "Jedź na ten parking", onClick = onGo),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Navigation, "Jedź na ten parking", tint = CarColors.Bg, modifier = Modifier.size(28.dp)) }
    }
}
