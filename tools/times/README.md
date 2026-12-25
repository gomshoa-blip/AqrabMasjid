# Prayer times check
Runs the real calculation code of the site (methods.js), Android (PrayerCalc.kt) and iPhone (PrayerCalc.swift).

- `official-years.json.gz`: the official times (ummulqura.org.sa, KACST) of 41 Saudi city points, every day of 2026 to 2030. The apps give the same minute every day.
- `build.js`: writes these times into the three apps as +1/-1 minute fixes (`UQ_FIX`). `truth.js`: how the official data is read.
- Sync: `.github/workflows/times-sync.yml` runs `fetch.js` + `build.js` + the tests every Sunday and publishes any change. It always covers four years ahead.
- `site/uq-fix-1.txt`: the same fixes for the phones, downloaded once a day (`UqSync` on Android and iPhone).
  The fixes belong to the calculation and the first 41 `CITIES`. If you change either one, use a new file name (uq-fix-2.txt) and keep the old file for old apps.
- `official.json`: the printed calendar (28 Feb, 12, 15, 16 and 24 Dec 2026) and samples of 2027. All must match, except one printed sunrise.
- ummulqura.org.sa repeats the day before on 1 or 2 days a month (e.g. 12 and 13 Dec 2026); the printed calendar does not, and we follow the printed one.
- `places.txt`: 45 places; the three apps must give the same minute, two days a month in 2027.

Runs by itself on GitHub («Prayer times check») when a calculation file changes.
