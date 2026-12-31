#!/bin/bash
# Run by the "Crash test (emulator)" action: opens the app pages with no internet and checks the text on the screen.
P=com.aqrabmasjid.app; BAD=0
mkdir -p shots
adb root; sleep 5
off() { adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 6; adb shell ping -c1 -W2 8.8.8.8 >/dev/null 2>&1 && echo "WARNING: still online"; }
on() { adb shell cmd connectivity airplane-mode disable; adb shell svc wifi enable; adb shell svc data enable; sleep 25; }
# look NAME WORDS SECONDS : the screen must show one of the words (a|b)
look() {
  sleep "$3"; T=""
  for i in 1 2 3 4; do   # the emulator is slow, and the dump is sometimes empty
    adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb pull /sdcard/w.xml w.xml >/dev/null 2>&1
    T=$(grep -oE '(text|content-desc)="[^"]+"' w.xml 2>/dev/null | cut -d'"' -f2 | tr '\n' '|' | cut -c1-400); rm -f w.xml
    echo "$T" | grep -qE "$2" && break; sleep 5
  done
  adb exec-out screencap -p > "shots/$1.png"
  if echo "$T" | grep -qE "$2"; then echo "PASS $1 :: $T"; else echo "FAIL $1 :: $T"; BAD=1; fi
}
# web NAME WORDS SECONDS : same, but reads the web page itself
web() {
  sleep "$3"
  for i in 1 2 3 4; do T=$(python3 tools/page_text.py 2>&1 | tr '\n' ' ' | cut -c1-700); echo "$T" | grep -qE "$2" && break; sleep 5; done
  adb exec-out screencap -p > "shots/$1.png"
  if echo "$T" | grep -qE "$2"; then echo "PASS $1 :: $T"; else echo "FAIL $1 :: $T"; BAD=1; fi
}
pip install -q websocket-client 2>/dev/null || pip install -q --break-system-packages websocket-client
open() { adb shell am start -n "$P/.$1" >/dev/null; }
adb shell "mkdir -p /data/data/$P/shared_prefs"
off; adb shell am force-stop $P
open BaqiyatActivity; web off_baqiyat "سبحان الله" 15
open RewardsActivity; web off_rewards "فضائل|Virtues" 12
open SuqyaActivity; web off_suqya "سقيا|Suqya" 12
open PostersActivity; web off_posters "منشورات|Posters" 12
open MosquesMapActivity; web off_map_message "لا يوجد اتصال|No internet" 10
open QiblaActivity; look off_qibla "القبلة|Qibla|موقع|ocation" 8
open QuranActivity; web off_quran_never_opened "سورة" 12
open MainActivity; look off_main "." 10
# Online once: the fonts of this page are kept, then the same page opens without internet
on; adb shell am force-stop $P; open QuranActivity; web on_quran "QCF4_Hafs_01" 25
adb shell ls -l /data/data/$P/no_backup/quran_fonts
off; adb shell am force-stop $P; open QuranActivity; web off_quran_after "QCF4_Hafs_01" 20
adb logcat -d -b crash | head -60
echo "RESULT bad=$BAD"; exit $BAD
