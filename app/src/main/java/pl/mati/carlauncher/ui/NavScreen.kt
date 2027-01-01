package pl.mati.carlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.carlauncher.data.LocationRepository
import pl.mati.carlauncher.data.ParkingRepository
import pl.mati.carlauncher.data.ConnectRepository
import pl.mati.carlauncher.data.PlacesRepository
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.ui.graphics.asImageBitmap
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.RouteRepository
import kotlin.math.roundToInt

@Composable
fun NavScreen() {
    val plan by RouteRepository.plan.collectAsState()
    var addingStop by remember { mutableStateOf(false) }
    var showParking by remember { mutableStateOf(false) }
    // wyjście z nawigacji zamyka listę parkingów (i pinezki na mapie)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { pl.mati.carlauncher.data.ParkNear.close() } }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        MapCard(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.width(410.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val p = plan
            val near by pl.mati.carlauncher.data.ParkNear.state.collectAsState()
            if (near != null) {
                ParkingsPanel(near!!)
            } else if (showParking && p == null) {
                ParkingPanel(onClose = { showParking = false })
            } else if (p != null && !addingStop) {
                PlannerPanel(p, onAddStop = { addingStop = true })
            } else {
                SearchPanel(
                    addingStop = addingStop && p != null,
                    onPick = { place ->
                        if (addingStop && RouteRepository.plan.value != null) RouteRepository.addStop(place)
                        else RouteRepository.planTo(place)
                        addingStop = false
                    },
                    onCancelStop = { addingStop = false },
                    onParking = { showParking = true },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.SearchPanel(addingStop: Boolean, onPick: (RouteRepository.Place) -> Unit, onCancelStop: () -> Unit, onParking: () -> Unit) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val p by Prefs.profile.collectAsState()
    val results by RouteRepository.results.collectAsState()
    val busy by RouteRepository.busy.collectAsState()
    val error by RouteRepository.error.collectAsState()
    val route by RouteRepository.route.collectAsState()
    val favs by PlacesRepository.favorites.collectAsState()
    val recents by PlacesRepository.recents.collectAsState()
    val parking by ParkingRepository.spot.collectAsState()
    var query by remember { mutableStateOf("") }

    fun doSearch(q: String, nearby: Boolean = false) {
        focus.clearFocus()
        RouteRepository.search(q, nearby)
    }

    if (addingStop) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Dodaj przystanek", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            CloseButton { RouteRepository.clearResults(); onCancelStop() }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CarTextField(
            query, { query = it }, if (addingStop) "Przez…" else "Dokąd jedziemy?", Modifier.weight(1f),
            imeAction = ImeAction.Search, onDone = { doSearch(query) },
        )
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(LocalAccent.current).clickable { doSearch(query) },
            contentAlignment = Alignment.Center,
        ) {
            if (busy) Spinner(26.dp) else Icon(Icons.Rounded.Search, "Szukaj", tint = CarColors.Bg, modifier = Modifier.size(30.dp))
        }
    }
    error?.let { Text(it, fontSize = 16.sp, color = CarColors.Orange) }

    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (results.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caption("Wyniki", Modifier.weight(1f))
                CloseButton { RouteRepository.clearResults(); query = "" }
            }
            val loc = LocationRepository.location.value
            results.forEach { r ->
                val d = loc?.let { RouteRepository.dist(it.latitude, it.longitude, r.lat, r.lon) }
                Dest(Icons.Rounded.Place, r.name, listOfNotNull(d?.let { formatDistance(it) }, r.detail.ifBlank { null }).joinToString(" · "), trailing = { StarButton(r) }) { onPick(r) }
            }
        } else {
            if (!addingStop) {
                Caption("Ulubione", Modifier.padding(top = 4.dp))
                Dest(Icons.Rounded.Home, "Dom", p.home.ifBlank { "Dodaj adres" }) {
                    if (p.home.isBlank()) UiState.openSetup(1) else RouteRepository.planToAddress(p.home, "Dom")
                }
                Dest(Icons.Rounded.Work, "Praca", p.work.ifBlank { "Dodaj adres" }) {
                    if (p.work.isBlank()) UiState.openSetup(1) else RouteRepository.planToAddress(p.work, "Praca")
                }
            }
            val loc = LocationRepository.location.value
            fun sub(r: RouteRepository.Place): String {
                val d = loc?.let { RouteRepository.dist(it.latitude, it.longitude, r.lat, r.lon) }
                return listOfNotNull(d?.let { formatDistance(it) }, r.detail.ifBlank { null }).joinToString(" · ")
            }
            favs.forEach { f -> Dest(Icons.Rounded.Star, f.name, sub(f), trailing = { StarButton(f) }) { onPick(f) } }
            if (recents.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Caption("Ostatnie cele", Modifier.weight(1f))
                    Text(
                        "Wyczyść", fontSize = 15.sp, color = CarColors.Muted,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { PlacesRepository.clearRecents() }.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                recents.filterNot { PlacesRepository.isFavorite(it) }.forEach { r ->
                    Dest(Icons.Rounded.History, r.name, sub(r), trailing = { StarButton(r) }) { onPick(r) }
                }
            }
            Caption("W pobliżu", Modifier.padding(top = 4.dp))
            Dest(Icons.Rounded.LocalGasStation, "Stacje paliw", "Pokaż najbliższe") { query = "stacja paliw"; doSearch("stacja paliw", nearby = true) }
            Dest(Icons.Rounded.LocalParking, "Parking", "Pokaż najbliższe") { query = "parking"; doSearch("parking", nearby = true) }
            if (!addingStop) {
                Caption("Moje auto", Modifier.padding(top = 4.dp))
                Dest(
                    Icons.Rounded.DirectionsCar, "Gdzie zaparkowałem",
                    parking?.let { listOfNotNull(it.address, agoText(it.time)).joinToString(" · ") } ?: "Zapisze się przy postoju i wyłączeniu radia",
                ) { onParking() }
            }
        }
    }
    if (!addingStop) {
        var share by remember { mutableStateOf(false) }
        ShareButton({ share = true }, Modifier.fillMaxWidth())
        if (share) ShareDialog { share = false }
        if (route != null) SecondaryButton("Zakończ trasę", { RouteRepository.cancel(ctx) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Close)
        else SecondaryButton("Otwórz Mapy Google", { Launch.navigation(ctx) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Map)
    }
}

@Composable
private fun ColumnScope.PlannerPanel(p: RouteRepository.Plan, onAddStop: () -> Unit) {
    val ctx = LocalContext.current
    val accent = LocalAccent.current
    val bg by Prefs.mapsInBackground.collectAsState()
    var canReturn by remember { mutableStateOf(RouteRepository.canReturn(ctx)) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Planowanie trasy", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        CloseButton { RouteRepository.cancelPlan() }
    }

    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // przebieg: start → przystanki → cel
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).carSurface(RoundedCornerShape(18.dp), CarColors.Card).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Waypoint(Icons.Rounded.MyLocation, "Twoja pozycja", null)
            p.stops.forEachIndexed { i, s -> Waypoint(Icons.Rounded.Place, s.name, onRemove = { RouteRepository.removeStop(i) }) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Waypoint(if (p.finalDest != null) Icons.Rounded.LocalParking else Icons.Rounded.Flag, p.dest.name, null, bold = true) }
                // parkingi przy celu: lista i pinezki na mapie
                ParkButton(42.dp, Modifier.padding(horizontal = 4.dp))
                StarButton(p.finalDest ?: p.dest)
            }
            // trasa na parking – dalej pieszo do prawdziwego celu (poprowadzi telefon)
            p.finalDest?.let { Waypoint(Icons.Rounded.DirectionsWalk, "Pieszo: ${it.name}", { RouteRepository.planParking(null) }) }
        }
        if (p.stops.size < pl.mati.caros.core.Proto.MAX_STOPS) {
            Row(
                Modifier.clip(RoundedCornerShape(14.dp)).clickable { RouteRepository.clearResults(); onAddStop() }.padding(vertical = 8.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.AddLocationAlt, null, tint = accent, modifier = Modifier.size(24.dp))
                Text("Dodaj przystanek (przez…)", fontSize = 18.sp, color = accent, fontWeight = FontWeight.SemiBold)
            }
        }

        Caption("Warianty trasy", Modifier.padding(top = 4.dp))
        when {
            p.computing -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 10.dp)) {
                Spinner(); Text(p.error ?: "Wyznaczam trasy…", fontSize = 18.sp, color = CarColors.Text2)
            }
            p.error != null -> Text(p.error, fontSize = 17.sp, color = CarColors.Orange)
            else -> {
                val tPlan by pl.mati.carlauncher.data.TrafficRepository.plan.collectAsState()
                // czas z korkami (TomTom), gdy jest; inaczej z OSRM
                fun timeOf(r: RouteRepository.Route): Double = tPlan[r.id]?.travelS?.toDouble() ?: r.durationS
                val fastest = p.alternatives.minOf { timeOf(it) }
                p.alternatives.forEachIndexed { i, r ->
                    val sel = i == p.selected
                    val shape = RoundedCornerShape(18.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (sel) accent.copy(alpha = 0.14f) else CarColors.Card)
                            .border(2.dp, if (sel) accent else Color.Transparent, shape)
                            .clickable { RouteRepository.select(i) }
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            val t = timeOf(r)
                            val ti = tPlan[r.id]
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("${(t / 60).roundToInt()} min", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (sel) accent else CarColors.Text)
                                if (ti != null && ti.delayS >= 60) {
                                    Text("korki +${(ti.delayS / 60.0).roundToInt()} min", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = trafficColor(ti.delayS), modifier = Modifier.padding(bottom = 3.dp))
                                } else if (ti != null) {
                                    Text("bez korków", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Green, modifier = Modifier.padding(bottom = 3.dp))
                                }
                            }
                            val diff = ((t - fastest) / 60).roundToInt()
                            Text(
                                formatDistance(r.distanceM) + " · przyjazd " + formatEta(t) + (if (diff > 0) " · +$diff min" else " · najszybsza") +
                                    (ti?.jams?.count { it.kind == "ROAD_CLOSURE" }?.takeIf { it > 0 }?.let { " · zamknięta droga!" } ?: ""),
                                fontSize = 15.sp, color = CarColors.Muted,
                            )
                        }
                        Text("Trasa ${i + 1}", fontSize = 16.sp, color = if (sel) accent else CarColors.Muted)
                    }
                }
            }
        }

        // kraje po drodze: winiety, limity, strefy ekologiczne
        if (!p.computing && p.error == null && p.chosen != null) AbroadPlan(p)

        // inteligentny plan: korki, kolejność przystanków, godzina wyjazdu, tankowanie i przerwy
        if (!p.computing && p.error == null && p.chosen != null) SmartPlanCar(p)

        val engine by Prefs.navEngine.collectAsState()
        SettingRow(
            if (engine == "caros") "Prowadzi CAR OS" else "Prowadzą Mapy Google",
            if (engine == "caros") "Strzałki na mapie i głos po polsku – dotknij, aby prowadziły Mapy Google" else "Dotknij, aby prowadził CAR OS (głos po polsku)",
            onClick = { Prefs.setNavEngine(if (engine == "caros") "google" else "caros") },
        ) { Text(if (engine == "caros") "CAR OS" else "Google", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = accent) }
        if (engine == "google") SettingRow("Mapy Google w tle", "Głos prowadzi w tle, CAR OS wraca na ekran", onClick = { Prefs.setMapsInBackground(!bg) }) { CarSwitch(bg) }
        if (engine == "google" && bg && !canReturn) {
            SettingRow("Zezwól na powrót do CAR OS", "Wymagane: „Wyświetlanie nad innymi aplikacjami”", onClick = {
                RouteRepository.requestReturnPermission(ctx); canReturn = RouteRepository.canReturn(ctx)
            }) { Text("Zezwól", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = accent) }
        }
    }

    PrimaryButton(
        "Jedź",
        {
            canReturn = RouteRepository.canReturn(ctx)
            if (Prefs.navEngine.value == "google" && bg && !canReturn) Toaster.show("Bez zgody „nad innymi aplikacjami” wrócisz do CAR OS przyciskiem HOME")
            RouteRepository.start(ctx)
            UiState.go(Screen.HOME)
        },
        Modifier.fillMaxWidth(),
        enabled = !p.computing && p.chosen != null,
        icon = Icons.Rounded.Navigation,
    )
}

