#!/bin/bash
# Run by the "Crash test (emulator)" action (only = settings): opens «الإعدادات والتنبيهات», taps its controls and takes pictures.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5
adb shell am force-stop $P; adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">ar</string></map>' > aqrab.xml
printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb shell setprop persist.sys.timezone Asia/Riyadh
shot() { adb exec-out screencap -p > "shots/$1.png"; }
dump() { adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb pull /sdcard/w.xml w.xml >/dev/null 2>&1; }
# tap WORD : tap the middle of the first item with this text
tap() {
  dump
  XY=$(python3 - "$1" <<'PY'
import re,sys
t=open('w.xml',encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*>',t):
    n=m.group(0)
    if re.search(r'(text|content-desc)="%s"'%re.escape(sys.argv[1]),n):
        a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()); print((a+c)//2,(b+d)//2); break
PY
)
  if [ -z "$XY" ]; then echo "FAIL no «$1»"; BAD=1; else adb shell input tap $XY; echo "tap $1 $XY"; fi
  sleep 3
}
down() { adb shell input swipe 540 1700 540 900 600; sleep 2; }
adb shell am start -n $P/.MainActivity; sleep 20; shot 00_main
for i in 1 2 3; do dump; grep -q 'text="الإعدادات والتنبيهات' w.xml && break; adb shell input keyevent 4; sleep 2; adb shell am start -n $P/.MainActivity; sleep 4; adb shell input swipe 540 2000 540 500 400; sleep 3; done
shot 01_services
python3 - <<'PY'
import re
print([x for x in re.findall(r'(?:text|content-desc)="([^"]+)"',open('w.xml',encoding='utf-8').read())])
PY
tap "الإعدادات والتنبيهات — مغلق"; shot 02_settings
tap "العصر"; shot 03_asr
for i in 4 5 6 7 8; do adb shell input swipe 540 1500 540 800 700; sleep 2; shot 0${i}_down; done
tap "ليلي"; sleep 8; shot 09_night
adb shell am start -n $P/.AlertsActivity 2>/dev/null; sleep 4; shot 10_alerts
adb logcat -d -b crash | tee crash.txt | head -60
[ -s crash.txt ] && grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
