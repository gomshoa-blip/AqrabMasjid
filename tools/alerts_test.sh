#!/bin/bash
# Run by the "Crash test (emulator)" action (only = alerts): two alerts in the same minute, Isha after midnight, far north.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5
adb shell settings put global hide_error_dialogs 1; adb shell settings put global auto_time 0
# start LAT LNG TIMEZONE DATE(MMDDhhmmYYYY.SS): clean app, saved place, fixed clock
start() {
  adb shell am force-stop $P; adb shell mkdir -p /data/data/$P/shared_prefs; adb shell "rm -f /data/data/$P/shared_prefs/*"
  printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">%s</string><string name="lng">%s</string><string name="lang">en</string></map>' "$1" "$2" > aqrab.xml
  printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
  adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml; adb push ui.xml /data/data/$P/shared_prefs/ui.xml
  U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
  adb emu geo fix "$2" "$1"; adb shell cmd alarm set-timezone "$3"; adb shell date "$4"
  adb shell appops set $P SCHEDULE_EXACT_ALARM allow
  adb shell am start -n $P/.MainActivity; sleep 25
}
notes() { adb shell dumpsys notification --noredact | grep -E "NotificationRecord.*$P|android.title=" | grep -A1 "$P"; }
has() { adb shell dumpsys notification --noredact | grep -E "NotificationRecord.*$P" | grep -q "id=$1 "; }

echo "== Friday 18 Dec 2026, Riyadh: adhan 11:50, so countdown and 'go early' are both at 10:50"
start 24.7136 46.6753 Asia/Riyadh 121810482026.00
adb shell input keyevent HOME
while [ "$(adb shell date +%H%M | tr -d '\r')" -lt 1050 ]; do sleep 5; done; sleep 20
adb shell date; notes
has 311 && echo "OK go early" || { echo "FAIL no 'go early' alert"; BAD=1; }
has 300 && echo "OK countdown" || { echo "FAIL no countdown"; BAD=1; }

echo "== London 16 June 2027, 00:30: Isha of the day before is still coming (about 1:00)"
start 51.5074 -0.1278 Europe/London 061600302027.00
adb shell date; notes
has 300 && echo "OK countdown to Isha" || { echo "FAIL no countdown to Isha after midnight"; BAD=1; }

echo "== Tromso 18 Dec 2026: no sunrise"
start 69.6492 18.9553 Europe/Oslo 121812002026.00
adb shell pidof $P > /dev/null && echo "OK app is open" || { echo "FAIL app closed"; BAD=1; }
adb exec-out screencap -p > shots/tromso.png
adb logcat -d -b crash | tee crash.txt | head -60
grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
