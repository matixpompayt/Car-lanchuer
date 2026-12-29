package pl.mati.carlauncher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/** Wersja z Google Play nie ma sklepu z aplikacjami (zasady Play). */
@Suppress("UNUSED_PARAMETER")
object Store {
    val hidden = MutableStateFlow<Set<String>>(emptySet())
    val updates = MutableStateFlow<List<String>>(emptyList())

    fun start(ctx: Context) {}
    fun installFromPhone(pkg: String, src: String, name: String?) {}
}
