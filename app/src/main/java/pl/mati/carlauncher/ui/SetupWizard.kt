package pl.mati.carlauncher.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.rounded.Restore
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mati.carlauncher.data.BackupManager
import pl.mati.carlauncher.data.ObdManager
import pl.mati.carlauncher.data.Lang
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.Profile
import pl.mati.carlauncher.data.UpdateManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import pl.mati.carlauncher.data.Adas
import pl.mati.carlauncher.data.ConnectRepository
import pl.mati.carlauncher.data.ParkingRepository
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch

/** Numery kroków (używa ich też UiState.openSetup): 1–6 jak dawniej, 7 = język, 8 = gotowe. */
private const val HELLO = 0
private const val YOU = 1
private const val CAR = 2
private const val OBD = 3
private const val PHONE = 4
private const val ADDONS = 5
private const val LOOK = 6
private const val LANG = 7
private const val DONE = 8
/** Kolejność na ekranie – jak przy pierwszym włączeniu telefonu. */
private val FLOW = listOf(HELLO, LANG, YOU, CAR, OBD, PHONE, ADDONS, LOOK, DONE)
private val SHOWN = FLOW.subList(1, FLOW.size - 1)
private val BRANDS = listOf("Volkswagen", "Audi", "Škoda", "Seat", "Opel", "Ford", "BMW", "Inna")
private val FUELS = listOf("Diesel", "Benzyna", "LPG", "Hybryda")

/**
 * Pierwsze uruchomienie jak w nowym telefonie: „Cześć” nad drogą, język, a potem krok po kroku –
 * po lewej animacja i pytanie, po prawej odpowiedź, na dole duży przycisk.
 * Otwarte z ustawień na jednym kroku: tylko ten krok i „Zapisz”.
 */
@Composable
fun SetupWizard() {
    val startStep by UiState.setupStep.collectAsState()
    val first = remember { !Prefs.profile.value.setupDone }
    val single = remember { !first && startStep != HELLO && startStep in FLOW }
    var step by remember { mutableIntStateOf(if (startStep in FLOW) startStep else HELLO) }
    var draft by remember { mutableStateOf(Prefs.profile.value) }
    val ctx = LocalContext.current
    val anim by Prefs.animations.collectAsState()
    val scope = rememberCoroutineScope()
    // odjazd auta za horyzont: po „Zaczynamy” i na końcu
    val go = remember { Animatable(0f) }
    var leaving by remember { mutableStateOf(false) }

    fun finish() {
        Prefs.setProfile(draft.copy(name = draft.name.trim(), setupDone = true))
        UiState.setupStep.value = 0
        if (!single) UiState.screen.value = Screen.HOME
        UiState.phase.value = Phase.MAIN
        if (first) Guide.startTutorial() else Toaster.show("Zapisano")
        if (Prefs.autoUpdate.value) UpdateManager.check(ctx, silent = true)
        BackupManager.autoBackup(ctx, force = true)
    }
    fun move(d: Int) { step = FLOW[(FLOW.indexOf(step) + d).coerceIn(0, FLOW.lastIndex)] }
    fun drive(then: () -> Unit) {
        if (leaving) return
        leaving = true
        scope.launch {
            if (anim) go.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
            then()
            leaving = false
            go.snapTo(0f)
        }
    }

    androidx.activity.compose.BackHandler { if (single) finish() else if (step != HELLO) move(-1) else if (!first) finish() }

    val th = CarColors.theme
    val wall by Prefs.wallpaper.collectAsState()
    Box(Modifier.fillMaxSize().background(themeBackground(th, wall))) {
        ThemeScenery(th)
        Aurora()
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (FLOW.indexOf(targetState) > FLOW.indexOf(initialState)) 1 else -1
                (slideInHorizontally(tween(520, easing = FastOutSlowInEasing)) { it / 3 * dir } + fadeIn(tween(420))) togetherWith
                    (slideOutHorizontally(tween(420, easing = FastOutSlowInEasing)) { -it / 5 * dir } + fadeOut(tween(220)))
            },
            modifier = Modifier.fillMaxSize(),
            label = "step",
        ) { s ->
            androidx.compose.runtime.CompositionLocalProvider(LocalStagger provides remember { StaggerCounter() }) {
                when (s) {
                    HELLO -> HelloStep(first, { go.value }, onStart = { drive { move(1) } }, onSkip = { finish() })
                    DONE -> DoneStep(draft, { go.value }) { drive { finish() } }
                    else -> StepPage(
                        s, first, single, draft, { draft = it },
                        onBack = { if (single) finish() else move(-1) }, onNext = { if (single) finish() else move(1) }, onSkip = { finish() },
                    )
                }
            }
        }
    }
}

