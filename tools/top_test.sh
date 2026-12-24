#!/bin/bash
# Run by the "Crash test (emulator)" action (only = top): first language screen, the two top buttons, their settings.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
pip install -q pillow 2>/dev/null || pip install -q --break-system-packages pillow
source <(sed -n '/^shot() {/,/^down() {/p' tools/settings_test.sh)
has() { dump; if grep -q "$1" w.xml; then echo "OK $1"; else echo "FAIL not on screen: $1"; BAD=1; fi; }
adb root; sleep 5; adb shell settings put global hide_error_dialogs 1; adb emu geo fix 46.6753 24.7136
adb shell cmd alarm set-timezone Asia/Riyadh || true
adb shell pm clear $P; for g in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$g; done
adb shell am start -n $P/.MainActivity; sleep 20; has "Choose your language"; shot 1_language
tap "العربية"; tap "ابدأ"; sleep 4; has "بطاقة الصلاة"; shot 2_guide; tap "تخطي"; sleep 3; shot 3_main
python3 -c "from PIL import Image; i=Image.open('shots/3_main.png').convert('RGB'); i.thumbnail((420,1000)); i.save('t.jpg',quality=60)"; echo PICSTART; base64 -w 900 t.jpg; echo PICEND
has 'content-desc="التاريخ واليوم'; has 'content-desc="المدينة'
has 'content-desc="القبلة"'; has 'content-desc="القرآن الكريم"'
# The two buttons in the prayer card (Qibla may ask for a permission over the page, so look for the page itself)
tap "القبلة"; adb shell dumpsys activity activities | grep -q "ActivityRecord.*QiblaActivity" && echo "OK card Qibla" || { echo "FAIL card Qibla"; BAD=1; }
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12
tap "القرآن الكريم"; adb shell dumpsys activity activities | grep -q "ActivityRecord.*QuranActivity" && echo "OK card mushaf" || { echo "FAIL card mushaf"; BAD=1; }
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12
dump; D=$(grep -o 'content-desc="التاريخ واليوم[^"]*"' w.xml | head -1 | sed 's/content-desc="//;s/"$//'); tap "$D"; shot 4_calendar; has "التقويم — مفتوح"
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12
dump; D=$(grep -o 'content-desc="المدينة[^"]*"' w.xml | head -1 | sed 's/content-desc="//;s/"$//'); tap "$D"; shot 5_times; has "أوقات الصلاة — مفتوح"
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12; tap "كل الخدمات"
for i in 1 2 3 4 5 6 7 8; do dump; grep -q 'content-desc="الإعدادات — ' w.xml && break; adb shell input swipe 540 1500 540 900 600; sleep 2; done
tap "الإعدادات — مغلق"; shot 6_settings; tap "القبلة"; shot 7_after_tap
adb shell dumpsys activity activities | grep -m1 topResumedActivity
adb logcat -d -b crash | tee crash.txt | head -60
[ -s crash.txt ] && grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
