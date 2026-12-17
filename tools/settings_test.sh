#!/bin/bash
# Run by the "Crash test (emulator)" action (only = settings): opens «تنبيهات الصلاة», taps its controls and takes pictures.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5
adb shell am force-stop $P; adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">ar</string></map>' > aqrab.xml
printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb shell settings put global hide_error_dialogs 1; adb emu geo fix 46.6753 24.7136
adb shell cmd alarm set-timezone Asia/Riyadh || true
# The picture is also printed small in the log (line starting with PIC), to look at it without downloading the files
pip install -q pillow 2>/dev/null || pip install -q --break-system-packages pillow
shot() {
  adb exec-out screencap -p > "shots/$1.png"
  python3 -c "import sys,io,base64;from PIL import Image;i=Image.open(sys.argv[1]).convert('RGB');i=i.resize((540,540*i.height//i.width));b=io.BytesIO();i.save(b,'JPEG',quality=72);print('PIC',sys.argv[2],base64.b64encode(b.getvalue()).decode())" "shots/$1.png" "$1"
}
dump() { adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb pull /sdcard/w.xml w.xml >/dev/null 2>&1; }
# tap WORD : tap the middle of the first item with this text
tap() {
  dump
  XY=$(python3 - "$1" <<'PY'
import re,sys
t=open('w.xml',encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*>',t):
    n=m.group(0)
    if sys.argv[1]=="تنبيهات الصلاة" and 'Switch"' not in n: continue
    if re.search(r'(text|content-desc)="%s"'%re.escape(sys.argv[1]),n):
        a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()); print((a+c)//2,(b+d)//2); break
PY
)
  if [ -z "$XY" ]; then echo "FAIL no «$1»"; BAD=1; else adb shell input tap $XY; echo "tap $1 $XY"; fi
  sleep 3
}
down() { adb shell input swipe 540 1700 540 900 600; sleep 2; }
adb shell am start -n $P/.MainActivity; sleep 20; shot 00_main
for i in 1 2 3; do dump; for w in "Wait" "لاحقًا" "حسناً" "إلغاء"; do grep -q "text=\"$w\"" w.xml && tap "$w"; done; done
tap "كل الخدمات"; sleep 2
for i in 1 2 3 4 5; do dump; grep -q 'text="تنبيهات الصلاة"' w.xml && break; adb shell input swipe 540 1700 540 900 500; sleep 2; done
shot 01_services
python3 - <<'PY'
import re
print([x for x in re.findall(r'(?:text|content-desc)="([^"]+)"',open('w.xml',encoding='utf-8').read())])
PY
tap "تنبيهات الصلاة — مغلق"; shot 02_settings
tap "قبل الأذان: لكل الصلوات"; shot 021_general_off; tap "قبل الأذان: لكل الصلوات"
adb shell input swipe 540 1500 540 900 700; sleep 2; tap "العصر"; shot 03_asr
for i in 1 2 3 4; do dump; grep -q 'طبّقها على كل' w.xml && break; adb shell input swipe 540 1500 540 1000 700; sleep 2; done; tap "طبّقها على كل الصلوات"; shot 031_copied; tap "تراجع عن النسخ"
for i in 1 2 3 4; do dump; grep -q 'العصر: من الإقامة' w.xml && break; adb shell input swipe 540 1500 540 1000 700; sleep 2; done
tap "الوضع الصامت التلقائي: العصر"; adb shell input swipe 540 1500 540 1200 700; sleep 2; tap "العصر: من الإقامة: 10 دقائق"; tap "5 دقائق"; shot 032_silent_pick; tap "حفظ"; shot 033_silent_5
for i in 4 5 6 7 8 9; do adb shell input swipe 540 1500 540 800 700; sleep 2; shot 0${i}_down; done
find_card() { for i in 1 2 3 4 5 6 7 8; do dump; grep -q "content-desc=\"$1 — " w.xml && return; adb shell input swipe 540 1500 540 900 600; sleep 2; done; }
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12; tap "كل الخدمات"; sleep 2
C="إعدادات وتنبيهات التقويم"; find_card "$C"; tap "$C — مغلق"; shot 094_calendar; tap "$C — مفتوح"
C="تواصل معنا"; find_card "$C"; tap "$C — مغلق"; shot 095_contact; tap "$C — مفتوح"
C="الإعدادات"; find_card "$C"; tap "$C — مغلق"; shot 096_look
for i in 1 2 3 4; do dump; grep -q 'text="ليلي"' w.xml && break; adb shell input swipe 540 1000 540 1300 600; sleep 2; done
tap "ليلي"; sleep 8
tap "كل الخدمات"; sleep 2; tap "تنبيهات الصلاة — مغلق"; shot 10_night
tap "تنبيهات الصلاة"; shot 11_night_off; tap "تنبيهات الصلاة"
adb shell am start -n $P/.AlertsActivity 2>/dev/null; sleep 4; shot 12_alerts; adb shell input swipe 540 1900 540 500 600; sleep 2; shot 13_alerts_down; adb shell input swipe 540 1900 540 500 600; sleep 2; shot 14_alerts_end
adb logcat -d -b crash | tee crash.txt | head -60
[ -s crash.txt ] && grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
