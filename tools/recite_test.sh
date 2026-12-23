#!/bin/bash
# Quran recitation in the background: start it from the mushaf page, press Home, close the app, look if it goes on.
P=com.aqrabmasjid.app
adb() { timeout 60 "$(which adb)" "$@"; }
pip install -q websocket-client
adb shell am start -n $P/.MainActivity >/dev/null; sleep 25
adb root; sleep 5; adb wait-for-device
# Open the mushaf with no internet first: the app then shows the page that is inside it (this version, not the live site)
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 6
adb shell am force-stop $P; adb shell am start -n $P/.QuranActivity >/dev/null; sleep 20
adb shell cmd connectivity airplane-mode disable; adb shell svc wifi enable; adb shell svc data enable; sleep 25
adb shell am start -n $P/.QuranActivity >/dev/null; sleep 5
python3 - <<'PY'
import json, time, urllib.request, websocket
import subprocess
def pages():
    # the emulator is slow: the page can need a minute
    pid=subprocess.run(["adb","shell","pidof","com.aqrabmasjid.app"],capture_output=True,text=True).stdout.split()
    if not pid: return []
    subprocess.run(["adb","forward","tcp:9222","localabstract:webview_devtools_remote_"+pid[0]],capture_output=True)
    try: return [x for x in json.load(urllib.request.urlopen("http://127.0.0.1:9222/json", timeout=20)) if x.get("type")=="page"]
    except Exception as e: print("wait", e); return []
t=[]
for _ in range(15):
    t=[x for x in pages() if "quran" in x["url"]]
    if t: break
    time.sleep(8)
print([x["url"] for x in t])
ws=websocket.create_connection(t[0]["webSocketDebuggerUrl"], timeout=60, suppress_origin=True)
def ev(js):
    ws.send(json.dumps({"id":1,"method":"Runtime.evaluate","params":{"expression":js,"returnByValue":True}}))
    while True:
        m=json.loads(ws.recv())
        if m.get("id")==1: return m["result"]["result"].get("value", m["result"])
print("new page", ev("typeof natPlay+' '+!!D+' '+(player instanceof HTMLAudioElement)"))
ev("playAyah('112:1')")
for i in range(6):
    time.sleep(3); print("PAGE", ev("JSON.stringify({cur,basmala,page,run:player._run,t:player.currentTime,d:player.duration})"))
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
