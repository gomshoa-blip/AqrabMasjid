# Prayer times check
Runs the real calculation code of the site (methods.js), Android (PrayerCalc.kt) and iPhone (PrayerCalc.swift).

- `official.json`: Umm Al-Qura times from the official calendar (28 Feb, 12, 15 and 16 Dec 2026). One known miss is allowed: Riyadh Asr, 28 Feb.
- `places.txt`: 45 places; the three apps must give the same minute, two days a month in 2027.

Runs by itself on GitHub («Prayer times check») when a calculation file changes.
