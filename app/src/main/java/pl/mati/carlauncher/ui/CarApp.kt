package pl.mati.carlauncher.ui

import pl.mati.carlauncher.BuildConfig
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.AnimatedContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import pl.mati.carlauncher.data.Prefs

@Composable
fun CarApp() {
    val phase by UiState.phase.collectAsState()
    Box(Modifier.fillMaxSize().background(CarColors.BgDeep)) {
        Crossfade(targetState = phase, animationSpec = tween(500), label = "phase") { p ->
            when (p) {
                Phase.BOOT -> BootScreen()
                Phase.SETUP -> SetupWizard()
                Phase.MAIN -> Shell()
            }
        }
        ConnectRestoreOverlay()
        ToastHost()
    }
}

/** Płynne przejście dzień ↔ noc: nowy kolor tła wygasa na ekranie. */
@Composable
private fun ThemeFade() {
    val light = CarColors.isLight
    val anim by Prefs.animations.collectAsState()
    val a = remember { androidx.compose.animation.core.Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(light) {
        if (first) { first = false; return@LaunchedEffect }
        if (!anim) return@LaunchedEffect
        a.snapTo(1f)
        a.animateTo(0f, tween(650))
    }
    if (a.value > 0f) Box(Modifier.fillMaxSize().background(CarColors.Bg.copy(alpha = a.value)))
}

@Composable
private fun NightDim() {
    val auto by Prefs.autoNight.collectAsState()
    val now by Prefs.nightNow.collectAsState()
    val time by rememberNow()
    val night = now || (auto && isNightHour(time))
    if (night && !CarColors.isLight) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
}

/** Tło motywu (to samo rysuje Shell i liczy rozmycie pod szkłem). */
fun themeBackground(th: SysTheme, wall: Int): Brush = when (th.bg) {
    BgStyle.WALLPAPER -> if (CarColors.isLight) Brush.linearGradient(listOf(CarColors.Card2, CarColors.Bg), Offset(0f, 0f), Offset(900f, 1400f))
        else Wallpapers[wall.coerceIn(0, Wallpapers.lastIndex)].second
    BgStyle.VW -> Brush.radialGradient(listOf(Color(0xFF07152B), Color(0xFF000000)), Offset(640f, 820f), 900f)
    BgStyle.SPORT -> Brush.linearGradient(listOf(Color(0xFF151515), Color(0xFF070707), Color(0xFF121212)), Offset(0f, 0f), Offset(1280f, 720f))
    else -> androidx.compose.ui.graphics.SolidColor(CarColors.Bg)
}

@Composable
private fun Shell() {
    val screen by UiState.screen.collectAsState()
    val cc by UiState.controlCenter.collectAsState()
    val wall by Prefs.wallpaper.collectAsState()
    val settingsPage by UiState.settingsPage.collectAsState()
    // zima: stan eventu równo co minutę (północ w Sylwestra co do minuty) i od razu po zmianie w ustawieniach
    val winterMode by Prefs.winter.collectAsState()
    LaunchedEffect(winterMode) {
        while (true) {
            pl.mati.carlauncher.data.Winter.tick()
            delay(60_000 - System.currentTimeMillis() % 60_000 + 200)
        }
    }
    // …i po każdym włączeniu ekranu / wybudzeniu radia (noworoczny pokaz przy pierwszym włączeniu w nowym roku)
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) pl.mati.carlauncher.data.Winter.tick()
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    // Launcher: wstecz nigdy nie zamyka aplikacji.
    BackHandler(enabled = true) {
        when {
            cc -> UiState.controlCenter.value = false
            screen == Screen.SETTINGS && settingsPage == "connect" -> UiState.settingsPage.value = "conn"
            screen == Screen.SETTINGS || screen == Screen.TRIPS || screen == Screen.SERVICE || screen == Screen.WEATHER || screen == Screen.FUEL || screen == Screen.PRICES || screen == Screen.STORE -> UiState.go(Screen.APPS)
            else -> UiState.go(Screen.HOME)
        }
    }

    val th = CarColors.theme
    val bgBrush: Brush = themeBackground(th, wall)
    val glass by Prefs.glassUi.collectAsState()
    GlassBackdropSync()
    val screens: @Composable (Modifier) -> Unit = { mod ->
        Box(mod) {
            val anim by Prefs.animations.collectAsState()
            AnimatedContent(targetState = screen, transitionSpec = { screenTransition(anim) }, label = "screen") { s ->
                CompositionLocalProvider(LocalStagger provides remember { StaggerCounter() }) {
                when (s) {
                    Screen.HOME -> HomeScreen()
                    Screen.NAV -> NavScreen()
                    Screen.MUSIC -> MusicScreen()
                    Screen.PHONE -> PhoneScreen()
                    Screen.VEHICLE -> VehicleScreen()
                    Screen.APPS -> AppsScreen()
                    Screen.SETTINGS -> SettingsScreen()
                    Screen.TRIPS -> TripsScreen()
                    Screen.SERVICE -> ServiceScreen()
                    Screen.WEATHER -> WeatherScreen()
                    Screen.PRICES -> FuelPricesScreen()
                    Screen.STORE -> StoreScreen()
                    Screen.FUEL -> FuelScreen()
                }
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().background(bgBrush).frostWipe()) {
        // mapa na pełnym ekranie: ekran główny (mapa, kafle, animacje, tło) całkiem wyłączony, nie tylko zasłonięty
        val mapFull by UiState.mapFull.collectAsState()
        if (!mapFull && th.bg == BgStyle.SPORT) CarbonPattern()
        if (!mapFull && th.bg == BgStyle.RETRO) RetroBackground()
        if (!mapFull && th.bg == BgStyle.MIAMI) MiamiBackground()
        if (!mapFull) when (th.nav) {
            NavStyle.BOTTOM -> Column(Modifier.fillMaxSize()) {
                // Minimal: pasek stanu u góry, ekran na całą szerokość, pasek aplikacji na dole
                StatusBar()
                screens(Modifier.weight(1f).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
                BottomBar2(screen)
            }
            NavStyle.TOP_TABS -> Column(Modifier.fillMaxSize()) {
                // VW Nocny: zakładki z napisami jak w radiu RNS
                StatusBar()
                VwTabs(screen)
                screens(Modifier.weight(1f).fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp))
            }
            NavStyle.RIGHT_RAIL -> Row(Modifier.fillMaxSize()) {
                // Sport: shift-light u góry, menu po prawej
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    ShiftLights(Modifier.fillMaxWidth().height(16.dp))
                    StatusBar()
                    screens(Modifier.weight(1f).fillMaxWidth().padding(start = 22.dp, end = 18.dp, bottom = 18.dp))
                }
                SportRail(screen)
            }
            NavStyle.FLOATING -> Box(Modifier.fillMaxSize()) {
                // Pełna mapa: ekran główny pod wszystkim, reszta w panelu; menu w pływającej kapsule
                screens(
                    if (screen == Screen.HOME) Modifier.fillMaxSize()
                    else Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 54.dp, bottom = 128.dp),
                )
                Box(
                    Modifier.fillMaxWidth().height(70.dp).background(
                        Brush.verticalGradient(listOf(CarColors.Bg.copy(alpha = 0.85f), Color.Transparent)),
                    ),
                )
                StatusBar()
                FloatingNav(screen, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
            }
            NavStyle.DOCK -> Row(Modifier.fillMaxSize()) {
                Dock(screen)
                if (!glass) Box(Modifier.width(1.dp).fillMaxHeight().background(CarColors.Border))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    StatusBar()
                    screens(Modifier.weight(1f).padding(start = 24.dp, end = 24.dp, bottom = 24.dp))
                }
            }
        }
        FullMapOverlay()
        FasterRouteBanner()
        AbroadBanner()
        WifiOffBanner()
        RoadWatchBanner()
        HomeSuggestionBanner()
        DestinationBanner()
        TireBanner()
        TurboBanner()
        IceWarningBanner()
        // panele (tankowanie, udostępnianie, kafle…) nad całym systemem
        PanelHost()
        ControlCenter()
        VolumeHud()
        ServiceAlertOverlay()
        CanScannerOverlay()
        ObdViewerOverlay()
        VoiceOverlay()
        WhatsNewOverlay()
        // samouczek i podpowiedzi (tylko na postoju)
        GuideOverlay()
        CallOverlay()
        // pogoda na ekranie (deszcz na szybie, burza, mgła, słońce, gwiazdy), szron w rogach (mróz),
        // petardy i fajerwerki w Nowy Rok, śnieg nad wszystkim
        // na pełnym ekranie mapy efekty ozdobne wyłączone – rysowały się na całym ekranie nad mapą
        if (!mapFull) WeatherFxOverlay()
        // eventy (Walentynki, Wielkanoc, Halloween…): spadające emoji, ozdoby, baner
        if (!mapFull) {
            EventFxOverlay()
            FrostOverlay()
        } else androidx.compose.runtime.SideEffect { Glass.on = false; Frost.on = false }
        FireworksOverlay()
        if (!mapFull) SnowOverlay()
        EventBanner()
        // alarm auta z OBD: cały ekran na czerwono, potem pasek
        CarAlarmOverlay()
        // ostrzeżenia dodatku CAR OS ADAS – nad wszystkim
        AdasAlertOverlay()
    }
}

@Composable
private fun Dock(current: Screen) {
    val glass = GlassUi.on
    val nav = rememberLiquidNav(vertical = true)
    val appsGroup = setOf(Screen.APPS, Screen.SETTINGS, Screen.TRIPS, Screen.SERVICE, Screen.WEATHER, Screen.FUEL, Screen.PRICES, Screen.STORE)
    val sel = when (current) {
        Screen.HOME -> 0; Screen.NAV -> 1; Screen.MUSIC -> 2; Screen.PHONE -> 3; Screen.VEHICLE -> 4
        in appsGroup -> 6
        else -> -1
    }
    val panel = RoundedCornerShape(34.dp)
    // dużo ikon (ADAS + sklep) – mniejsze przyciski, żeby zmieściły się na 720 px
    val btn = if (adasOn()) 60.dp else 66.dp
    val gap = if (adasOn()) 8.dp else 10.dp
    Column(
        Modifier
            .guide("nav")
            .width(99.dp)
            .fillMaxHeight()
            .then(
                // Glass: dok to pływający szklany panel, a zaznaczenie – kropla
                if (glass) Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp).snowCap(34.dp).clip(panel).carSurface(panel, CarColors.Dock).liquidNavHost(nav, sel)
                else Modifier.snowCap(0.dp).background(CarColors.Dock),
            )
            .padding(vertical = if (glass) 12.dp else 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            Box(Modifier.liquidNavItem(nav, 0)) { DockButton(Icons.Rounded.GridView, "Ekran główny", current == Screen.HOME, size = btn) { UiState.go(Screen.HOME) } }
            Box(Modifier.liquidNavItem(nav, 1)) { DockButton(Icons.Rounded.Navigation, "Nawigacja", current == Screen.NAV, size = btn) { UiState.go(Screen.NAV) } }
            Box(Modifier.liquidNavItem(nav, 2)) { DockButton(Icons.Rounded.MusicNote, "Muzyka", current == Screen.MUSIC, size = btn) { UiState.go(Screen.MUSIC) } }
            Box(Modifier.liquidNavItem(nav, 3)) { DockButton(Icons.Rounded.Phone, "Telefon", current == Screen.PHONE, size = btn) { UiState.go(Screen.PHONE) } }
            Box(Modifier.liquidNavItem(nav, 4)) { DockButton(Icons.Rounded.Speed, "Pojazd", current == Screen.VEHICLE, size = btn) { UiState.go(Screen.VEHICLE) } }
        }
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            // dodatek CAR OS ADAS: podgląd kamery z wykrywaniem
            if (adasOn()) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val live = adasState()?.live == true
                DockButton(Icons.Rounded.Videocam, "ADAS – podgląd kamery", live, size = btn) { pl.mati.carlauncher.data.Adas.openPreview(ctx) }
            }
            // sklep z aplikacjami – z liczbą aktualizacji (nie w wersji z Google Play)
            if (!BuildConfig.PLAY) {
                val upd by pl.mati.carlauncher.data.Store.updates.collectAsState()
                Box {
                    DockButton(Icons.Rounded.Storefront, "Sklep z aplikacjami", current == Screen.STORE, size = btn) { UiState.go(Screen.STORE) }
                    if (upd.isNotEmpty()) Box(
                        Modifier.align(Alignment.TopEnd).size(24.dp).clip(CircleShape).background(CarColors.Red),
                        contentAlignment = Alignment.Center,
                    ) { Text("${upd.size}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                }
            }
            val voice by pl.mati.carlauncher.data.VoiceCommands.state.collectAsState()
            val startVoice = rememberVoiceStarter()
            Box(Modifier.liquidNavItem(nav, 5)) { DockButton(Icons.Rounded.Mic, "Komenda głosowa", voice.phase == pl.mati.carlauncher.data.VoiceCommands.Phase.LISTENING, size = btn) { startVoice() } }
            Box(Modifier.liquidNavItem(nav, 6)) {
                DockButton(Icons.Rounded.Apps, "Aplikacje", current in appsGroup, size = btn) { UiState.go(Screen.APPS) }
            }
        }
    }
}

@Composable
private fun DockButton(icon: ImageVector, label: String, active: Boolean, size: Dp = 72.dp, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val anim by Prefs.animations.collectAsState()
    val src = remember { MutableInteractionSource() }
    val spec: androidx.compose.animation.core.AnimationSpec<Color> = if (anim) tween(260) else snap()
    val glass = GlassUi.on
    val bg by animateColorAsState(if (active && !glass) accent.copy(alpha = 0.14f) else Color.Transparent, spec, label = "dockBg")
    val tint by animateColorAsState(if (active) accent else CarColors.Muted, spec, label = "dockTint")
    val scale by animateFloatAsState(if (active && anim) 1.12f else 1f, spring(dampingRatio = 0.45f, stiffness = 400f), label = "dockScale")
    val bar by animateFloatAsState(if (active && !glass) 1f else 0f, if (anim) spring(dampingRatio = 0.6f, stiffness = 500f) else snap(), label = "dockBar")
    Box(contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .pressScale(src, 0.88f)
                .size(size)
                .clip(RoundedCornerShape(18.dp))
                .background(bg)
                .clickable(interactionSource = src, indication = LocalIndication.current, onClickLabel = label, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(size * 0.47f).graphicsLayer { scaleX = scale; scaleY = scale })
        }
        // pasek przy aktywnej ikonie
        Box(
            Modifier
                .offset(x = (-13).dp)
                .size(width = 4.dp, height = 36.dp)
                .graphicsLayer { scaleY = bar; alpha = bar }
                .clip(RoundedCornerShape(2.dp))
                .background(accent),
        )
    }
}
