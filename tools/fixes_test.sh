#!/bin/bash
# Run by the "Crash test (emulator)" action (only = fixes, debug build, Android 16): the fixes of 28 Dec 2026.
P=com.aqrabmasjid.app; mkdir -p shots; BAD=0
pip install -q pillow websocket-client 2>/dev/null || pip install -q --break-system-packages pillow websocket-client
source <(sed -n '/^shot() {/,/^down() {/p' tools/settings_test.sh)
ok() { echo "OK $1"; }; fail() { echo "FAIL $1"; BAD=1; }
crash() { adb logcat -d -b crash > c.txt; if grep -q "Process: $P" c.txt; then fail "crash: $1"; cut -c1-200 c.txt | head -40; else ok "no crash: $1"; fi; adb logcat -b crash -c; }
prefs() {
  adb shell am force-stop $P; adb shell mkdir -p /data/data/$P/shared_prefs
  printf '<?xml version="1.0" encoding="utf-8"?><map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="country">SA</string><string name="city_ar">الرياض</string><string name="city_en">Riyadh</string><string name="city_lat">24.7136</string><string name="city_lng">46.6753</string><string name="lang">%s</string></map>' $1 > aqrab.xml
  printf '<?xml version="1.0" encoding="utf-8"?><map><boolean name="tourDone" value="true"/><boolean name="drive" value="false"/></map>' > ui.xml
  adb push aqrab.xml /data/data/$P/shared_prefs/aqrab.xml >/dev/null; adb push ui.xml /data/data/$P/shared_prefs/ui.xml >/dev/null
  U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
}
page() { python3 - "$1" <<'PY'
import json,re,subprocess,sys,urllib.request,websocket
s=re.findall(r"@(webview_devtools_remote_\d+)",subprocess.run(["adb","shell","cat","/proc/net/unix"],capture_output=True,text=True).stdout)
if not s: sys.exit("no web page open")
subprocess.run(["adb","forward","tcp:9333","localabstract:"+s[-1]],check=True,capture_output=True)
g=[p for p in json.load(urllib.request.urlopen("http://127.0.0.1:9333/json",timeout=10)) if p.get("type")=="page"]
w=websocket.create_connection(g[0]["webSocketDebuggerUrl"],suppress_origin=True,timeout=60)
w.send(json.dumps({"id":1,"method":"Runtime.evaluate","params":{"expression":sys.argv[1],"awaitPromise":True}}))
while True:
    m=json.loads(w.recv())
    if m.get("id")==1: print("page:",str(m.get("result"))[:200]); break
PY
}
top() { adb shell dumpsys activity activities | grep -m1 topResumedActivity; }
mic() { adb shell dumpsys activity services $P | grep -q "ServiceRecord.*BaqiyatService"; }
adb root; sleep 5; adb wait-for-device; adb shell settings put global hide_error_dialogs 1; adb emu geo fix 46.6753 24.7136
adb shell cmd alarm set-timezone Asia/Riyadh; adb shell appops set $P SCHEDULE_EXACT_ALARM allow; adb logcat -G 8M; adb logcat -b crash -c

echo "== 6. City name in Urdu"
prefs ur; adb shell am start -n $P/.MainActivity >/dev/null; sleep 25; dump
grep -q "Riyadh" w.xml && ! grep -q "Riyad گھنٹے" w.xml && ok "city Riyadh" || fail "city name"; shot 6_city

echo "== 1. Radio bar"
prefs ar; adb shell am start -n $P/.MainActivity >/dev/null; sleep 15
tap "تشغيل الإذاعة"; sleep 10; tap "كل الخدمات"; sleep 3; adb shell input swipe 540 1700 540 700 500; sleep 3; dump; shot 1_bar
XY=$(python3 - <<'PY'
import re
t=open('w.xml',encoding='utf-8').read(); H=0
for m in re.finditer(r'<node [^>]*>',t):
    n=m.group(0); a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()); H=max(H,d)
    if 'content-desc="إيقاف الإذاعة"' in n and b>H*0.7: print(540,(b+d)//2); break
PY
)
[ -n "$XY" ] && { adb shell input tap $XY; sleep 4; shot 1_after; crash "tap the radio bar"; adb shell pidof $P >/dev/null && ok "app is open" || fail "app closed"; } || fail "radio bar not found"

echo "== 4. Iftar dua: Ramadan 10 Feb 2027, then the same alert on a normal day"
adb shell settings put global auto_time 0; adb shell am force-stop $P
for D in 021017452027.00 122817152026.00; do
  adb shell date $D >/dev/null; NOW=$(adb shell date +%s | tr -d '\r')
  adb shell am broadcast -n $P/.AlarmReceiver --esa evs "adhan\|MAGHRIB\|${NOW}000\|$((NOW+600))000" >/dev/null; sleep 5
  adb exec-out screencap -p > /dev/null; shot 4_pop_$D
  adb shell cmd statusbar expand-notifications; sleep 3; shot 4_open_$D; dump; adb shell cmd statusbar collapse
  adb shell dumpsys notification --noredact | grep -q "ذهب الظمأ" && F=1 || F=0
  [ $D = 021017452027.00 ] && W=1 || W=0; [ $F = $W ] && ok "iftar dua $D: $F" || fail "iftar dua $D: $F"
  adb shell cmd notification cancel_all 2>/dev/null; sleep 65
done
crash "iftar"
adb shell settings put global auto_time 1; adb shell date $(date +%m%d%H%M%Y.%S) >/dev/null

echo "== 2 and 3. Dhikr mic on and off fast, then with the page in the background"
prefs ar; adb shell pm grant $P android.permission.RECORD_AUDIO; adb shell am start -n $P/.BaqiyatActivity >/dev/null; sleep 20
page "(async()=>{for(let i=0;i<40;i++){AndroidSpeech.start('ar-SA');if(i%3)await new Promise(r=>setTimeout(r,i*12));AndroidSpeech.stop();if(i%2)await new Promise(r=>setTimeout(r,i*9));}return 'done'})()"
sleep 12; crash "mic on and off 40 times"; mic && fail "mic service still on after stop" || ok "mic service is off"
for i in 1 2 3 4 5; do page "AndroidSpeech.start('ar-SA')"; sleep 1; mic && ok "mic on ($i)" || fail "mic not on ($i)"
  adb shell input keyevent HOME; sleep 4; adb shell am start -n $P/.BaqiyatActivity >/dev/null; sleep 2; page "AndroidSpeech.stop()"; sleep 1; done
sleep 12; crash "mic in the background"

echo "== 5. Back button with the mic on (Android $(adb shell getprop ro.build.version.sdk | tr -d '\r'))"
page "AndroidSpeech.start('ar-SA')"; sleep 3; adb shell input keyevent BACK; sleep 4; top
top | grep -q MainActivity && ok "main screen" || fail "not the main screen"; mic && ok "mic keeps counting" || fail "mic stopped"; shot 5_back
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity >/dev/null; sleep 10; adb shell am start -n $P/.BaqiyatActivity >/dev/null; sleep 8; adb shell input keyevent BACK; sleep 3
top | grep -q MainActivity && ok "mic off: back closes the page" || fail "mic off: back"
crash "back"

echo "FIXES RESULT bad=$BAD"; exit $BAD
