#!/bin/bash
# Run by the "Crash test (emulator)" action (only = more): last hour of Friday, sleep adhkar and Witr alerts (31 Dec 2026):
# planned times, the three notifications, the sleep adhkar page, and pictures of the alerts page.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5
adb shell settings put global hide_error_dialogs 1; adb shell settings put global auto_time 0
adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">ar</string><boolean name="g_frih" value="true"/><boolean name="g_sleep" value="true"/><boolean name="g_witr" value="true"/>SILENT</map>' > aqrab.xml
sed -i 's|SILENT|<boolean name="silent_FAJR" value="true"/><boolean name="silent_DHUHR" value="true"/><boolean name="silent_ASR" value="true"/><boolean name="silent_MAGHRIB" value="true"/><boolean name="silent_ISHA" value="true"/>|' aqrab.xml
printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb emu geo fix 46.6753 24.7136; adb shell cmd alarm set-timezone Asia/Riyadh; adb shell appops set $P SCHEDULE_EXACT_ALARM allow
pip install -q pillow 2>/dev/null || pip install -q --break-system-packages pillow
shot() { adb exec-out screencap -p > "shots/$1.png"
  python3 -c "import sys,io,base64;from PIL import Image;i=Image.open(sys.argv[1]).convert('RGB');i=i.resize((480,480*i.height//i.width));b=io.BytesIO();i.save(b,'JPEG',quality=65);print('PIC',sys.argv[2],base64.b64encode(b.getvalue()).decode())" "shots/$1.png" "$1"; }
# plan DATE TIMES...: open the app at this time, then each time must be planned for the app
plan() { adb shell am force-stop $P; adb shell date "$1" >/dev/null; adb shell am start -n $P/.MainActivity >/dev/null; sleep 20
  adb shell dumpsys alarm > al.txt; grep -A6 "$P/.GentleReceiver\|$P" al.txt | grep -o "origWhen=[0-9: .-]*" | sort -u > pl.txt; cat pl.txt; shift
  for t in "$@"; do grep -q "$t" pl.txt && echo "OK planned $t" || { echo "FAIL not planned $t"; BAD=1; }; done; }
echo "== Thursday 31 Dec 2026, 18:00 (Isha 18:46, Friday Maghrib 17:16)"
plan 123118002026.00 "2026-12-31 19:46" "2026-12-31 23:00" "2027-01-01 16:16"
echo "== Friday, 00:20: tonight's Witr is past, next ones are this evening"
plan 010100202027.00 "2027-01-01 19:46" "2027-01-01 23:00"
echo "== The three notifications"
adb shell input keyevent HOME
has() { adb shell dumpsys notification --noredact | grep -E "NotificationRecord.*$P" | grep -q "id=$1 "; }
for x in frihour:342 witr:350 sleep:349; do adb shell am broadcast -n $P/.GentleReceiver --es k ${x%:*} >/dev/null; sleep 4
  has ${x#*:} && echo "OK ${x%:*}" || { echo "FAIL no ${x%:*}"; BAD=1; }; done
adb shell cmd statusbar expand-notifications; sleep 3; shot 1_notes
dump() { adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb pull /sdcard/w.xml w.xml >/dev/null 2>&1; }
# tap REGEX: the middle of the first item with this text
tap() { dump; XY=$(python3 - "$1" <<'PY'
import re,sys
for n in re.findall(r'<node [^>]*>',open('w.xml',encoding='utf-8').read()):
    if re.search(r'(text|content-desc)="%s'%sys.argv[1],n):
        a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()); print((a+c)//2,(b+d)//2); break
PY
); [ -z "$XY" ] && { echo "FAIL no «$1»"; BAD=1; return; }; adb shell input tap $XY; sleep 4; }
tap "أذكار النوم"; adb shell dumpsys activity activities | grep -m1 "ResumedActivity" | tee r.txt; grep -q AdhkarActivity r.txt && echo "OK sleep page" || { echo "FAIL sleep page"; BAD=1; }; shot 2_sleep
echo "== Pictures of the alerts page"
adb shell cmd statusbar collapse; adb shell am force-stop $P; adb shell am start -n $P/.MainActivity >/dev/null; sleep 15
for w in "Wait" "لاحقًا" "حسناً" "إلغاء"; do dump; grep -q "text=\"$w\"" w.xml && tap "$w"; done
find() { for i in $(seq 1 14); do dump; grep -qE "(text|content-desc)=\"$1" w.xml && return; adb shell input swipe 540 1700 540 1000 600; sleep 2; done; }
find "كل الخدمات" ; grep -q 'text="كل الخدمات' w.xml && tap "كل الخدمات"
find "أوقات الصلاة"; tap "أوقات الصلاة"; find "تنبيهات الصلاة"; tap "تنبيهات الصلاة"
find "للصامت الكامل"; adb shell input swipe 540 1500 540 1100 600; sleep 2; shot 3_silent
find "ساعة الإجابة"; shot 4_list; find "صلاة الوتر"; adb shell input swipe 540 1600 540 1000 600; sleep 2; shot 5_list
adb logcat -d -b crash | tee crash.txt | head -60; grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
