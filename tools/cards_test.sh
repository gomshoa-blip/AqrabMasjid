#!/bin/bash
# Run by the "Crash test (emulator)" action (only = cards): opens and closes the cards WITH animation; the tapped title must stay on the screen.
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
# at WORD MAX : the first item with this text must be on the screen, above MAX
at() { dump; python3 - "$1" "$2" <<'PY' || BAD=1
import re,sys
t=open('w.xml',encoding='utf-8').read()
m=[list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())) for n in re.findall(r'<node [^>]*>',t) if 'content-desc="%s"'%sys.argv[1] in n]
ok=bool(m) and m[0][1]<int(sys.argv[2]); print('OK' if ok else 'FAIL','at',sys.argv[1],m); sys.exit(0 if ok else 1)
PY
}
# The pulsing gold button stops uiautomator from reading the screen: the app starts without animation, then it is turned on
for a in animator_duration_scale transition_animation_scale window_animation_scale; do adb shell settings put global $a 1; done
sleep 2
tap "كل الخدمات"; sleep 1; shot 01
tap "الإعدادات — مغلق"; at "الإعدادات — مفتوح" 400; shot 02_settings
tap "الإعدادات — مفتوح"; at "الإعدادات — مغلق" 2000; shot 03_closed
for i in 1 2 3; do adb shell input swipe 540 900 540 1500 400; sleep 1; done
tap "أوقات الصلاة — مغلق"; at "أوقات الصلاة — مفتوح" 400; shot 04_times
for i in 1 2 3; do dump; grep -q 'الأذكار — مغلق' w.xml && break; adb shell input swipe 540 1700 540 900 500; sleep 1; done
tap "الأذكار — مغلق"; at "الأذكار — مفتوح" 400; shot 05_adhkar
# fast taps
X=$(python3 -c "import re;t=open('w.xml',encoding='utf-8').read();n=[n for n in re.findall(r'<node [^>]*>',t) if 'الأذكار — مفتوح' in n][0];a,b,c,d=map(int,re.search(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n).groups());print((a+c)//2,(b+d)//2)")
adb shell "input tap $X; input tap $X; input tap $X"; sleep 2; at "الأذكار — مغلق" 2200; shot 06_fast
tap "الأذكار — مغلق"; adb shell input swipe 540 1900 540 300 300; sleep 1; adb shell input swipe 540 1000 540 1500 400; shot 07_button
dump; grep -q 'الرجوع للأعلى' w.xml && tap "الرجوع للأعلى"; sleep 1; shot 08_top
adb logcat -d -b crash | head -30; adb logcat -d -b crash | grep -q "$P" && BAD=1
adb shell pidof $P || BAD=1
echo "RESULT bad=$BAD"; exit $BAD
