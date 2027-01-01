#!/usr/bin/env python3
"""Gold icons of the menu cards. One drawing for the site (and iPhone) and Android.
Run from the repo root: python3 tools/icons/menu_icons.py
Writes the icons inside site/index.html and app/src/main/res/drawable/mi_*.xml"""
import math, json, pathlib

def circ(x, y, r):
    return f"M{x-r:.2f},{y:.2f}a{r},{r} 0 1 0 {2*r:.2f},0a{r},{r} 0 1 0 {-2*r:.2f},0z"
def rrect(x, y, w, h, r):
    return f"M{x+r},{y}h{w-2*r}a{r},{r} 0 0 1 {r},{r}v{h-2*r}a{r},{r} 0 0 1 {-r},{r}h{-(w-2*r)}a{r},{r} 0 0 1 {-r},{-r}v{-(h-2*r)}a{r},{r} 0 0 1 {r},{-r}z"
def pts(p): return "M" + "L".join(f"{x:.2f},{y:.2f}" for x, y in p) + "z"
def mir(p): return [(48 - x, y) for x, y in p]

def radio():
    """Classic radio set: antenna, speaker, tuning window and two knobs."""
    return [("s", "M12,15.500L35.500,5.500", 2.4), ("f", circ(36.5, 5.1, 2.6)),
            ("f", rrect(3.5, 15.5, 41, 27.5, 5.5) + circ(16.5, 29.2, 9.2) + rrect(29.3, 20.5, 11.2, 7, 1.5) + circ(31.8, 35, 2.9) + circ(39, 35, 2.9)),
            ("f", circ(16.5, 29.2, 6.6) + circ(16.5, 29.2, 2.7)), ("f", rrect(35.2, 21.6, 1.8, 4.8, .9))]

def beads():
    """Prayer beads (small, top left) and a microphone (bottom right): count dhikr by voice."""
    n, out, cx, cy, rx, ry = 13, "", 12.5, 17, 9.5, 10.5
    for i in range(n):
        a = math.radians(112 + 360 * (i + .5) / n)
        out += circ(cx + rx * math.cos(a), cy + ry * math.sin(a), 1.95)
    a = math.radians(112); x, y = cx + rx * math.cos(a), cy + ry * math.sin(a)
    return [("f", out), ("f", circ(x - .5, y + 1.9, 1.95)),
            ("f", f"M{x-1.7:.2f},{y+4.4:.2f}h2.4l1.9,6.2q-3.1,1.2 -6.2,0z"),
            ("f", rrect(29, 5, 12, 20, 6)), ("s", "M25,21a10,10 0 0 0 20,0", 2.8),
            ("s", "M35,31V41.500", 2.8), ("s", "M29.500,42.500H40.500", 2.8)]

def book():
    l = "M23,13C18.500,8.500 13,7.500 8.500,7.500V31.500C14,31.500 19,33 23,36.800z"
    r = "M25,13C29.500,8.500 35,7.500 39.500,7.500V31.500C34,31.500 29,33 25,36.800z"
    return [("f", l), ("f", r),
            ("f", "M6.500,11.500H4L1.500,36.500C9,35.500 16,36.500 20.500,39.500C21.500,42 26.500,42 27.500,39.500C32,36.500 39,35.500 46.500,36.500L44,11.500H41.500V33.500C35,33.500 29,35.500 24,40C19,35.500 13,33.500 6.500,33.500z")]

def mosque():
    out = [("f", "M24,14.500C25,18 35,20.500 35,28.500C35,31 34.200,33 33,34.500H15C13.800,33 13,31 13,28.500C13,20.500 23,18 24,14.500z"),
           ("f", "M2,44V40H12V36H36V40H46V44z"), ("f", "M23.600,11.500h.8v4h-.8z"),
           ("f", "M24.900,7.300a2.300,2.300 0 1 0 1,3.600a1.900,1.900 0 1 1 -1,-3.600z")]
    for x in (6.5, 41.5):
        out += [("f", f"M{x},7.500C{x+.4},10 {x+2.6},10.500 {x+2.6},13.500L{x+2},15.500H{x-2}L{x-2.6},13.500C{x-2.6},10.500 {x-.4},10 {x},7.500z"),
                ("f", f"M{x-3},16.300h6v2h-1v8.200h1v2h-1V39.500h-4V28.500h-1v-2h1V18.300h-1z"),
                ("f", f"M{x+.6},3.600a1.700,1.700 0 1 0 .8,2.700a1.400,1.400 0 1 1 -.8,-2.700z")]
    return out

def hands():
    out = []
    for m in (False, True):
        X = (lambda v: 48 - v) if m else (lambda v: v)
        P = lambda s: " ".join(c if c in "MLCz" else f"{X(float(c.split(',')[0])):.2f},{c.split(',')[1]}" for c in s.split())
        for a, b in (((10.6, 27), (12.4, 15.5)), ((13.9, 25), (16, 9.5)), ((17.4, 25), (19.5, 6.8)), ((20.9, 25), (22.2, 9.5))):
            out.append(("s", P(f"M {a[0]},{a[1]} L {b[0]},{b[1]}"), 2.7))
        out.append(("f", P("M 9.2,25.5 C 6.5,30 8,34 12.5,37.5 L 18.8,39 C 22,36.5 23.3,33 23.3,29 L 22.2,24 L 15,23.5 z")))
        out.append(("f", P("M 6.2,33.6 C 8.5,37.6 13,40.4 18.6,40.9 L 17,45 C 10.500,44.600 5.500,41.500 2.800,36.800 z")))
    return out

