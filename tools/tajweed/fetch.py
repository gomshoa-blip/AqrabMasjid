# Run again: push a change here.
# Builds site/quran/tajweed.json: the tajweed rules of each ayah, from the Quran Foundation API.
# Run by GitHub Actions (tajweed.yml). Needs QF_CLIENT_ID and QF_CLIENT_SECRET.
import base64, json, os, re, sys, time, urllib.parse, urllib.request
ID, SEC = os.environ["QF_CLIENT_ID"].strip(), os.environ["QF_CLIENT_SECRET"].strip()
API = "https://apis.quran.foundation"
UA = {"User-Agent": "AqrabMasjid/1.0"}
def token():
    # Production first, then prelive (new keys may be test keys). Basic auth, then secret in the body.
    global API
    for env, auth_url, api in (("prod", "https://oauth2.quran.foundation", "https://apis.quran.foundation"),
                               ("prelive", "https://prelive-oauth2.quran.foundation", "https://apis-prelive.quran.foundation")):
        for scope in ("content.quran.read", "content"):
            for basic in (True, False):
                body = {"grant_type": "client_credentials", "scope": scope}
                h = {**UA, "Content-Type": "application/x-www-form-urlencoded"}
                if basic: h["Authorization"] = "Basic " + base64.b64encode(f"{ID}:{SEC}".encode()).decode()
                else: body.update(client_id=ID, client_secret=SEC)
                req = urllib.request.Request(auth_url + "/oauth2/token", data=urllib.parse.urlencode(body).encode(), headers=h)
                try:
                    t = json.load(urllib.request.urlopen(req, timeout=30))["access_token"]; API = api
                    print("token ok:", env, scope, "basic" if basic else "body"); return t
                except Exception as e: print("token", env, scope, basic, getattr(e, "code", e))
    print("id length", len(ID), "secret length", len(SEC)); sys.exit("no token")
TOK = token()
def get(pg):
    url = f"{API}/content/api/v4/quran/verses/uthmani_tajweed?page_number={pg}"
    for i in range(4):
        try:
            req = urllib.request.Request(url, headers={**UA, "x-auth-token": TOK, "x-client-id": ID})
            return json.load(urllib.request.urlopen(req, timeout=60))["verses"]
        except Exception as e: print("retry", ch, e); time.sleep(3 + i * 3)
    sys.exit(f"failed surah {ch}")
TOKRE = re.compile(r'<tajweed class=["\']?([a-z_]+)["\']?>(.*?)</tajweed>|<span[^>]*>.*?</span>|([^<]+)', re.S)
out, seen = {}, set()
for ch in range(1, 605):   # one mushaf page per call (a surah call returns only part)
    for v in get(ch):
        words, cur, rules = [], "", []   # rules: [class, word index]
        for m in TOKRE.finditer(v["text_uthmani_tajweed"]):
            cls, inner, plain = m.groups()
            if cls:
                seen.add(cls); rules.append([cls, len(words)]); cur += inner
            elif plain is not None:
                parts = plain.split(" ")
                for j, p in enumerate(parts):
                    if j: 
                        if cur.strip(): words.append(cur.strip())
                        cur = ""
                    cur += p
        if cur.strip(): words.append(cur.strip())
        r, done = [], set()
        for cls, wi in rules:
            k = (cls, wi)
            if k in done or wi >= len(words): continue
            done.add(k); r.append([cls, words[wi]])
        out[v["verse_key"]] = r
    if ch % 100 == 0: print("page", ch, "ok")
if len(out) != 6236: sys.exit(f"only {len(out)} ayahs")
json.dump(out, open("site/quran/tajweed.json", "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
print("ayahs", len(out), "classes", sorted(seen))
