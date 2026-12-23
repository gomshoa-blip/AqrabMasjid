#!/bin/bash
# Run by the "Crash test (emulator)" action (only = boot): after the phone starts, the next prayer alert must be planned.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
adb root; sleep 5; adb wait-for-device
adb shell mkdir -p /data/data/$P/shared_prefs
printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="lang">en</string></map>' > aqrab.xml
adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb shell appops set $P SCHEDULE_EXACT_ALARM allow
adb shell am start -n $P/.MainActivity >/dev/null; sleep 25; adb exec-out screencap -p > shots/main.png
adb shell input keyevent HOME; sleep 2
planned() { adb shell dumpsys alarm | sed -n '/pending alarms/,/[Pp]ast-due\|Recent problems\|Top Alarms/p' | grep -c "tag=.*$P/.AlarmReceiver"; }
echo "planned before: $(planned)"
adb shell am kill $P; sleep 3; adb shell am kill $P; adb logcat -c
# A real restart clears the alarms. Same here: clear them with a stop, then send the start message
adb shell am force-stop $P; sleep 2; echo "planned after stop: $(planned)"
adb shell am broadcast -a android.intent.action.BOOT_COMPLETED -f 0x20 -n $P/.BootReceiver; sleep 20
N=$(planned); echo "planned after start: $N"; [ "$N" -gt 0 ] || BAD=1
adb logcat -d -b crash | tee crash.txt | head -60
grep -q "$P" crash.txt && BAD=1
echo "BOOT RESULT bad=$BAD"; exit $BAD
