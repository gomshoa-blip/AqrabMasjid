# Run again: push a change here.
# Builds site/quran/tajweed.json: the tajweed rules of each ayah, from the Quran Foundation API.
# Run by GitHub Actions (tajweed.yml). Needs QF_CLIENT_ID and QF_CLIENT_SECRET.
import base64, json, os, re, sys, time, urllib.parse, urllib.request
ID, SEC = os.environ["QF_CLIENT_ID"], os.environ["QF_CLIENT_SECRET"]
UA = {"User-Agent": "AqrabMasjid/1.0"}
def token():
    for scope in ("content.quran.read", "content"):
        req = urllib.request.Request("https://oauth2.quran.foundation/oauth2/token",
            data=urllib.parse.urlencode({"grant_type": "client_credentials", "scope": scope}).encode(),
            headers={**UA, "Content-Type": "application/x-www-form-urlencoded",
                     "Authorization": "Basic " + base64.b64encode(f"{ID}:{SEC}".encode()).decode()})
        try: return json.load(urllib.request.urlopen(req, timeout=30))["access_token"]
        except urllib.error.HTTPError as e: print("token", scope, e.code, e.read()[:200])
    sys.exit("no token")
TOK = token()
def get(ch):
    url = f"https://apis.quran.foundation/content/api/v4/quran/verses/uthmani_tajweed?chapter_number={ch}"
    for i in range(4):
        try:
            req = urllib.request.Request(url, headers={**UA, "x-auth-token": TOK, "x-client-id": ID})
            return json.load(urllib.request.urlopen(req, timeout=60))["verses"]
        except Exception as e: print("retry", ch, e); time.sleep(3 + i * 3)
    sys.exit(f"failed surah {ch}")
TOKRE = re.compile(r'<tajweed class=["\']?([a-z_]+)["\']?>(.*?)</tajweed>|<span[^>]*>.*?</span>|([^<]+)', re.S)
out, seen = {}, set()
for ch in range(1, 115):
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
    print("surah", ch, "ok")
json.dump(out, open("site/quran/tajweed.json", "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
print("ayahs", len(out), "classes", sorted(seen))
