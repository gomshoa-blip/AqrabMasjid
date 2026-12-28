#!/bin/bash
P=com.aqrabmasjid.app
adb root; sleep 5; adb wait-for-device; adb install -r -g apk/*.apk
adb shell settings put global hide_error_dialogs 1; adb emu geo fix 46.6753 24.7136
adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="country">SA</string><string name="lang">%s</string></map>' $T_LANG > aqrab.xml
printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb logcat -G 8M; adb logcat -c
for s in 11 5 6 7 8 9 10 12 13 14 15 16; do
  adb shell am start -n $P/.MainActivity >/dev/null; sleep 5
  timeout 140 adb shell monkey -p $P -s $s --throttle 60 --pct-syskeys 0 --pct-appswitch 4 --pct-touch 55 --ignore-crashes --ignore-timeouts --ignore-security-exceptions 1500 2>&1 | grep -E "// CRASH|NOT RESP|Short Msg|Events inj"
  echo "SEED $s"; timeout 20 adb logcat -d -b crash | grep -A30 "FATAL" | grep -E "Exception|Error|Process:|aqrabmasjid|Caused" | cut -c1-260 | head -30; timeout 20 adb logcat -b crash -c
  timeout 20 adb logcat -d | grep -E "ANR in $P" -A6 | cut -c1-200 | head -14; timeout 20 adb logcat -c; timeout 20 adb shell am force-stop $P
done
echo "MONKEY DONE"