@Composable
private fun HelloStep(first: Boolean, go: () -> Float, onStart: () -> Unit, onSkip: () -> Unit) {
    val t = rememberClock()
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onStart)) {
        RoadScene(go = go)
        Column(
            Modifier.fillMaxWidth().padding(top = 74.dp).graphicsLayer { alpha = 1f - go() * 1.6f; translationY = -go() * 60.dp.toPx() },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Greeting(112.sp)
            Text("Tu CAR OS", fontSize = 28.sp, fontWeight = FontWeight.Medium, color = CarColors.Text2, modifier = Modifier.stagger())
        }
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp).graphicsLayer {
                alpha = 1f - go() * 2f
                val s = 1f + 0.025f * kotlin.math.sin(t.floatValue * 2.6f)
                scaleX = s; scaleY = s
            },
        ) { PrimaryButton("Zaczynamy", onStart, Modifier.width(320.dp)) }
        SecondaryButton(if (first) "Pomiń" else "Wróć", onSkip, Modifier.align(Alignment.TopEnd).padding(28.dp), height = 56.dp)
    }
}

/** Strona kroku: pasek postępu, po lewej animacja z pytaniem, po prawej treść. */
@Composable
private fun StepPage(
    s: Int, first: Boolean, single: Boolean, draft: Profile, onDraft: (Profile) -> Unit,
    onBack: () -> Unit, onNext: () -> Unit, onSkip: () -> Unit,
) {
    val status by ObdManager.status.collectAsState()
    val paired by ConnectRepository.paired.collectAsState()
    Column(Modifier.fillMaxSize().padding(horizontal = 44.dp).padding(top = 24.dp, bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.height(56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (single) Spacer(Modifier.weight(1f)) else {
                Progress(SHOWN.indexOf(s), Modifier.weight(1f))
                SecondaryButton(if (first) "Pomiń resztę" else "Zakończ", onSkip, height = 56.dp)
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(44.dp)) {
            Column(Modifier.width(430.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.stagger()) {
                    when (s) {
                        LANG -> LangHero()
                        YOU -> YouHero(draft.name)
                        CAR -> {
                            val body by Prefs.carBody.collectAsState()
                            val paint by Prefs.carPaint.collectAsState()
                            Turntable(body, paint)
                        }
                        OBD -> ObdHero(status == ObdManager.Status.CONNECTED)
                        PHONE -> PhoneHero(paired)
                        ADDONS -> AddonHero()
                        else -> LookHero()
                    }
                }
                Text(
                    when (s) {
                        LANG -> "Wybierz język"
                        YOU -> "Jak masz na imię?"
                        CAR -> if (draft.name.isBlank()) "Czym jeździsz?" else "Czym jeździsz, ${draft.name.trim()}?"
                        OBD -> "Podłącz adapter OBD2"
                        PHONE -> "Połącz telefon"
                        ADDONS -> "Dodatki"
                        else -> "Wybierz wygląd"
                    },
                    fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.stagger(),
                )
                Text(
                    when (s) {
                        LANG -> "Choose your language"
                        YOU -> "CAR OS przywita Cię po imieniu i pokaże drogę do domu i pracy."
                        CAR -> "Obróć auto palcem. Tak będzie wyglądać na mapie."
                        OBD -> "Daje obroty, bieg i temperatury. Bez niego prędkość weźmiemy z GPS."
                        PHONE -> "Telefon zapamięta, gdzie stoi auto, i wyśle trasę do radia."
                        ADDONS -> "Możesz je dodać też później w ustawieniach."
                        else -> "Zmienia się od razu, spróbuj kilku."
                    },
                    fontSize = 19.sp, lineHeight = 27.sp, color = CarColors.Text2, textAlign = TextAlign.Center, modifier = Modifier.stagger(),
                )
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                when (s) {
                    LANG -> { LangStep(); if (first) RestoreCard() }
                    YOU -> YouStep(draft, onDraft)
                    CAR -> CarStep(draft, onDraft)
                    OBD -> ObdStep()
                    PHONE -> PhoneStep()
                    ADDONS -> AddonsStep()
                    else -> LookStep()
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!single) RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Wstecz", 64.dp, onBack)
            Spacer(Modifier.weight(1f))
            PrimaryButton(if (single) "Zapisz" else "Dalej", onNext, Modifier.width(300.dp))
        }
    }
}

/** Pasek kroków: bieżący odcinek wypełnia się po wejściu. */
@Composable
private fun Progress(at: Int, modifier: Modifier) {
    val accent = LocalAccent.current
    val anim by Prefs.animations.collectAsState()
    val p = remember { Animatable(if (anim) 0f else 1f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(700, delayMillis = 200, easing = FastOutSlowInEasing)) }
    val track = CarColors.Track
    Canvas(modifier.height(8.dp)) {
        val gap = 10.dp.toPx()
        val w = (size.width - gap * (SHOWN.size - 1)) / SHOWN.size
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        SHOWN.indices.forEach { i ->
            val x = i * (w + gap)
            drawRoundRect(track, Offset(x, 0f), Size(w, size.height), r)
            val f = if (i < at) 1f else if (i == at) p.value else 0f
            if (f > 0.02f) drawRoundRect(accent, Offset(x, 0f), Size(w * f, size.height), r)
        }
    }
}

@Composable
private fun DoneStep(p: Profile, go: () -> Float, onGo: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        RoadScene(go = go)
        Column(
            Modifier.fillMaxWidth().padding(top = 34.dp).graphicsLayer { alpha = 1f - go() * 1.6f; translationY = -go() * 60.dp.toPx() },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DoneHero(150.dp)
            Text(if (p.name.isBlank()) "Wszystko gotowe" else "Wszystko gotowe, ${p.name.trim()}", fontSize = 52.sp, fontWeight = FontWeight.Bold, modifier = Modifier.stagger())
            Text("Za chwilę pokażę, gdzie co jest.", fontSize = 22.sp, color = CarColors.Text2, modifier = Modifier.stagger())
        }
        PrimaryButton("Jedziemy", onGo, Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp).width(320.dp).graphicsLayer { alpha = 1f - go() * 2f })
    }
}

/** Język: duże karty jak na liście w telefonie, zmiana całego CAR OS od razu. */
@Composable
private fun LangStep() {
    val ctx = LocalContext.current
    LangCard("Polski", "Cześć", !Lang.en, Modifier.fillMaxWidth()) { Lang.set(ctx, "pl") }
    LangCard("English", "Hello", Lang.en, Modifier.fillMaxWidth()) { Lang.set(ctx, "en") }
}

@Composable
internal fun LangCard(name: String, hello: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(CarColors.theme.radius(26.dp))
    val src = remember { MutableInteractionSource() }
    val line by animateFloatAsState(if (on) 1f else 0f, tween(260), label = "lang")
    Row(
        modifier.stagger().pressScale(src, 0.97f).height(104.dp).clip(shape).carSurface(shape, CarColors.Card)
            .background(accent.copy(alpha = 0.14f * line)).border(3.dp, accent.copy(alpha = line), shape)
            .clickable(src, null, onClick = onClick).padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(Lang.raw(name)!!, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(Lang.raw(hello)!!, fontSize = 18.sp, color = CarColors.Text2)
        }
        Icon(Icons.Rounded.CheckCircle, null, tint = accent, modifier = Modifier.size(38.dp).graphicsLayer { alpha = line; scaleX = 0.5f + 0.5f * line; scaleY = scaleX })
    }
}

@Composable
private fun Lead(text: String) = Text(text, fontSize = 22.sp, color = CarColors.Text2, lineHeight = 31.sp, modifier = Modifier.widthIn(max = 700.dp))

@Composable
private fun RestoreCard() {
    val ctx = LocalContext.current
    var found by remember { mutableStateOf<BackupManager.Found?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var asked by remember { mutableStateOf(false) }
    val needPerm = android.os.Build.VERSION.SDK_INT <= 32
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { attempt++ }
    LaunchedEffect(attempt) {
        val granted = !needPerm || ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            if (!asked) {
                asked = true
                perm.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            return@LaunchedEffect
        }
        found = withContext(Dispatchers.IO) { BackupManager.findAutoBackup(ctx) }
    }
    val f = found ?: return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LocalAccent.current.copy(alpha = 0.14f))
            .border(1.dp, LocalAccent.current.copy(alpha = 0.5f), RoundedCornerShape(20.dp)).padding(horizontal = 22.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconBadge(Icons.Rounded.Restore, 52.dp)
        Column(Modifier.weight(1f)) {
            Text("Przywróć moją kopię", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                listOf(f.name, f.car, if (f.created > 0) "z " + java.text.SimpleDateFormat("d.MM.yyyy HH:mm", PL).format(java.util.Date(f.created)) else "")
                    .filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 16.sp, color = CarColors.Text2,
            )
        }
        PrimaryButton("Przywróć", {
            if (BackupManager.import(ctx, f.uri)) {
                Toaster.show("Przywrócono – uruchamiam ponownie")
                val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    ctx.startActivity(i)
                }
                Runtime.getRuntime().exit(0)
            } else Toaster.show("Nie udało się wczytać kopii")
        })
    }
}

