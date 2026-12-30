package pl.mati.carlauncher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/** Wersja z Google Play nie ma sklepu z aplikacjami (zasady Play), tylko listę polecanych z linkami do Play. */
@Suppress("UNUSED_PARAMETER")
object Store {
    val hidden = MutableStateFlow<Set<String>>(emptySet())
    val updates = MutableStateFlow<List<String>>(emptyList())

    fun start(ctx: Context) {}
    fun installFromPhone(pkg: String, src: String, name: String?) {}

    class Rec(val pkg: String, val name: String, val cat: String, val summary: String)

    /** Tylko aplikacje, które na pewno są w Google Play (sprawdzone 30.12.2026). */
    val RECOMMENDED = listOf(
        Rec("com.spotify.music", "Spotify", "music", "Muzyka i podcasty z internetu"),
        Rec("org.videolan.vlc", "VLC", "music", "Muzyka i filmy z pendrive’a i karty"),
        Rec("com.jonathanpuckey.radiogarden", "Radio Garden", "music", "Stacje radiowe z całego świata"),
        Rec("de.danoeh.antennapod", "AntennaPod", "music", "Podcasty, także bez internetu"),
        Rec("com.waze", "Waze", "nav", "Nawigacja z korkami i zgłoszeniami kierowców"),
        Rec("pl.neptis.yanosik.mobi.android", "Yanosik", "nav", "Ostrzeżenia na drodze i nawigacja"),
        Rec("app.organicmaps", "Organic Maps", "nav", "Mapy i nawigacja bez internetu"),
        Rec("net.osmand", "OsmAnd", "nav", "Rozbudowane mapy offline"),
        Rec("com.ovz.carscanner", "Car Scanner", "car", "Diagnostyka auta przez adapter OBD2"),
        Rec("me.zhanghai.android.files", "Material Files", "tools", "Pliki na pendrive’ie i karcie"),
        Rec("org.kde.kdeconnect_tp", "KDE Connect", "tools", "Pliki między telefonem a radiem przez Wi-Fi"),
    )
}
