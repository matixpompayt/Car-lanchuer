# CAR OS Emulator

Sprawdzanie CAR OS (radio) i CAR OS Connect (telefon) bez auta: oba ekrany naraz, jazda po trasie, OBD, parowanie, brak internetu i GPS.

- `app/` – aplikacja emulatora (telefon z Androidem 10+ i Android w programie na Windows)
- `bridge/` – mostek dokładany przy budowaniu do kodu CAR OS i Connect z gałęzi `beta` (`tools/patch.py`); same repozytoria aplikacji się nie zmieniają
- `pc/` – program na Windows: pobiera silnik Androida od Google i uruchamia emulator

Każdy push na gałąź `emulator-app` buduje całość z najnowszych bet, robi próbę na emulatorze i wydaje `emulator-N`. Tag celowo nie zawiera „beta” – aktualizator CAR OS go pomija.
