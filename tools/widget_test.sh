#!/bin/bash
P=com.aqrabmasjid.app; mkdir -p shots; R=shots/result.txt; : > $R
adb root; sleep 5; adb shell wm size 1080x2900; adb shell wm density 300
adb install -r -g app/build/outputs/apk/debug/*.apk; adb shell appwidget grantbind --package $P --user 0
adb shell mkdir -p /data/data/$P/shared_prefs
prefs() { # lang extra
  adb shell am force-stop $P
  printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">%s</string>%s</map>' "$1" "$2" > aqrab.xml
  adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml
  U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"; }
G='<string name="w_style">geo</string><string name="w_mode">dark</string>'
ONLY=1
prefs ar "$G"
adb shell cmd alarm set-timezone Asia/Riyadh; adb shell settings put global auto_time 0; adb shell appops set $P SCHEDULE_EXACT_ALARM allow
last() { adb logcat -d -s WTEST:I | grep WTEST | tail -1 | sed 's/.*WTEST *: //'; }
at() {  [ -n "$ONLY" ] && return; :; # name date expected
  adb shell date $2 >/dev/null; adb logcat -c; adb shell am start --activity-clear-task -n $P/.WidgetShot >/dev/null; sleep ${4:-7}
  adb exec-out screencap -p > shots/$1.png; L=$(last); N=$(echo "$L" | grep -o "strip=[^|]*|day=[^|]*"); [ "$N" = "strip=$3|day=$3" ] && K=OK || K=BAD; echo "$K $1 want=$3 $L" | tee -a $R; }
auto() { # name date expected : the widget must move alone by its alarm
  adb shell am force-stop $P; sleep 1
  adb shell date $2 >/dev/null; adb logcat -c; adb shell am start --activity-clear-task -n $P/.WidgetShot >/dev/null; sleep 6; B=$(last); adb shell dumpsys alarm | grep -A6 "WIDGET_TICK" | head -60 > shots/$1.alarm.txt; for k in 1 2 3 4 5 6 7 8; do sleep 20; L=$(last); echo "$L" | grep -q "strip=$3|day=$3" && break; done
  N=$(echo "$L" | grep -o "strip=[^|]*|day=[^|]*"); [ "$N" = "strip=$3|day=$3" ] && K=OK || K=BAD; adb exec-out screencap -p > shots/$1.png; echo "$K $1 want=$3 before[$B] after[$L]" | tee -a $R; }
at a0005 122300052026.00 الفجر 15
at a0530 122305302026.00 الفجر
at a0609 122306092026.00 الفجر
at a0613 122306132026.00 الظهر
at a1251 122312512026.00 الظهر
at a1255 122312552026.00 العصر
at a1549 122315492026.00 العصر
at a1553 122315532026.00 المغرب
at a1715 122317152026.00 المغرب
at a1749 122317492026.00 المغرب
at a1753 122317532026.00 العشاء
at a1913 122319132026.00 العشاء
at a2355 122323552026.00 العشاء
at friday 122511552026.00 الجمعة
at fri_in 122512002026.00 الجمعة
auto auto_maghrib2 122317502026.30 العشاء
auto auto_asr 122315502026.30 المغرب
auto auto_midnight 122323592026.30 الفجر
at ram_a 021518202027.00 المغرب
at ram_b 021518352027.00 العشاء
prefs ar '<string name="w_mode">light</string>'; at light 122319132026.00 العشاء 12
prefs en "$G"; at english 122312002026.00 Dhuhr 12
prefs ur "$G"; at urdu 122319132026.00 عشاء 12
prefs ar "$G<boolean name=\"w_big\" value=\"true\"/>"; at big 122319132026.00 العشاء 12
adb logcat -d | grep -iE "WIDGET_TICK|BroadcastQueue|AlarmManager|ActivityManager.*aqrab" | tail -60 > shots/log.txt
adb logcat -d -b crash > shots/crash.txt; echo "crash lines: $(wc -l < shots/crash.txt)" >> $R; cat $R; true
