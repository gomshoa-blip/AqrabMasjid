#!/bin/bash
# Full tour: every screen (open, turn the phone, back), radio, process death, then random taps. Not for merge.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5; adb wait-for-device
adb install -r -g apk/*.apk || adb install -r apk/*.apk
adb shell settings put global hide_error_dialogs 1
adb shell settings put system font_scale $T_FONT; adb shell cmd uimode night $T_NIGHT; adb shell cmd alarm set-timezone Asia/Riyadh || adb shell setprop persist.sys.timezone Asia/Riyadh
adb emu geo fix 46.6753 24.7136
adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="country">SA</string><string name="lang">%s</string></map>' $T_LANG > aqrab.xml
printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb shell appops set $P SCHEDULE_EXACT_ALARM allow
adb logcat -G 8M; adb logcat -c
crashes() { adb logcat -d -b crash > c.txt; if grep -q "$P" c.txt; then echo "CRASH at $1"; head -40 c.txt; cat c.txt >> shots/crash.txt; BAD=1; fi; adb logcat -b crash -c; }
anr() { if adb logcat -d -b events | grep -q "am_anr.*$P"; then echo "ANR at $1"; adb logcat -d -b events | grep "am_anr.*$P"; BAD=1; adb logcat -b events -c; fi; }
snap() { adb exec-out screencap -p > "shots/$1.png"; }
adb shell am start -W -n $P/.MainActivity | grep -E "TotalTime|Status"; sleep 20; snap 00_main; crashes main; anr main
for i in 1 2 3 4 5 6; do adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity | grep TotalTime; sleep 2; done
adb shell dumpsys meminfo $P | grep -E "TOTAL( PSS)?:" ; adb shell dumpsys gfxinfo $P | grep -E "Janky|90th|99th"
for A in MosquesActivity MosquesMapActivity QiblaActivity QiblaMapActivity QuranActivity AdhkarActivity BaqiyatActivity RewardsActivity SuqyaActivity CalendarActivity CalExportActivity AlertsActivity WidgetLookActivity ContactActivity MapPickActivity DrivingActivity VoiceActivity RateActivity; do
  adb shell am start -n $P/.$A 2>&1 | grep -iE "error|exception"; sleep 9; snap "10_$A"
  adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; snap "10_${A}_land"
  adb shell settings put system user_rotation 0; sleep 2
  # The system closed the app in the background, then the user comes back
  adb shell input keyevent HOME; sleep 1; adb shell am kill $P; sleep 1; adb shell am start -n $P/.$A >/dev/null 2>&1; sleep 4
  crashes $A; anr $A; adb shell input keyevent BACK; sleep 1; adb shell am force-stop $P
done
echo "== no internet"; adb shell svc wifi disable; adb shell svc data disable; sleep 3
for A in MainActivity MosquesActivity QuranActivity BaqiyatActivity QiblaActivity CalendarActivity AdhkarActivity MosquesMapActivity; do adb shell am start -n $P/.$A >/dev/null 2>&1; sleep 9; snap "20_offline_$A"; crashes "offline $A"; anr "offline $A"; adb shell am force-stop $P; done
adb shell svc wifi enable; adb shell svc data enable; sleep 6
echo "== permissions refused"
for g in CAMERA RECORD_AUDIO ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS READ_CALENDAR WRITE_CALENDAR BLUETOOTH_CONNECT; do adb shell pm revoke $P android.permission.$g 2>/dev/null; done
for A in MainActivity MosquesActivity QiblaActivity BaqiyatActivity CalExportActivity MapPickActivity; do adb shell am start -n $P/.$A >/dev/null 2>&1; sleep 7; snap "30_noperm_$A"; crashes "no permission $A"; adb shell am force-stop $P; done
for g in CAMERA RECORD_AUDIO ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS READ_CALENDAR WRITE_CALENDAR BLUETOOTH_CONNECT; do adb shell pm grant $P android.permission.$g 2>/dev/null; done
echo "== random taps"
for s in 11 22 33 44; do adb shell am start -n $P/.MainActivity >/dev/null; sleep 5; timeout 200 adb shell monkey -p $P -s $s --throttle 120 --pct-syskeys 0 --pct-appswitch 5 --ignore-crashes --ignore-timeouts --ignore-security-exceptions 1300 2>&1 | grep -E "CRASH|ANR|NOT RESPONDING|Short Msg|Events injected" | head; snap "40_monkey_$s"; crashes "random $s"; anr "random $s"; adb shell am force-stop $P; done
adb logcat -d | grep -E "StrictMode|chromium.*(ERROR|Uncaught)|leaked" | sort | uniq -c | sort -rn | head -30
echo "FULL RESULT bad=$BAD"; exit $BAD
