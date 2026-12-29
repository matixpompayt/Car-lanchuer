package pl.mati.carlauncher.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import pl.mati.carlauncher.BuildConfig
import java.io.File

/** Wersja z Google Play: aktualizacje robi sam sklep, CAR OS niczego nie pobiera ani nie instaluje. */
@Suppress("UNUSED_PARAMETER")
object UpdateManager {

    data class Release(val code: Int, val name: String, val notes: String, val apkUrl: String, val sizeBytes: Long)

    sealed class State {
        object Idle : State()
        object Checking : State()
        object UpToDate : State()
        data class Available(val r: Release) : State()
        data class Downloading(val r: Release, val progress: Float) : State()
        data class Ready(val r: Release, val file: File) : State()
        data class Error(val message: String) : State()
    }

    val state = MutableStateFlow<State>(State.Idle)
    val lastChecked = MutableStateFlow(0L)
    val currentVersion: String get() = BuildConfig.VERSION_NAME

    fun check(ctx: Context, silent: Boolean = false) {}
    fun download(ctx: Context) {}
    fun cancel() {}
    fun install(ctx: Context): Boolean = false

    /** Strona CAR OS w Google Play. */
    fun openStorePage(ctx: Context) {
        for (u in listOf("market://details?id=", "https://play.google.com/store/apps/details?id=")) {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {}
        }
    }
}
