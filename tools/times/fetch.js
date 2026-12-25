// Downloads the official Umm Al-Qura times (ummulqura.org.sa, the service of KACST) for every Saudi city point of the app -> /tmp/official-years.json
// The workflow "Official prayer times download" runs it, because the site answers GitHub.
// Run from the repo root: node tools/times/fetch.js 2026 2030
const fs = require("fs");
const src = fs.readFileSync("site/methods.js", "utf8"), CITIES = JSON.parse(src.match(/const CITIES = (\[\[.*?\]\]);/)[1]);
const SA = CITIES.slice(0, CITIES.findIndex(c => c[0] === 29.3759));   // the list starts with the Saudi cities; Kuwait is the first one after them
const K = ["fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"], min = s => +s.slice(0, 2) * 60 + +s.slice(3, 5);
const [from, to] = process.argv.slice(2).map(Number), out = {};
async function year(y, [lat, lng]){
  const u = `https://umqserv.kacst.gov.sa/api/v1/Prayer/GetPrayerByYear?lang=en&format=24&yg=${y}&lat=${lat}&lon=${lng}&zone=3`;
  for (let i = 0; ; i++) {
    try {
      const r = await fetch(u, {signal: AbortSignal.timeout(40000)}); if (!r.ok) throw new Error("HTTP " + r.status);
      const o = {}, walk = x => { if (Array.isArray(x)) x.forEach(walk); else if (x && typeof x === "object") {
        if (x.prayerTimes && x.date) o[x.date.slice(0, 10)] = K.map(k => x.prayerTimes[k] ? min(x.prayerTimes[k]) : null); else Object.values(x).forEach(walk); } };
      walk(await r.json()); return o;
    } catch (e) { if (i === 3) throw e; await new Promise(r => setTimeout(r, 5000)); }
  }
}
(async () => {
  for (const c of SA) { const k = c.join(","); out[k] = {};
    for (let y = from; y <= to; y++) {
      try { const o = await year(y, c); Object.assign(out[k], o); console.log(k, y, Object.keys(o).length); }
      catch (e) { console.log(k, y, "no answer:", e.message); if (c === SA[0]) continue; process.exitCode = 1; }
      await new Promise(r => setTimeout(r, 400));   // be gentle with the official service
    } }
  fs.writeFileSync("/tmp/official-years.json", JSON.stringify(out));
})();
