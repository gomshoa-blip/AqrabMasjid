#!/bin/bash
# Run by the "Crash test (emulator)" action (only = count): clock set 4 minutes before Maghrib in Riyadh, pictures of the countdown notification.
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
# 17 Dec 2026, Maghrib is 17:08 in Riyadh
adb shell appops set $P SCHEDULE_EXACT_ALARM allow; adb shell settings put global auto_time 0; adb shell date 121717042026.00
adb shell am start -n $P/.MainActivity; sleep 25; adb shell input keyevent HOME; sleep 2
adb shell cmd statusbar expand-notifications; sleep 3; shot 01_before
adb shell cmd statusbar expand-settings; sleep 1; adb shell cmd statusbar collapse; sleep 1
adb shell dumpsys notification --noredact | grep -E "id=300|android.title=|flags=" | head -8
adb shell dumpsys notification --noredact | grep -q "id=300" || { echo "FAIL no countdown before adhan"; BAD=1; }
adb shell cmd uimode night yes; sleep 3; adb shell cmd statusbar expand-notifications; sleep 3; shot 02_before_night
adb shell input tap 958 674; sleep 2; shot 03_before_closed
adb shell cmd statusbar collapse; adb shell cmd uimode night no
adb shell date; sleep 1
while [ "$(adb shell date +%H%M | tr -d '\r')" -lt 1708 ]; do sleep 5; done; sleep 20
adb shell cmd statusbar expand-notifications; sleep 3; shot 04_after_adhan; adb shell input tap 958 674; sleep 2; shot 05_after_adhan_closed
adb shell dumpsys notification --noredact | grep -q "id=301" || { echo "FAIL no alert after adhan"; BAD=1; }
adb logcat -d -b crash | tee crash.txt | head -60
[ -s crash.txt ] && grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
