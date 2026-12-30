# CAR OS (radio) w Google Play

Pakiet: `com.caros.launcher`. Wersja z GitHuba (`pl.mati.carlauncher`) to osobna aplikacja i zostaje bez zmian.

## Czego nie ma w wersji z Play

- sklepu z aplikacjami i instalowania APK
- dodatku CAR OS ADAS
- własnego aktualizatora (robi to Google Play)
- historii połączeń (kontakty i dzwonienie zostają)
- przycisków z kierownicy nad innymi aplikacjami (na ekranach CAR OS działają)

## Teksty do sklepu

**Nazwa:** CAR OS

**Krótki opis (PL):** Ekran główny do radia samochodowego z Androidem: mapa, muzyka, dane auta.

**Pełny opis (PL):**

CAR OS zmienia ekran radia samochodowego z Androidem w nowoczesny system do auta. Jest przeznaczony na poziome ekrany radia, nie na telefon.

Co potrafi:
- pokazuje mapę 3D, muzykę, telefon i dane auta na jednym ekranie
- prowadzi z głosem, pasami ruchu i mapami offline
- ma wirtualny licznik na pełnym ekranie, a elementy układasz palcem
- pokazuje ograniczenia prędkości i fotoradary z OpenStreetMap
- z adapterem OBD2 pokazuje temperatury, obroty i wrzucony bieg
- prowadzi dziennik tras, tankowania i serwis
- pokazuje pogodę i ceny paliw na trasie
- ma motywy, własne kolory i komendy głosowe po polsku

Z aplikacją CAR OS Connect wyślesz trasę z telefonu i sprawdzisz, gdzie stoi auto.

Bez kont i bez reklam. Język polski albo angielski.

Dane o ograniczeniach i fotoradarach mogą być niepełne. Zawsze patrz na znaki i ustawiaj aplikację na postoju. Dostępność danych auta zależy od radia i adaptera.

**Short description (EN):** Home screen for Android car head units: map, music, phone and car data.

**Full description (EN):**

CAR OS turns the screen of an Android car head unit into a modern in-car system. It is made for landscape head unit screens, not for phones.

What it does:
- shows a 3D map, music, phone and car data on one screen
- navigates with voice, lanes and offline maps
- has a full screen virtual cluster you arrange with your finger
- shows speed limits and speed cameras from OpenStreetMap
- shows temperatures, revs and the current gear with an OBD2 adapter
- keeps a trip log, refuelling and service
- shows weather and fuel prices along the route
- has themes, your own colours and voice commands in Polish

With the CAR OS Connect app you can send a route from your phone and see where the car is parked.

No accounts and no ads. Polish or English.

Speed limit and camera data may be incomplete. Always follow road signs and set up the app while parked. Available car data depends on the head unit and adapter.

## Formularze w Play Console

- **Kategoria:** Samochody. **Aplikacja**, darmowa. **Reklamy:** nie. **Grupa wiekowa:** 18+.
- **Polityka prywatności:** https://matixpompayt.github.io/Car-lanchuer/privacy/caros/
- **Dostęp do aplikacji:** logowania nie ma. Ekran poziomy. Bez radia i adaptera OBD2 działają mapa, nawigacja, ustawienia i wygląd, a dane auta są puste.
- **Bezpieczeństwo danych:** dokładna lokalizacja do działania aplikacji, wysyłana do usług map, tras i pogody. Tytuł i wykonawca utworu do wyszukania okładki. Kontakty zostają w radiu. Kont nie ma.
- **Lokalizacja w tle:** aplikacja o nią nie prosi.
- **Powiadomienia (dostęp):** sterowanie muzyką i lista powiadomień na ekranie, dane zostają w radiu.

## Wysyłanie nowych wersji

Sekrety repo takie same jak w Caros-connect: `UPLOAD_KEYSTORE`, `UPLOAD_PASSWORD`, `PLAY_SERVICE_ACCOUNT`.
Potem Actions → „Google Play” → Run workflow → `internal`, `alpha` albo `production`.
Opis nowości: pierwszy wpis w `app/src/play/assets/changelog.txt` (polski ¦ angielski, najwyżej 500 znaków); `python3 play/notes.py` wypisuje go w formacie Play Console. Numer wersji: `playVersion` w `gradle.properties`.
