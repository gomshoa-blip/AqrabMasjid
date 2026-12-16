mkdir -p shots; P=com.aqrabmasjid.app
adb root; sleep 4
adb shell wm size 1080x2340; adb shell wm density 480
adb shell am start -n $P/.MainActivity; sleep 40
for i in 1 2 3 4 5 6 7 8 9 10 11 12 13; do
  adb exec-out screencap -p > shots/tour.png
  adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb shell cat /sdcard/w.xml > shots/w.xml
  grep -qE 'radioPlay' shots/w.xml && ! grep -qE "تخط|Skip" shots/w.xml && break
  XY=$(python3 - <<'P'
import re
s=open('shots/w.xml').read()
m=re.search(r'text="(?:تخط|Skip)[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s)
if m: a,b,c,d=map(int,m.groups()); print((a+c)//2,(b+d)//2)
P
)
  [ -n "$XY" ] && adb shell input tap $XY || adb shell input keyevent 4
  sleep 4
done
adb exec-out screencap -p > shots/main.png
XY=$(python3 - <<'P'
import re
s=open('shots/w.xml').read()
m=re.search(r'radioPlay"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s)
if m: a,b,c,d=map(int,m.groups()); print((a+c)//2,(b+d)//2)
P
)
adb shell input tap $XY; sleep 2; adb exec-out screencap -p > shots/connecting.png
sleep 12; adb exec-out screencap -p > shots/playing.png
true
