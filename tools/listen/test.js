// node test.js <clip.wav> [strict|find|move]: find = page 5 open, the engine finds the ayah; move = starts at 2:255 and the reader is elsewhere.
// It serves site/, plays the clip as the microphone in Chromium, prints what the mushaf shows.
// Downloads the engine first, then cuts the internet: listening must work offline.
const http = require("http"), fs = require("fs"), path = require("path"), {chromium} = require("playwright");
const root = path.join(__dirname, "../../site"), wav = path.resolve(process.argv[2]), mode = process.argv[3], strict = mode === "strict";
const T = {".html": "text/html", ".js": "text/javascript", ".json": "application/json", ".wasm": "application/wasm"};
const srv = http.createServer((q, r) => { let p = path.join(root, decodeURIComponent(q.url.split("?")[0])); if (p.endsWith("/")) p += "index.html";
  fs.readFile(p, (e, b) => { r.writeHead(e ? 404 : 200, {"content-type": T[path.extname(p)] || "application/octet-stream"}); r.end(b); }); }).listen(8123);
(async () => {
  const b = await chromium.launch({args: ["--use-fake-ui-for-media-stream", "--use-fake-device-for-media-stream", "--use-file-for-fake-audio-capture=" + wav + "%noloop", "--autoplay-policy=no-user-gesture-required"]});
  const c = await b.newContext({viewport: {width: 390, height: 844}, permissions: ["microphone"]}), p = await c.newPage(), S = process.env.SHOTS;
  // Mushaf fonts from a local copy (npm i quran-qcf4), when the CDN cannot be reached
  const F = process.env.FONTS; if (F) await c.route("**/quran-qcf4@*/**", r => r.fulfill({path: path.join(F, r.request().url().split(/quran-qcf4@[^/]+\//)[1]), headers: {"access-control-allow-origin": "*"}}));
  p.on("console", m => /listen|rror/.test(m.text()) && !/Failed to load/.test(m.text()) && console.log("LOG", m.text().slice(0, 200))); p.on("pageerror", e => console.log("PAGEERROR", e.message));
  await p.goto("http://localhost:8123/quran/#p" + (mode === "find" || mode === "move" ? 5 : 440)); await p.waitForFunction("typeof D!=='undefined'&&!!D"); await p.waitForTimeout(1500);
  if (strict) await p.evaluate(() => localStorage.setItem("qmstrict", "1"));
  await p.evaluate(() => localStorage.setItem("qmfrom", "36")); await p.reload(); await p.waitForFunction("typeof D!=='undefined'&&!!D"); await p.waitForTimeout(1000);   // our clip is Ya-Sin: try from surah 36 on
  await p.evaluate(() => { document.querySelectorAll(".tour,.guide").forEach(e => e.remove()); }); await p.evaluate(m => micBegin(m === "find" ? undefined : m === "move" ? "2:255" : "36:1"), mode); await p.waitForTimeout(500);
  console.log("ASK:", (await p.textContent("#askT")).slice(0, 60)); if (S) await p.screenshot({path: S + "/ask.png"});
  await p.click("#askB button"); await p.waitForFunction(() => /نسخة تجريبية/.test(document.getElementById("askT").textContent), null, {timeout: 60000});
  await c.setOffline(true); console.log("downloaded, internet off");
  await p.evaluate(() => { window.LOGS = []; const f = engPos, g = engErr, t0 = performance.now(); let l = "";
    setInterval(() => { if (MIC && MIC.find) { const s = "FIND " + $("micchip").textContent.trim(); if (s !== l) LOGS.push(((performance.now() - t0) / 1000).toFixed(1) + " " + (l = s)); return; } if (!MIC || !MIC.W.length) return; const w = MIC.W[MIC.vw.i], red = Object.keys(MIC.base.st).filter(k => MIC.base.st[k] === 2).map(k => MIC.W[k].v + "#" + (MIC.W[k].k + 1)), s = "p" + page + " " + w.v + "#" + (w.k + 1) + (red.length ? " red " + red : "") + (MIC.slow ? " SLOW" : ""); if (s !== l) LOGS.push(((performance.now() - t0) / 1000).toFixed(1) + " " + (l = s)); }, 50); });
  await p.click("#askB button"); if (mode === "move") await p.evaluate(() => { MIC.auto = true; });
  for (let i = 1; i <= 5; i++) { await p.waitForTimeout(9500); if (S) await p.screenshot({path: S + "/s" + i + ".png"}); }
  console.log((await p.evaluate(() => LOGS)).join("\n")); console.log("END", await p.evaluate(() => MIC && [MIC.bad, $("micT").textContent, $("micchip").hidden]));
  await p.evaluate(() => $("micX").onclick()); await p.waitForTimeout(300); console.log("stopped", await p.evaluate(() => [MIC, $("micfab").hidden, $("toast").textContent]));
  await b.close(); srv.close();
})().catch(e => { console.error(e); process.exit(1); });
