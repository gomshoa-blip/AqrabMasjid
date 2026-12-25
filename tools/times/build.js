// Writes the official Umm Al-Qura minutes into the site, Android and iPhone code, as small fixes to the calculation (+1 or -1 minute).
// Run from the repo root after a new official-years.json.gz (fetch.js): TZ=UTC node tools/times/build.js
// Format: cities in the order of CITIES, split by "|"; each fix = (steps from the last one * 2 + (1 when +1 minute)) in base 36;
// step = day since the first day * 5 + (0 fajr, 1 sunrise, 2 dhuhr, 3 asr, 4 maghrib).
const fs = require("fs"), vm = require("vm");
const c = {console, Date, Math, Intl}; c.window = c; vm.createContext(c);
vm.runInContext(fs.readFileSync("site/adhan.js", "utf8"), c); vm.runInContext(fs.readFileSync("site/methods.js", "utf8"), c);
const T = require("./truth.js")(c.AQ_UQ_CALC); let n = 0;
if (T.keys.length !== 41) throw new Error("cities: " + T.keys.length);
T.days.forEach((d, i) => { if (i && Date.parse(d) - Date.parse(T.days[i - 1]) !== 864e5) throw new Error("missing day before " + d);
  for (const k of T.keys) if (!T.raw[k][d] || T.raw[k][d].slice(0, 5).some(x => !(x > 0 && x < 1440))) throw new Error(`no times: ${k} ${d}`); });
const s = T.keys.map(k => { let last = 0; const out = [];
  T.times[k].forEach((o, i) => { if (!o) return; const a = T.calc(k, i); o.forEach((v, j) => { const d = v - a[j]; if (!d) return;
    if (Math.abs(d) !== 1) throw new Error(`${k} ${T.days[i]} ${j}: ${d} minutes off, look at it first`);
    const p = i * 5 + j; out.push(((p - last) * 2 + (d > 0 ? 1 : 0)).toString(36)); last = p; n++; }); });
  return out.join(","); }).join("|");
const first = Date.parse(T.days[0]) / 864e5;
for (const f of ["site/methods.js", "app/src/main/java/com/aqrabmasjid/app/PrayerCalc.kt", "ios/AqrabMasjid/PrayerCalc.swift"]) {
  let x = fs.readFileSync(f, "utf8"), hit = 0;
  x = x.replace(/(UQ_FIX\s*(?::\s*String\s*)?= ")[^"]*"/, (_, a) => { hit++; return a + s + '"'; }).replace(/(UQ_FIRST\s*= )\d+/, (_, a) => { hit++; return a + first; });
  if (hit !== 2) throw new Error("no place for the fixes in " + f); fs.writeFileSync(f, x);
}
fs.writeFileSync("site/uq-fix-1.txt", first + "|" + s + "\n");   // the phones download this once a day (UqSync)
console.log(`${T.keys.length} cities, ${T.days[0]} to ${T.days[T.days.length - 1]}: ${n} fixes, ${s.length} letters. Site fault days: ${T.single} single, ${T.double} double`);
