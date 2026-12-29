#!/bin/bash
# Run by the "Crash test (emulator)" action (only = own): add a sound from the phone in the alerts page, then the alerts play it.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5
adb shell settings put global hide_error_dialogs 1; adb shell settings put global auto_time 0
ok() { if [ "$2" = "$3" ]; then echo "OK $1: $2"; else echo "FAIL $1: got '$2' want '$3'"; BAD=1; fi; }
# Two files on the phone: the full adhan (2:30) and a 6 second tone; and a file that is not a sound
python3 -c "
import wave,struct,math
w=wave.open('short_tone.wav','w');w.setparams((1,2,16000,0,'NONE',''))
w.writeframes(b''.join(struct.pack('<h',int(8000*math.sin(i*.2))) for i in range(96000)))"
head -c 40000 /dev/urandom > broken_sound.mp3
adb shell mkdir -p /sdcard/Download
cp site/adhan/haram1.mp3 long_adhan.mp3
for f in long_adhan.mp3 short_tone.wav broken_sound.mp3; do adb push $f /sdcard/Download/$f; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/$f >/dev/null; done
adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">ar</string></map>' > aqrab.xml
printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb emu geo fix 46.6753 24.7136; adb shell cmd alarm set-timezone Asia/Riyadh; adb shell date 122609002026.00
pip install -q pillow 2>/dev/null || pip install -q --break-system-packages pillow
shot() {
  adb exec-out screencap -p > "shots/$1.png"
  python3 -c "import sys,io,base64;from PIL import Image;i=Image.open(sys.argv[1]).convert('RGB');i=i.resize((400,400*i.height//i.width));b=io.BytesIO();i.save(b,'JPEG',quality=60);print('PIC',sys.argv[2],base64.b64encode(b.getvalue()).decode())" "shots/$1.png" "$1"
}
dump() { adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb pull /sdcard/w.xml w.xml >/dev/null 2>&1; }
# find REGEX [n] : middle of the n-th item whose text or description matches
find_() { python3 - "$1" "${2:-0}" <<'PY'
import re,sys
t=open('w.xml',encoding='utf-8').read(); k=int(sys.argv[2])
for m in re.finditer(r'<node [^>]*>',t):
    n=m.group(0)
    if re.search(r'(text|content-desc)="(%s)"'%sys.argv[1],n):
        if k: k-=1; continue
        a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()); print((a+c)//2,(b+d)//2); break
PY
}
alive() { adb get-state >/dev/null 2>&1 || { echo "RESULT the emulator stopped by itself: run again"; exit 2; }; }
tap() { alive; dump; XY=$(find_ "$1" "$2"); if [ -z "$XY" ]; then echo "FAIL no «$1»"; BAD=1; shot "missing_$RANDOM"; else adb shell input tap $XY; echo "tap $1 $XY"; fi; sleep 3; }
pref() { adb shell cat /data/data/$P/shared_prefs/aqrab.xml | grep -oP "name=\"$1\"[^>]*>\K[^<]*" | head -1; }
adb shell am start -n $P/.MainActivity; sleep 20
for i in 1 2 3; do dump; for w in "Wait" "لاحقًا" "حسناً" "إلغاء"; do grep -q "text=\"$w\"" w.xml && tap "$w"; done; done
tap "كل الخدمات"
tap "أوقات الصلاة — مغلق"
seek() { for i in 1 2 3 4 5 6; do dump; [ -n "$(find_ "$1")" ] && break; adb shell input swipe 540 1600 540 1000 500; sleep 2; done; }
seek "تنبيهات الصلاة"; tap "تنبيهات الصلاة"; shot alerts_page
seek "عند الإقامة"; shot rows
# pick ROW FILE : the sound link of this row (0 = before adhan, 1 = at adhan …), add a file from the phone
pick() {
  tap "صفارة تصاعدية" "$1"; shot "dialog_$1"
  for i in 1 2 3; do dump; grep -q 'أضف صوتًا من جوالك' w.xml && break; adb shell input swipe 540 1500 540 900 400; sleep 2; done
  tap '[^"]*أضف صوتًا من جوالك'; sleep 4; dump
  if ! grep -q "$2" w.xml; then tap 'Show roots'; tap 'Downloads'; fi
  tap "$2[^\"]*"; sleep 4
}
pick 1 long_adhan; shot after_pick
A=$(pref own_ADHAN_ASR); [ -n "$A" ] && echo "OK saved for Asr: $A $(pref ownname_$A)" || { echo "FAIL not saved"; BAD=1; }
ok "same sound for Isha" "$(pref own_ADHAN_ISHA)" "$A"
ok "full adhan not given to Fajr" "$(pref own_ADHAN_FAJR)" ""
pick 0 broken_sound
ok "broken file refused" "$(pref own_PRE_ASR)" ""
pick 0 short_tone
B=$(pref own_PRE_ASR); [ -n "$B" ] && echo "OK before-adhan sound $B" || { echo "FAIL short sound not saved"; BAD=1; }
ok "short sound also for Fajr" "$(pref own_PRE_FAJR)" "$B"
ok "first sound kept" "$(adb shell ls /data/data/$P/no_backup/own | tr -d '\r' | grep -c "^$A$")" 1
shot list
adb shell input keyevent HOME; sleep 2
voice() { adb shell dumpsys notification --noredact | grep -E "NotificationRecord.*$P" | grep -c "id=320 "; }
chan() { adb shell dumpsys notification --noredact | grep -E "NotificationRecord.*$P" | grep "id=$1 " | grep -oE "channel=[a-z0-9_]+" | head -1; }
prayer() { N=$(adb shell date +%s | tr -d '\r'); adb shell am broadcast -n $P/.AlarmReceiver --esa evs "$1\|$4\|$((N+$2))000\|$((N+$3))000"; sleep 3; }
prayer adhan 0 1200 ASR; ok "own adhan plays" "$(voice)" 1; ok "alert only vibrates" "$(chan 301)" "channel=prayer_adhan_v5"
adb shell cmd statusbar expand-notifications; sleep 2; shot adhan; adb shell cmd statusbar collapse; sleep 25; ok "still playing after 30 s" "$(voice)" 1
adb shell am broadcast -n $P/.AlarmReceiver -a com.aqrabmasjid.app.ALERT_CLOSE; sleep 3; ok "close stops it" "$(voice)" 0
prayer adhan 0 1200 FAJR; ok "Fajr: no own adhan" "$(voice)" 0; ok "Fajr: beeps" "$(chan 301)" "channel=prayer_beep2_v2"
# A real alarm (Android lets only real alarms start a sound while the app is closed): Friday 18 Dec, Riyadh adhan 11:50, alert 10 minutes before
adb shell appops set $P SCHEDULE_EXACT_ALARM allow; adb shell date 121811382026.00
adb shell am start -n $P/.MainActivity; sleep 15; adb shell input keyevent HOME; sleep 20
V=0; for i in $(seq 1 120); do [ "$(voice)" = 1 ] && { V=1; break; }; sleep 1; done; adb shell date
ok "real alarm: short sound plays before adhan" "$V" 1; ok "countdown alert only vibrates" "$(chan 300)" "channel=prayer_adhan_v5"; sleep 9; ok "ends by itself" "$(voice)" 0
adb logcat -d -b crash | tee crash.txt | head -60; grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
