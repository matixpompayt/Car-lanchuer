package pl.mati.carlauncher

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test
import pl.mati.carlauncher.data.Changelog
import pl.mati.carlauncher.data.Highlights
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.Profile
import pl.mati.carlauncher.ui.CarColors
import pl.mati.carlauncher.ui.CarRoot
import pl.mati.carlauncher.ui.Guide
import pl.mati.carlauncher.ui.NewsScreen
import pl.mati.carlauncher.ui.SetupWizard
import pl.mati.carlauncher.ui.Tutorial
import pl.mati.carlauncher.ui.UiState

/** Zrzuty ekranów radia 1280 × 720 bez emulatora – ./gradlew :app:recordPaparazziDebug -Pscreens */
class ScreensTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_7.copy(
            screenWidth = 1280, screenHeight = 720, density = Density.MEDIUM, xdpi = 160, ydpi = 160,
            orientation = ScreenOrientation.LANDSCAPE, softButtons = false,
        ),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 1.0,
    )

    private fun shot(theme: String, content: @Composable () -> Unit) {
        Prefs.animations.value = false
        Prefs.uiTheme.value = theme
        Prefs.profile.value = Profile("Mati", "Volkswagen", "Touran", "2.0 TDI", "2005", setupDone = !firstRun)
        if (blank) Prefs.profile.value = Profile(setupDone = false)
        Prefs.carBody.value = "minivan"
        paparazzi.snapshot {
            val lo = LocalLifecycleOwner.current
            val back = object : OnBackPressedDispatcherOwner {
                override val lifecycle: Lifecycle get() = lo.lifecycle
                override val onBackPressedDispatcher = OnBackPressedDispatcher(null)
            }
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides back) { CarRoot { content() } }
        }
    }

    private fun english(run: () -> Unit) {
        pl.mati.carlauncher.data.Lang.load(Regex("^\"((?:[^\"\\\\]|\\\\.)*)\": \"((?:[^\"\\\\]|\\\\.)*)\"", RegexOption.MULTILINE)
            .findAll(java.io.File("src/main/assets/en.json").readText())
            .associate { un(it.groupValues[1]) to un(it.groupValues[2]) }, on = true)
        try { run() } finally { pl.mati.carlauncher.data.Lang.off() }
    }
    private fun un(s: String) = s.replace("\\n", "\n").replace("\\\"", "\"")
    @Test fun enWelcome() = english { step(0, "minimal") }
    @Test fun enYou() = english { step(1, "minimal") }
    @Test fun enAddons() = english { step(5, "vw") }
    @Test fun enLook() = english { step(6, "minimal") }
    @Test fun enNews() = english { news(0, "minimal") }
    @Test fun enTutorial() = english { tutorial("map", "minimal") }
    private fun settings(page: String, theme: String = "minimal") { UiState.settingsPage.value = page; shot(theme) { Box(Modifier.fillMaxSize().background(CarColors.Bg).padding(start = 24.dp, end = 24.dp, top = 54.dp)) { pl.mati.carlauncher.ui.SettingsScreen() } } }
    @Test fun setLang() = settings("lang")
    @Test fun setMap() = settings("map")
    @Test fun setLook() = settings("look", "classic")
    @Test fun setWarn() = settings("warn", "vw")
    @Test fun setProfile() = settings("profile")
    @Test fun language() = step(7, "minimal")
    @Test fun languageMiami() = step(7, "miami")
    @Test fun obd() = step(3, "minimal")
    @Test fun phone() = step(4, "minimal")
    @Test fun done() = step(8, "minimal")
    @Test fun enSettings() = english { settings("nav") }

    private var firstRun = false
    private var blank = false
    @Test fun homeClassic() { firstRun = true; step(9, "classic") }
    @Test fun homeVw() = step(9, "vw")
    @Test fun emptyCar() { firstRun = true; blank = true; step(2, "minimal") }
    @Test fun enEmptyCar() { firstRun = true; blank = true; english { step(2, "minimal") } }
    @Test fun emptyYou() { firstRun = true; blank = true; step(1, "minimal") }
    @Test fun firstCar() { firstRun = true; step(2, "minimal") }
    @Test fun firstHello() { firstRun = true; step(0, "vw") }
    @Test fun search() = shot("minimal") { Box(Modifier.fillMaxSize().background(CarColors.Bg).padding(24.dp)) { pl.mati.carlauncher.ui.SettingsMenu("map", Modifier.size(330.dp, 660.dp), "jasnosc") } }
    private fun step(n: Int, theme: String) { UiState.setupStep.value = n; shot(theme) { SetupWizard() } }

    @Test fun welcomeMinimal() = step(0, "minimal")
    @Test fun welcomeVw() = step(0, "vw")
    @Test fun welcomeMiami() = step(0, "miami")
    @Test fun you() = step(1, "minimal")
    @Test fun car() = step(2, "minimal")
    @Test fun carSport() = step(2, "sport")
    @Test fun addons() = step(5, "minimal")
    @Test fun look() = step(6, "classic")

    private fun news(from: Int, theme: String) = shot(theme) {
        NewsScreen(Changelog.News(Highlights.ALL.drop(from), listOf(Changelog.Entry("2.0-beta.75", "2026-12-25", "Test", listOf("Punkt")))))
    }
    @Test fun newsTutorial() = news(0, "minimal")
    @Test fun newsWeather() = news(6, "vw")

    private fun tutorial(key: String, theme: String) = shot(theme) {
        val r = mapOf("map" to Rect(124f, 64f, 800f, 692f), "mapfull" to Rect(732f, 240f, 784f, 292f), "tiles" to Rect(816f, 400f, 1256f, 692f), "nav" to Rect(0f, 0f, 99f, 720f), "status" to Rect(100f, 0f, 1280f, 52f))
        r.forEach { (k, v) -> Guide.anchors[k] = "test" to v }
        Box(Modifier.fillMaxSize().background(CarColors.Bg)) {
            r.values.forEach { Box(Modifier.offset(it.left.dp, it.top.dp).size(it.width.dp, it.height.dp).background(CarColors.Card2, RoundedCornerShape(20.dp))) }
            Tutorial(key, instant = true)
        }
    }
    @Test fun tutorialMap() = tutorial("map", "minimal")
    @Test fun tutorialFull() = tutorial("mapfull", "minimal")
    @Test fun tutorialTiles() = tutorial("tiles", "classic")
    @Test fun tutorialNav() = tutorial("nav", "sport")
    @Test fun tutorialStatus() = tutorial("status", "minimal")
    @Test fun welcomeRetro() = step(0, "retro")
    @Test fun carPreview() = shot("minimal") {
        androidx.compose.foundation.layout.Column {
            listOf("minivan", "van", "coupe").forEach { b ->
                Box(Modifier.size(500.dp, 200.dp).clipToBounds().background(CarColors.Card2), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    androidx.compose.foundation.Image(pl.mati.caros.core.Model3D.carIcon(b, 0xFFC3C8CF.toInt(), 128.0, 16.0, 560, outline = false).asImageBitmap(), null, Modifier.offset(y = 46.dp).requiredSize(330.dp))
                }
            }
        }
    }
}
