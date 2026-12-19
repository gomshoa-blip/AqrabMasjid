# Builds site/quran/indopak.json: the IndoPak 15-line mushaf (Quran Foundation mushaf 6), page by page, line by line.
# Run by GitHub Actions (indopak.yml). Needs QF_CLIENT_ID and QF_CLIENT_SECRET (same as tajweed).
# Format = like mushaf.json: {s:[[name, first page]], p:[[0, juz, sura, lines, vk, rub]]}
#   lines: list of words (text line), ["h", sura] (surah title) or ["b"] (basmala). vk: [[words, "s:a"], ...] per line.
import json, os, sys, time, urllib.request
import base64, urllib.parse
ID, SEC = os.environ["QF_CLIENT_ID"].strip(), os.environ["QF_CLIENT_SECRET"].strip()
def token():
    for auth_url, api in (("https://oauth2.quran.foundation", "https://apis.quran.foundation"),):
      for scope in ("content.quran.read", "content"):
        for basic in (True, False):
            body = {"grant_type": "client_credentials", "scope": scope}
            h = {"User-Agent": "AqrabMasjid/1.0", "Content-Type": "application/x-www-form-urlencoded"}
            if basic: h["Authorization"] = "Basic " + base64.b64encode(f"{ID}:{SEC}".encode()).decode()
            else: body.update(client_id=ID, client_secret=SEC)
            try:
                req = urllib.request.Request(auth_url + "/oauth2/token", data=urllib.parse.urlencode(body).encode(), headers=h)
                return api, json.load(urllib.request.urlopen(req, timeout=30))["access_token"]
            except Exception as e: print("token", basic, getattr(e, "code", e))
    sys.exit("no token")
API, TOK = token()
UA = {"User-Agent": "AqrabMasjid/1.0"}
MUSHAF = int(os.environ.get("MUSHAF", "6"))
def get(pg):
    url = (f"{API}/content/api/v4/verses/by_page/{pg}?mushaf={MUSHAF}&words=true&per_page=50"
           "&fields=juz_number,rub_el_hizb_number&word_fields=text_indopak,text_indopak_nastaleeq,line_number,page_number")
    for i in range(5):
        try:
            req = urllib.request.Request(url, headers={**UA, "x-auth-token": TOK, "x-client-id": ID})
            j = json.load(urllib.request.urlopen(req, timeout=60))
            vs = j["verses"]
            tp = (j.get("pagination") or {}).get("total_pages", 1)
            for k in range(2, (tp or 1) + 1):
                req = urllib.request.Request(url + f"&page={k}", headers={**UA, "x-auth-token": TOK, "x-client-id": ID})
                vs += json.load(urllib.request.urlopen(req, timeout=60))["verses"]
            return vs
        except Exception as e:
            if getattr(e, "code", 0) == 404: return []   # after the last page
            print("retry", pg, e); time.sleep(3 + i * 3)
    sys.exit(f"failed page {pg}")
first = get(1)
w0 = first[0]["words"][0]; print("sample word", {k: w0.get(k) for k in ("text_indopak", "text_indopak_nastaleeq", "line_number", "page_number", "char_type_name")})
pages, seen, names, pg = [], set(), {}, 1
while True:
    vs = first if pg == 1 else get(pg)
    if not vs: break
    lines = {}
    for v in vs:
        seen.add(v["verse_key"])
        for w in v["words"]:
            if w.get("page_number") and w["page_number"] != pg: continue
            t = (w.get("text_indopak_nastaleeq") or w.get("text_indopak") or "").strip()
            if not t: continue
            lines.setdefault(w["line_number"], []).append((t, v["verse_key"]))
    nl = max(15, max(lines) if lines else 15)
    out, vk = [], []
    s0, a0 = map(int, vs[0]["verse_key"].split(":"))
    # Empty lines before a surah's first ayah: title, then basmala (not for surah 1 and 9)
    starts = [(int(v["verse_key"].split(":")[0]), min(w["line_number"] for w in v["words"] if w.get("line_number"))) for v in vs if v["verse_key"].endswith(":1")]
    gap = {}
    for s, ln in starts:
        cnt = 0
        for l in range(ln - 1, 0, -1):
            if l in lines: break
            cnt += 1
        if s not in (1, 9) and cnt >= 2: gap[ln - 1] = ["b"]; gap[ln - 2] = ["h", s]
        elif cnt >= 1: gap[ln - 1] = ["h", s]
    for l in range(1, nl + 1):
        if l in lines:
            ws = lines[l]; out.append([t for t, _ in ws]); r = []
            for _, k in ws:
                if r and r[-1][1] == k: r[-1][0] += 1
                else: r.append([1, k])
            vk.append(r)
        elif l in gap: out.append(gap[l]); vk.append([])
    pages.append([0, vs[0]["juz_number"], s0, out, vk, vs[0]["rub_el_hizb_number"]])
    for v in vs:
        if v["verse_key"].endswith(":1"): names.setdefault(int(v["verse_key"].split(":")[0]), pg)
    if pg % 100 == 0: print("page", pg, "ok")
    pg += 1
    if pg > 1000: break
print("pages", len(pages), "ayahs", len(seen))
if len(seen) != 6236: sys.exit(f"only {len(seen)} ayahs")
M = json.load(open("site/quran/mushaf.json", encoding="utf-8"))
S = [[M["s"][i][0], names[i + 1]] for i in range(114)]
B = " ".join(w.get("text_indopak_nastaleeq") or w["text_indopak"] for w in first[0]["words"] if w.get("char_type_name") == "word")
json.dump({"s": S, "b": B, "p": pages}, open("site/quran/indopak.json", "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
# Font check (not saved: the phone downloads it). Prints which address allows the web page (CORS).
for u in ["https://quran.com/fonts/quran/hafs/nastaleeq/indopak/indopak-nastaleeq-waqf-lazim-v4.2.1.woff2",
          "https://static-cdn.tarteel.ai/qul/fonts/nastaleeq/indopak-nastaleeq-waqf-lazim-v4.2.1.woff2",
          "https://verses.quran.foundation/fonts/quran/hafs/nastaleeq/indopak/indopak-nastaleeq-waqf-lazim-v4.2.1.woff2",
          "https://cdn.jsdelivr.net/gh/quran/quran.com-frontend-next@production/public/fonts/quran/hafs/nastaleeq/indopak/indopak-nastaleeq-waqf-lazim-v4.2.1.woff2"]:
    try:
        r = urllib.request.urlopen(urllib.request.Request(u, headers={**UA, "Origin": "https://masjid.gomshoa.com"}), timeout=30)
        print("FONT", r.status, len(r.read()), r.headers.get("access-control-allow-origin"), u)
    except Exception as e: print("FONT fail", getattr(e, "code", e), u)
