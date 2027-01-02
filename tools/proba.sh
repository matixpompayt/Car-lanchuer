#!/bin/bash
# Próba emulatora: oba ekrany, przywitanie, parowanie, jazda. Zrzuty i dziennik do /tmp/shots.
adb() { local t=60; [ "$1" = install ] && t=240; [ "$1" = wait-for-device ] && t=300; timeout $t "$ADBX" "$@"; }
API=$1; CH=${2:-stable}; [ $CH = beta ] && X=emubeta || X=emu; CAR=pl.mati.carlauncher.$X; TEL=pl.mati.carosconnect.$X; EMU=pl.mati.caros.emulator; S=/tmp/shots; mkdir -p $S
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm4all.rules
sudo udevadm control --reload-rules; sudo udevadm trigger --name-match=kvm
export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH ANDROID_AVD_HOME=$HOME/.android/avd
ADBX=$ANDROID_HOME/platform-tools/adb
mkdir -p $ANDROID_AVD_HOME
I="system-images;android-$API;google_apis;x86_64"
(yes || true) | sdkmanager --install emulator platform-tools "$I" > /tmp/sdk.log 2>&1 || tail -20 /tmp/sdk.log
echo no | avdmanager create avd -n car -k "$I" --force
C=$ANDROID_AVD_HOME/car.avd/config.ini
sed -i '/^hw.lcd\|^hw.ramSize\|^hw.initialOrientation\|^hw.keyboard=/d' $C
printf 'hw.lcd.width=1920\nhw.lcd.height=1080\nhw.lcd.density=160\nhw.ramSize=6144\nhw.initialOrientation=landscape\nhw.keyboard=yes\n' >> $C
nohup emulator -avd car -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 6144 -cores 4 > /tmp/emu.log 2>&1 &
adb wait-for-device
for i in $(seq 1 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 4; done
adb root; sleep 5; adb wait-for-device; sleep 10
adb shell settings put system screen_off_timeout 1800000; adb shell setprop persist.sys.timezone Europe/Warsaw
adb shell settings put global policy_control 'immersive.full=*'; adb shell settings put secure immersive_mode_confirmations confirmed
inst() { for n in 1 2 3; do adb install -r -g $1 | tee /tmp/i | grep Success && return; cat /tmp/i; sleep 8; done; }
# dotknięcie przycisku po napisie
tapt() { adb shell uiautomator dump /sdcard/u.xml > /dev/null; local b=$(adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -E "(text|content-desc)=\"($1)" | head -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' '); [ -n "$b" ] || { echo "brak: $1" >> $S/pierwsze.txt; return 1; }; set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); }
pic() { adb exec-out screencap -p > $S/$1.png; }
# pierwsze uruchomienie na telefonie: bez internetu, potem pobranie i instalacja obu aplikacji palcem
inst emulator/app-release.apk; adb shell appops set $EMU REQUEST_INSTALL_PACKAGES allow
adb shell wm size 1080x2400; adb shell wm density 420; adb shell svc wifi disable; adb shell svc data disable; sleep 6
adb shell am start -n $EMU/.MainActivity --es kanal $CH > /dev/null; sleep 14; pic 00a-bez-internetu
tapt "Zainstaluj .*MB"; sleep 6; pic 00b-ponawia
adb shell svc wifi enable; adb shell svc data enable; sleep 40; pic 00c-okienko
tapt "Cancel|CANCEL|Anuluj"; sleep 6; pic 00d-anulowane
tapt "Zainstaluj .*pobrane"; sleep 8; tapt "Install|INSTALL|Update"; sleep 25; pic 00e-po-pierwszej
adb shell input keyevent KEYCODE_BACK; sleep 3; adb shell am start -n $EMU/.MainActivity > /dev/null; sleep 5; pic 00f
tapt "Zainstaluj .*MB"; sleep 25; tapt "Install|INSTALL|Update"; sleep 30; pic 00g-po-drugiej
for p in $CAR $TEL; do echo "$p $(adb shell dumpsys package $p | grep -m1 versionName)"; done | tee -a $S/pierwsze.txt
adb uninstall $CAR; adb uninstall $TEL; adb shell pm clear $EMU; adb shell wm size reset; adb shell wm density reset; sleep 5
for f in zestaw/car-$CH-*-x86_64.apk zestaw/phone-$CH-*-x86_64.apk emulator/app-release.apk; do inst $f; done
adb logcat -G 16M; adb logcat -c
cap() { adb exec-out screencap -p > $S/$1.png; { echo "== $1"; for p in $CAR $TEL $EMU; do echo "$p: $(adb shell pidof $p)"; done; } >> $S/proba.txt; }
am() { adb shell am start -n $EMU/.MainActivity "$@" > /dev/null; sleep 4; }
# dotyk we współrzędnych urządzenia: położenie ekranu na oknie podaje emulator
rect() { adb logcat -d -s EMU-RECT:I | grep "EMU-RECT.*$1 " | tail -1 | sed "s/.*$1 //" | tr -d '\r'; }
r() { set -- $1 $2 ${3:-3} $(rect Radio); adb shell input tap $(($4 + $1 * $6 / 1280)) $(($5 + $2 * $7 / 720)); sleep $3; }
t() { set -- $1 $2 ${3:-3} $(rect Telefon); adb shell input tap $(($4 + $1 * $6 / 1080)) $(($5 + $2 * $7 / 2340)); sleep $3; }
am --ez pc true --ez auto true --es kanal $CH
sleep 26; cap 01-start
r 645 654; t 555 2180 4; cap 02-dotyk
sleep 40; cap 03-po-parowaniu
sleep 30; cap 04-jazda
# licznik: dopiero po włączeniu, najpierw obraz radia, potem widok licznika
am --es ekrany RADIO,PHONE,CLUSTER; cap 05-licznik
am --ez licznik true; sleep 8; cap 06-licznik-widok
am --es ekrany CLUSTER; sleep 2; cap 07-sam-licznik
am --es ekrany RADIO,PHONE --ez licznik false
for x in LINKS CAR FAULTS APPS; do am --es panel $x; cap 08-panel-$x; done
# telefon: przywitanie do końca, potem zakładki
for i in 1 2 3 4 5 6 7; do t 538 2220 3; done; t 410 2249 5; t 662 2249 5; t 914 2249 5; cap 09-telefon-ustawienia
# pole tekstowe na radiu i klawiatura
adb shell settings put secure show_ime_with_hard_keyboard 1
r 47 129 14; r 998 88 12; cap 10-pole; adb shell input text Krakow; sleep 12; cap 11-tekst
adb shell input keyevent KEYCODE_ESCAPE; sleep 2; adb shell settings put secure show_ime_with_hard_keyboard 0; sleep 2
# mapa znika i wraca
r 47 53 5; for i in $(seq 1 10); do for y in 669 53 358 129; do r 47 $y 2; done; done; r 47 53 6; cap 12-po-40-przelaczeniach
# układ telefonu trzymanego pionowo i poziomo
adb shell wm size 1080x2400; adb shell wm density 420; sleep 8; am --es panel BRAK; cap 13-pion
for x in ROUTE APPS; do am --es panel $x; cap 14-pion-$x; done
am --es panel BRAK --es ekrany RADIO,PHONE,CLUSTER; cap 15-pion-licznik
adb shell settings put secure show_ime_with_hard_keyboard 1; am --es ekrany RADIO,PHONE; r 47 129 14; r 998 88 12; for k in "703 1945" "1005 1770" "880 1720" "600 1720"; do adb shell input tap $k; sleep 1; done; sleep 8; cap 16-pion-klawiatura; adb shell settings put secure show_ime_with_hard_keyboard 0
adb shell input keyevent KEYCODE_ESCAPE; sleep 2
adb shell wm size 2400x1080; sleep 8; am --es panel CAR; cap 17-poziom
adb shell wm size reset; adb shell wm density reset; sleep 8
adb shell input keyevent KEYCODE_HOME; sleep 5; am; sleep 3; cap 18-powrot
adb logcat -d > /tmp/log.txt
# całkowite wyłączenie: najpierw same aplikacje, potem wszystko; nic nie może zostać ani wrócić w tle
OFF=$S/wylaczanie.txt; : > $OFF; rm -f /tmp/off-bad
stan() { # stan OPIS CAR TEL EMU (1 = ma działać, 0 = ma być zamknięte)
  echo "== $1" >> $OFF
  for x in "$CAR $2" "$TEL $3" "$EMU $4"; do set -- $x; local p=$(adb shell pidof $1 | tr -d '\r'); echo "$1: [$p] oczekiwane $2" >> $OFF
    { [ "$2" = 1 ] && [ -n "$p" ]; } || { [ "$2" = 0 ] && [ -z "$p" ]; } || { echo "  ŹLE" >> $OFF; touch /tmp/off-bad; }; done
}
tlo() { { echo "-- w tle"; adb shell dumpsys activity services $TEL | grep -c ServiceRecord; adb shell dumpsys activity services $CAR | grep -c ServiceRecord; adb shell dumpsys notification --noredact | grep -E "NotificationRecord.*(carlauncher|carosconnect).emu"; adb shell dumpsys jobscheduler | grep -E "^ *JOB .*(carlauncher|carosconnect).emu"; } >> $OFF 2>&1; }
wcisnij() { for n in 1 2 3 4; do tapt "$1" && return; sleep 2; done; echo "  ŹLE: nie ma przycisku $1" >> $OFF; touch /tmp/off-bad; }
am --es panel BRAK --es ekrany RADIO,PHONE; stan "przed" 1 1 1; tlo
wcisnij "Wyłącz emulator"; sleep 3; pic 30-okienko; wcisnij "Tylko CAR OS"; sleep 7; stan "tylko aplikacje" 0 0 1; tlo; pic 31-same-aplikacje
adb shell am broadcast -n $TEL/pl.mati.carosconnect.WorkReceiver > /dev/null; sleep 3; stan "alarm przy wyłączonym" 0 0 1
adb shell am broadcast -n $TEL/pl.mati.carosconnect.CarWidget -a android.appwidget.action.APPWIDGET_UPDATE > /dev/null; sleep 4; stan "obudzony widżetem" 0 1 1; sleep 14; stan "widżet: po 18 s" 0 0 1
r 640 360 1; t 540 1170 25; stan "włączone z powrotem dotknięciem" 1 1 1; pic 32-wlaczone
P1=$(adb shell pidof $CAR); wcisnij "Uruchom od nowa"; sleep 20; stan "radio uruchomione od nowa" 1 1 1; [ "$P1" != "$(adb shell pidof $CAR)" ] || { echo "  ŹLE: ten sam proces" >> $OFF; touch /tmp/off-bad; }
adb shell am force-stop $EMU; sleep 7; stan "emulator zdjęty z ostatnich" 0 0 0
am; sleep 25; stan "otwarty od nowa" 1 1 1; pic 33-otwarty
wcisnij "Wyłącz emulator"; sleep 3; wcisnij "Wyłącz wszystko"; sleep 1; pic 34-wylaczam; sleep 7; stan "wszystko" 0 0 0; tlo; pic 35-po; sleep 50; stan "wszystko: po minucie" 0 0 0
am; sleep 25; stan "po wszystkim otwarty" 1 1 1; pic 36-znowu
adb logcat -d > /tmp/off.txt; grep -E " EMU |FATAL EXCEPTION|Fatal signal" /tmp/off.txt | tail -40 >> $OFF; grep -A30 "FATAL EXCEPTION" /tmp/off.txt | head -80 >> $OFF
# instalowanie jednej aplikacji z emulatora (gdy lista wersji jest już na GitHubie)
adb shell appops set $EMU REQUEST_INSTALL_PACKAGES allow
adb uninstall $TEL; am --es panel APPS --es instaluj phone; sleep 25; adb exec-out screencap -p > $S/19-instalacja.png
adb shell uiautomator dump /sdcard/u.xml > /dev/null; B=$(adb shell cat /sdcard/u.xml | grep -oE 'text="(Install|INSTALL|Update|UPDATE)"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | tail -1 | grep -oE '[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+' | tr '][,' '   ')
[ -n "$B" ] && { set -- $B; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 20; }
adb exec-out screencap -p > $S/20-po-instalacji.png; adb shell dumpsys package $TEL | grep -E "versionName|versionCode|installerPackageName" | head -3 > $S/instalacja.txt
for p in $CAR $TEL; do adb shell dumpsys activity exit-info $p | head -30; done > $S/koniec.txt
adb shell dumpsys activity activities | grep -E "Display #|\* Hist|mResumed" > $S/ekrany.txt
grep -E " F DEBUG " /tmp/log.txt | cut -c1-230 | head -150 > $S/natywne.txt
grep -A45 "FATAL EXCEPTION" /tmp/log.txt | head -250 > $S/crash.txt
grep -E " EMU |EMU  |EMU-KEY|Killing .*mati|died.*mati|mati.*died|Fatal signal|SecurityException|has died" /tmp/log.txt | grep -vE "gms|AiAi|WifiService" | tail -200 > $S/bad.txt
PIDS=$(for p in $CAR $TEL; do adb shell pidof $p; done | tr -d "\r" | tr "\n" "|" | sed "s/|$//")
grep -E " ($PIDS) " /tmp/log.txt | grep -E " [WEF] |EMU" | cut -c1-260 | head -400 > $S/aplikacje.txt
tail -40 /tmp/emu.log | cut -c1-250 > $S/emulator.txt
cat $S/proba.txt $S/instalacja.txt; head -60 $S/crash.txt
# wynik: wszystko ma przeżyć całą próbę bez ponownego startu
cat $OFF; bad=0
[ -e /tmp/off-bad ] && { echo "::error::Wyłączanie: coś zostało włączone albo nie wróciło (Android $API, $CH)"; bad=1; }
for p in $CAR $TEL $EMU; do
  n=$(grep "^$p:" $S/proba.txt | sort -u | wc -l)
  [ "$n" = 1 ] && ! grep -q "^$p: *$" $S/proba.txt || { echo "::error::$p: aplikacja się zamknęła podczas próby (Android $API, $CH)"; bad=1; }
done
exit $bad
