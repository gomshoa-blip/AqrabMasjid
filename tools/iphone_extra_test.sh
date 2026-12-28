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
go alerts_ar 20
go alerts_hijri_phone 20 -AppleLocale "ar_SA@calendar=islamic-umalqura" -AppleLanguages "(ar)"
go alerts_buddhist 20 -AppleLocale "en_TH@calendar=buddhist"
go alerts_en 20 -tdjs "localStorage.setItem('lang','en');location.reload()"
go alerts_ur 20 -tdjs "localStorage.setItem('lang','ur');location.reload()"
go alerts_off 20 -tdjs "localStorage.setItem('lang','ar');localStorage.setItem('notif','0');location.reload()"
go alerts_on 20 -tdjs "localStorage.setItem('notif','1');location.reload()"
go alert_app_open 20 -tdalert YES
go radio 30 -tdjs "document.getElementById('rPlay').click();return 'play'"
go radio_fast 30 -tdjs "for(let i=0;i<9;i++)setTimeout(()=>document.getElementById('rPlay').click(),i*250);return 'x9'"
BG=26 go radio_background 40 -tdjs "document.getElementById('rPlay').click();return 'play'"
go radio_record 25 -tdjs "document.getElementById('rPlay').click();return 1@@return 2@@return 3@@document.getElementById('rRec').click();return 'rec'@@return 4@@return 5@@document.getElementById('rRec').click();return 'stop'"
go quran 60 -openPath /quran/ -tdjs "var b=document.getElementById('bPlay');b.click();return b.innerText@@return [...document.querySelectorAll('button')].filter(b=>b.offsetParent).map(b=>b.id+':'+b.innerText).join(' ').slice(0,300)@@var b=[...document.querySelectorAll('[data-q=play]')].find(b=>b.offsetParent);if(b)b.click();return !!b"
BG=34 go quran_background 60 -openPath /quran/ -tdjs "var b=document.getElementById('bPlay');b.click();return b.innerText@@var b=[...document.querySelectorAll('[data-q=play]')].find(b=>b.offsetParent);if(b)b.click();return !!b"
URL="aqrabmasjid://go?mode=qibla" go link_qibla 25
URL="aqrabmasjid://go?mode=radio" go link_radio 25
URL="aqrabmasjid://go?mode=car" go link_mosque 25
xcrun simctl privacy $ID revoke location $A; go no_location 20 -tdjs "return document.body.innerText.slice(0,200)"
xcrun simctl privacy $ID reset location $A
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
