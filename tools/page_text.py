"""Test helper: prints the text of the page open in the app (debug build), read through the WebView debug port."""
import json, re, subprocess, sys, urllib.request
import websocket  # pip install websocket-client
socks = re.findall(r"@(webview_devtools_remote_\d+)", subprocess.run(["adb", "shell", "cat", "/proc/net/unix"], capture_output=True, text=True).stdout)
if not socks: sys.exit("no web page open")
subprocess.run(["adb", "forward", "tcp:9333", "localabstract:" + socks[-1]], check=True, capture_output=True)
pages = [p for p in json.load(urllib.request.urlopen("http://127.0.0.1:9333/json", timeout=10)) if p.get("type") == "page"]
ws = websocket.create_connection(pages[0]["webSocketDebuggerUrl"], suppress_origin=True, timeout=15)
js = """JSON.stringify({u:location.href, fonts:[...document.fonts].filter(f=>/^QCF4/.test(f.family)&&f.status==='loaded').map(f=>f.family),
 lines:document.querySelectorAll('#sheet *').length, msg:(document.getElementById('msg')||{style:{}}).style.display, t:document.body.innerText.slice(0,200)})"""
ws.send(json.dumps({"id": 1, "method": "Runtime.evaluate", "params": {"expression": js}}))
while True:
    m = json.loads(ws.recv())
    if m.get("id") == 1: print("".join(c for c in m["result"]["result"].get("value", str(m)) if ord(c) < 0xD800)); break
