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
prefs ar "$G"
adb shell cmd alarm set-timezone Asia/Riyadh; adb shell settings put global auto_time 0; adb shell appops set $P SCHEDULE_EXACT_ALARM allow
last() { adb logcat -d -s WTEST:I | grep WTEST | tail -1 | sed 's/.*WTEST *: //'; }
at() { # name date expected
  adb shell date $2 >/dev/null; adb logcat -c; adb shell am start --activity-clear-task -n $P/.WidgetShot >/dev/null; sleep ${4:-7}
  adb exec-out screencap -p > shots/$1.png; L=$(last); N=$(echo "$L" | grep -o "strip=[^|]*|day=[^|]*"); [ "$N" = "strip=$3|day=$3" ] && K=OK || K=BAD; echo "$K $1 want=$3 $L" | tee -a $R; }
auto() { # name date expected : the widget must move alone by its alarm
  adb shell date $2 >/dev/null; adb logcat -c; adb shell am start --activity-clear-task -n $P/.WidgetShot >/dev/null; sleep 6; B=$(last); sleep 50; L=$(last); adb shell dumpsys alarm | grep -A3 WIDGET_TICK | head -40 > shots/alarm_$1.txt
  N=$(echo "$L" | grep -o "strip=[^|]*|day=[^|]*"); [ "$N" = "strip=$3|day=$3" ] && K=OK || K=BAD; adb exec-out screencap -p > shots/$1.png; echo "$K $1 want=$3 before[$B] after[$L]" | tee -a $R; }
auto auto_maghrib2 122317502026.30 العشاء
auto auto_asr 122315502026.30 المغرب
auto auto_midnight 122323592026.30 الفجر
adb logcat -d -b crash > shots/crash.txt; echo "crash lines: $(wc -l < shots/crash.txt)" >> $R; cat $R; true
