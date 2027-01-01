package pl.mati.carlauncher.data

import pl.mati.carlauncher.BuildConfig

/**
 * Najważniejsze nowości – karty z przyciskiem po aktualizacji (najnowsze na górze).
 * [code] = versionCode wydania na GitHubie, w którym weszły, [ver] = wersja w Google Play.
 * Po przeskoczeniu kilku wersji pokazują się ze wszystkich.
 * Dodawaj tylko rzeczy, które kierowca zobaczy; reszta zostaje w changelog.txt.
 */
object Highlights {
    data class Item(val id: String, val code: Int, val title: String, val text: String, val action: String? = null, val ver: String = "2.0")

    /** Karty tylko dla wersji z Google Play. */
    private val PLAY_ONLY = listOf(
        Item("store", 0, "Polecane aplikacje", "Muzyka, nawigacja i diagnostyka auta z Google Play.", "Otwórz", "2.0.5"),
        Item("history", 0, "Cała historia zmian", "Wszystkie wersje od pierwszej w jednym miejscu.", "Pokaż", "2.0.5"),
        Item("screens", 0, "Porządek na ekranach", "Kafle i pogoda nie zasłaniają już limitu ani przycisków mapy.", null, "2.0.5"),
    )

    /** Na razie tylko GitHub: automatyczny hotspot w telefonie ma tylko CAR OS Connect z GitHuba. */
    private val GITHUB_ONLY = listOf(
        Item("hotspot", 100236, "Internet z telefonu", "Hotspot w telefonie włącza się sam, a ikonka na górze pokazuje, czy radio ma internet.", "Otwórz", "2.2"),
    )

    val ALL = (if (BuildConfig.PLAY) emptyList() else GITHUB_ONLY) + listOf(
        Item("parking", 100235, "Parkingi przy celu", "Ikonka P przy trasie: najbliższe parkingi, a dalej pieszo prowadzi telefon.", "Otwórz", "2.1"),
        Item("abroad", 100235, "Za granicą", "Przed granicą limity i winieta, przed miastem strefa ekologiczna.", "Zobacz", "2.1"),
        Item("alarms", 100233, "Alarmy auta", "Przegrzanie, brak ładowania i brak doładowania na cały ekran.", "Zobacz", "2.0.6"),
    ) + (if (BuildConfig.PLAY) PLAY_ONLY else emptyList()) + listOf(
        Item("settings", 100221, "Poukładane ustawienia", "Krótkie strony i wyszukiwarka: wpisz np. „jasność”.", "Otwórz"),
        Item("welcome", 100221, "Nowe przywitanie", "Jak w nowym telefonie, z animacjami i Twoim autem.", "Zobacz"),
        Item("lang", 100220, "Wersja angielska", "Cały CAR OS i głos nawigacji po polsku albo angielsku.", "Zmień język"),
        Item("tutorial", 100216, "Samouczek", "Pokaże na ekranie, gdzie co jest.", "Pokaż"),
        Item("tips", 100216, "Podpowiedzi", "Jedna wskazówka, gdy pierwszy raz otwierasz ekran."),
        Item("setup", 100216, "Nowa konfiguracja", "Auto 3D, motyw, telefon i dodatki w sześciu krokach.", "Otwórz"),
        Item("weather", 100213, "Pogoda na trasie", "Widżet licznika: pogoda na godzinę, o której tam dojedziesz.", "Dodaj"),
        Item("media", 100213, "Mini odtwarzacz", "Okładka i sterowanie muzyką na liczniku.", "Dodaj"),
        Item("widgets", 100213, "Własne widżety", "Dodaj, przeciągnij i powiększ elementy licznika.", "Ustaw"),
        Item("camera", 100211, "Kamera przed skrętem", "Mapa sama się oddala, żeby było widać, gdzie skręcić."),
    )

    fun since(seen: Int): List<Item> = ALL.filter { it.code in (seen + 1)..BuildConfig.VERSION_CODE }

    /** Google Play: karty z wersji nowszych niż [ver]. */
    fun sinceVersion(ver: String): List<Item> = ALL.filter { Changelog.newer(it.ver, ver) && !Changelog.newer(it.ver, BuildConfig.VERSION_NAME) }
}
