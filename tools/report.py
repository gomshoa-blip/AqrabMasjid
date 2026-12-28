import glob,io,base64,collections,subprocess,xml.etree.ElementTree as E
from PIL import Image,ImageDraw
r=E.parse(glob.glob('art/lint/**/*.xml',recursive=True)[0]).getroot()
for k,v in sorted(collections.Counter((i.get('severity'),i.get('id')) for i in r).items(),key=lambda x:(x[0][0],-x[1])):print('LINT',v,*k)
for i in r:
    if i.get('severity') in('Error','Fatal') or i.get('id') in('WakelockTimeout','Wakelock','StaticFieldLeak','SetJavaScriptEnabled','UnspecifiedRegisterReceiverFlag','MissingPermission','NewApi','ForegroundServiceType','BatteryLife','ExportedService','ExportedReceiver','DefaultLocale'):
        l=i.find('location');print('LINTX',i.get('id'),l.get('file').split('/')[-1],l.get('line'),i.get('message')[:160])
for u in open('tools/urls.txt').read().split():
    p=subprocess.run(['curl','-sL','-m','12','-o','/dev/null','-A','Mozilla/5.0 (Linux; Android 14) Chrome/120 Mobile','-r','0-20000','-w','%{http_code} %{content_type} %{size_download}',u],capture_output=True,text=True);print('URL',p.stdout,u)
for d in sorted(glob.glob('art/tour-*')):
    fs=sorted(glob.glob(d+'/*.png'));n=0
    for s in range(0,len(fs),12):
        W=300;ims=[]
        for f in fs[s:s+12]:
            try:i=Image.open(f).convert('RGB')
            except Exception:continue
            i.thumbnail((W,560));t=Image.new('RGB',(W,580),'gray');t.paste(i,(0,20));ImageDraw.Draw(t).text((3,4),f.split('/')[-1],fill='white');ims.append(t)
        o=Image.new('RGB',(W*6,580*2))
        for k,t in enumerate(ims):o.paste(t,(k%6*W,k//6*580))
        b=io.BytesIO();o.save(b,'JPEG',quality=60);print('PIC',d.split('/')[-1],n,base64.b64encode(b.getvalue()).decode());n+=1
