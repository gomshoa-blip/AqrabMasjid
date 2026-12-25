// The official Umm Al-Qura times of each Saudi city point, every day in official-years.json.gz (minutes, Saudi time).
// Known fault of the official site: once every lunar month (2nd to 4th Hijri day) it repeats the day before, in all cities. Sometimes the next day
// is late too, and then its row holds the missing day (proved with the printed calendar of 12 Dec 2026: 22 of 22 times).
// A day the site never shows right has no official times here (null): the app uses its own calculation.
const fs = require("fs"), z = require("zlib"), DAY = 864e5;
module.exports = function(uq){   // uq(lat, lng, y, m, d) = the calculation alone, minutes UTC
  const O = JSON.parse(z.gunzipSync(fs.readFileSync("tools/times/official-years.json.gz"))), keys = Object.keys(O);
  const days = Object.keys(O[keys[0]]).sort(), five = (k, i) => O[k][days[i]].slice(0, 5);
  const calc = (k, i) => { const d = new Date(days[i]), [a, b] = k.split(",").map(Number); return uq(a, b, d.getUTCFullYear(), d.getUTCMonth() + 1, d.getUTCDate()).map(x => x + 180); };
  const off = (i, j) => keys.reduce((s, k) => { const o = five(k, i), c = calc(k, j); return s + o.filter((v, n) => v !== c[n]).length; }, 0);
  const row = days.map((_, i) => i); let single = 0, double = 0;
  for (let i = 1; i < days.length; i++) {
    if (!keys.every(k => five(k, i).join() === five(k, i - 1).join())) continue;
    if (i + 1 < days.length && off(i + 1, i) < off(i + 1, i + 1)) { row[i] = i + 1; row[i + 1] = null; double++; } else { row[i] = null; single++; }
  }
  const t = {}; keys.forEach(k => t[k] = days.map((_, i) => row[i] === null ? null : five(k, row[i])));
  return {raw: O, keys, days, times: t, calc, single, double};
};
