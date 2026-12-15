#!/bin/bash
# Quran recitation in the background: start it from the mushaf page, press Home, close the app, look if it goes on.
P=com.aqrabmasjid.app
adb() { timeout 60 "$(which adb)" "$@"; }
pip install -q websocket-client
adb root; sleep 4; adb wait-for-device
adb shell pm grant $P android.permission.POST_NOTIFICATIONS || true
adb shell am force-stop $P; adb logcat -c
adb shell am start -n $P/.QuranActivity; sleep 25
PID=$(adb shell pidof $P | tr -d '\r')
adb forward tcp:9222 localabstract:webview_devtools_remote_$PID
python3 - <<'PY'
import json, urllib.request, websocket
t=[x for x in json.load(urllib.request.urlopen("http://127.0.0.1:9222/json", timeout=20)) if x.get("type")=="page"]
print([x["url"] for x in t])
ws=websocket.create_connection(t[0]["webSocketDebuggerUrl"], timeout=60, suppress_origin=True)
items=",".join("112%03d"%a for a in range(1,5))+",113001b,"+",".join("113%03d"%a for a in range(1,6))+",114001b,"+",".join("114%03d"%a for a in range(1,7))
js="""window.EV=[];window.rcNative=o=>EV.push(o.st+o.key+(o.run?'+':'-'));
AqrabRecite.cmd(JSON.stringify({c:'play',gen:5,items:'%s',at:0,loop:0,until:0,ui:'{}',sur:false,rid:'Alafasy_128kbps',rec:'Test',names:'',base:'https://everyayah.com/data/Alafasy_128kbps/'}));
new Promise(r=>setTimeout(()=>r(EV.join(' ')),12000))"""%items
ws.send(json.dumps({"id":1,"method":"Runtime.evaluate","params":{"expression":js,"awaitPromise":True}}))
print("EVENTS", ws.recv())
PY
look() { adb shell dumpsys media_session | grep -A14 "AqrabRecite" | grep -E "state=Playback|description" | head -2; }
BAD=0
echo "== page open"; look
adb shell input keyevent HOME; sleep 8
echo "== home"; look
T=$(adb shell am stack list | grep -oE "taskId=[0-9]+: $P" | head -1 | grep -oE "[0-9]+" | head -1); echo "task $T"
adb shell am stack remove $T; sleep 3
echo "== app closed"; A=$(look); echo "$A"
adb shell input keyevent SLEEP; sleep 25
echo "== 25 s later, screen off"; B=$(look); echo "$B"
adb shell dumpsys activity services $P | grep -E "ServiceRecord|isForeground" | head
adb shell dumpsys activity activities | grep -c "$P/.QuranActivity"
echo "$B" | grep -qE "state=(PLAYING\()?3" || BAD=1
[ "$(echo "$A" | grep description)" != "$(echo "$B" | grep description)" ] || BAD=1
adb logcat -d -b crash | tail -40
echo "RECITE RESULT bad=$BAD"; exit $BAD
