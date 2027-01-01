package pl.mati.carlauncher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.caros.core.Abroad
import pl.mati.caros.core.Abroad.Need
import pl.mati.caros.core.Countries
import pl.mati.carlauncher.data.AbroadWatch
import pl.mati.carlauncher.data.Lang
import pl.mati.carlauncher.data.ParkingRepository
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.RouteRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val EU_BLUE = Color(0xFF1B3F9C)
private val EU_STAR = Color(0xFFFFCC00)
private val SIGN_RED = Color(0xFFE0262B)

fun dayText(t: Long): String = SimpleDateFormat("d.MM.yyyy", Locale.ROOT).format(Date(t))

/** Tablica kraju jak na granicy: niebieska z gwiazdkami i literami z tablic rejestracyjnych (Szwajcaria – biały krzyż). */
@Composable
fun CountrySign(iso: String, size: Dp) {
    val code = AbroadWatch.country(iso)?.sign ?: iso
    val swiss = iso == "CH"
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.2f)).background(if (swiss) Color(0xFFDA1F26) else EU_BLUE), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            if (swiss) {
                drawRect(Color.White, Offset(w * 0.41f, w * 0.2f), Size(w * 0.18f, w * 0.6f))
                drawRect(Color.White, Offset(w * 0.2f, w * 0.41f), Size(w * 0.6f, w * 0.18f))
            } else for (i in 0 until 12) {
                val a = Math.toRadians(i * 30.0 - 90)
                val c = Offset(w / 2 + (cos(a) * w * 0.385).toFloat(), w / 2 + (sin(a) * w * 0.385).toFloat())
                val p = Path()
                for (k in 0 until 10) {
                    val r = w * (if (k % 2 == 0) 0.062f else 0.025f)
                    val b = Math.toRadians(k * 36.0 - 90)
                    val x = c.x + (cos(b) * r).toFloat(); val y = c.y + (sin(b) * r).toFloat()
                    if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                drawPath(p, EU_STAR)
            }
        }
        if (!swiss) Text(Lang.raw(code)!!, fontSize = (size.value * (if (code.length >= 3) 0.2f else if (code.length == 2) 0.27f else 0.34f)).sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
    }
}

/** Znak ograniczenia z podpisem; 0 – koniec ograniczeń (bez limitu). */
@Composable
private fun LimitMini(v: Int, label: String, size: Dp) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (v == 0) Canvas(Modifier.size(size)) {
            val w = this.size.width
            drawCircle(Color.White)
            drawCircle(Color(0xFF9AA0A8), style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.03f), radius = w * 0.485f)
            for (i in -2..2) {
                val o = i * w * 0.075f
                drawLine(Color(0xFF15181C), Offset(w * 0.24f + o, w * 0.76f + o), Offset(w * 0.76f + o, w * 0.24f + o), w * 0.032f)
            }
        } else Box(Modifier.size(size).clip(CircleShape).background(Color.White).border(size * 0.12f, SIGN_RED, CircleShape), contentAlignment = Alignment.Center) {
            Text("$v", color = Color(0xFF111111), fontWeight = FontWeight.Bold, fontSize = (size.value * (if (v >= 100) 0.33f else 0.4f)).sp)
        }
        Text(label, fontSize = 13.sp, color = CarColors.Text2, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable
fun LimitsRow(c: Abroad.Country, size: Dp = 60.dp, modifier: Modifier = Modifier) {
    val l = c.limits()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        l.urban?.let { LimitMini(it, "miasto", size) }
        l.rural?.let { LimitMini(it, "poza miastem", size) }
        l.express?.let { LimitMini(it, "ekspresowa", size) }
        l.motorway?.let { LimitMini(it, "autostrada", size) }
    }
}

/** Stan winiety: napis, kolor i czy czegoś brakuje. */
private data class VigState(val text: String, val color: Color, val missing: Boolean)

