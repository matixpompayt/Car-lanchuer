package pl.mati.carlauncher.ui

import pl.mati.carlauncher.BuildConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import pl.mati.carlauncher.data.Lang
import pl.mati.carlauncher.data.Prefs
import pl.mati.carlauncher.data.UpdateManager

/**
 * Ustawienia jak w telefonie: wyszukiwarka, profil i krótkie strony w grupach.
 * Nowe ustawienie: dodaj je na pasującą stronę w SettingsScreen.kt i wpis w [INDEX], żeby dało się je znaleźć.
 */
object SettingsNav {
    data class Cat(val id: String, val icon: ImageVector, val label: String, val color: Color)
    data class Group(val title: String?, val cats: List<Cat>)
    /** [words] – opis i dodatkowe słowa, po których też można szukać. */
    data class Entry(val title: String, val words: String, val page: String)

    private val BLUE = Color(0xFF2F80ED)
    private val GREEN = Color(0xFF27A35A)
    private val ORANGE = Color(0xFFE8801A)
    private val RED = Color(0xFFE0443E)
    private val VIOLET = Color(0xFF8B5CF6)
    private val TEAL = Color(0xFF159A9C)
    private val GREY = Color(0xFF6B7280)

    /** Strony i ustawienia, których nie ma w wersji z Google Play. */
    private val NOT_IN_PLAY_PAGES = setOf("adas")
    private val NOT_IN_PLAY = setOf("Hotspot telefonu", "Sprawdź aktualizacje", "Sprawdzaj automatycznie", "Wersje testowe (beta)", "Pobieraj tylko przez Wi-Fi", "Działanie nad każdą aplikacją", "Usługa dostępności CAR OS", "Przełącznik usługi jest wyszarzony?")

    val GROUPS = listOf(
        Group(null, listOf(
            Cat("lang", Icons.Rounded.Translate, "Język / Language", BLUE),
            Cat("conn", Icons.Rounded.PhoneAndroid, "Telefon i sieci", GREEN),
            Cat("sound", Icons.Rounded.VolumeUp, "Dźwięk", RED),
            Cat("wheel", Icons.Rounded.RadioButtonChecked, "Przyciski na kierownicy", GREY),
        )),
        Group("Ekran", listOf(
            Cat("look", Icons.Rounded.Palette, "Motyw i kolory", VIOLET),
            Cat("night", Icons.Rounded.DarkMode, "Jasność, dzień i noc", BLUE),
            Cat("home", Icons.Rounded.Dashboard, "Ekran główny i kafle", ORANGE),
            Cat("disp", Icons.Rounded.Speed, "Wirtualny licznik", GREY),
            Cat("weather", Icons.Rounded.AcUnit, "Pogoda i zima", TEAL),
            Cat("events", Icons.Rounded.Celebration, "Święta i eventy", RED),
        )),
        Group("Jazda", listOf(
            Cat("map", Icons.Rounded.Map, "Mapa", GREEN),
            Cat("nav", Icons.Rounded.Navigation, "Nawigacja i głos", BLUE),
            Cat("traffic", Icons.Rounded.Traffic, "Korki", ORANGE),
            Cat("warn", Icons.Rounded.Warning, "Limity i fotoradary", RED),
            Cat("abroad", Icons.Rounded.Public, "Za granicą", TEAL),
            Cat("adas", Icons.Rounded.Videocam, "Kamera ADAS", VIOLET),
        )),
        Group("Samochód", listOf(
            Cat("car", Icons.Rounded.DirectionsCar, "Auto, turbo, akumulator", TEAL),
            Cat("alarm", Icons.Rounded.ReportProblem, "Alarmy auta", RED),
            Cat("obd", Icons.Rounded.Cable, "Adapter OBD2 i dane", GREEN),
            Cat("gear", Icons.Rounded.Settings, "Skrzynia biegów", GREY),
            Cat("auto", Icons.Rounded.PowerSettingsNew, "Zapłon i grafik pracy", ORANGE),
        )),
        Group("System", listOf(
            Cat("update", Icons.Rounded.SystemUpdate, "Aktualizacje", BLUE),
            Cat("backup", Icons.Rounded.CloudDownload, "Kopia zapasowa", GREEN),
            Cat("sys", Icons.Rounded.Info, "O systemie", GREY),
        )),
    ).map { g -> if (BuildConfig.PLAY) g.copy(cats = g.cats.filter { it.id !in NOT_IN_PLAY_PAGES }) else g }
    private val ALL = GROUPS.flatMap { it.cats }

