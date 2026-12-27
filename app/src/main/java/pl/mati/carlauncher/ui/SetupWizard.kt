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
import pl.mati.caros.core.Model3D

/** Kroki konfiguracji = kropki na zegarze (krok 0 to przywitanie). */
private val STEPS = listOf("Ty", "Auto", "OBD2", "Telefon", "Dodatki", "Wygląd")
private val BRANDS = listOf("Volkswagen", "Audi", "Škoda", "Seat", "Opel", "Ford", "BMW", "Inna")
private val FUELS = listOf("Diesel", "Benzyna", "LPG", "Hybryda")

/**
 * Pierwsze uruchomienie: przywitanie z dużym zegarem CAR OS i 6 kroków (każdy można pominąć).
 * Wygląda tak jak wybrany motyw – zmiana motywu w ostatnim kroku działa od razu.
 * Otwarte z ustawień: jeden krok + „Zapisz”.
 */
@Composable
fun SetupWizard() {
    val startStep by UiState.setupStep.collectAsState()
    var step by remember { mutableIntStateOf(startStep.coerceIn(0, STEPS.size)) }
    var draft by remember { mutableStateOf(Prefs.profile.value) }
    val first = remember { !Prefs.profile.value.setupDone }
    val ctx = LocalContext.current

    fun finish() {
        Prefs.setProfile(draft.copy(name = draft.name.trim(), setupDone = true))
        UiState.setupStep.value = 0
        UiState.screen.value = Screen.HOME
        UiState.phase.value = Phase.MAIN
        if (first) Guide.startTutorial() else Toaster.show("Zapisano")
        if (Prefs.autoUpdate.value) UpdateManager.check(ctx, silent = true)
        BackupManager.autoBackup(ctx, force = true)
    }

    androidx.activity.compose.BackHandler { if (step > 0) step-- else if (!first) finish() }

    val th = CarColors.theme
    val wall by Prefs.wallpaper.collectAsState()
    Box(Modifier.fillMaxSize().background(themeBackground(th, wall))) {
        ThemeScenery(th)
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(320)) { it / 8 * dir } + fadeIn(tween(320))) togetherWith fadeOut(tween(160))
            },
            modifier = Modifier.fillMaxSize(),
            label = "step",
        ) { s ->
            if (s == 0) {
                WelcomeStep(first, onStart = { step = 1 }, onSkip = { finish() })
            } else {
                Column(
                    Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 30.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        StepGauge(s, 72.dp)
                        Text(
                            when (s) {
                                1 -> "Jak masz na imię?"
                                2 -> if (draft.name.isBlank()) "Czym jeździsz?" else "Czym jeździsz, ${draft.name.trim()}?"
                                3 -> "Podłącz adapter OBD2"
                                4 -> "Połącz telefon"
                                5 -> "Dodatki"
                                else -> "Wybierz wygląd"
                            },
                            fontSize = 42.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        if (first) SecondaryButton("Pomiń resztę", { finish() }, height = 56.dp)
                        else SecondaryButton("Zapisz", { finish() }, height = 56.dp, icon = Icons.Rounded.Check)
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        when (s) {
                            1 -> YouStep(draft) { draft = it }
                            2 -> CarStep(draft) { draft = it }
                            3 -> ObdStep()
                            4 -> PhoneStep()
                            5 -> AddonsStep()
                            else -> LookStep()
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        SecondaryButton("Wstecz", { step-- })
                        Spacer(Modifier.weight(1f))
                        if (s < STEPS.size) PrimaryButton("Dalej: ${STEPS[s]}", { step++ })
                        else PrimaryButton(if (first) "Jedziemy" else "Gotowe", { finish() })
                    }
                }
            }
        }
    }
}

private const val GAUGE_FROM = 135f
private const val GAUGE_SWEEP = 270f