@Composable
private fun vigState(c: Abroad.Country, need: Need): VigState {
    val vs by Prefs.vignettes.collectAsState()
    val v = c.vignette ?: return VigState("Bez winiety", CarColors.Green, false)
    val until = vs[c.iso]
    val now = System.currentTimeMillis()
    return when {
        until != null && until >= now -> VigState("Winieta ważna do ${dayText(until)}", CarColors.Green, false)
        need == Need.AVOIDED -> VigState("Trasa omija drogi z winietą", CarColors.Text2, false)
        until != null -> VigState("Winieta skończyła się ${dayText(until)}", CarColors.Orange, true)
        v.national -> VigState("Winieta potrzebna też na drogach krajowych", CarColors.Orange, true)
        need == Need.YES -> VigState("Potrzebna winieta na Twojej trasie", CarColors.Orange, true)
        else -> VigState("Winieta potrzebna na autostradach", CarColors.Orange, true)
    }
}

private fun validLabel(v: Abroad.Validity): String = when (v.days) {
    0 -> "Roczna do ${dayText(v.until)}"
    1 -> "Dziś"
    365 -> "Rok"
    else -> "${v.days} dni"
}

/** „Mam winietę”: wybór, na ile jest ważna (licząc od dziś). */
@Composable
private fun ValidityChips(c: Abroad.Country, onPick: () -> Unit) {
    val v = c.vignette ?: return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Ważna od dziś:", fontSize = 16.sp, color = CarColors.Muted)
        Abroad.validity(v).forEach { o ->
            CarChip(validLabel(o), false, {
                Prefs.setVignette(c.iso, o.until)
                Toaster.show("Zapisane: winieta ${Countries.name(c.iso)} do ${dayText(o.until)}")
                onPick()
            })
        }
    }
}

@Composable
private fun Qr(url: String, size: Dp) {
    val b = remember(url) { ParkingRepository.qr(url, 320)?.asImageBitmap() } ?: return
    Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(6.dp)) {
        androidx.compose.foundation.Image(b, "Kod QR", modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun InfoLine(icon: ImageVector, tint: Color, text: String, size: Int = 17) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        Text(text, fontSize = size.sp, color = CarColors.Text2, modifier = Modifier.weight(1f))
    }
}

// ---------- karta w czasie jazdy ----------

/** Karta przed granicą / strefą: u góry na każdym ekranie, sama znika po pół minuty. */
@Composable
fun AbroadBanner() {
    val card by AbroadWatch.card.collectAsState()
    var last by remember { mutableStateOf<AbroadWatch.Card?>(null) }
    card?.let { last = it }
    var picking by remember(card) { mutableStateOf(false) }
    LaunchedEffect(card, picking) {
        if (card == null) return@LaunchedEffect
        kotlinx.coroutines.delay(if (picking) 60_000 else 30_000)
        AbroadWatch.card.value = null
    }
    Box(
        Modifier.fillMaxWidth().padding(start = CarColors.theme.insetStart + 12.dp, end = CarColors.theme.insetEnd + 12.dp, top = 58.dp + CarColors.theme.insetTop),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(card != null, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            val shape = RoundedCornerShape(28.dp)
            Column(
                Modifier.widthIn(max = 940.dp).clip(shape).carSurface(shape, CarColors.Panel, heavy = true).border(2.dp, LocalAccent.current.copy(alpha = 0.55f), shape)
                    .clickable(enabled = false) {}.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (val k = last) {
                    is AbroadWatch.Card.Border -> BorderCard(k, picking) { picking = it }
                    is AbroadWatch.Card.Zone -> ZoneCard(k)
                    is AbroadWatch.Card.Ends -> EndsCard(k, picking) { picking = it }
                    null -> Unit
                }
            }
        }
    }
}

private fun hide() { AbroadWatch.card.value = null }

@Composable
private fun CardHead(iso: String, title: String, sub: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        CountrySign(iso, 78.dp)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
        RoundIconButton(Icons.Rounded.Close, "Zamknij", 48.dp, ::hide)
    }
}

