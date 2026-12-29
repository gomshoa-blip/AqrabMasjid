#!/bin/bash
# Run by the "Crash test (emulator)" action (only = silent): phone silent at iqama, sound back 10 minutes later.
# Riyadh, Saturday 26 Dec 2026. Asr iqama is set to 20 min after adhan.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5; adb wait-for-device
adb shell settings put global hide_error_dialogs 1; adb shell settings put global auto_time 0
adb shell cmd alarm set-timezone Asia/Riyadh
mode() { adb shell settings get global mode_ringer | tr -d '\r'; }   # 0 silent, 1 vibrate, 2 sound
ext() { adb shell dumpsys audio | grep -m1 -i 'mode (external)' | tr -d '\r'; }
zen() { adb shell settings get global zen_mode | tr -d '\r'; }
check() { M="$(ext)"; echo "$(adb shell date +%T | tr -d '\r') $1 | want $2 | $M | ringer=$(mode) zen=$(zen)"
  echo "$M" | grep -q "= *$2" && echo "  OK" || { echo "  FAIL"; BAD=1; }; }
# start DATE EXTRA_PREFS : clean app, saved place, silent on for Asr
start() {
  adb shell am force-stop $P; adb shell mkdir -p /data/data/$P/shared_prefs; adb shell "rm -f /data/data/$P/shared_prefs/*"
  adb shell cmd notification set_dnd off
  printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="country">SA</string><string name="lang">en</string><int name="iq_ASR" value="20"/><boolean name="silent_ASR" value="true"/>%s</map>' "$2" > aqrab.xml
  printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
  adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml >/dev/null; adb push ui.xml /data/data/$P/shared_prefs/ui.xml >/dev/null
  U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
  adb emu geo fix 46.6753 24.7136 >/dev/null
  adb shell date "$1" >/dev/null; adb shell am start -n $P/.MainActivity >/dev/null; sleep 20
}
plan() { adb shell dumpsys alarm | grep -A6 "tag=.*$P/.SilentReceiver" | grep -m1 -oE 'origWhen=[0-9: .-]+' ; }
clock() { adb shell date "$(date -u -d "@$1" +%m%d%H%M%Y.%S)" >/dev/null; }

adb shell appops set $P SCHEDULE_EXACT_ALARM allow
adb shell cmd notification allow_dnd $P
echo "== 1. App closed: silent at iqama, then sound back"
start 122614302026.00; adb shell input keyevent HOME; sleep 2; adb shell am kill $P
check "before iqama" NORMAL
W=$(plan); echo "next silent alarm: $W"
T=$(echo "$W" | grep -oE '[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9:]{8}'); [ -n "$T" ] || { echo "FAIL no alarm"; adb shell dumpsys alarm | grep -A8 "$P" | head -60; exit 1; }
S=$(date -u -d "$T" +%s)
clock $((S-15)); sleep 40; check "after iqama" SILENT
adb exec-out screencap -p > shots/silent.png
E2=$(plan); echo "sound back alarm: $E2"; R=$(date -u -d "$(echo "$E2" | grep -oE '[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9:]{8}')" +%s)
echo "silent for $(( (R-S+20)/60 )) min after iqama"
clock $((R-15)); sleep 40; check "10 min after iqama" NORMAL

echo "== 1b. Phone asleep (Doze), app closed: iqama alert, then silent 20 s later"
start 122614302026.00; adb shell input keyevent HOME; sleep 2; adb shell am kill $P
clock $((S-60)); adb shell dumpsys battery unplug; adb shell input keyevent SLEEP; sleep 2; adb shell dumpsys deviceidle force-idle
sleep 48; echo "after iqama alert:"; adb shell dumpsys alarm | grep -A6 "tag=.*$P/.SilentReceiver" | head -8
sleep 40; adb shell dumpsys deviceidle get deep; check "asleep, after iqama" SILENT
adb shell "cat /data/data/$P/shared_prefs/aqrab.xml" | grep silent_log
adb shell dumpsys deviceidle unforce; adb shell dumpsys battery reset; adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard

echo "== 2. App opened (or switch turned on) in the middle of the silent time"
start "$(date -u -d "@$((S+120))" +%m%d%H%M%Y.%S)"; check "in the silent time" SILENT
echo "== 3. The user puts the sound back himself: it stays"
adb shell cmd notification set_dnd off; adb shell input keyevent HOME; sleep 2; adb shell am start -n $P/.MainActivity >/dev/null; sleep 8; check "after user sound on" NORMAL
echo "== 5. Same as the user: app closed, clock moved to 2 min before iqama, wait (3 times: twice the same prayer, then no exact alarms)"
adb shell cmd notification allow_dnd $P
start 122614302026.00; adb shell input keyevent HOME; sleep 2; adb shell am kill $P
for n in 1 2; do
  clock $((S-140)); sleep 5; echo "planned: $(plan)"; check "round $n: 2 min before iqama" NORMAL
  sleep 170; check "round $n: after iqama" SILENT
done
clock $((S-3600)); sleep 8; check "clock back: sound" NORMAL
adb shell appops set $P SCHEDULE_EXACT_ALARM deny; sleep 3; adb shell am start -n $P/.MainActivity >/dev/null; sleep 8; adb shell input keyevent HOME; sleep 2; adb shell am kill $P
clock $((S-140)); sleep 175; echo "INFO no exact alarms: $(adb shell date +%T) $(ext)"; adb shell dumpsys alarm | grep -A6 "tag=.*$P/.SilentReceiver" | head -12
echo "== 4. No Do not disturb permission: vibrate"
adb shell cmd notification disallow_dnd $P
start "$(date -u -d "@$((S+120))" +%m%d%H%M%Y.%S)"; check "vibrate only" VIBRATE
adb exec-out screencap -p > shots/vibrate.png
adb logcat -d -b crash | tee crash.txt | head -60
grep -q "$P" crash.txt && BAD=1
echo "SILENT RESULT bad=$BAD"; exit $BAD
