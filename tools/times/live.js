// Weekly check: our Umm Al-Qura times against the official site (ummulqura.org.sa, the service of KACST), next 35 days, 16 cities.
// Run with TZ=UTC from the repo root. Fails when any time is 2 minutes or more off, or less than 97% are the same minute.
const fs = require("fs"), vm = require("vm");
const c = {console, Date, Math, Intl}; c.window = c; c.self = c; vm.createContext(c);
for (const f of ["site/adhan.js", "site/methods.js"]) vm.runInContext(fs.readFileSync(f, "utf8"), c);
const CITY = {Makkah:[21.426666,39.831666], Madinah:[24.54,39.63], Riyadh:[24.67,46.69], Buraydah:[26.35,43.96], Dammam:[26.44,50.1], Abha:[18.22,42.51],
  Tabuk:[28.4,36.58], Hail:[27.52,41.7], Arar:[30.99,41.02], Jazan:[16.89,42.54], Najran:[17.52,44.2], Baha:[20.01,41.47], Sakaka:[29.97,40.2],
  Jeddah:[21.5,39.17], Taif:[21.25,40.4], Hafar:[28.4,45.97]};
const K = ["fajr", "sunrise", "dhuhr", "asr", "maghrib"], DAYS = 35, DAY = 864e5;
const min = s => +s.slice(0, 2) * 60 + +s.slice(3, 5), hm = x => String(Math.floor(x / 60)).padStart(2, "0") + ":" + String(x % 60).padStart(2, "0");
const start = Math.floor(Date.now() / DAY) * DAY;
async function year(y, [lat, lng]){
  const u = `https://umqserv.kacst.gov.sa/api/v1/Prayer/GetPrayerByYear?lang=en&format=24&yg=${y}&lat=${lat}&lon=${lng}&zone=3`;
  for (let i = 0; ; i++) {
    try {
      const r = await fetch(u, {signal: AbortSignal.timeout(40000)}); if (!r.ok) throw new Error("HTTP " + r.status);
      const out = {}, walk = o => { if (Array.isArray(o)) o.forEach(walk); else if (o && typeof o === "object") {
        if (o.prayerTimes && o.date) out[o.date.slice(0, 10)] = K.map(k => min(o.prayerTimes[k])); else Object.values(o).forEach(walk); } };
      walk(await r.json()); return out;
    } catch (e) { if (i === 2) throw e; await new Promise(r => setTimeout(r, 5000)); }
  }
}
function ours([lat, lng], t){
  const d = new Date(t), p = c.AQ_CITY(lat, lng), r = c.AQ_UQ(p[0], p[1], d.getUTCFullYear(), d.getUTCMonth() + 1, d.getUTCDate());
  return r.map(x => x + 180);
}
(async () => {
  const off = {}, years = [...new Set([0, DAYS - 1].map(i => new Date(start + i * DAY).getUTCFullYear()))];
  try { for (const k in CITY) { off[k] = {}; for (const y of years) Object.assign(off[k], await year(y, CITY[k])); } }
  catch (e) { console.log("::warning::The official site did not answer, nothing was compared: " + e.message + " " + (e.cause && e.cause.code || "")); process.exit(process.env.STRICT ? 1 : 0); }
  let n = 0, one = 0, skipped = 0; const bad = [], list = [];
  for (let i = 0; i < DAYS; i++) {
    const t = start + i * DAY, ds = new Date(t).toISOString().slice(0, 10), diff = [0, 0], rows = [];
    for (const k in CITY) {
      const o = off[k][ds]; if (!o) { bad.push(`${ds} ${k}: no official times`); continue; }
      const a = ours(CITY[k], t), b = ours(CITY[k], t - DAY);
      o.forEach((v, j) => { if (a[j] !== v) diff[0]++; if (b[j] !== v) diff[1]++; rows.push([ds, k, K[j], a[j], v]); });
    }
    // Known fault of the official site: on 1 or 2 days a month it shows the day before (the printed calendar does not)
    if (diff[1] < diff[0] && diff[0] > 8) { skipped++; console.log(`${ds}: the official site shows the day before, skipped`); continue; }
    rows.forEach(([d, k, p, x, v]) => { n++; if (x === v) return; const s = `${d} ${k} ${p}: app ${hm(x)}, official ${hm(v)}`; if (Math.abs(x - v) > 1) bad.push(s); else { one++; list.push(s); } });
  }
  const pct = 100 * (n - one - bad.length) / n;
  console.log(`${n} official times: ${pct.toFixed(1)}% the same minute, ${one} are 1 minute off, ${bad.length} are wrong. Days skipped: ${skipped}`);
  if (list.length) console.log("1 minute off:\n" + list.join("\n"));
  if (bad.length) console.log("WRONG:\n" + bad.slice(0, 60).join("\n"));
  if (bad.length || !(pct >= 97) || skipped > 5) { console.log("::error::Prayer times do not match the official Umm Al-Qura calendar"); process.exit(1); }
})();
