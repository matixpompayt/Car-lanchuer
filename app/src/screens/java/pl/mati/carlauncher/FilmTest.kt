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

/** Materiały do filmów i sklepu: ekrany 1920 × 1080 (ten sam układ co 1280 × 720) i obrót auta 3D. */
class FilmTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_7.copy(
            screenWidth = 1920, screenHeight = 1080, density = Density.HIGH, xdpi = 240, ydpi = 240,
            orientation = ScreenOrientation.LANDSCAPE, softButtons = false,
        ),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 1.0, useDeviceResolution = true,
    )

    private fun shot(theme: String, content: @Composable () -> Unit) {
        Prefs.animations.value = false
        Prefs.uiTheme.value = theme
        Prefs.profile.value = Profile("Anna", "Auto", "Moje auto", "2.0 TDI", "2005", setupDone = true)
        Prefs.carBody.value = "minivan"
        pl.mati.carlauncher.data.Vehicle.data.value = pl.mati.carlauncher.data.ObdManager.ObdData(
            speed = 87, rpm = 1950, coolant = 90, load = 34, mapKpa = 148, voltage = 14.2f, oil = 94, outside = 6, fuelPct = 58, rangeKm = 540,
        )
        pl.mati.carlauncher.data.Gear.state.value = pl.mati.carlauncher.data.Gear.State("5", 0, 5, false)
        pl.mati.carlauncher.data.WeatherRepository.temperature.value = 6
        pl.mati.carlauncher.data.SpeedLimitRepository.limit.value = 90
        pl.mati.carlauncher.data.MediaRepository.state.value = pl.mati.carlauncher.data.MediaRepository.MediaState("Nocna trasa", "Twoja muzyka", null, true, 214_000L, "x", "Muzyka")
        paparazzi.snapshot {
            val lo = LocalLifecycleOwner.current
            val back = object : OnBackPressedDispatcherOwner {
                override val lifecycle: Lifecycle get() = lo.lifecycle
                override val onBackPressedDispatcher = OnBackPressedDispatcher(null)
            }
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides back) { CarRoot { content() } }
        }
    }

    private fun home(theme: String) = shot(theme) {
        Box(Modifier.fillMaxSize().background(CarColors.Bg).padding(24.dp)) { pl.mati.carlauncher.ui.HomeScreen() }
    }
    private fun step(n: Int, theme: String) { UiState.setupStep.value = n; shot(theme) { SetupWizard() } }

    @Test fun filmHello() = step(0, "minimal")
    @Test fun filmHelloVw() = step(0, "vw")
    @Test fun filmLook() { UiState.settingsPage.value = "look"; shot("classic") { Box(Modifier.fillMaxSize().background(CarColors.Bg).padding(start = 24.dp, end = 24.dp, top = 54.dp)) { pl.mati.carlauncher.ui.SettingsScreen() } } }
    @Test fun filmHomeVw() = home("vw")
    @Test fun filmHomeSport() = home("sport")
    @Test fun filmHomeRetro() = home("retro")
    @Test fun filmHomeMinimal() = home("minimal")
    @Test fun filmHomeClassic() = home("classic")
    @Test fun filmCluster() = shot("minimal") { pl.mati.carlauncher.ui.TeslaCluster() }

    /** Obrót auta co 6° – te same pliki PNG z przezroczystością, z których film składa animację. */
    @Test fun filmCarSpin() {
        val dir = java.io.File("src/test/snapshots/images").apply { mkdirs() }
        for (a in 0 until 360 step 6) {
            val b = pl.mati.caros.core.Model3D.carIcon("minivan", 0xFF1F4E8C.toInt(), a.toDouble(), 16.0, 900, outline = false)
            java.io.File(dir, "spin_%03d.png".format(a)).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val r = pl.mati.caros.core.Model3D.carIcon("minivan", 0xFF1F4E8C.toInt(), 0.0, 13.0, 1000, outline = false)
        java.io.File(dir, "spin_rear.png").outputStream().use { r.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