@Composable
private fun YouStep(p: Profile, onChange: (Profile) -> Unit) {
    CarTextField(p.name, { onChange(p.copy(name = it.take(20))) }, "Twoje imię", Modifier.widthIn(max = 720.dp).fillMaxWidth(), imeAction = ImeAction.Done)
    Text(greeting(p.name.trim()), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = LocalAccent.current)
    Text("Dom i praca", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(max = 860.dp)) {
        IconBadge(Icons.Rounded.Home, 60.dp)
        // ręcznie zmieniony adres kasuje współrzędne przysłane z telefonu
        CarTextField(p.home, { onChange(p.copy(home = it.take(80), homeLat = null, homeLon = null)) }, "Adres domu", Modifier.weight(1f))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(max = 860.dp)) {
        IconBadge(Icons.Rounded.Work, 60.dp)
        CarTextField(p.work, { onChange(p.copy(work = it.take(80), workLat = null, workLon = null)) }, "Adres pracy", Modifier.weight(1f), imeAction = ImeAction.Done)
    }
    Text("Trasę włączysz potem jednym dotknięciem w Nawigacji.", fontSize = 18.sp, color = CarColors.Muted)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CarStep(p: Profile, onChange: (Profile) -> Unit) {
    val body by Prefs.carBody.collectAsState()
    val paint by Prefs.carPaint.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.stagger().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CarIcon.BODIES.forEach { b -> CarChip(b.label, b.id == body, { Prefs.setCarBody(b.id) }) }
        }
        Row(Modifier.stagger().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CarIcon.COLORS.forEach { (_, c) -> Swatch(Color(c), c == paint) { Prefs.setCarPaint(c) } }
        }
        Column(Modifier.stagger(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BRANDS.forEach { b -> CarChip(b, p.brand == b, { onChange(p.copy(brand = b)) }) }
            }
            CarTextField(p.model, { onChange(p.copy(model = it.take(24))) }, "Model, np. Touran", Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CarTextField(p.engine, { onChange(p.copy(engine = it.take(16))) }, "Silnik", Modifier.weight(1.3f))
                CarTextField(
                    p.year, { v -> onChange(p.copy(year = v.filter { it.isDigit() }.take(4))) }, "Rocznik", Modifier.weight(1f),
                    keyboardType = KeyboardType.Number, imeAction = ImeAction.Done,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FUELS.forEach { f -> CarChip(f, p.fuel == f, { onChange(p.copy(fuel = f)) }) }
            }
            Text("Obrotomierz sam dopasuje się do silnika.", fontSize = 17.sp, color = CarColors.Muted)
        }
    }
}

