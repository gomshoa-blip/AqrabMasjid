"""Adds Saudi mosques from the free Overture Maps places data to site/mosques.json.

OpenStreetMap misses many mosques (example: جامع عثمان الرشيد, Dhahrat Laban, Riyadh).
Licence of this data (CDLA-Permissive 2.0 and similar) allows saving and showing it. Not Google data.
Rows from here have "src": "open" and are replaced on every run; our reviewed rows are never touched.
Run: GitHub > Actions > «Open mosques data». Usage: open_mosques.py RELEASE [file]"""
import json, math, re, sys, duckdb
rel, path = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else "site/mosques.json")
WORD = re.compile(r"مسجد|جامع|مصل[ىي]|mosque|masjid|masjed|\bjam[ei]+a?\b|musall?a", re.I)
START = re.compile(r"^\s*(ال)?(مسجد|جامع|مصل[ىي])(\s|$)")
# Not a place to pray: shops, schools, contractors, university (جامعة) ...
BAD = re.compile(r"جامعة|جامعه|مقاول|مؤسسة|مؤسسه|شركة|شركه|محل |مغسلة|مغسله|سجاد|فرش|حلقات|حلقة|مدرسة|مدرسه|متجر|متون|قناة|إذاعة|صيدلية|مطعم|بقالة"
                 r"|university|school|company|carpet|store|shop|restaurant|hotel|church|temple", re.I)
c = duckdb.connect()
c.sql("install httpfs; load httpfs; set s3_region='us-west-2'")
src = f"read_parquet('s3://overturemaps-us-west-2/release/{rel}/theme=places/type=place/*', hive_partitioning=1)"
rows = c.sql(f"""select names.primary, bbox.ymin, bbox.xmin, confidence, to_json(taxonomy)::varchar, operating_status
  from {src} where bbox.xmin between 34 and 56 and bbox.ymin between 16 and 33 and addresses[1].country = 'SA'
  and (to_json(taxonomy)::varchar ilike '%muslim_place%' or to_json(taxonomy)::varchar ilike '%mosque%'
       or regexp_matches(names.primary, 'مسجد|جامع |مصلى'))""").fetchall()
def dist(a, b, x, y): return math.hypot((a - x) * 111.2, (b - y) * 111.2 * math.cos(math.radians(a)))
found = []
for n, la, lo, conf, tax, st in rows:
    n = re.sub(r"\s+", " ", n or "").strip()
    muslim = "muslim_place" in (tax or "") or "mosque" in (tax or "")
    if not n or len(n) > 70 or BAD.search(n) or "closed" in (st or ""): continue
    if not (WORD.search(n) if muslim else START.search(n)): continue
    if (conf or 0) < 0.5: continue
    found.append((conf, n, round(la, 5), round(lo, 5)))
found.sort(key=lambda r: (-r[0], r[1]))
ours = [m for m in json.load(open(path, encoding="utf-8")) if m.get("src") != "open"]
grid, out = {}, []
def near(la, lo):
    y, x = int(la * 100), int(lo * 100)
    return any(dist(la, lo, a, b) < 0.06 for i in (-1, 0, 1) for j in (-1, 0, 1) for a, b in grid.get((y + i, x + j), []))
for m in ours: grid.setdefault((int(m["lat"] * 100), int(m["lng"] * 100)), []).append((m["lat"], m["lng"]))
for _, n, la, lo in found:
    if near(la, lo): continue
    grid.setdefault((int(la * 100), int(lo * 100)), []).append((la, lo))
    out.append({"name": n, "lat": la, "lng": lo, "src": "open"})
out.sort(key=lambda m: (m["lat"], m["lng"]))
if len(out) < 1000: sys.exit(f"Only {len(out)} found, file not changed")
with open(path, "w", encoding="utf-8") as f:
    f.write("[\n" + ",\n".join(json.dumps(m, ensure_ascii=False, separators=(",", ":")) for m in ours + out) + "\n]\n")
print("rows", len(rows), "open", len(out), "ours", len(ours))
