# Prayer times check
Runs the real calculation code of the site (methods.js), Android (PrayerCalc.kt) and iPhone (PrayerCalc.swift).

- `official.json`: Umm Al-Qura times: the printed calendar (28 Feb, 12, 15, 16 and 24 Dec 2026) and ummulqura.org.sa (6 cities, 2027). 99% must be the same minute; the rest is 1 minute off.
- ummulqura.org.sa repeats the day before on 1 or 2 days a month (e.g. 12 and 13 Dec 2026, 1 Nov 2027); the printed calendar does not. Do not add those days.
- `places.txt`: 45 places; the three apps must give the same minute, two days a month in 2027.

Runs by itself on GitHub («Prayer times check») when a calculation file changes.