private data class Bt(val name: String, val address: String)

@SuppressLint("MissingPermission")
private fun bonded(): List<Bt> = try {
    @Suppress("DEPRECATION")
    BluetoothAdapter.getDefaultAdapter()?.bondedDevices.orEmpty()
        .map { Bt(it.name ?: it.address, it.address) }
        .sortedByDescending { it.name.contains("OBD", true) || it.name.contains("ELM", true) || it.name.contains("V-LINK", true) }
} catch (_: Exception) {
    emptyList()
}

@Composable
private fun ObdStep() {
    val ctx = LocalContext.current
    val status by ObdManager.status.collectAsState()
    val msg by ObdManager.message.collectAsState()
    val mac by Prefs.obdMac.collectAsState()
    var devices by remember { mutableStateOf(bonded()) }
    LaunchedEffect(Unit) { devices = bonded() }

    Lead("Włóż ELM327 do gniazda OBD pod kierownicą, włącz zapłon i sparuj adapter w Bluetooth radia (PIN zwykle 1234 lub 0000).")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryButton("Odśwież listę", { devices = bonded() }, height = 56.dp, icon = Icons.Rounded.Refresh)
        SecondaryButton("Sparuj w Bluetooth", { Launch.start(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }, height = 56.dp, icon = Icons.Rounded.Bluetooth)
    }
    if (devices.isEmpty()) {
        Text("Brak sparowanych urządzeń.", fontSize = 18.sp, color = CarColors.Muted)
    }
    devices.forEach { d ->
        val selected = d.address == mac
        SettingRow(
            d.name, d.address, Modifier.widthIn(max = 720.dp), leading = Icons.Rounded.DirectionsCar,
            onClick = {
                Prefs.setObdMac(d.address)
                ObdManager.start(d.address)
            },
        ) {
            if (selected) {
                when (status) {
                    ObdManager.Status.CONNECTED -> Icon(Icons.Rounded.CheckCircle, null, tint = CarColors.Green, modifier = Modifier.size(30.dp))
                    ObdManager.Status.CONNECTING -> Spinner()
                    else -> Text(msg ?: "", fontSize = 15.sp, color = CarColors.Red, maxLines = 2, modifier = Modifier.widthIn(max = 260.dp))
                }
            }
        }
    }
    if (status == ObdManager.Status.CONNECTED) {
        Text("Połączono – ECU odpowiada. Dane z auta są już na ekranie Pojazd.", fontSize = 18.sp, color = CarColors.Green)
    }
}

