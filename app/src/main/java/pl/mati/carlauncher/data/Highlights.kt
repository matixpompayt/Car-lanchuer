package pl.mati.carlauncher.data

import pl.mati.carlauncher.BuildConfig

/**
 * Najważniejsze nowości – karty z przyciskiem po aktualizacji (najnowsze na górze).
 * [code] = versionCode wydania, w którym weszły. Po przeskoczeniu kilku wersji pokazują się ze wszystkich.
 * Dodawaj tylko rzeczy, które kierowca zobaczy; reszta zostaje w changelog.txt.
 */
object Highlights {
    data class Item(val id: String, val code: Int, val title: String, val text: String, val action: String? = null)

    val ALL = listOf(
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
}