@Composable
private fun Waypoint(icon: ImageVector, name: String, onRemove: (() -> Unit)?, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = if (bold) LocalAccent.current else CarColors.Muted, modifier = Modifier.size(22.dp))
        Text(name, fontSize = 18.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (onRemove != null) CloseButton(onRemove)
    }
}

@Composable
private fun CloseButton(onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Close, "Zamknij", tint = CarColors.Muted, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun Dest(icon: ImageVector, title: String, sub: String, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .carSurface(RoundedCornerShape(18.dp), CarColors.Card)
            .border(1.dp, CarColors.Border, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconBadge(icon, 48.dp)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, fontSize = 15.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) trailing() else Icon(Icons.Rounded.ChevronRight, null, tint = CarColors.Muted, modifier = Modifier.size(24.dp))
    }
}

/** Gwiazdka: dodaj / usuń z ulubionych. */
@Composable
private fun StarButton(place: RouteRepository.Place) {
    val favs by PlacesRepository.favorites.collectAsState()
    val fav = remember(favs, place) { PlacesRepository.isFavorite(place) }
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable {
            val added = PlacesRepository.toggleFavorite(place)
            Toaster.show(if (added) "Dodano do ulubionych: ${place.name}" else "Usunięto z ulubionych")
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            if (fav) "Usuń z ulubionych" else "Dodaj do ulubionych",
            tint = if (fav) Color(0xFFFFC53D) else CarColors.Muted, modifier = Modifier.size(28.dp),
        )
    }
}