def cal():
    sq = [(19.5, 22.5), (28, 22.5), (11, 28.5), (19.5, 28.5), (28, 28.5), (11, 34.5), (19.5, 34.5)]
    return [("f", "M10,7.500H11.300V11a3.200,3.200 0 0 0 6.400,0V7.500H30.300V11a3.200,3.200 0 0 0 6.400,0V7.500H38a5,5 0 0 1 5,5V18H5V12.500a5,5 0 0 1 5,-5z"),
            ("f", "M5,19.800H43V38.500a5,5 0 0 1 -5,5H10a5,5 0 0 1 -5,-5zM8.500,19.800V38a2,2 0 0 0 2,2H37.500a2,2 0 0 0 2,-2V19.800z"),
            ("f", rrect(12.9, 4, 3.2, 8.5, 1.6)), ("f", rrect(31.9, 4, 3.2, 8.5, 1.6)),
            ("f", "".join(rrect(x + 1, y + .5, 6, 4.5, .6) for x, y in sq))]

def star():
    p = [(24 + r * math.sin(i * math.pi / 5), 24.8 - r * math.cos(i * math.pi / 5)) for i in range(10) for r in [12.5 if i % 2 == 0 else 5]]
    return [("f", rrect(5.5, 5.5, 37, 37, 8) + pts(p))]

def bell():
    return [("f", "M24,4a3.600,3.600 0 0 1 3.400,4.800C33.500,10.300 37,15 37,21.500C37,30 38.500,33 42,36.200V38H6V36.200C9.500,33 11,30 11,21.500C11,15 14.500,10.300 20.600,8.800A3.600,3.600 0 0 1 24,4z"),
            ("f", "M18.200,40H29.800a5.800,5.500 0 0 1 -11.600,0z")]

def headset():
    return [("s", "M9,24V20a15,15 0 0 1 30,0V24", 3),
            ("f", "M13.500,20.500V35.500H11A7.500,7.500 0 0 1 11,20.500z"), ("f", "M34.500,20.500V35.500H37A7.500,7.500 0 0 0 37,20.500z"),
            ("s", "M38.500,35C37.800,40 33.500,42 28,42.200", 2.4), ("f", rrect(20.5, 39.7, 8.5, 5, 2.5))]

def gear():
    """Settings: a gear with 8 teeth."""
    p = []
    for i in range(8):
        for d, r in ((-14, 14.5), (-9, 20), (9, 20), (14, 14.5)):
            a = math.radians(i * 45 + d); p.append((24 + r * math.sin(a), 24 - r * math.cos(a)))
    return [("f", pts(p) + circ(24, 24, 6.5))]

def calbell():
    """Calendar alerts: the calendar with a small bell inside."""
    c = cal()
    return c[:4] + [("f", "M24,22.300a1.500,1.500 0 0 1 1.450,1.950C28,25 29.300,27 29.300,29.600C29.300,32.800 29.900,33.900 31.300,35.200V36H16.700V35.200C18.100,33.900 18.700,32.800 18.700,29.600C18.700,27 20,25 22.550,24.250A1.500,1.500 0 0 1 24,22.300z"),
                    ("f", "M21.900,36.900H26.100a2.100,2 0 0 1 -4.200,0z")]

def player():
    """Recorded duas: a play button with sound waves on both sides."""
    return [("f", circ(24, 24, 13.5) + "M20,17.200V30.800L31.500,24z"),
            ("s", "M7.500,15.500A19,19 0 0 0 7.500,32.500", 2.8), ("s", "M40.500,15.500A19,19 0 0 1 40.500,32.500", 2.8),
            ("s", "M2.800,19.500A24,24 0 0 0 2.800,28.500", 2.6), ("s", "M45.200,19.500A24,24 0 0 1 45.200,28.500", 2.6)]

ICONS = {"duas": player, "radio": radio, "baqiyat": beads, "quran": book, "times": mosque, "adhkar": hands,
         "calendar": cal, "apps": star, "alerts": bell, "calset": calbell, "settings": gear, "contact": headset}

def svg(parts):
    s = ""
    for p in parts:
        s += f'<path d="{p[1]}"/>' if p[0] == "f" else f'<path class="ln" stroke-width="{p[2]}" d="{p[1]}"/>'
    return s

GRAD = """        <aapt:attr name="android:%s"><gradient android:type="linear" android:startX="24" android:startY="3" android:endX="24" android:endY="45"
            android:startColor="#FFFFF1B8" android:centerColor="#FFF6D65E" android:endColor="#FFE5B321" /></aapt:attr>
"""
def vec(parts):
    s = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by tools/icons/menu_icons.py: do not edit by hand -->\n' \
        '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"\n' \
        '    android:width="38dp" android:height="38dp" android:viewportWidth="48" android:viewportHeight="48">\n'
    for p in parts:
        a = f'android:pathData="{p[1]}"'
        if p[0] == "f": s += f'    <path android:fillType="evenOdd" {a}>\n' + GRAD % "fillColor"
        else: s += f'    <path android:strokeWidth="{p[2]}" android:strokeLineCap="round" {a}>\n' + GRAD % "strokeColor"
        s += "    </path>\n"
    return s + "</vector>\n"

if __name__ == "__main__":
    root = pathlib.Path(__file__).resolve().parents[2]
    for k, f in ICONS.items():
        (root / f"app/src/main/res/drawable/mi_{k}.xml").write_text(vec(f()), encoding="utf-8")
    html = root / "site/index.html"
    t = html.read_text(encoding="utf-8")
    import re
    for k, f in ICONS.items():   # the icon sits inside each card title: <svg class="mi" data-mi="radio">…</svg>
        t, n = re.subn(rf'(<svg class="mi" data-mi="{k}"[^>]*>).*?(</svg>)', lambda m: m[1] + svg(f()) + m[2], t, flags=re.S)
        assert n == 1 or k in ("alerts", "calset"), k   # these two are only in the Android app
    html.write_text(t, encoding="utf-8")