/** Telefon: kod QR dla CAR OS Connect. */
@Composable
private fun PhoneStep() {
    val paired by ConnectRepository.paired.collectAsState()
    val qr = remember { ParkingRepository.qr(ConnectRepository.payload(), 480)?.asImageBitmap() }
    Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.stagger().size(290.dp).clip(RoundedCornerShape(CarColors.theme.radius(28.dp))).background(Color.White).padding(18.dp)) {
            if (qr != null) Image(qr, "Kod QR do CAR OS Connect", Modifier.fillMaxSize())
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (paired) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.CheckCircle, null, tint = CarColors.Green, modifier = Modifier.size(28.dp))
                Text("Telefon połączony", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Green)
            }
            Lead("Zeskanuj kod w aplikacji CAR OS Connect. Zwykłym aparatem pobierzesz samą aplikację.")
            Text(
                "Masz w telefonie kopię ustawień? Po połączeniu wybierz tam Ustawienia → Kopia ustawień → „Przywróć w aucie”.",
                fontSize = 18.sp, lineHeight = 25.sp, color = CarColors.Muted, modifier = Modifier.widthIn(max = 640.dp),
            )
        }
    }
}

@Composable
private fun AddonsStep() {
    val ctx = LocalContext.current
    val inst by Adas.installed.collectAsState()
    val upd by Adas.upd.collectAsState()
    val auto by Prefs.autoUpdate.collectAsState()
    // od razu sprawdź, czy ADAS jest do pobrania – przycisk pokaże wersję
    LaunchedEffect(Unit) { if (inst == null && upd is Adas.Upd.Idle) Adas.check() }
    SettingRow(
        "CAR OS ADAS",
        when {
            inst != null -> "Zainstalowany, wersja $inst"
            upd is Adas.Upd.Error -> (upd as Adas.Upd.Error).message
            else -> "Kamera pilnuje pasa i auta przed tobą. Potrzebna kamera USB albo telefon."
        },
        leading = Icons.Rounded.Videocam, onClick = null,
    ) {
        when (val u = upd) {
            is Adas.Upd.Checking -> Spinner()
            is Adas.Upd.Downloading -> Text("Pobieram ${(u.progress * 100).toInt()}%", fontSize = 18.sp, color = CarColors.Text2)
            is Adas.Upd.Available -> if (inst == null) PrimaryButton("Zainstaluj", { Adas.download() })
            is Adas.Upd.Ready -> PrimaryButton("Zainstaluj", { Adas.install(ctx) })
            else -> if (inst != null) Icon(Icons.Rounded.CheckCircle, "Zainstalowany", tint = CarColors.Green, modifier = Modifier.size(30.dp))
            else SecondaryButton("Pobierz", { Adas.check() }, height = 56.dp)
        }
    }
    SettingRow(
        "Sklep z aplikacjami", "Znajdziesz go w menu. Aplikacje do auta instalujesz i aktualizujesz jednym przyciskiem.",
        leading = Icons.Rounded.Storefront, onClick = null,
    ) {}
    SettingRow(
        "Automatyczne aktualizacje", "CAR OS sam sprawdza nowe wersje",
        leading = Icons.Rounded.SystemUpdate, onClick = { Prefs.setAutoUpdate(!auto) },
    ) { CarSwitch(auto) }
}

