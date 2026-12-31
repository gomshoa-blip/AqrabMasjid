"""Google My Maps «Aqrab Masjid» -> site/mosques.json (the list used by the site, Android and iPhone).

Rows from here have "src": "mymaps" and are replaced on every run; all other rows are never touched.
The map must be open to «anyone with the link» (view only).
Run every day by GitHub Actions. Usage: my_maps.py [kml file] [json file]"""
import json, math, re, sys, urllib.request
import xml.etree.ElementTree as ET
MID = "1GOvQWWveoxJjJ8X9bD92xPSJ1tHlcug"
URL = f"https://www.google.com/maps/d/kml?forcekml=1&mid={MID}"
KIND = {"مساجد": "مسجد", "جوامع": "جامع", "مصليات": "مصلى", "مصليات نساء": "مصلى نساء"}
NO_NAME = re.compile(r"^(Point|Line|Polygon|نقطة|النقطة|خط|مضلع)\s*[\d٠-٩]*$", re.I)
NS = "{http://www.opengis.net/kml/2.2}"

def parse(data):
    out = []
    for folder in ET.fromstring(data).iter(NS + "Folder"):
        kind = KIND.get((folder.findtext(NS + "name") or "").strip())
        for p in folder.findall(NS + "Placemark"):
            name = re.sub(r"[\s<>]+", " ", p.findtext(NS + "name") or "").strip()[:80]
            pos = p.findtext(f"{NS}Point/{NS}coordinates")
            if not pos or not name or NO_NAME.match(name): continue
            try: lng, lat = (float(x) for x in pos.strip().split(",")[:2])
            except ValueError: continue
            if not (math.isfinite(lat) and math.isfinite(lng) and abs(lat) <= 90 and abs(lng) <= 180): continue
            row = {"name": name, "lat": round(lat, 6), "lng": round(lng, 6)}
            if kind: row["type"] = kind
            row["src"] = "mymaps"
            out.append(row)
    return out

if __name__ == "__main__":
    kml = sys.argv[1] if len(sys.argv) > 1 else ""
    path = sys.argv[2] if len(sys.argv) > 2 else "site/mosques.json"
    data = open(kml, "rb").read() if kml else urllib.request.urlopen(URL, timeout=60).read()
    if b"<kml" not in data[:500]: sys.exit("Not a map file: is the map open to «anyone with the link»?")
    new = parse(data)
    rows = json.load(open(path, encoding="utf-8"))
    old = [m for m in rows if m.get("src") == "mymaps"]
    # A broken or emptied map must not wipe the list in the apps
    if not new or len(new) < len(old) / 2: sys.exit(f"Map has {len(new)}, list has {len(old)}: file not changed")
    rest = [m for m in rows if m.get("src") != "mymaps"]
    with open(path, "w", encoding="utf-8") as f:
        f.write("[\n" + ",\n".join(json.dumps(m, ensure_ascii=False, separators=(",", ":")) for m in new + rest) + "\n]\n")
    print("my maps", len(new), "before", len(old), "other rows", len(rest))
