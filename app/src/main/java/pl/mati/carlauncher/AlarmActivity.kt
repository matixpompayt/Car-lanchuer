package pl.mati.carlauncher

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import pl.mati.carlauncher.data.CarAlarms
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.ui.AlarmFull
import pl.mati.carlauncher.ui.CarRoot

/** Alarm auta nad inną aplikacją (np. Mapy Google). Po 10 s albo dotknięciu zamyka się i wraca to, co było. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        Prefs.init(this)
        setContent {
            CarRoot {
                val a by CarAlarms.full.collectAsState()
                var last by remember { mutableStateOf(a) }
                a?.let { last = it }
                last?.let { AlarmFull(it) }
                LaunchedEffect(a == null) { if (a == null) close() }
            }
        }
    }

    private fun close() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, android.R.anim.fade_out)
    }
}