    /** Strona, przy której podświetlić pozycję na liście (podstrony i stare nazwy). */
    fun parent(page: String) = if (page == "connect") "conn" else page
    fun title(page: String) = when (page) {
        "profile" -> "Profil"
        "connect" -> "CAR OS Connect"
        else -> ALL.firstOrNull { it.id == page }?.label ?: "Ustawienia"
    }
    fun exists(page: String) = page == "profile" || page == "connect" || ALL.any { it.id == page }

    /** Znalezione ustawienie: do podświetlenia i przewinięcia ([SettingRow], [SectionLabel]). */
    val focus = MutableStateFlow<String?>(null)
    @Volatile var found = false

    fun open(e: Entry) {
        found = false
        focus.value = e.title
        UiState.settingsPage.value = e.page
    }

    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('ł', 'l')

    private fun score(t: String, w: String): Int = if (t.startsWith(w)) 4 else if (" $w" in t) 3 else if (w in t) 2 else 0

    fun search(q: String): List<Entry> {
        val words = norm(q).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return INDEX.mapNotNull { e ->
            val t = norm(e.title + " " + Lang.tr(e.title))
            val rest = norm(e.words + " " + Lang.tr(e.words) + " " + title(e.page) + " " + Lang.tr(title(e.page)))
            if (words.any { it !in t && it !in rest }) null
            else e to words.sumOf { w -> score(t, w) }
        }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.title + it.page }.take(20)
    }

    val INDEX = listOf(
        Entry("Język / Language", "polski angielski english polish language zmiana języka", "lang"),
        Entry("Nauka przycisku", "kierownica swc przypisz", "wheel"),
        Entry("Klucz TomTom", "korki api klucz", "traffic"),
        Entry("Styl mapy", "standardowy miami motyw mapy", "map"),
        Entry("Mapy offline", "pobierz mapę bez internetu", "map"),
        Entry("Ikona auta na mapie", "nadwozie kolor lakier", "map"),
        Entry("Kod QR CAR OS Connect", "telefon połącz parowanie", "connect"),
        Entry("Adapter ELM327", "obd kostka bluetooth podłącz", "obd"),
        Entry("Sprawdź aktualizacje", "nowa wersja pobierz beta", "update"),
        Entry("Jasny wygląd", "perłowy piaskowy dzień", "night"),
        Entry("Jasność ekranu w nocy", "przyciemnienie", "night"),
        Entry("Twoje daty", "urodziny imieniny zakup auta", "events"),
        Entry("Głośność", "ciszej głośniej multimedia", "sound"),
        Entry("Rozmiar i kolejność kafli", "kafle ekran główny widżety", "home"),
        Entry("Ustaw elementy na liczniku (przeciągnij palcem)", "widżety pełny ekran układ", "disp"),
        Entry("Prowadzi CAR OS czy Mapy Google", "nawigacja google", "nav"),
        Entry("Kierowca", "", "profile"),
        Entry("Samochód", "", "profile"),
        Entry("Ulubione miejsca", "", "profile"),
        Entry("Kreator pierwszego uruchomienia", "Przejdź konfigurację od nowa", "profile"),
        Entry("Samouczek", "Pokaże na ekranie głównym, gdzie co jest", "profile"),
        Entry("Podpowiedzi", "Jedna wskazówka przy pierwszym wejściu na ekran, tylko na postoju. Włączenie pokazuje je", "profile"),
        Entry("CAR OS Connect", "", "conn"),
        Entry("Wi-Fi", "internet sieć", "conn"),
        Entry("Hotspot telefonu", "internet udostępnianie sieć wifi", "conn"),
        Entry("Bluetooth", "", "conn"),
        Entry("Urządzenia Bluetooth", "Parowanie telefonu i adaptera OBD2", "conn"),
        Entry("Ekran rozmowy CAR OS", "Przy połączeniu: imię i zdjęcie z kontaktów, odbierz / odrzuć / wycisz. Małe okno MainUI", "conn"),
        Entry("Multimedia", "", "sound"),
        Entry("Źródła w radiu", "", "sound"),
        Entry("Radio FM/AM", "", "sound"),
        Entry("Muzyka Bluetooth (z radia)", "", "sound"),
        Entry("Korektor", "Systemowy korektor dźwięku", "sound"),
        Entry("Dostęp do powiadomień", "", "sound"),
        Entry("Diagnostyka źródeł", "", "sound"),
        Entry("Sterowanie muzyką z kierownicy", "Następny / poprzedni utwór i pauza przewijają to, co gra w CAR OS (Bluetooth, Spotify, YT", "wheel"),
        Entry("Działanie nad każdą aplikacją", "", "wheel"),
        Entry("Motyw systemu", "", "look"),
        Entry("Kolor akcentu", "", "look"),
        Entry("Tapeta", "", "look"),
        Entry("Interfejs Glass iOS 26 (wczesny dostęp)", "Szklane karty z rozmytym tłem, kropla w menu i przełączniki jak w iPhonie – działa z", "look"),
        Entry("Animacja kropli w menu", "", "look"),
        Entry("Ten sam wygląd w CAR OS Connect", "", "look"),
        Entry("Animacje", "Płynne przejścia, wejście kart, efekt wciśnięcia – wyłącz na wolnym radiu", "look"),
        Entry("Animacja uruchamiania", "Logo CAR OS przy starcie radia", "look"),
        Entry("Przywróć domyślny wygląd", "Kolor, tapeta, tryb nocny, animacja", "look"),
        Entry("Dzień / noc", "", "night"),
        Entry("Rozpoznaj światła auta", "", "night"),
        Entry("Tryb nocny", "Włączony = ciemny wygląd i przygaszony ekran, wyłączony = jasny. Automat: Wygląd → Dzień", "night"),
        Entry("Jasność ekranu", "", "night"),
        Entry("Zmiana ustawień systemu", "", "night"),
        Entry("Kafle ekranu głównego (maks. 8) – albo przytrzymaj kafel na ekranie głównym", "", "home"),
        Entry("Domyślny ekran główny", "Ustaw CAR OS jako launcher radia", "home"),
        Entry("Blokuj systemowy pasek", "Pasek i zasłona powiadomień Androida nie wysuwają się nad CAR OS (powiadomienia są w", "home"),
        Entry("Usługa dostępności CAR OS", "", "home"),
        Entry("Przełącznik usługi jest wyszarzony?", "Dotknij → w Informacjach o aplikacji ⋮ (prawy górny róg) → „Zezwól na ustawienia z", "home"),
        Entry("Uprawnienia aplikacji", "Lokalizacja (mapa, GPS, pogoda), Bluetooth, telefon", "home"),
        Entry("Efekty pogody", "Śnieg pada, gdy w pogodzie jest śnieg; deszcz to krople na szybie (w jeździe zwiewa je", "weather"),
        Entry("Dźwięk petard i fajerwerków", "Huki w Nowy Rok – tylko na postoju", "weather"),
        Entry("Budynki 3D", "Pochylony widok z budynkami (dane OpenStreetMap). W 2D – płaskie kształty domów z obrysem", "map"),
        Entry("Realistyczne budynki", "Domy, bloki, hale i wieżowce z oknami, dachami i sklepami na parterze (wieczorem świecą", "map"),
        Entry("Numery domów", "Na mapie po mocnym przybliżeniu (poziom ulic); na pełnym ekranie zawsze ukryte", "map"),
        Entry("Znaki na mapie", "Sygnalizacja świetlna, STOP, ustąp pierwszeństwa, przejścia, przejazdy kolejowe,", "map"),
        Entry("Mapa obraca się z kierunkiem jazdy", "Wyłączone = północ zawsze u góry", "map"),
        Entry("Kamera adaptacyjna", "Przybliżenie od prędkości; przed skrętem kamera się oddala, żeby było widać, gdzie", "map"),
        Entry("Auto zawsze na drodze", "Wygładza pozycję GPS: przyciąga auto do najbliższej drogi i nie pływa na postoju", "map"),
        Entry("Mapy bez internetu", "", "map"),
        Entry("Głos nawigacji", "", "nav"),
        Entry("Pasy ruchu", "Przed skrzyżowaniem i zjazdem strzałki pasów pod banerem (podświetlone te, którymi", "nav"),
        Entry("Minimalny zasięg paliwa", "Tyle km ma zostać w baku – stacja na trasie jest proponowana, zanim zasięg spadnie poniżej", "nav"),
        Entry("Korki na mapie", "Odcinki wolniejsze niż zwykle: żółty, pomarańczowy, czerwony (odświeżane co 5 min, dane ©", "traffic"),
        Entry("Czas przyjazdu z korkami", "Trasa sprawdzana w TomTom co 3 min: czas, opóźnienie i korki zaznaczone na trasie, także", "traffic"),
        Entry("Szybsza trasa w czasie jazdy", "Gdy na trasie zrobi się korek albo zamknięcie, CAR OS zaproponuje szybszą drogę (co ok. 6", "traffic"),
        Entry("Komunikat o korku", "Głosem: „Korek za 3 kilometry, około 6 minut opóźnienia” (tylko większe, raz na korek)", "traffic"),
        Entry("Ograniczenia prędkości", "", "warn"),
        Entry("Pokazuj ograniczenia", "Znak z limitem na mapie (dane OpenStreetMap, wymaga internetu)", "warn"),
        Entry("Ograniczenia offline", "", "warn"),
        Entry("Stan danych", "", "warn"),
        Entry("Tolerancja", "Ostrzegaj powyżej limitu o ", "warn"),
        Entry("Dźwięk przy przekroczeniu", "Krótki sygnał, gdy przekroczysz limit + tolerancję", "warn"),
        Entry("Fotoradary i odcinkowe pomiary (OpenStreetMap)", "", "warn"),
        Entry("Ostrzegaj o fotoradarach", "Baner z odliczaniem metrów, gdy fotoradar jest przed autem (do 1 km)", "warn"),
        Entry("Odcinkowy pomiar prędkości", "Średnia na odcinku, ile zostało i jak szybko można jechać do końca ", "warn"),
        Entry("Dźwięk i komunikat głosowy", "Sygnał i np. „Fotoradar za 500 metrów” (działa też przy wyłączonym głosie nawigacji)", "warn"),
        Entry("Ostrzeżenie „Uwaga, ślisko”", "Przy 4 °C i mniej: komunikat z sygnałem i płatek śniegu na pasku (jak w zegarach VW)", "warn"),
        Entry("Przypomnienie przed granicą", "za granicą kraj limity winieta opłaty", "abroad"),
        Entry("Strefy ekologiczne", "umweltzone plakietka berlin sct", "abroad"),
        Entry("Mam zieloną plakietkę", "umweltplakette niemcy", "abroad"),
        Entry("Moje winiety", "winieta czechy słowacja austria węgry słowenia szwajcaria rumunia bułgaria", "abroad"),
        Entry("Limity i opłaty w innych krajach", "niemcy chorwacja włochy litwa", "abroad"),
        Entry("Widok licznika", "", "disp"),
        Entry("Rozdzielczość mapy na liczniku", "Mapa rysowana w ", "disp"),
        Entry("Płynniejsza mapa na liczniku (60 kl./s)", "Wyłączone: równe 30 klatek/s – radio nie przycina. Zmiana po ponownym otwarciu pełnego", "disp"),
        Entry("Dopasowanie obrazu do licznika", "Mapa na pełnym ekranie (przycisk w rogu mapy) ściśnięta tak, żeby na liczniku wyglądała", "disp"),
        Entry("Wielkość elementów na pełnym ekranie", "Manewr, przyjazd i przyciski na mapie pełnoekranowej (licznik)", "disp"),
        Entry("Licznik / drugi ekran", "", "disp"),
        Entry("Obrotomierz", "0–", "car"),
        Entry("Alarmy na cały ekran", "awaria silnika ostrzeżenia czerwony ekran obd", "alarm"),
        Entry("Sygnał i głos alarmu", "dźwięk", "alarm"),
        Entry("Silnik się przegrzewa", "temperatura płyn chłodniczy alarm", "alarm"),
        Entry("Olej się przegrzewa", "temperatura oleju alarm", "alarm"),
        Entry("Brak ładowania", "alternator akumulator napięcie alarm", "alarm"),
        Entry("Za wysokie ładowanie", "regulator napięcia alternator alarm", "alarm"),
        Entry("Brak doładowania", "turbo ciśnienie alarm", "alarm"),
        Entry("Granice temperatur", "płyn olej", "alarm"),
        Entry("Próbny alarm", "test podgląd", "alarm"),
        Entry("Historia alarmów", "warsztat", "alarm"),
        Entry("Turbo i akumulator", "", "car"),
        Entry("Timer schłodzenia turbo", "Po mocnej jeździe (autostrada, wysokie obroty) pokazuje, ile odczekać na wolnych obrotach", "car"),
        Entry("Akumulator", "", "car"),
        Entry("Dane na żywo", "", "car"),
        Entry("Temperatura oleju", "", "obd"),
        Entry("Podgląd danych z adaptera", "", "obd"),
        Entry("Dane z radia (CAN) – bez adaptera", "", "obd"),
        Entry("Skaner danych z radia", "", "obd"),
        Entry("Dane z MainApp (TopWay)", "", "obd"),
        Entry("Wskazanie biegu", "", "gear"),
        Entry("Podpowiedź zmiany biegu", "Strzałka ↑ / ↓ przy biegu, jak w nowych VW", "gear"),
        Entry("Wyższy bieg od", "Strzałka ↑ od tylu obrotów w górę", "gear"),
        Entry("Niższy bieg od", "Strzałka ↓ od tylu obrotów w dół (tylko gdy po redukcji silnik nie wejdzie za wysoko)", "gear"),
        Entry("Ucz przełożeń od nowa", "Np. po zmianie skrzyni albo rozmiaru kół", "gear"),
        Entry("Wznów muzykę", "Odtwarza ostatnie źródło (Spotify, radio…) po kilku sekundach", "auto"),
        Entry("Jedziesz do pracy? / do domu?", "", "auto"),
        Entry("Podpowiedź celu z Dziennika tras", "Po zapłonie: dokąd zwykle jedziesz z tego miejsca o tej porze (np. rano do pracy,", "auto"),
        Entry("Grafik pracy", "", "auto"),
        Entry("Sprawdzaj automatycznie", "Po każdym uruchomieniu radia", "update"),
        Entry("Wersje testowe (beta)", "", "update"),
        Entry("Pobieraj tylko przez Wi-Fi", "Oszczędza transfer z karty SIM", "update"),
        Entry("Co nowego", "lista zmian nowości wersje historia", "update"),
        Entry("Zapisz kopię ustawień", "Profil, wygląd, serwis, dziennik tras → plik (np. na pendrive)", "backup"),
        Entry("Wczytaj kopię ustawień", "Przywraca wszystko z pliku – obecne ustawienia zostaną zastąpione", "backup"),
        Entry("Dziennik błędów", "Awarie: ", "sys"),
        Entry("Uruchom ponownie", "Pokaż animację startu", "sys"),
        Entry("Polityka prywatności", "dane rodo privacy", "sys"),
        Entry("Wersja", "CAR OS ", "sys"),
        Entry("Eventy", "", "events"),
        Entry("Kolor akcentu eventu", "Na czas eventu cały interfejs w jego kolorze (np. różowy w Walentynki)", "events"),
        Entry("Plik eventów", "Źródło: ", "events"),
        Entry("CAR OS ADAS", "", "adas"),
        Entry("Dodatek włączony", "Wyłączony = ADAS całkowicie stoi (kamera, wykrywanie, nagrywanie, ostrzeżenia). Same", "adas"),
        Entry("Ostrzeżenia na ekranie", "Baner u góry i pulsująca ramka przy krawędziach (dźwięk i głos daje sam ADAS)", "adas"),
        Entry("Ostrzeżenia ADAS", "", "adas"),
        Entry("Odświeżanie danych z auta", "Napięcie, temperatury i zasięg radio dostaje z auta tylko przy otwartym ekranie", "obd"),
        Entry("W tle (niewidocznie)", "", "obd"),
        Entry("Ekran z danymi auta", "", "obd"),
        Entry("Auto na żywo w telefonie", "", "connect"),
    ).filter { !BuildConfig.PLAY || (it.page !in NOT_IN_PLAY_PAGES && it.title !in NOT_IN_PLAY) }
}

