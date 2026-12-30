#!/bin/bash
# Próba emulatora: oba ekrany, przywitanie, parowanie, jazda. Zrzuty i dziennik do /tmp/shots.
API=$1; S=/tmp/shots; mkdir -p $S
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm4all.rules
sudo udevadm control --reload-rules; sudo udevadm trigger --name-match=kvm
export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH ANDROID_AVD_HOME=$HOME/.android/avd
mkdir -p $ANDROID_AVD_HOME
I="system-images;android-$API;google_apis;x86_64"
(yes || true) | sdkmanager --install emulator platform-tools "$I" > /tmp/sdk.log 2>&1 || tail -20 /tmp/sdk.log
echo no | avdmanager create avd -n car -k "$I" --force
C=$ANDROID_AVD_HOME/car.avd/config.ini
sed -i '/^hw.lcd\|^hw.ramSize\|^hw.initialOrientation\|^hw.keyboard=/d' $C
printf 'hw.lcd.width=1920\nhw.lcd.height=1080\nhw.lcd.density=160\nhw.ramSize=6144\nhw.initialOrientation=landscape\nhw.keyboard=yes\n' >> $C
nohup emulator -avd car -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 6144 -cores 4 > /tmp/emu.log 2>&1 &
timeout 300 adb wait-for-device
for i in $(seq 1 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 4; done
adb root; sleep 5; adb wait-for-device; sleep 10
adb shell settings put system screen_off_timeout 1800000; adb shell setprop persist.sys.timezone Europe/Warsaw
adb shell settings put global policy_control 'immersive.full=*'
for f in caros connect emulator; do adb install -r -g out/apps/$f.apk; done
adb logcat -G 16M; adb logcat -c
cap() { adb exec-out screencap -p > $S/$1.png; { echo "== $1"; for p in pl.mati.carlauncher.emu pl.mati.carosconnect.emu pl.mati.caros.emulator; do echo "$p: $(adb shell pidof $p)"; done; } >> $S/proba.txt; }
adb shell am start -W -n pl.mati.caros.emulator/.MainActivity --ez pc true --ez auto true
t() { adb shell input tap $1 $2; sleep ${3:-3}; }
sleep 28; cap 01-start
# prawdziwy dotyk: „Zaczynamy” na radiu i telefonie
t 540 800; t 1313 1000 4; cap 02-dotyk
sleep 38; cap 03-po-parowaniu
sleep 30; cap 04-jazda
t 100 30; cap 05-radio-duze
t 173 30 5; cap 06-telefon-duzy
t 36 30 4
# telefon: zakładki (dolny pasek), radio: dolny/boczny pasek
t 1240 1035 5; cap 07-telefon-zakladka
t 1465 1035 5; cap 08-telefon-ustawienia
t 45 600 6; cap 09-radio-menu
t 45 480 6; cap 10-radio-menu2
adb shell input swipe 1730 900 1730 300 400; sleep 2; cap 11-sterowanie
adb shell input swipe 1730 900 1730 200 400; sleep 2; cap 12-sterowanie2
adb shell input keyevent KEYCODE_HOME; sleep 5; cap 13-pulpit
adb shell am start -n pl.mati.caros.emulator/.MainActivity; sleep 6; cap 14-powrot
adb shell dumpsys activity activities | grep -E "Display #|\* Hist|mResumed" > $S/ekrany.txt
adb logcat -d > /tmp/log.txt
grep -A45 "FATAL EXCEPTION" /tmp/log.txt | head -250 > $S/crash.txt
grep -E " EMU |EMU  |Fatal signal|SecurityException|has died" /tmp/log.txt | grep -vE "gms|AiAi|WifiService" | tail -120 > $S/bad.txt
for p in pl.mati.carlauncher.emu pl.mati.carosconnect.emu; do adb shell cat /data/data/$p/files/emu_crash.txt 2>/dev/null; done >> $S/crash.txt
PIDS=$(for p in pl.mati.carlauncher.emu pl.mati.carosconnect.emu; do adb shell pidof $p; done | tr -d "\r" | tr "\n" "|" | sed "s/|$//")
grep -E " ($PIDS) " /tmp/log.txt | grep -E " [WEF] |EMU" | cut -c1-260 | head -400 > $S/aplikacje.txt
grep -E "ActivityTaskManager|WindowManager" /tmp/log.txt | grep -E "emu|emulator" | cut -c1-260 | head -120 > $S/system.txt
cat $S/proba.txt; head -60 $S/crash.txt
