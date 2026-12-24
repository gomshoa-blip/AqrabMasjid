#!/bin/bash
# Run by the "Crash test (emulator)" action (only = ask): the mushaf download is asked inside the Quran page, not on the main screen.
P=com.aqrabmasjid.app; BAD=0; Q="القرآن بدون إنترنت"
adb() { timeout 60 "$(which adb)" "$@"; }
adb root; sleep 5; adb wait-for-device; adb shell am force-stop $P; adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">ar</string></map>' > aqrab.xml
printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/></map>' > ui.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
dump() { rm -f w.xml; adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb pull /sdcard/w.xml w.xml >/dev/null 2>&1; }
adb shell am start -n $P/.MainActivity; sleep 25; dump
if [ ! -s w.xml ]; then echo "FAIL main screen could not be read"; BAD=1; elif grep -q "$Q" w.xml; then echo "FAIL asked on the main screen"; BAD=1; else echo "OK not asked on the main screen"; fi
adb shell am start -n $P/.QuranActivity
for i in 1 2 3 4 5 6; do sleep 12; dump; grep -q "$Q" w.xml 2>/dev/null && break; done
if grep -q "$Q" w.xml; then echo "OK asked in the Quran page"; else echo "FAIL not asked in the Quran page"; BAD=1; fi
adb logcat -d -b crash | head -40
echo "RESULT bad=$BAD"; exit $BAD
