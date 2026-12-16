// Compare two result files line by line; a different minute anywhere = fail
const fs = require("fs"), [a, b, name] = process.argv.slice(2), rd = f => fs.readFileSync(f, "utf8").trim().split("\n");
const A = rd(a), B = rd(b), bad = []; A.forEach((l, i) => { if (l !== B[i]) bad.push(`site ${l}\n${name} ${B[i]}`); });
console.log(`${name}: ${A.length - bad.length} of ${A.length} days the same as the site`);
const cc = {}; bad.forEach(x => { const k = x.slice(5, 7); cc[k] = (cc[k] || 0) + 1; }); if (bad.length) console.log(JSON.stringify(cc), "\n" + bad.slice(0, 60).join("\n"));
process.exit(bad.length || A.length !== B.length ? 1 : 0);