fun agoText(t: Long): String {
    val min = ((System.currentTimeMillis() - t) / 60_000).toInt()
    return when {
        min < 1 -> "przed chwilą"
        min < 60 -> "$min min temu"
        min < 24 * 60 -> "${min / 60} h ${min % 60} min temu"
        else -> java.text.SimpleDateFormat("d.MM, HH:mm", PL).format(java.util.Date(t))
    }
}

@Composable
private fun ColumnScope.ParkingPanel(onClose: () -> Unit) {
    val spot by ParkingRepository.spot.collectAsState()
    var appQr by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Gdzie zaparkowałem", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        CloseButton(onClose)
    }
    val s = spot
    Column(
        Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (s == null) {
            Text(
                "Brak zapisanego miejsca. Wciśnij „Zapisz teraz” albo CAR OS zapisze je sam przy dłuższym postoju po jeździe i przy wyłączeniu radia.",
                fontSize = 17.sp, color = CarColors.Muted,
            )
        } else {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).carSurface(RoundedCornerShape(18.dp), CarColors.Card).padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Text(s.address ?: String.format(java.util.Locale.US, "%.5f, %.5f", s.lat, s.lon), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("od ${formatTime(s.time)} · ${agoText(s.time)}", fontSize = 15.sp, color = CarColors.Muted)
            }
            val qr = remember(s.lat, s.lon, appQr) { ParkingRepository.qr(if (appQr) ConnectRepository.payload() else s.mapsUrl)?.asImageBitmap() }
            if (qr != null) {
                Box(Modifier.size(230.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(12.dp)) {
                    androidx.compose.foundation.Image(qr, "Kod QR", modifier = Modifier.fillMaxSize())
                }
            }
            Text(
                if (appQr) "Zeskanuj w aplikacji CAR OS Connect, żeby połączyć telefon (zwykłym aparatem – pobierzesz aplikację)"
                else "Zeskanuj telefonem – otworzy to miejsce w Mapach Google",
                fontSize = 16.sp, color = CarColors.Text2,
            )
        }
        if (s == null || !appQr) {
            Text(
                if (s == null) "Połącz telefon: CAR OS Connect" else "Połącz telefon: CAR OS Connect",
                fontSize = 16.sp, color = LocalAccent.current, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { appQr = true }.padding(10.dp),
            )
        } else {
            Text(
                "Pokaż kod miejsca parkowania", fontSize = 16.sp, color = LocalAccent.current, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { appQr = false }.padding(10.dp),
            )
        }
        if (s == null && appQr) {
            val q = remember { ParkingRepository.qr(ConnectRepository.payload())?.asImageBitmap() }
            if (q != null) Box(Modifier.size(230.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(12.dp)) {
                androidx.compose.foundation.Image(q, "Kod QR", modifier = Modifier.fillMaxSize())
            }
            Text("Zeskanuj w aplikacji CAR OS Connect (zwykłym aparatem – pobierzesz aplikację)", fontSize = 16.sp, color = CarColors.Text2)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PrimaryButton(
            "Zapisz teraz",
            {
                if (ParkingRepository.saveManual()) Toaster.show("Zapisano miejsce parkowania")
                else Toaster.show("Brak pozycji GPS – spróbuj za chwilę")
            },
            Modifier.weight(1f),
            icon = Icons.Rounded.LocalParking,
        )
        if (s != null) SecondaryButton("Usuń", { ParkingRepository.clear() }, icon = Icons.Rounded.Close)
    }
}
