#!/bin/bash
# Próba zoptymalizowanej (R8) wersji z Google Play na emulatorze 1920×1080: ekrany po kolei, losowe klikanie, dziennik błędów.
APP=com.caros.launcher
I=$APP.test/androidx.test.runner.AndroidJUnitRunner
S=/tmp/shots
seed() { adb shell am instrument -w -e class pl.mati.carlauncher.StoreShots#seed -e engine $1 -e lang $2 ${3:+-e seen $3} $I | grep -E "OK|FAIL|crash"; adb shell am force-stop $APP; }
rel() { adb install -g -r "$(find app/build/outputs/apk/release -name '*.apk')"; }
dbg() { adb install -g -r "$(find app/build/outputs/apk/debug -name '*.apk')"; }
start() { adb shell am start -W -n $APP/pl.mati.carlauncher.MainActivity | grep -E "Status|TotalTime"; }
cap() { adb exec-out screencap -p > $S/$1.png; adb shell pidof $APP > /dev/null || echo "NIE DZIAŁA po: $1" | tee -a $S/smoke.txt; }
tap() { adb shell input tap $1 $2; sleep ${3:-4}; }

# 1) pierwsze uruchomienie (przywitanie) – czyste dane
adb shell pm clear $APP; rel; start; sleep 14; cap r-01-przywitanie
seen() { adb shell "grep -rh cl_seen /data/data/$APP/shared_prefs" | tr -s ' ' | tr '\n' ' '; echo; }
echo "pierwsza instalacja, zapamiętana wersja: $(seen)" | tee -a $S/smoke.txt

# 1b) aktualizacja z 2.0: „Co nowego”, pełna lista, a po zamknięciu już się nie pokazuje
for l in pl en; do
  dbg; seed osm $l 2.0; rel; start; sleep 14; cap r-50-$l-nowosci
  tap 960 988 4; cap r-51-$l-lista
  adb shell input swipe 960 850 960 250 300; sleep 3; cap r-52-$l-lista
done
for k in 1 2 3 4 5 6 7 8 9 10 11 12; do adb shell input swipe 960 850 960 150 120; done; sleep 4; cap r-53-koniec-listy
tap 1700 95 4; cap r-54-po-zamknieciu; echo "po zamknięciu: $(seen)" | tee -a $S/smoke.txt
adb shell am force-stop $APP; start; sleep 12; cap r-55-drugi-start

# 2) wszystkie ekrany z menu
dbg; seed osm pl; rel; start; sleep 14; cap r-02-start
tap 76 236 8; cap r-03-nawigacja
tap 76 393; cap r-04-muzyka
tap 76 553; cap r-05-telefon
tap 76 706; cap r-06-pojazd
tap 76 1003; cap r-07-aplikacje
k=8
for x in 270 500 730 960 1190 1420 1700; do tap 76 1003 2; tap $x 258 7; cap r-$(printf %02d $k)-kafel-$x; k=$((k+1)); done
adb shell input swipe 960 5 960 700 300; sleep 4; cap r-20-panel; adb shell input keyevent BACK
echo "ekrany gotowe, pid: $(adb shell pidof $APP)" | tee -a $S/smoke.txt

# 3) losowe klikanie
tap 76 76 2
adb shell monkey -p $APP --pct-touch 72 --pct-motion 22 --pct-nav 0 --pct-majornav 0 --pct-syskeys 0 --pct-appswitch 6 --throttle 110 -s 11 --ignore-crashes --ignore-timeouts --ignore-security-exceptions -v 3500 > /tmp/monkey.txt 2>&1
grep -E "CRASH|NOT RESPONDING|Events injected|short Msg|long Msg" /tmp/monkey.txt | sort | uniq -c | tee -a $S/smoke.txt
cap r-30-po-klikaniu

# 4) mapa 3D: sam ekran główny
dbg; seed vector en; rel; start; sleep 45; cap r-40-mapa3d

# 5) ile kodu ma skrócone nazwy
A=$(find app/build/outputs/apk/release -name '*.apk'); D=$(ls -d $ANDROID_HOME/build-tools/* | tail -1)
mkdir -p /tmp/dex && unzip -qo "$A" '*.dex' -d /tmp/dex; ls -la /tmp/dex | tee -a $S/smoke.txt
for f in /tmp/dex/*.dex; do $D/dexdump "$f" | grep "Class descriptor"; done | sed "s/.*'L//; s/;'//" > /tmp/classes.txt
awk -F/ '{if (length($NF)<=3) o++; t++} END {printf "klasy: %d, skrócone nazwy: %d (%.0f%%)\n", t, o, 100*o/t}' /tmp/classes.txt | tee -a $S/smoke.txt
awk -F/ 'length($NF)>3 {print $1"/"$2"/"$3}' /tmp/classes.txt | sort | uniq -c | sort -rn | head -15 | tee -a $S/smoke.txt
ls -la "$A" | tee -a $S/smoke.txt