/** Duży zegar z logo: wskazówka rusza, łuk się wypełnia, kropki = kroki konfiguracji. */
@Composable
private fun WelcomeGauge(modifier: Modifier) {
    val accent = LocalAccent.current
    val anim by Prefs.animations.collectAsState()
    val p = remember { Animatable(if (anim) 0f else 1f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(1500, delayMillis = 250, easing = FastOutSlowInEasing)) }
    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val r = minOf(w * 0.31f, h * 0.36f)
        val cx = w / 2f
        val cy = h * 0.5f
        val text = CarColors.Text
        val track = CarColors.Track
        val hole = CarColors.Bg
        Canvas(Modifier.fillMaxSize()) {
            val stroke = r * 0.18f
            val tl = Offset(cx - r, cy - r)
            val sz = Size(r * 2, r * 2)
            drawArc(track, GAUGE_FROM, GAUGE_SWEEP, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
            if (p.value > 0.01f) drawArc(accent, GAUGE_FROM, GAUGE_SWEEP * p.value, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
            STEPS.indices.forEach { i ->
                val a = Math.toRadians((GAUGE_FROM + GAUGE_SWEEP * i / STEPS.lastIndex).toDouble())
                drawCircle(hole, r * 0.042f, Offset(cx + r * Math.cos(a).toFloat(), cy + r * Math.sin(a).toFloat()))
            }
            // wskazówka z logo CAR OS
            val pivot = Offset(cx, cy + r * 0.13f)
            val a = Math.toRadians((-49.4 - 176.0 * (1 - p.value)))
            drawLine(
                text, pivot, Offset(pivot.x + r * 0.62f * Math.cos(a).toFloat(), pivot.y + r * 0.62f * Math.sin(a).toFloat()),
                strokeWidth = r * 0.14f, cap = StrokeCap.Round,
            )
            drawCircle(text, r * 0.11f, pivot)
        }
        STEPS.forEachIndexed { i, name ->
            val a = Math.toRadians((GAUGE_FROM + GAUGE_SWEEP * i / STEPS.lastIndex).toDouble())
            val c = Math.cos(a).toFloat()
            val s = Math.sin(a).toFloat()
            Text(
                name, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = CarColors.Text2, maxLines = 1,
                modifier = Modifier.layout { m, cs ->
                    val t = m.measure(cs.copy(minWidth = 0, minHeight = 0))
                    layout(t.width, t.height) {
                        val rr = r * 1.17f
                        t.place((cx + rr * c - t.width * (1 - c) / 2f).toInt(), (cy + rr * s - t.height * (1 - s) / 2f).toInt())
                    }
                },
            )
        }
    }
}

/** Mały zegar w nagłówku: ile kroków za tobą. */
@Composable
private fun StepGauge(step: Int, size: androidx.compose.ui.unit.Dp) {
    val accent = LocalAccent.current
    val f by animateFloatAsState(step / STEPS.size.toFloat(), tween(600), label = "step")
    val text = CarColors.Text
    val track = CarColors.Track
    Canvas(Modifier.size(size)) {
        val sw = this.size.width * 0.11f
        val tl = Offset(sw / 2, sw / 2)
        val sz = Size(this.size.width - sw, this.size.height - sw)
        drawArc(track, GAUGE_FROM, GAUGE_SWEEP, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        drawArc(accent, GAUGE_FROM, GAUGE_SWEEP * f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        val a = Math.toRadians((GAUGE_FROM + GAUGE_SWEEP * f).toDouble())
        val len = this.size.width * 0.25f
        drawLine(text, center, Offset(center.x + len * Math.cos(a).toFloat(), center.y + len * Math.sin(a).toFloat()), sw * 0.8f, StrokeCap.Round)
        drawCircle(text, sw * 0.62f, center)
    }
}

@Composable
private fun WelcomeStep(first: Boolean, onStart: () -> Unit, onSkip: () -> Unit) {
    Row(Modifier.fillMaxSize().padding(start = 72.dp, end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            LanguageChoice()
            Text("Cześć.\nTu CAR OS.", fontSize = 68.sp, lineHeight = 74.sp, fontWeight = FontWeight.Bold)
            Lead("Sześć krótkich kroków i jedziemy. Każdy możesz pominąć i zmienić później.")
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                PrimaryButton("Zaczynamy", onStart)
                SecondaryButton(if (first) "Pomiń" else "Wróć", onSkip)
            }
            if (first) RestoreCard()
        }
        WelcomeGauge(Modifier.weight(1.05f).fillMaxHeight())
    }
}

/** Polski | English – zmienia cały CAR OS od razu, bez restartu. */
@Composable
fun LanguageChoice() {
    val ctx = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CarChip(Lang.raw("Polski")!!, !Lang.en, { Lang.set(ctx, "pl") })
        CarChip(Lang.raw("English")!!, Lang.en, { Lang.set(ctx, "en") })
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
    val img by produceState<ImageBitmap?>(null, body, paint) {
        value = withContext(Dispatchers.Default) {
            try { Model3D.carIcon(body, paint, 128.0, 16.0, 560, outline = false).asImageBitmap() } catch (_: Exception) { null }
        }
    }
    val shape = RoundedCornerShape(CarColors.theme.radius(28.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        Column(
            Modifier.weight(1f).clip(shape).carSurface(shape, CarColors.Card).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(p.carName, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(listOf(p.year, p.fuel.lowercase()).filter { it.isNotBlank() }.joinToString(", "), fontSize = 19.sp, color = CarColors.Text2)
            Box(Modifier.fillMaxWidth().height(200.dp).clipToBounds(), contentAlignment = Alignment.Center) {
                // model stoi nad środkiem obrazka – w dół, żeby nie ucinało dachu
                img?.let { Image(it, "Podgląd auta", Modifier.offset(y = 46.dp).requiredSize(330.dp)) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CarIcon.BODIES.forEach { b -> CarChip(b.label, b.id == body, { Prefs.setCarBody(b.id) }) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CarIcon.COLORS.forEach { (_, c) -> Swatch(Color(c), c == paint) { Prefs.setCarPaint(c) } }
            }
        }
        Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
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

    Lead("Włóż ELM327 do gniazda OBD pod kierownicą, włącz zapłon i sparuj adapter w Bluetooth radia (PIN zwykle 1234 lub 0000). Bez adaptera prędkość weźmiemy z GPS.")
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
        Box(Modifier.size(320.dp).clip(RoundedCornerShape(CarColors.theme.radius(28.dp))).background(Color.White).padding(18.dp)) {
            if (qr != null) Image(qr, "Kod QR do CAR OS Connect", Modifier.fillMaxSize())
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (paired) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.CheckCircle, null, tint = CarColors.Green, modifier = Modifier.size(28.dp))
                Text("Telefon połączony", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = CarColors.Green)
            }
            Lead("Zeskanuj kod w aplikacji CAR OS Connect. Zwykłym aparatem pobierzesz samą aplikację.")
            Text("Telefon zapamięta, gdzie stoi auto, i wyśle trasę do radia.", fontSize = 19.sp, color = CarColors.Text2)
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
