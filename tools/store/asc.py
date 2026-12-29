"""TEMP: App Store Connect. MODE=look only reads. MODE=upload makes the 1.6 page if needed and adds the Arabic video. Never sends for review."""
import os,time,json,hashlib,jwt,requests
def tok():
    n=int(time.time()); return jwt.encode({"iss":os.environ["ISS"],"iat":n,"exp":n+900,"aud":"appstoreconnect-v1"},os.environ["P8"],algorithm="ES256",headers={"kid":os.environ["KID"]})
B="https://api.appstoreconnect.apple.com/v1/"
def call(m,p,**k):
    r=requests.request(m,p if p.startswith("http") else B+p,headers={"Authorization":"Bearer "+tok()},timeout=60,**k)
    if r.status_code>=300: print("FAIL",m,p,r.status_code,r.text[:900]); raise SystemExit(1)
    return r.json() if r.text else {}
app=call("GET","apps?filter[bundleId]=com.aqrabmasjid.app")["data"][0]["id"]
vs=call("GET",f"apps/{app}/appStoreVersions?filter[platform]=IOS&limit=5")["data"]
for v in vs: a=v["attributes"]; print("VERSION",a["versionString"],a.get("appVersionState") or a.get("appStoreState"),a["releaseType"],a["createdDate"])
def locs(v):
    return call("GET",f"appStoreVersions/{v}/appStoreVersionLocalizations?limit=50")["data"]
def show(v):
    for l in locs(v):
        ps=call("GET",f"appStoreVersionLocalizations/{l['id']}/appPreviewSets?include=appPreviews&limit=20")
        ss=call("GET",f"appStoreVersionLocalizations/{l['id']}/appScreenshotSets?limit=20")["data"]
        print("PAGE",l["attributes"]["locale"],"video",[(p["attributes"]["fileName"],(p["attributes"].get("assetDeliveryState") or {}).get("state")) for p in ps.get("included",[])],"pictures",[x["attributes"]["screenshotDisplayType"] for x in ss])
ED=("PREPARE_FOR_SUBMISSION","DEVELOPER_REJECTED","REJECTED","METADATA_REJECTED")
ed=[v for v in vs if (v["attributes"].get("appVersionState") or v["attributes"].get("appStoreState")) in ED]
show((ed or vs)[0]["id"])
if os.environ["MODE"]!="upload": raise SystemExit
if ed: v=ed[0]; print("USE page",v["attributes"]["versionString"])
else:
    v=call("POST","appStoreVersions",json={"data":{"type":"appStoreVersions","attributes":{"platform":"IOS","versionString":"1.6"},"relationships":{"app":{"data":{"type":"apps","id":app}}}}})["data"]; print("MADE page 1.6"); time.sleep(15)
l=[x for x in locs(v["id"]) if x["attributes"]["locale"].startswith("ar")][0]["id"]
sets=call("GET",f"appStoreVersionLocalizations/{l}/appPreviewSets")["data"]
s=[x for x in sets if x["attributes"]["previewType"]=="IPHONE_67"]
s=s[0] if s else call("POST","appPreviewSets",json={"data":{"type":"appPreviewSets","attributes":{"previewType":"IPHONE_67"},"relationships":{"appStoreVersionLocalization":{"data":{"type":"appStoreVersionLocalizations","id":l}}}}})["data"]
f=open("tools/store/video.mp4","rb").read(); name="AqrabMasjid_video_ar.mp4"
p=call("POST","appPreviews",json={"data":{"type":"appPreviews","attributes":{"fileName":name,"fileSize":len(f),"mimeType":"video/mp4","previewFrameTimeCode":"00:00:01:00"},"relationships":{"appPreviewSet":{"data":{"type":"appPreviewSets","id":s["id"]}}}}})["data"]
for o in p["attributes"]["uploadOperations"]:
    r=requests.request(o["method"],o["url"],headers={h["name"]:h["value"] for h in o["requestHeaders"]},data=f[o["offset"]:o["offset"]+o["length"]],timeout=300); print("part",r.status_code); r.raise_for_status()
call("PATCH","appPreviews/"+p["id"],json={"data":{"type":"appPreviews","id":p["id"],"attributes":{"uploaded":True,"sourceFileChecksum":hashlib.md5(f).hexdigest()}}})
for _ in range(60):
    a=call("GET","appPreviews/"+p["id"])["data"]["attributes"]; st=a.get("videoDeliveryState") or a.get("assetDeliveryState"); print("STATE",json.dumps(st)[:400])
    if st.get("state") in ("COMPLETE","FAILED"): break
    time.sleep(20)
show(v["id"])
