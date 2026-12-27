#!/bin/bash
# Run by the "Crash test (emulator)" action (only = noloc): location refused -> the prayer card shows the location button and the cities, and the guide waits.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
pip install -q pillow 2>/dev/null || pip install -q --break-system-packages pillow
adb() { timeout 60 "$(which adb)" "$@"; }
source <(sed -n '/^shot() {/,/^down() {/p' tools/settings_test.sh)
has() { dump; if grep -q "$1" w.xml; then echo "OK $1"; else echo "FAIL not on screen: $1"; BAD=1; fi; }
adb root; sleep 5; adb shell settings put global hide_error_dialogs 1
adb shell pm clear $P; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
for g in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm revoke $P android.permission.$g; adb shell pm set-permission-flags $P android.permission.$g user-fixed; done
adb shell am start -n $P/.MainActivity; sleep 20
for i in 1 2 3; do dump; grep -q "responding" w.xml || break; adb shell am force-stop com.google.android.apps.nexuslauncher; T=$BAD; tap "Close app"; BAD=$T; sleep 6; done
tap "العربية"; tap "ابدأ"; sleep 8
has "استخدم موقع جوالي"; has "مدينة أخرى"; has "اختر مدينتك"
grep -q "هذا التطبيق وقف" w.xml && { echo "FAIL guide covers the location buttons"; BAD=1; }
python3 - <<'PY' || BAD=1
import re,sys
n=next(m for m in re.findall(r'<node [^>]*>',open('w.xml',encoding='utf-8').read()) if 'text="مدينة أخرى"' in m)
a,b=map(int,re.search(r'bounds="\[\d+,(\d+)\]\[\d+,(\d+)\]"',n).groups()); print("OK" if b-a>=115 else "FAIL cut:","city button height",b-a); sys.exit(b-a<115)
PY
shot 1_no_location
tap "الرياض"; sleep 7; has "هذا التطبيق وقف"; shot 2_guide_after_city
tap "تخطي"; sleep 3; has "الصلاة القادمة\\|دخل وقت صلاة"; shot 3_main
grep -q "استخدم موقع جوالي" w.xml && { echo "FAIL city buttons still there"; BAD=1; }
adb logcat -d -b crash > crash.txt; head -40 crash.txt
grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