@Composable
private fun LookStep() {
    val accent by Prefs.accent.collectAsState()
    val wall by Prefs.wallpaper.collectAsState()
    val themeMode by Prefs.themeMode.collectAsState()
    val t by Prefs.uiTheme.collectAsState()
    val th = CarColors.theme
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        SysThemes.ALL.forEach { x ->
            ThemeCard(x, t == x.id, Modifier.width(250.dp)) {
                Prefs.setUiTheme(x.id)
                if (x.id == SysThemes.MIAMI.id) {
                    Prefs.setMapTheme(CarMapStyle.THEME_MIAMI)
                    Prefs.setMapRealBuildings(true)
                }
            }
        }
    }
    // motyw z własnym kolorem (VW, Sport, Retro, Miami) – wybór akcentu nic by nie zmienił
    if (th.accent == null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Kolor", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(90.dp))
        CarColors.AccentOptions.forEach { c -> Swatch(Color(c), c == accent) { Prefs.setAccent(c) } }
    }
    if (th.bg == BgStyle.WALLPAPER) Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(max = 820.dp)) {
        Wallpapers.forEachIndexed { i, w -> WallpaperCard(w.first, w.second, wall == i, { Prefs.setWallpaper(i) }, Modifier.weight(1f)) }
    }
    if (th.id == "classic" || th.light != null) SettingRow(
        "Jasny w dzień, ciemny w nocy", "Światła wyłączone = jasny, włączone = ciemny",
        onClick = { Prefs.setThemeMode(if (themeMode == "dark") "lights" else "dark") },
    ) { CarSwitch(themeMode != "dark") }
}
