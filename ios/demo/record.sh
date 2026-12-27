#!/bin/bash
# Films each scene of the app in the iPhone simulator
ID=$(xcrun simctl list devices available | grep -E "iPhone 1[67] Pro Max \(" | head -n1 | grep -oE "[0-9A-F-]{36}")
xcrun simctl list devices available | grep iPhone
xcrun simctl boot "$ID"; xcrun simctl bootstatus "$ID" -b >/dev/null
xcrun simctl install "$ID" ios/build/Build/Products/Debug-iphonesimulator/AqrabMasjid.app
xcrun simctl privacy "$ID" grant location com.aqrabmasjid.app || true
xcrun simctl location "$ID" set 24.7136,46.6753
xcrun simctl status_bar "$ID" override --time "5:06" --batteryState charged --batteryLevel 100 --wifiBars 3 --cellularBars 4 --cellularMode active
mkdir -p shots
sc() { # name path seconds clock js
  B=$(python3 - "$4" "$5" <<'P'
import sys,base64
s=open('ios/demo/pre.js').read().replace("DEMO_CLOCK",sys.argv[1]).replace("SCENE",sys.argv[2])
print(base64.b64encode(s.encode()).decode())
P
)
  xcrun simctl launch --terminate-running-process --console-pty "$ID" com.aqrabmasjid.app -openPath "$2" -alerts NO -wird_on NO -demo64 "$B" > "shots/$1.txt" 2>&1 &
  xcrun simctl io "$ID" recordVideo --codec h264 --force "shots/$1.mov" & R=$!
  sleep "$3"; kill -INT $R; wait $R
  xcrun simctl terminate "$ID" com.aqrabmasjid.app || true
  ls -la "shots/$1.mov"
}
C="[17,6]"
sc warm "/" 45 "$C" ""
sc main "/" 40 "$C" "await W(4000);tap(\$q('#goNearest .tx b'));"
sc times "/" 45 "$C" "tap(\$q('#modeBtn'));await W(2500);const t=\$q('[data-fold=\"timesSec\"]');await glide(scrollY+t.getBoundingClientRect().top-260,1200);await W(500);tap(t);"
sc services "/" 50 "$C" "tap(\$q('#modeBtn'));await W(1500);await glide(900,5000);"
sc map "/map/" 60 "$C" "await W(12000);const m=[...document.querySelectorAll('.leaflet-marker-icon')].map(e=>{const r=e.getBoundingClientRect();return[Math.hypot(r.x-innerWidth/2,r.y-innerHeight*.42),e]}).filter(x=>x[0]>25).sort((a,b)=>a[0]-b[0])[0];if(m)m[1].click();"
sc quran "/quran/" 60 "$C" "try{go(3,true)}catch(e){};await W(4000);turn(1);await W(3000);turn(1);"
sc baqiyat "/baqiyat/" 45 "$C" "for(let i=0;i<8;i++){\$q('.dk .tapA').click();await W(700)}"
sc qibla "/qibla/" 40 "$C" ""
