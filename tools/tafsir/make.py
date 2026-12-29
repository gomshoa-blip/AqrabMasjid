# Makes site/quran/tafsir/<book>/<surah>.json from github.com/spa5k/tafsir_api (texts of QUL, Tarteel). Text is not changed.
# Usage: python3 tools/tafsir/make.py <folder of tafsir_api> <site/quran/tafsir>
# File: {"1": "text", "2": 1, ...}; a number = the same text as that ayah (the book explains these ayahs together)
import json, os, sys
BOOKS = {"kathir": "ar-tafsir-ibn-kathir", "tabari": "ar-tafsir-al-tabari"}
src, out = sys.argv[1:3]
for k, d in BOOKS.items():
    os.makedirs(f"{out}/{k}", exist_ok=True)
    for s in range(1, 115):
        j = json.load(open(f"{src}/tafsir/{d}/{s}.json", encoding="utf-8"))
        rows = j if isinstance(j, list) else j["ayahs"]
        first, m = {}, {}
        for x in sorted(rows, key=lambda x: x["ayah"]):
            t = x["text"].strip()
            if not t: continue
            if t in first: m[str(x["ayah"])] = first[t]
            else: first[t] = x["ayah"]; m[str(x["ayah"])] = t
        json.dump(m, open(f"{out}/{k}/{s}.json", "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
