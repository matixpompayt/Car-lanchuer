# CAR OS Emulator

Sprawdzanie CAR OS (radio) i CAR OS Connect (telefon) bez auta: oba ekrany naraz, jazda po trasie, OBD, parowanie, brak internetu i GPS.

- `app/` – aplikacja emulatora (telefon z Androidem 10+ i Android w programie na Windows)
- `bridge/` – mostek dokładany przy budowaniu do kodu CAR OS i Connect z najnowszego wydania (`tools/patch.py`); same repozytoria aplikacji się nie zmieniają
- `pc/` – program na Windows: pobiera silnik Androida od Google i uruchamia emulator

Po każdym nowym wydaniu CAR OS albo Connect (`emulator-nowe.yml` na `main` sprawdza co 30 minut) całość buduje się, przechodzi próbę na emulatorze i wychodzi jako `emulator-N`. Push na `emulator-app` buduje próbnie, z `[wydaj]` w opisie także wydaje. Tag celowo nie zawiera „beta” – aktualizator CAR OS go pomija.