@Composable
private fun BorderCard(k: AbroadWatch.Card.Border, picking: Boolean, onPicking: (Boolean) -> Unit) {
    val c = AbroadWatch.country(k.iso) ?: return
    val st = vigState(c, k.need)
    val sticker by Prefs.greenSticker.collectAsState()
    CardHead(k.iso, Countries.name(k.iso), if (k.distM == null) "Limity prędkości i opłaty" else "Granica za ${formatDistance(k.distM.toDouble())}") { LimitsRow(c, 58.dp) }
    c.rainMotorway?.let { InfoLine(Icons.Rounded.WaterDrop, Color(0xFF5AB4FF), "W deszczu: ekspresowa ${c.rainExpress}, autostrada $it") }
    if (c.vignette != null) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(st.color.copy(alpha = 0.13f)).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(if (st.missing) Icons.Rounded.ConfirmationNumber else Icons.Rounded.CheckCircle, null, tint = st.color, modifier = Modifier.size(34.dp))
        Column(Modifier.weight(1f)) {
            Text(st.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            if (st.missing) Text("Oficjalna strona: ${c.vignette!!.shop}", fontSize = 16.sp, color = CarColors.Text2)
        }
        if (st.missing) Qr(c.vignette!!.url, 96.dp)
    }
    c.toll?.let { InfoLine(Icons.Rounded.Payments, CarColors.Muted, it.get(Lang.en)) }
    if (c.sticker == "green" && !sticker) InfoLine(Icons.Rounded.Eco, CarColors.Green, "W wielu miastach wjazd tylko z zieloną plakietką (Umweltplakette)")
    if (picking) ValidityChips(c, ::hide)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (st.missing && !picking) PrimaryButton("Mam winietę", { onPicking(true) })
        if (c.sticker == "green" && !sticker) SecondaryButton("Mam plakietkę", { Prefs.setGreenSticker(true); hide() }, height = 56.dp)
        SecondaryButton("Nie przypominaj: ${Countries.name(k.iso)}", {
            Prefs.setAbroadMuted(k.iso, true); hide()
            Toaster.show("Włączysz z powrotem w ustawieniach „Za granicą”")
        }, height = 56.dp)
    }
}

@Composable
private fun ZoneCard(k: AbroadWatch.Card.Zone) {
    val c = AbroadWatch.country(k.iso) ?: return
    CardHead(k.iso, "Strefa ekologiczna", listOf(if (k.distM >= 100) "za ${formatDistance(k.distM.toDouble())}" else "przed Tobą", Lang.raw(k.name).orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")) {
        Icon(Icons.Rounded.Eco, null, tint = CarColors.Green, modifier = Modifier.size(54.dp))
    }
    c.zone?.let { Text(it.get(Lang.en), fontSize = 20.sp, fontWeight = FontWeight.Medium) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (c.sticker == "green") PrimaryButton("Mam zieloną plakietkę", { Prefs.setGreenSticker(true); hide() })
        SecondaryButton("Nie przypominaj o tej strefie", { Prefs.setAbroadMuted(k.id, true); hide() })
    }
}

@Composable
private fun EndsCard(k: AbroadWatch.Card.Ends, picking: Boolean, onPicking: (Boolean) -> Unit) {
    val c = AbroadWatch.country(k.iso) ?: return
    val v = c.vignette ?: return
    CardHead(k.iso, "Winieta się kończy", "${Countries.name(k.iso)}, ważna do ${dayText(k.until)}") { Qr(v.url, 84.dp) }
    Text("Nową kupisz na oficjalnej stronie: ${v.shop}", fontSize = 18.sp, color = CarColors.Text2)
    if (picking) ValidityChips(c, ::hide)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!picking) PrimaryButton("Mam nową", { onPicking(true) })
        SecondaryButton("Rozumiem", ::hide)
    }
}

// ---------- przy planowaniu trasy ----------