/** Lewa strona ustawień: szukanie, profil i grupy. */
@Composable
fun SettingsMenu(page: String, modifier: Modifier = Modifier, query: String = "") {
    val accent = LocalAccent.current
    var q by remember { mutableStateOf(query) }
    val hits = remember(q, Lang.en) { SettingsNav.search(q) }
    val upd by UpdateManager.state.collectAsState()
    val news = upd is UpdateManager.State.Available || upd is UpdateManager.State.Ready
    val list = rememberLazyListState()
    // wejście z innego ekranu prosto na stronę – pokaż jej pozycję na liście
    LaunchedEffect(Unit) {
        var i = 1
        for (g in SettingsNav.GROUPS) {
            if (g.title != null) i++
            for (c in g.cats) { if (c.id == page) { if (i > 7) list.scrollToItem((i - 4).coerceAtLeast(0)); return@LaunchedEffect }; i++ }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val shape = RoundedCornerShape(CarColors.theme.radius(18.dp))
        Row(
            Modifier.fillMaxWidth().height(58.dp).clip(shape).carSurface(shape, CarColors.Card).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = CarColors.Muted, modifier = Modifier.size(26.dp))
            BasicTextField(
                q, { q = it.take(40) }, singleLine = true, modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = CarColors.Text, fontSize = 20.sp, fontFamily = AppFont), cursorBrush = SolidColor(accent),
                decorationBox = { inner -> Box { if (q.isEmpty()) Text("Szukaj ustawienia", fontSize = 20.sp, color = CarColors.Muted); inner() } },
            )
            if (q.isNotEmpty()) Icon(
                Icons.Rounded.Close, "Wyczyść", tint = CarColors.Text2,
                modifier = Modifier.size(40.dp).clip(CircleShape).clickable { q = "" }.padding(8.dp),
            )
        }
        if (q.isNotBlank()) LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (hits.isEmpty()) item { Text("Nic nie znaleziono", fontSize = 18.sp, color = CarColors.Muted, modifier = Modifier.padding(16.dp)) }
            items(hits.size) { n ->
                val e = hits[n]
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape).clickable { SettingsNav.open(e) }.padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(e.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(SettingsNav.title(e.page), fontSize = 15.sp, color = accent, maxLines = 1)
                }
            }
        } else LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { ProfileCard(page == "profile") }
            SettingsNav.GROUPS.forEach { g ->
                if (g.title != null) item { Caption(g.title, Modifier.padding(start = 14.dp, top = 18.dp, bottom = 6.dp), size = 14.sp) }
                items(g.cats.size) { n ->
                    val c = g.cats[n]
                    val on = c.id == page
                    Row(
                        Modifier.fillMaxWidth().height(58.dp).clip(shape)
                            .background(if (on) accent.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable { SettingsNav.focus.value = null; UiState.settingsPage.value = c.id }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(c.color), contentAlignment = Alignment.Center) {
                            Icon(c.icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Text(
                            c.label, fontSize = 18.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (on) accent else CarColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        if (c.id == "update" && news) Box(Modifier.size(12.dp).clip(CircleShape).background(accent))
                    }
                }
            }
            item { Box(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun ProfileCard(on: Boolean) {
    val accent = LocalAccent.current
    val p by Prefs.profile.collectAsState()
    val shape = RoundedCornerShape(CarColors.theme.radius(20.dp))
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape).carSurface(shape, CarColors.Card)
            .background(if (on) accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable { SettingsNav.focus.value = null; UiState.settingsPage.value = "profile" }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
            val l = p.name.trim().take(1).uppercase()
            if (l.isBlank()) Icon(Icons.Rounded.Person, null, tint = CarColors.Bg, modifier = Modifier.size(30.dp))
            else Text(Lang.raw(l)!!, fontSize = 27.sp, fontWeight = FontWeight.Bold, color = CarColors.Bg)
        }
        Column(Modifier.weight(1f)) {
            Text(if (p.name.isBlank()) "Twój profil" else Lang.raw(p.name)!!, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.carName, fontSize = 15.sp, color = CarColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
