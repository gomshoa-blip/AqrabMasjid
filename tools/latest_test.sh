#!/bin/bash
# Run by the "Crash test (emulator)" action (only = latest): a new alert removes the older ones,
# but a counter that is still running stays.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5
adb shell settings put global hide_error_dialogs 1; adb shell settings put global auto_time 0
adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">ar</string></map>' > aqrab.xml
printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb shell cmd alarm set-timezone Asia/Riyadh; adb shell date 122609002026.00   # Saturday 9:00, no prayer near
adb shell am start -n $P/.MainActivity; sleep 25; adb shell input keyevent HOME
ids() { adb shell dumpsys notification --noredact | grep -E "NotificationRecord.*$P" | grep -oE "id=3[0-9]+ " | tr -d ' ' | sort -u | tr '\n' ' '; }
want() { G=$(ids); [ "$G" = "$2" ] && echo "OK $1: $G" || { echo "FAIL $1: got '$G' want '$2'"; BAD=1; }; }
gentle() { adb shell am broadcast -n $P/.GentleReceiver --es k "$1"; sleep 5; }
prayer() { N=$(adb shell date +%s | tr -d '\r'); adb shell am broadcast -n $P/.AlarmReceiver --esa evs "$1\|ASR\|$((N+$2))000\|$((N+$3))000"; sleep 5; }
gentle sabah;                want "morning adhkar" "id=347 "
sleep 62; prayer adhan 0 1200; want "adhan removes adhkar" "id=301 "
sleep 62; gentle duha;       want "running iqama counter stays" "id=301 id=341 "
sleep 62; prayer iqama -1200 0; want "iqama removes all" "id=301 "
sleep 62; prayer out -2100 -900; want "after prayer removes iqama" "id=323 "
adb shell cmd statusbar expand-notifications; sleep 3; adb exec-out screencap -p > shots/latest.png
adb logcat -d -b crash | tee crash.txt | head -60; grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
