#!/bin/bash
# Run by the "Crash test (emulator)" action (only = bigfont): main screen with a big phone font and a zoomed screen.
# Every text of the top part must be whole and must not sit on top of another one.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
pip install -q pillow 2>/dev/null || pip install -q --break-system-packages pillow
source <(sed -n '/^shot() {/,/^down() {/p' tools/settings_test.sh)
adb root; sleep 5; adb shell settings put global hide_error_dialogs 1; adb emu geo fix 46.6753 24.7136
adb shell cmd alarm set-timezone Asia/Riyadh || true
adb shell pm clear $P; for g in CAMERA ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$g; done
adb shell am start -n $P/.MainActivity; sleep 20
for i in 1 2 3; do dump; grep -q "responding" w.xml || break; adb shell am force-stop com.google.android.apps.nexuslauncher; tap "Close app"; sleep 6; done
tap "العربية"; tap "ابدأ"; sleep 10; tap "تخطي"; sleep 3
for t in "1.0 440" "1.3 440" "2.0 440" "1.0 523" "1.5 523" "2.0 523" "2.0 580"; do set -- $t
  adb shell settings put system font_scale $1; adb shell wm density $2; sleep 4
  adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 14; dump; shot "font$1_dpi$2"
  python3 - "$1 $2" <<'PY' || BAD=1
import re,sys
t=open('w.xml',encoding='utf-8').read(); B={}; T={}
for m in re.finditer(r'<node [^>]*>',t):
    n=m.group(0); i=re.search(r'resource-id="[^"]*/(\w+)"',n)
    if i: B[i[1]]=list(map(int,re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"',n).groups())); T[i[1]]=re.search(r' text="([^"]*)"',n)[1]
bad=[]
for k in ('btnTopA','tvAppName','btnTopB','tvHeroLabel','tvHeroName','tvHeroAdhan','btnGoText'):
    if k not in B: bad.append('missing '+k)
if not bad:
    a,n,b=B['btnTopA'],B['tvAppName'],B['btnTopB']
    if n[2]>a[0] or b[2]>n[0]: bad.append(f'top row overlaps {a} {n} {b}')
    if B['tvHeroAdhan'][2]>B['tvHeroName'][0]: bad.append('name on time')
print('FAIL' if bad else 'OK','font/dpi',sys.argv[1],bad,{k:B.get(k) for k in ('btnTopA','tvAppName','btnTopB','tvHeroLabel')}); sys.exit(bool(bad))
PY
done
adb shell wm density reset; adb shell settings put system font_scale 1.0
adb logcat -d -b crash | tee crash.txt | head -60
[ -s crash.txt ] && grep -q "$P" crash.txt && BAD=1
echo "RESULT bad=$BAD"; exit $BAD
