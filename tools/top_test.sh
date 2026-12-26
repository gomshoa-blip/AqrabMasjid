#!/bin/bash
# Run by the "Crash test (emulator)" action (only = top): first language screen, the two top buttons, their settings.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
pip install -q pillow 2>/dev/null || pip install -q --break-system-packages pillow
source <(sed -n '/^shot() {/,/^down() {/p' tools/settings_test.sh)
has() { dump; if grep -q "$1" w.xml; then echo "OK $1"; else echo "FAIL not on screen: $1"; BAD=1; fi; }
adb root; sleep 5; adb shell settings put global hide_error_dialogs 1; adb emu geo fix 46.6753 24.7136
adb shell cmd alarm set-timezone Asia/Riyadh || true
adb shell pm clear $P; for g in CAMERA ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$g; done
adb shell am start -n $P/.MainActivity; sleep 20
# A slow test phone shows «Pixel Launcher isn't responding» over the app: close it
for i in 1 2 3; do dump; grep -q "responding" w.xml || break; adb shell am force-stop com.google.android.apps.nexuslauncher; tap "Close app"; sleep 6; done
has "Choose your language"; shot 1_language
tap "العربية"; tap "ابدأ"; sleep 10; has "بطاقة الصلاة"; shot 2_guide; tap "تخطي"; sleep 3; shot 3_main
has 'content-desc="التاريخ واليوم'; has 'content-desc="المدينة'
has 'content-desc="القبلة"'; has 'content-desc="القرآن الكريم"'
# The two buttons in the prayer card. The mushaf page stops this emulator (-gpu swiftshader): it is opened by ask_test.sh
dump; D=$(grep -o 'content-desc="التاريخ واليوم[^"]*"' w.xml | head -1 | sed 's/content-desc="//;s/"$//'); tap "$D"; shot 4_calendar; has "التقويم — مفتوح"
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12
dump; D=$(grep -o 'content-desc="المدينة[^"]*"' w.xml | head -1 | sed 's/content-desc="//;s/"$//'); tap "$D"; shot 5_times; has "أوقات الصلاة — مفتوح"
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12; tap "كل الخدمات"
for i in 1 2 3 4 5 6 7 8; do dump; grep -q 'content-desc="الإعدادات — ' w.xml && break; adb shell input swipe 540 1500 540 900 600; sleep 2; done
tap "الإعدادات — مغلق"; shot 6_settings; tap "القبلة"; shot 7_after_tap
adb shell dumpsys activity activities | grep -m1 topResumedActivity
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12
tap "القبلة"; adb shell dumpsys activity activities | grep -q "ActivityRecord.*QiblaActivity" && echo "OK card Qibla" || { echo "FAIL card Qibla"; BAD=1; }
# No location permission: the card shows the location button and the cities, and the guide waits
adb shell am force-stop $P; adb shell pm clear $P; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
for g in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm revoke $P android.permission.$g; adb shell pm set-permission-flags $P android.permission.$g user-fixed; done
adb shell am start -n $P/.MainActivity; sleep 15; tap "العربية"; tap "ابدأ"; sleep 8; shot 8_no_location
has "استخدم موقع جوالي"; has "مدينة أخرى"; has "اختر مدينتك"
grep -q "بطاقة الصلاة" w.xml && { echo "FAIL guide covers the location buttons"; BAD=1; }
tap "الرياض"; sleep 7; has "بطاقة الصلاة"; shot 9_after_city; tap "تخطي"; sleep 3; has "الصلاة القادمة\|دخل وقت صلاة"; shot 10_city_main
adb logcat -d -b crash | tee crash.txt | head -60
[ -s crash.txt ] && grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