/** Pasek „Za granicą” pod wariantami trasy: kraje po drodze i co trzeba mieć. */
@Composable
fun AbroadPlan(p: RouteRepository.Plan) {
    val on by Prefs.abroadOn.collectAsState()
    val r = p.chosen ?: return
    LaunchedEffect(p.alternatives.map { it.id }) { p.alternatives.forEach { AbroadWatch.prepare(it) } }
    val info by AbroadWatch.routes.collectAsState()
    val muted by Prefs.abroadMuted.collectAsState()
    val green by Prefs.greenSticker.collectAsState()
    val i = info[r.id] ?: return
    val zones = i.zones.filter { it.zone.id !in muted && !(green && AbroadWatch.country(it.zone.iso)?.sticker == "green") }.distinctBy { it.zone.id }
    if (!on || (i.stops.isEmpty() && zones.isEmpty())) return
    var open by remember { mutableStateOf<AbroadWatch.Stop?>(null) }
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().clip(shape).carSurface(shape, CarColors.Card).padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (i.stops.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Public, null, tint = LocalAccent.current, modifier = Modifier.size(24.dp))
            Text("Za granicą", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        i.stops.distinctBy { it.country.iso }.forEach { s ->
            val need = if (i.stops.any { it.country.iso == s.country.iso && it.need == Need.YES }) Need.YES else s.need
            val st = vigState(s.country, need)
            val km = i.stops.filter { it.country.iso == s.country.iso }.sumOf { it.leg.toM - it.leg.fromM }
            Row(
                Modifier.fillMaxWidth().clickable { open = AbroadWatch.Stop(s.country, s.leg, need) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CountrySign(s.country.iso, 46.dp)
                Column(Modifier.weight(1f)) {
                    Text("${Countries.name(s.country.iso)} · ${formatDistance(km)}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(st.text, fontSize = 15.sp, color = st.color, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = CarColors.Muted, modifier = Modifier.size(24.dp))
            }
        }
        if (zones.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Eco, null, tint = CarColors.Green, modifier = Modifier.size(32.dp)) }
            Column(Modifier.weight(1f)) {
                Text("Strefa ekologiczna: " + zones.take(3).joinToString(", ") { it.zone.place }, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                AbroadWatch.country(zones[0].zone.iso)?.zone?.let { Text(it.get(Lang.en), fontSize = 15.sp, color = CarColors.Text2) }
            }
        }
    }
    open?.let { s -> CountryPanel(s.country, s.need) { open = null } }
}

/** Wszystko o kraju: limity, winieta z kodem QR do oficjalnej strony, opłaty, strefy. */
@Composable
fun CountryPanel(c: Abroad.Country, need: Need, onDismiss: () -> Unit) {
    CarPanel(onDismiss, Countries.name(c.iso), "Auta osobowe do 3,5 t", Icons.Rounded.Public, width = 900.dp, scroll = true) { _ ->
        val st = vigState(c, need)
        val vs by Prefs.vignettes.collectAsState()
        val muted by Prefs.abroadMuted.collectAsState()
        val green by Prefs.greenSticker.collectAsState()
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            LimitsRow(c, 78.dp)
            c.limits().rec?.let { Text("Na autostradzie zalecane $it km/h, chyba że znaki mówią inaczej", fontSize = 16.sp, color = CarColors.Muted) }
            c.rainMotorway?.let { InfoLine(Icons.Rounded.WaterDrop, Color(0xFF5AB4FF), "W deszczu: ekspresowa ${c.rainExpress}, autostrada $it") }
            c.vignette?.let { v ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(st.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = st.color)
                        Text("Kup na oficjalnej stronie: ${v.shop}", fontSize = 17.sp, color = CarColors.Text2)
                        Text("Zeskanuj kod telefonem. Pośrednicy doliczają prowizję.", fontSize = 15.sp, color = CarColors.Muted)
                    }
                    Qr(v.url, 130.dp)
                }
                val until = vs[c.iso]
                if (until == null || until < System.currentTimeMillis()) ValidityChips(c) {}
                else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Ważna do", fontSize = 17.sp, color = CarColors.Muted)
                    RoundIconButton(Icons.Rounded.Remove, "Dzień krócej", 48.dp, { Prefs.setVignette(c.iso, until - 86_400_000L) })
                    Text(dayText(until), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    RoundIconButton(Icons.Rounded.Add, "Dzień dłużej", 48.dp, { Prefs.setVignette(c.iso, until + 86_400_000L) })
                    SecondaryButton("Usuń", { Prefs.setVignette(c.iso, null) }, height = 48.dp)
                }
            }
            c.toll?.let { InfoLine(Icons.Rounded.Payments, CarColors.Muted, it.get(Lang.en), 18) }
            c.zone?.let { InfoLine(Icons.Rounded.Eco, CarColors.Green, "Strefy ekologiczne: " + it.get(Lang.en), 18) }
            if (c.sticker == "green") SettingRow("Mam zieloną plakietkę", "CAR OS nie będzie ostrzegał przed niemieckimi strefami", onClick = { Prefs.setGreenSticker(!green) }) { CarSwitch(green) }
            SettingRow("Przypominaj o tym kraju", "Karta i głos przed granicą", onClick = { Prefs.setAbroadMuted(c.iso, c.iso !in muted) }) { CarSwitch(c.iso !in muted) }
        }
    }
}

