"""Our own mosque list (site/mosques.json) -> site/mosques.kml for Google My Maps.
Fields: name, lat, lng, type (مسجد / جامع / مصلى / مصلى نساء), women, parking, stroller.
Run by GitHub Actions every time mosques.json changes."""
import json, html, sys
src = sys.argv[1] if len(sys.argv) > 1 else "site/mosques.json"
out = sys.argv[2] if len(sys.argv) > 2 else "site/mosques.kml"
# Only our reviewed rows: My Maps can not take thousands of places, and already has its own
data = [m for m in json.load(open(src, encoding="utf-8")) if m.get("src") not in ("open", "mymaps")]
def kind(t, n):
    s = (t or "") + " " + (n or "")
    if "نساء" in s or "women" in s.lower(): return "مصلى نساء"
    if "مصلى" in s or "room" in s.lower(): return "مصلى"
    if "جامع" in s or "jami" in s.lower(): return "جامع"
    return "مسجد"
groups = {}
for m in data:
    try: lat, lng = float(m["lat"]), float(m["lng"])
    except Exception: continue
    groups.setdefault(kind(m.get("type"), m.get("name")), []).append((m, lat, lng))
yes = lambda k, m, t: t if m.get(k) is True else None
parts = ['<?xml version="1.0" encoding="UTF-8"?>', '<kml xmlns="http://www.opengis.net/kml/2.2"><Document>',
         '<name>أقرب مسجد - قائمتنا</name>']
for g in ["مسجد", "جامع", "مصلى", "مصلى نساء"]:
    if g not in groups: continue
    parts.append(f"<Folder><name>{g}</name>")
    for m, lat, lng in groups[g]:
        info = [x for x in (yes("women", m, "يوجد مصلى نساء"), yes("parking", m, "مواقف"), yes("stroller", m, "مدخل عربات")) if x]
        if m.get("desc"): info.insert(0, str(m["desc"]))
        parts.append("<Placemark><name>%s</name><description>%s</description><Point><coordinates>%.6f,%.6f,0</coordinates></Point></Placemark>"
                     % (html.escape(m.get("name") or g), html.escape(" · ".join([g] + info)), lng, lat))
    parts.append("</Folder>")
parts.append("</Document></kml>")
open(out, "w", encoding="utf-8").write("\n".join(parts) + "\n")
print(out, sum(len(v) for v in groups.values()), "places")
