#!/bin/bash
# Run by the "Crash test (emulator)" action (only = wizard): «مساعد التنبيهات» on the first open (after the welcome card) and from Settings (1 Jan 2027)
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5; adb shell settings put global hide_error_dialogs 1; adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">ar</string></map>' > aqrab.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb emu geo fix 46.6753 24.7136; adb shell appops set $P SCHEDULE_EXACT_ALARM allow
pip install -q pillow 2>/dev/null || pip install -q --break-system-packages pillow
shot() { adb exec-out screencap -p > "shots/$1.png"
  python3 -c "import sys,io,base64;from PIL import Image;i=Image.open(sys.argv[1]).convert('RGB');i=i.resize((400,400*i.height//i.width));b=io.BytesIO();i.save(b,'JPEG',quality=60);print('PIC',sys.argv[2],base64.b64encode(b.getvalue()).decode())" "shots/$1.png" "$1"; }
dump() { adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb pull /sdcard/w.xml w.xml >/dev/null 2>&1; }
has() { dump; grep -qE "(text|content-desc)=\"[^\"]*$1" w.xml; }
see() { for i in 1 2 3 4 5 6 7 8; do has "$1" && { echo "OK see $1"; return; }; sleep 3; done; echo "FAIL no «$1»"; BAD=1; shot "fail_$RANDOM"; }
tap() { dump; XY=$(python3 - "$1" <<'PY'
import re,sys
for n in re.findall(r'<node [^>]*>',open('w.xml',encoding='utf-8').read()):
    if re.search(r'(text|content-desc)="%s'%sys.argv[1],n):
        a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()); print((a+c)//2,(b+d)//2); break
PY
); [ -z "$XY" ] && { echo "FAIL tap «$1»"; BAD=1; return; }; adb shell input tap $XY; sleep 2; }
find() { for i in $(seq 1 14); do has "$1" && return; adb shell input swipe 540 1700 540 1000 600; sleep 2; done; }
pref() { adb shell cat /data/data/$P/shared_prefs/aqrab.xml > p.xml; grep -qE "$1" p.xml && echo "OK pref $1" || { echo "FAIL pref $1"; BAD=1; }; }
echo "== First open"
adb shell am start -n $P/.MainActivity >/dev/null; sleep 20
for i in 1 2 3; do for w in "ابدأ" "Wait" "لاحق"; do has "text=\"$w" ; grep -q "text=\"$w" w.xml && tap "$w"; done; done
see "السلام عليكم"; tap "التالي"; see "هل تحب نفعّل"; shot 1_q1
tap "نعم"; see "أي التنبيهات"; shot 2_q2; tap "التالي"; see "كم دقيقة قبل الأذان"; shot 3_q3; tap "50 "; see "وكم دقيقة بعد"; shot 3b; tap "10 "; see "أي صوت"; tap "استمع: تكبير"; shot 3c; tap "تكبير الحرم"
see "نطبّقها على كل الصلوات"; shot 4_q4; tap "صلوات معيّنة"; see "أي صلاة"; tap "الظهر"; tap "الفجر"; tap "عند الإقامة"; shot 5_q5; tap "تمام"; see "تنبيهاتك جاهزة"; shot 6_done; sleep 1
pref 'al_IQAMA_FAJR" value="false'; pref 'al_IQAMA_DHUHR" value="true'; pref 'al_PRE_FAJR" value="true'; pref 'al_PRE_ISHA" value="false'; pref 'alm_PRE_FAJR" value="50'; pref 'al_AFTER_FAJR" value="true'; pref 'alm_AFTER_FAJR" value="10'; pref 'alt_ADHAN_FAJR">TAKBEER'; pref 'al_ADHAN_FAJR" value="true'; pref 'alAll" value="false'
tap "تمام"; see "1 / 4"; shot 7_guide; tap "تخطي"; sleep 3
echo "== From Settings"
has "text=\"لاحق" ; grep -q 'text="لاحق' w.xml && tap "لاحق"
find "كل الخدمات"; grep -q 'text="كل الخدمات' w.xml && tap "كل الخدمات"
find "الإعدادات\""; tap "الإعدادات\""; find "مساعد التنبيهات"; shot 8_settings; tap "مساعد التنبيهات"; see "هل تحب نفعّل"
tap "نعم"; see "أي التنبيهات"; tap "✓ قبل الأذان"; tap "✓ بعد الأذان"; tap "التالي"; see "أي صوت"; see "3 من 4"; tap "التالي"; see "نطبّقها"; tap "كل الصلوات"; see "تنبيهاتك جاهزة"; pref 'al_PRE_ISHA" value="false'; pref 'al_ADHAN_ISHA" value="true'; pref 'alAll" value="true'
tap "افتح كل إعدادات"; sleep 4; see "تنبيهات عامة"; shot 9_full; find "مساعد التنبيهات"; tap "مساعد التنبيهات"; tap "لا\""; see "التنبيهات متوقفة"; pref 'alerts" value="false'
adb logcat -d -b crash | tee crash.txt | head -60; grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
