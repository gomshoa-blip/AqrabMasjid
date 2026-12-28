#!/bin/bash
A=com.aqrabmasjid.app; mkdir -p shots; APP=ios/build/Build/Products/Debug-iphonesimulator/AqrabMasjid.app
xcrun simctl list runtimes | grep iOS
ID=$(xcrun simctl list devices available | grep -E "iPhone 1[5-7] \(" | { [ "$1" = old ] && head -n1 || tail -n1; } | grep -oE "[0-9A-F-]{36}")
xcrun simctl boot $ID; xcrun simctl bootstatus $ID -b >/dev/null; xcrun simctl list devices booted | grep iPhone
xcrun simctl location $ID set 24.7136,46.6753
RUN=$(ls ios/build/Build/Products/*.xctestrun | head -1)
xcodebuild test-without-building -xctestrun "$RUN" -destination "id=$ID" > ui.txt 2>&1; grep -aE "UITEST|Test Case.*(passed|failed)|error:" ui.txt | cut -c1-600 | head -30
k=0
go() { # name secs args...
  k=$((k+1)); N=$1; T=$2; shift 2; echo "=== $N"
  xcrun simctl launch --terminate-running-process --console-pty $ID $A -td $T "$@" > o.txt 2>&1 & P=$!
  [ -n "$BG" ] && { sleep $BG; xcrun simctl launch $ID com.apple.Preferences >/dev/null; }
  [ -n "$URL" ] && { sleep 20; xcrun simctl openurl $ID "$URL"; }
  for i in $(seq 1 $((T/2+40))); do sleep 2; grep -aq "TD END" o.txt && break; kill -0 $P 2>/dev/null || { echo "APP ENDED EARLY"; break; }; done
  xcrun simctl io $ID screenshot shots/$(printf %02d $k)_$N.png >/dev/null 2>&1
  grep -aE "^(TD|PAGE|Fatal|.*\*\*\*)" o.txt | cut -c1-330; grep -aq "TD END" o.txt || { echo "NO END"; tail -4 o.txt | cut -c1-300; }; xcrun simctl terminate $ID $A 2>/dev/null; }
go skip 20 -tdjs "document.querySelector('#wGo,#welGo')?.click();localStorage.setItem('lang','en');location.reload()"
go en_later 40
go ur 40 -tdjs "localStorage.setItem('lang','ur');location.reload()"
go ar_cal 40 -tdcal YES -tdjs "localStorage.setItem('lang','ar');location.reload()"
R="[...document.querySelectorAll('button')].filter(b=>b.offsetParent&&b.innerText.trim()=='لاحقًا').forEach(b=>b.click());"
J="$R document.getElementById('bPlay').click();return 1@@$R var b=document.querySelector('[data-start]');if(b)b.click();return !!b@@$R return document.getElementById('abar').innerText.slice(0,80)"
go quran 50 -openPath /quran/ -tdjs "$J"
BG=34 go quran_background 60 -openPath /quran/ -tdjs "$J"
for C in islamic-umalqura buddhist; do
  xcrun simctl spawn $ID defaults write -g AppleLocale "ar_SA@calendar=$C"; xcrun simctl shutdown $ID; xcrun simctl boot $ID; xcrun simctl bootstatus $ID -b >/dev/null; xcrun simctl location $ID set 24.7136,46.6753
  go sys_$C 40 -tdcal YES
done
cp /tmp/uishots/*.png shots/ 2>/dev/null
for f in $(ls -t ~/Library/Logs/DiagnosticReports/Aqrab*.ips 2>/dev/null | head -6); do echo "CRASHFILE $f"; head -c 6000 "$f"; done
python3 - $1 <<'PY'
import glob,io,base64,sys
from PIL import Image,ImageDraw
fs=sorted(glob.glob('shots/*.png'))
for s in range(0,len(fs),10):
    o=Image.new('RGB',(1500,1340))
    for k,f in enumerate(fs[s:s+10]):
        i=Image.open(f).convert('RGB');i.thumbnail((290,640));o.paste(i,(k%5*300,k//5*670+18));ImageDraw.Draw(o).text((k%5*300+3,k//5*670+3),f[6:-4],fill='white')
    b=io.BytesIO();o.save(b,'JPEG',quality=60);print('PIC',f'x-{sys.argv[1]}-{s//10}',base64.b64encode(b.getvalue()).decode())
PY