// ---------- ustawienia ----------

fun LazyListScope.abroadItems() {
    item {
        val v by Prefs.abroadOn.collectAsState()
        SettingRow("Przypomnienie przed granicą", "Ok. 10 km wcześniej: limity prędkości, winieta i opłaty", onClick = { Prefs.setAbroadOn(!v) }) { CarSwitch(v) }
    }
    item {
        val v by Prefs.abroadZones.collectAsState()
        SettingRow("Strefy ekologiczne", "Ostrzeżenie przed wjazdem, np. do Berlina (dane z OpenStreetMap)", onClick = { Prefs.setAbroadZones(!v) }) { CarSwitch(v) }
    }
    item {
        val v by Prefs.abroadVoice.collectAsState()
        SettingRow("Komunikat głosem", "Np. „Za 10 kilometrów granica: Czechy” (działa też przy wyłączonym głosie nawigacji)", onClick = { Prefs.setAbroadVoice(!v) }) { CarSwitch(v) }
    }
    item {
        val v by Prefs.greenSticker.collectAsState()
        SettingRow("Mam zieloną plakietkę", "Niemiecka Umweltplakette na szybie, wtedy bez ostrzeżeń o strefach w Niemczech", onClick = { Prefs.setGreenSticker(!v) }) { CarSwitch(v) }
    }
    item { SectionLabel("Moje winiety") }
    items(listOf("CZ", "SK", "AT", "HU", "SI", "CH", "RO", "BG")) { iso -> CountryRow(iso) }
    item { SectionLabel("Limity i opłaty w innych krajach") }
    items(listOf("DE", "HR", "IT", "LT", "PL")) { iso -> CountryRow(iso) }
    item {
        val d by AbroadWatch.updated.collectAsState()
        val day = d.split('-').let { if (it.size == 3) "${it[2].trimStart('0')}.${it[1]}.${it[0]}" else d }
        Text(
            "Przepisy z dnia $day, pobierają się same. Znaki na drodze są ważniejsze. CAR OS nie sprawdza, czy winieta jest opłacona.",
            fontSize = 15.sp, color = CarColors.Muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun CountryRow(iso: String) {
    AbroadWatch.updated.collectAsState().value
    val c = AbroadWatch.country(iso) ?: return
    val muted by Prefs.abroadMuted.collectAsState()
    var open by remember { mutableStateOf(false) }
    val vs by Prefs.vignettes.collectAsState()
    val shape = RoundedCornerShape(CarColors.theme.radius(20.dp))
    val until = vs[iso]
    val l = c.limits()
    Row(
        Modifier.fillMaxWidth().clip(shape).carSurface(shape, CarColors.Card).clickable { open = true }.padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        CountrySign(iso, 52.dp)
        Column(Modifier.weight(1f)) {
            Text(Countries.name(iso), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "${l.urban} / ${l.rural} / " + (if (l.motorway == 0) "bez limitu" else "${l.motorway}") + " km/h" + (if (iso in muted) " · bez przypomnień" else ""),
                fontSize = 15.sp, color = CarColors.Muted,
            )
        }
        if (c.vignette != null) Text(
            when { until == null -> "nie mam"; until < System.currentTimeMillis() -> "skończyła się"; else -> "do ${dayText(until)}" },
            fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (until != null && until >= System.currentTimeMillis()) CarColors.Green else CarColors.Muted,
        )
        Icon(Icons.Rounded.ChevronRight, null, tint = CarColors.Muted, modifier = Modifier.size(26.dp))
    }
    if (open) CountryPanel(c, if (c.vignette?.national == true) Need.YES else Need.MAYBE) { open = false }
}
