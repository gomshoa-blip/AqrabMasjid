#!/bin/bash
# Run by the "Crash test (emulator)" action: opens the app pages with no internet and takes pictures.
P=com.aqrabmasjid.app
mkdir -p shots
adb root; sleep 5
shot() { adb exec-out screencap -p > "shots/$1.png"; }
shot 0_online_main
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable
sleep 5
adb shell am force-stop $P
for a in QuranActivity BaqiyatActivity QiblaActivity RewardsActivity SuqyaActivity MosquesMapActivity; do
  adb shell am start -n $P/.$a; sleep 12; shot "offline_$a"
done
adb shell am start -n $P/.MainActivity; sleep 8; shot offline_MainActivity
# Back online: the mushaf font is kept, so the same page must open without internet after that
adb shell cmd connectivity airplane-mode disable; adb shell svc wifi enable; adb shell svc data enable; sleep 20
adb shell am force-stop $P
adb shell am start -n $P/.QuranActivity; sleep 25; shot online_Quran
adb shell ls -la /data/data/$P/no_backup/quran_fonts | tee shots/fonts.txt
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 5
adb shell am force-stop $P
adb shell am start -n $P/.QuranActivity; sleep 15; shot offline_Quran_after_first_use
adb logcat -d -b crash > shots/crash.txt
