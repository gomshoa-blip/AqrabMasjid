// Site code -> "cc lat lng date fajr dhuhr asr maghrib isha" (UTC). Run with TZ=UTC from the repo root.
const fs = require("fs"), vm = require("vm");
const c = {console, Date, Math, Intl}; c.window = c; c.self = c; vm.createContext(c);
for (const f of ["site/adhan.js", "site/methods.js"]) vm.runInContext(fs.readFileSync(f, "utf8"), c);
const K = ["fajr", "dhuhr", "asr", "maghrib", "isha"], hm = d => new Date(d).toISOString().slice(11, 16);
const ramadan = d => +new Intl.DateTimeFormat("en-u-ca-islamic-umalqura", {month: "numeric"}).formatToParts(d).find(x => x.type === "month").value === 9;
function day(cc, lat, lng, d){
  const m = c.AQ_METHOD(cc, ""), p = c.adhan.CalculationMethod[m](), uq = m === "UmmAlQura";
  if (cc === "PK") p.madhab = c.adhan.Madhab.Hanafi;
  const t = c.AQ_PT(lat, lng, d, p, uq);
  if (uq && ramadan(d)) t.isha = new Date(+t.maghrib + 120 * 60000);
  return t;
}
const out = [];
const places = fs.readFileSync("tools/times/places.txt", "utf8").trim().split("\n").map(l => l.split(" "));
for (const [cc, la, lo] of places) for (let m = 1; m <= 12; m++) for (const dd of [5, 20]) {
  const t = day(cc, +la, +lo, new Date(2027, m - 1, dd));
  out.push([cc, la, lo, `2027-${String(m).padStart(2, "0")}-${String(dd).padStart(2, "0")}`, ...K.map(k => hm(t[k]))].join(" "));
}
fs.writeFileSync("/tmp/site.txt", out.join("\n") + "\n");
// Official Umm Al-Qura tables
const miss = []; let n = 0;
for (const o of JSON.parse(fs.readFileSync("tools/times/official.json", "utf8"))) {
  const [y, m, d] = o.date.split("-").map(Number), t = day("SA", o.lat, o.lng, new Date(y, m - 1, d));
  ["fajr", "sunrise", "dhuhr", "asr", "maghrib"].forEach((k, i) => { const want = o.times.split(" ")[i]; if (want === "-") return; n++;   // "-" = not readable in the photo
    const got = hm(+t[k] + 3 * 3600e3); if (got !== want) miss.push(`${o.date} ${o.city} ${k}: site ${got}, official ${want}`); });
}
console.log(`Official Umm Al-Qura: ${n - miss.length} of ${n} match`); if (miss.length) console.log(miss.join("\n"));
if (miss.length > n * 0.012) process.exit(1);   // 99% must be the same minute
