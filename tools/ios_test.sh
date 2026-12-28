#!/bin/bash
A=com.aqrabmasjid.app; mkdir -p shots; APP=ios/build/Build/Products/Debug-iphonesimulator/AqrabMasjid.app
xcrun simctl list devices available | grep -E "^--|iPhone" | sed 's/ (.*//' | sort -u | tr '\n' ';'; echo
case $1 in small) R='iPhone SE|iPhone 13 mini|iPhone 16e|iPhone 17e';; normal) R='iPhone 1[5-7] ';; max) R='iPhone 1[5-7] Pro Max|iPhone 1[5-7] Plus';; esac
L=$(xcrun simctl list devices available | grep -E "$R" | tail -n1); ID=$(echo "$L" | grep -oE "[0-9A-F-]{36}")
if [ $1 = small ]; then N=$(xcrun simctl create se3 "iPhone SE (3rd generation)" 2>/dev/null) && { ID=$N; L="SE 3 new"; }; fi
echo "DEVICE $1: $L"; xcrun simctl boot $ID; xcrun simctl bootstatus $ID -b >/dev/null; xcrun simctl install $ID $APP
xcrun simctl location $ID set 24.7136,46.6753; xcrun simctl privacy $ID grant location $A; xcrun simctl privacy $ID grant microphone $A
RUN=$(ls ios/build/Build/Products/*.xctestrun | head -1)
xcodebuild test-without-building -xctestrun "$RUN" -destination "id=$ID" > ui.txt 2>&1; grep -aE "UITEST|Test Case.*(passed|failed)|error:|crashed" ui.txt | cut -c1-300 | head -60
xcrun simctl io $ID screenshot shots/90_end.png >/dev/null 2>&1
cp /tmp/uishots/*.png shots/ 2>/dev/null; ls shots | wc -l
for f in $(ls -t ~/Library/Logs/DiagnosticReports/Aqrab*.ips 2>/dev/null | head -6); do echo "CRASHFILE $f"; python3 - "$f" <<'PY'
import json,sys
t=open(sys.argv[1]).read().split('\n',1)[1];d=json.loads(t)
print('EXC',d.get('exception'),d.get('asi'),d.get('procName'));u=d['usedImages']
for f in (d.get('lastExceptionBacktrace') or [])[:14]: print('  LEB',u[f['imageIndex']].get('name'),f.get('symbol'),f.get('sourceFile'),f.get('sourceLine'))
for th in d['threads']:
    if th.get('triggered'):
        for f in th['frames'][:18]: print('  ',u[f['imageIndex']].get('name'),f.get('symbol'),f.get('sourceFile'),f.get('sourceLine'))
PY
done
python3 - $1 <<'PY'
import glob,io,base64,sys
from PIL import Image,ImageDraw
fs=sorted(glob.glob('shots/*.png'))
for s in range(0,len(fs),10):
    o=Image.new('RGB',(1750,1540))
    for k,f in enumerate(fs[s:s+10]):
        i=Image.open(f).convert('RGB');i.thumbnail((340,740));o.paste(i,(k%5*350,k//5*770+18));ImageDraw.Draw(o).text((k%5*350+3,k//5*770+3),f[6:-4],fill='white')
    b=io.BytesIO();o.save(b,'JPEG',quality=65);print('PIC',f'ios-{sys.argv[1]}-{s//10}',base64.b64encode(b.getvalue()).decode())
PY
