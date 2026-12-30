#!/bin/bash
# Run by the "Crash test (emulator)" action (only = dua): alert after the adhan (dua for entering the mosque),
# alert after prayer (dua for leaving), and the «after prayer» row on the alerts page.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5
adb shell settings put global hide_error_dialogs 1; adb shell settings put global auto_time 0
adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">ar</string><boolean name="g_adua" value="true"/></map>' > aqrab.xml
printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb emu geo fix 46.6753 24.7136; adb shell cmd alarm set-timezone Asia/Riyadh; adb shell date 122612162026.00   # Saturday: Dhuhr 11:54, iqama 12:14, after prayer 12:29
adb shell appops set $P SCHEDULE_EXACT_ALARM allow
adb shell am start -n $P/.MainActivity; sleep 25; adb shell input keyevent HOME
adb shell date; adb shell dumpsys alarm | grep -A3 "$P/.AlarmReceiver\|tag=.*$P" | head -20
has() { adb shell dumpsys notification --noredact | grep -E "NotificationRecord.*$P" | grep -q "id=$1 "; }
# Dua after the adhan (optional alert, turned on above): 3 minutes after Dhuhr 11:54
adb shell date 122611562026.30; sleep 60; adb shell date
has 324 && echo "OK dua after adhan" || { echo "FAIL no dua after adhan"; BAD=1; }
adb shell cmd statusbar expand-notifications; sleep 3; adb exec-out screencap -p > shots/dua_adhan.png; adb shell cmd statusbar collapse
adb shell date 122612282026.30; sleep 75; adb shell date
adb shell dumpsys notification --noredact | grep -E "NotificationRecord.*$P|android.title=|android.text="
has 323 && echo "OK dua after prayer" || { echo "FAIL no dua after prayer"; BAD=1; }
adb shell cmd statusbar expand-notifications; sleep 3; adb exec-out screencap -p > shots/dua_out.png; adb shell cmd statusbar collapse
NOW=$(adb shell date +%s | tr -d '\r')
adb shell am broadcast -n $P/.AlarmReceiver --esa evs "after\|ASR\|$((NOW-420))000\|$((NOW+780))000"; sleep 5
adb exec-out screencap -p > shots/dua_in_popup.png
adb shell dumpsys notification --noredact | grep -q "أبواب رحمتك" && echo "OK dua entering" || { echo "FAIL no dua entering"; BAD=1; }
adb shell cmd statusbar expand-notifications; sleep 3; adb exec-out screencap -p > shots/dua_in.png; adb shell cmd statusbar collapse
adb logcat -d -b crash | tee crash.txt | head -60; grep -q "$P" crash.txt && BAD=1
# Small pictures in the log
python3 -c "import PIL" 2>/dev/null || pip install -q pillow --break-system-packages || pip install -q pillow
for f in dua_adhan dua_out dua_in_popup dua_in; do python3 -c "
from PIL import Image; import io,base64
i=Image.open('shots/$f.png').convert('RGB'); i=i.crop((0,0,i.width,i.height*3//4)); i=i.resize((480,i.height*480//i.width)); b=io.BytesIO(); i.save(b,'JPEG',quality=60)
print('PIC $f '+base64.b64encode(b.getvalue()).decode())"; done
echo "RESULT bad=$BAD"; exit $BAD
