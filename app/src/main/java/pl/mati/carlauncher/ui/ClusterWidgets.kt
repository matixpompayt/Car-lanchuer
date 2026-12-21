package pl.mati.carlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pl.mati.carlauncher.data.ForecastRepository
import pl.mati.carlauncher.data.RouteRepository
import pl.mati.carlauncher.data.WeatherRepository
import kotlin.math.roundToInt

/*
 * Widżety do dodania na licznik klasyczny (Ustaw elementy → Dodaj widżet).
 */

private val SNOW_BLUE = Color(0xFF7FC8FF)
private val SUN_YELLOW = Color(0xFFFFC53D)

/** Kolor ikony pogody: śnieg niebieski, opad – kolor deszczu, słońce żółte, reszta szara. */
@Composable
private fun wxTint(code: Int): Color = when (code) {
    in 71..77, 85, 86 -> SNOW_BLUE
    in 51..67, in 80..82, in 95..99 -> CarColors.RainText
    0, 1 -> SUN_YELLOW
    else -> CarColors.Text2
}

/** Przykład do ustawiania widżetu bez trasy. */
private fun sampleRouteWeather(): ForecastRepository.RouteWeather {
    val now = System.currentTimeMillis()
    val pts = listOf(0.0 to 3, 12.0 to 3, 25.0 to 61, 38.0 to 71, 52.0 to 71).mapIndexed { i, (km, code) ->
        ForecastRepository.WxPoint(km, now + (km * 60_000).toLong(), code, listOf(4.0, 3.0, 2.0, 0.0, -1.0)[i], i == 4)
    }
    return ForecastRepository.RouteWeather(
        rain = true, code = 71, kmAhead = 30, atTime = now + 30 * 60_000, text = "Śnieg za 30 km (ok. ${formatTime(now + 30 * 60_000)})",
        destTemp = -1.0, destCode = 71, destTime = now + 52 * 60_000, points = pts, kind = "snow",
    )
}

/**
 * Pogoda u celu i na trasie: pogoda u celu o godzinie przyjazdu, pasek punktów po drodze
 * (ikona, temperatura, km – na godzinę, o której tam dojedziesz) i najważniejsze ostrzeżenie.
 * Bez trasy – pogoda teraz.
 */
@Composable
fun RouteWeatherWidget(editing: Boolean) {
    val accent = LocalAccent.current
    val rwNow by ForecastRepository.routeWeather.collectAsState()
    val route by RouteRepository.route.collectAsState()
    val temp by WeatherRepository.temperature.collectAsState()
    val code by WeatherRepository.code.collectAsState()
    val w = rwNow ?: if (editing && route == null) remember { sampleRouteWeather() } else null
    Column(
        Modifier.width(390.dp).clip(RoundedCornerShape(20.dp)).background(CarColors.Panel.copy(alpha = 0.94f)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (w == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val c = code ?: 3
                Icon(weatherIcon(c), null, tint = wxTint(c), modifier = Modifier.size(34.dp))
                Column {
                    Text("Pogoda teraz", fontSize = 15.sp, color = CarColors.Muted)
                    Text((temp?.let { "$it° · " } ?: "") + weatherText(c), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            Text(
                if (route == null) "Wyznacz trasę – pokażę pogodę u celu i po drodze" else "Pobieram pogodę na trasie…",
                fontSize = 15.sp, color = CarColors.Muted,
            )
            return@Column
        }
        // u celu
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val dc = w.destCode ?: w.code
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(weatherIcon(dc), null, tint = wxTint(dc), modifier = Modifier.size(32.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("U celu" + (w.destTime?.let { " ok. ${formatTime(it)}" } ?: ""), fontSize = 15.sp, color = CarColors.Muted)
                Text(
                    (w.destTemp?.let { "${it.roundToInt()}° · " } ?: "") + weatherText(dc),
                    fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // pasek: punkty po drodze
        if (w.points.size >= 2) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(CarColors.Track))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                w.points.forEach { p ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(weatherIcon(p.code), null, tint = wxTint(p.code), modifier = Modifier.size(24.dp))
                        Text(p.temp?.let { "${it.roundToInt()}°" } ?: "–", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (p.dest) "cel" else if (p.km < 1) "teraz" else "${p.km.roundToInt()} km",
                            fontSize = 13.sp, color = if (p.dest) accent else CarColors.Muted,
                        )
                    }
                }
            }
        }
        // najważniejsze ostrzeżenie (opad, śnieg, burza, mgła, mróz…)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                routeWxIcon(w), null,
                tint = if (w.rain) CarColors.RainText else if (w.kind == "frost") SNOW_BLUE else CarColors.Green,
                modifier = Modifier.size(20.dp),
            )
            Text(w.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Mini odtwarzacz: okładka, tytuł, wykonawca, postęp, poprzedni / pauza / następny. */
@Composable
fun MiniPlayer(np: NowPlaying, editing: Boolean) {
    val accent = LocalAccent.current
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(np.key, np.title, np.playing) {
        while (true) {
            pos = try { Player.position(np) } catch (_: Exception) { 0L }
            delay(1_000)
        }
    }
    Row(
        Modifier.width(420.dp).clip(RoundedCornerShape(20.dp)).background(CarColors.Panel.copy(alpha = 0.94f)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (np.art != null) AlbumArt(np.art, 68.dp, 14.dp)
        else Box(
            Modifier.size(68.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.45f)))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(34.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(np.title ?: "Mini odtwarzacz", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (np.artist?.takeIf { it.isNotBlank() } ?: np.appName) ?: "Nic teraz nie gra",
                fontSize = 15.sp, color = CarColors.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (np.duration > 0) Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(CarColors.Track)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((pos.toFloat() / np.duration).coerceIn(0f, 1f)).background(accent))
            }
        }
        if (np.controllable || (editing && np.title == null)) {
            RoundIconButton(Icons.Rounded.SkipPrevious, "Poprzedni", 46.dp, { if (!editing) Player.previous(np) })
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(accent).clickable(onClickLabel = if (np.playing) "Pauza" else "Graj") {
                    if (!editing) Player.playPause(np)
                },
                contentAlignment = Alignment.Center,
            ) { Icon(if (np.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = CarColors.Bg, modifier = Modifier.size(30.dp)) }
            RoundIconButton(Icons.Rounded.SkipNext, "Następny", 46.dp, { if (!editing) Player.next(np) })
        }
    }
}
