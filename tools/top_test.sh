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
tap "العربية"; tap "ابدأ"; sleep 10; has "هذا التطبيق وقف"; shot 2_card
adb shell cat /data/data/$P/shared_prefs/aqrab_ga.xml | grep -q welcome_waqf_shown && echo "OK card counted" || { echo "FAIL card not counted"; BAD=1; }
# The guide: 4 steps
tap "التالي"; sleep 2; has "1 / 4"; has "اضغط لترى أقرب المساجد منك"; shot 2_guide1
tap "التالي"; sleep 2; has "2 / 4"; has "افتح باقي الخدمات من هنا"; shot 2_guide2
tap "التالي"; sleep 3; has "3 / 4"; has "تشغيل وإيقاف التنبيهات"; shot 2_guide3
tap "التالي"; sleep 2; has "4 / 4"; has "أهلاً بك"; shot 2_guide4
tap "ابدأ"; sleep 4; shot 3_main
has 'content-desc="التاريخ واليوم'; has 'content-desc="المدينة'
has 'content-desc="القبلة"'; has 'content-desc="القرآن الكريم"'
# The two buttons in the prayer card. The mushaf page stops this emulator (-gpu swiftshader): it is opened by ask_test.sh
dump; D=$(grep -o 'content-desc="التاريخ واليوم[^"]*"' w.xml | head -1 | sed 's/content-desc="//;s/"$//'); tap "$D"; shot 4_calendar; has "التقويم — مفتوح"
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12
dump; D=$(grep -o 'content-desc="المدينة[^"]*"' w.xml | head -1 | sed 's/content-desc="//;s/"$//'); tap "$D"; shot 5_times; has "أوقات الصلاة — مفتوح"
# Tap the countdown: the prayer table opens. The clock changes every second, so the place is found by the words over it
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12; dump
XY=$(python3 -c "
import re
for n in re.findall(r'<node [^>]*>',open('w.xml',encoding='utf-8').read()):
    if re.search(r'text=\"(متبقي على الأذان|تقام الصلاة بعد|أقيمت الصلاة|خطبة الجمعة)',n):
        a,b,c,d=map(int,re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n).groups()); print((a+c)//2,(b+d)//2); break")
if [ -z "$XY" ]; then echo "FAIL no countdown"; BAD=1; else adb shell input tap $XY; sleep 4; shot 5_countdown; has "أوقات الصلاة — مفتوح"; fi
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12; tap "كل الخدمات"
for i in 1 2 3 4 5 6 7 8; do dump; grep -q 'content-desc="الإعدادات — ' w.xml && break; adb shell input swipe 540 1500 540 900 600; sleep 2; done
tap "الإعدادات — مغلق"; shot 6_settings; tap "القبلة"; shot 7_after_tap
adb shell dumpsys activity activities | grep -m1 topResumedActivity
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 12
tap "القبلة"; adb shell dumpsys activity activities | grep -q "ActivityRecord.*QiblaActivity" && echo "OK card Qibla" || { echo "FAIL card Qibla"; BAD=1; }
adb logcat -d -b crash | tee crash.txt | head -60
[ -s crash.txt ] && grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
