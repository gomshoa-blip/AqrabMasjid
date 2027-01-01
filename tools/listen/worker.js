// «سمّع لي» without internet: the listening engine (Tilawa v6, MIT) in its own thread.
// The page sends the model files (kept on the phone) and the microphone sound; it gets back the word being read and the mistakes.
import * as ort from "onnxruntime-web/wasm";
import { createEngine, MODEL_REGISTRY, ortBackend, createV6Verifier, loadReferenceIndex, BUNDLED_PHRASES } from "tilawa-parts";
import { createFollower } from "./follow.js";

let model = null, ayahs = null, refAll = null, loc = { k: "", e: null };   // loc: an engine that knows only the surah being read and the next one
let sc = null, scAt = 0, posAt = 0;   // the scout: when he is not heard here for some seconds, it looks for him in the other surahs
let spare = null;   // the same engine for the scout, its sound scores do not go to the follower
let fo = null, tap = null, live = true, fb = -1, fr = 0, ft = 0, rate1 = .11, heard = [], pass = new Map(), finding = false;
let sounds = [], lastS = 0;   // how many sounds of letters were heard in each piece
let haze = 0, hazeS = 0;   // how unclear the voice is (average of some seconds). Above HAZY we do not say «mistake»: he may have said it low
const HAZY = .28;   // the follower
let engine = null, ses = null, id = 0, got = 0, done = 0, run = 0;
let buf = [], bufS = 0, keep = 6;   // the last seconds of sound: heard again when the place is found
const say = m => postMessage(m);

async function load(f) {
  ort.env.wasm.numThreads = 1;
  ort.env.wasm.wasmBinary = f.wasm;
  const o = { executionProviders: ["wasm"] }, tier = MODEL_REGISTRY.tiers[0];
  // One run at a time: two together break the runtime («unaligned accesses») and the listening stops
  let line = Promise.resolve();
  const alone = b => ({ name: b.name, release: () => b.release(), run: f => { const p = line.then(() => b.run(f)); line = p.catch(() => {}); return p; } });
  const net = alone(await ortBackend(ort, new Uint8Array(f.model), "onnxruntime-web/wasm", o));
  const ver = alone(await ortBackend(ort, new Uint8Array(f.verifier), "onnxruntime-web/wasm", o));
  model = { manifest: tier.manifest, backend: net, supported: tier.supported, verifier: createV6Verifier(MODEL_REGISTRY.verifier.manifest, ver),
      gate: MODEL_REGISTRY.gate, shift10ms: tier.manifest.shift10ms, fallbacks: [] };
  const ref = JSON.parse(new TextDecoder().decode(f.ref));
  // On trial with the last parts only (from this surah on): fewer places to compare, so it knows the ayah sooner
  ref.packedAyahs = ref.packedAyahs.filter(a => a[0] === 1 || a[0] >= (f.from || 1));   // and Al-Fatiha: he reads it in every prayer
  ayahs = ref.packedAyahs; refAll = ref;
  const plain = model, reference = loadReferenceIndex(ref);
  model = { ...plain, backend: { name: net.name, release: () => net.release(), run: async f => { const o = await net.run(f); if (tap && o.stream_phonemes) tap.push(Float32Array.from(o.stream_phonemes.data)); return o; } } };
  engine = createEngine({ model, reference, phrases: BUNDLED_PHRASES });
  spare = createEngine({ model: plain, reference, phrases: BUNDLED_PHRASES });
  fo = createFollower(ref, tier.manifest.tokens);
}

function noScout() { if (sc) try { sc.dispose(); } catch (_) {} sc = null; }
function close() { run++; noScout(); if (ses) try { ses.dispose(); } catch (_) {} ses = null; got = done = 0; scAt = posAt = 0; }

// The roar of a car is below 200 Hz, the sounds of the letters are above it: take it away (two filters, 12 dB each)
let hz = 0, q = null, z = [0, 0, 0, 0];
function clean(x, rate) {
  if (rate !== hz) { hz = rate; z = [0, 0, 0, 0]; const w = 2 * Math.PI * 200 / rate, c = Math.cos(w), a = Math.sin(w) / 1.4142, d = 1 + a; q = [(1 + c) / 2 / d, -(1 + c) / d, (1 + c) / 2 / d, -2 * c / d, (1 - a) / d]; }
  const y = new Float32Array(x.length);
  for (let i = 0; i < x.length; i++) { let v = x[i]; for (let k = 0; k < 4; k += 2) { const o = q[0] * v + z[k]; z[k] = q[1] * v - q[3] * o + z[k + 1]; z[k + 1] = q[2] * v - q[4] * o; v = o; } y[i] = v; }
  return y;
}
async function push(pcm, rate) {
  const me = run, n = pcm.length / rate; got += n;
  tap = live ? [] : null;
  try { await ses.pushAudio(pcm, rate); } catch (e) { tap = null; if (me === run) throw e; return; }
  const lps = tap; tap = null; if (me !== run) return;
  if (lps) for (const lp of lps) follow(lp);
  done += n; say({ t: "lag", id, s: got - done });
  if (!from) return;
  if (sc) { const x = sc; try { await x.pushAudio(pcm, rate); } catch (e) { if (sc === x) noScout(); } if (sc && (done - scAt > 6 || got - done > 2)) { noScout(); posAt = done - 1; } }
  else if (done - posAt > 2 && got - done < 1) scout();
}

// The reader starts anywhere. The engine is sure only when one place fits, which can take long.
// So we choose earlier, and a place on the open page counts most.
// A wrong choice is not a problem: in the first words the page still moves to the right place.
// The basmala is also Al-Fatiha 1 and 3: it is Al-Fatiha only when he goes on to «الحمد لله»
const basmala = (a, w) => w.surah === 1 && (a.surah !== 1 || w.ayah === 1 || w.ayah === 2 && w.word < 2 || w.ayah === 3 && a.ayah === 3);
function find(m) {
  close(); id = m.id; from = 0; buf = []; bufS = 0; keep = 45; finding = true; fb = -1; fr = 0; pass = new Map(); haze = .15; hazeS = 0; fo.reset(m.near);
  const me = run, near = new Set(m.near || []); let was = "";
  ses = engine.startFreeRecitation();
  ses.subscribe(e => {
    if (me !== run || e.type !== "position" || !e.observed[0]) return;
    let top = null, max = 0, sum = 0;
    for (const o of e.observed) {
      const q = o.confidence * (near.has(o.word.surah + ":" + o.word.ayah) ? 20 : 1);
      sum += q; if (!top || q > max) { max = q; top = o; }
    }
    const a = top.span.start, w = top.word, on = near.has(w.surah + ":" + w.ayah), n = a.surah === w.surah && a.ayah === w.ayah ? w.word - a.word + 1 : 9;
    // «الرحمن الرحيم» of the basmala is not the end of Al-Hashr 22 (he stayed there for a minute)
    if (!on && a.surah === 59 && a.ayah === 22 && a.word > 10 && (w.ayah === 22 || w.ayah === 23 && w.word < 4)) return;
    if (basmala(a, w)) return;
    const out = { id, w: [w.surah, w.ayah, w.word], b: [a.surah, a.ayah, a.word] };
    if (n >= 2 && (e.state === "locked" && top.per <= 0.2 || n >= (on ? 2 : 3) && max / sum >= 0.8 && top.confidence >= 0.3 && top.per <= 0.12 || n >= 4 && on && max / sum >= 0.9 && top.per <= 0.3)) { if (finding) { finding = false; const i = fo.at.get(out.w.join()); if (fo.cur < 0 && i >= 0) { fo.set(i, true); fb = -1; } say({ t: "found", ...out }); } return; }
    const k = out.b + ">" + out.w; if (n >= 2 && k !== was) { was = k; say({ t: "maybe", ...out }); }   // to show him that he is heard
  });
}

let from = 0, to = 0;
// One more piece of sound (320 ms) for the follower: where is he now?
function follow(lp) {
  const nf = Math.min(8, lp.length / 45 | 0); heard.push(lp.subarray(0, nf * 45)); if (heard.length > 50) heard.shift(); ft++;
  const r = fo.push(lp, nf), c = fo.cur, W = fo.words, w = r.w;
  let talk = 0, sn = 0; for (let k = 0; k < nf; k++) { let b = 0; for (let v = 1; v < 45; v++) if (lp[k * 45 + v] > lp[k * 45 + b]) b = v; if (b) { talk++; if (b !== lastS) sn++; } lastS = b; }
  sounds.push(sn); if (sounds.length > 50) sounds.shift();
  if (talk > 1) { haze = haze * .9 + r.cost * .1; hazeS = haze > HAZY ? hazeS + .32 : 0; if (hazeS > 5 && !finding) { hazeS = -30; say({ t: "low", id }); } }
  if (w < 0 || w === c || w < r.b || r.lost > 1) return;
  const early = fr < 4, seq = c >= 0 && w > c && (r.b === fb || r.b <= c + 1 && r.b >= 0 && w - c < 4);
  if (!seq) {
    if (w < c && r.b === fb) return;   // the same reading, seen a little differently: not a step back
    // A little farther on, or the first words of the next surah: the natural way, it needs less proof (in a car many words are not heard)
    const on = c >= 0 && r.b > c && (W[r.b][0] === W[c][0] ? r.b - c < 20 : W[r.b][0] === W[c][0] + 1 && W[r.b][1] === 1);
    if (r.lead < (on ? 2 : early ? 5 : 8) || w - r.b < 1) return;
  }
  const now = ft * .32, last = pass.get(c) ?? now;
  if (!seq && !early && !finding && r.b > c + 1 && W[r.b][0] === W[c][0] && r.b - c < 30) {
    // He is farther on. If there was no time to say the words between, he left them out. If there was time, we only did not hear them: no mark
    let q = 0, gone = 0; for (let j = c + 1; j <= w; j++) { q += fo.size(j); if (j < r.b) gone += fo.size(j); }
    let e = gone - q; for (const x of sounds.slice(-Math.max(1, Math.round((now - last) / .32)))) e += x;   // the sounds heard more than the words of the new place: he said something there
    if (haze < HAZY && e < gone * .4 && now - last < q * rate1 * .6) say({ t: "err", id, s: "confirmed", k: r.b - c > 2 ? "skipped_passage" : "omitted_word", w: W[c + 1], wt: W[r.b - 1] });
  }
  if (seq) { let q = 0; for (let j = c + 1; j <= w; j++) { q += fo.size(j); pass.set(j, last + (now - last) * (j - c) / (w - c)); } if (now - last < 3) rate1 = Math.min(.2, Math.max(.05, rate1 * .9 + (now - last) / q * .1)); fr += w - c; }
  else { pass = new Map([[w, now]]); fr = w - r.b + 1; }
  const fb0 = fb; fb = r.b; fo.set(w, fr < 4); posAt = done; noScout();
  const out = { id, sure: true, soft: haze >= HAZY, w: W[w], b: W[seq && r.b !== fb0 && r.b < c ? c + 1 : r.b] };
  if (finding) { finding = false; say({ t: "found", ...out }); } else say({ t: "pos", ...out });
}
// The engine says that a word was left out or wrong. Ask the sound itself before telling him: he may have said it low
function said(w) {
  const i = fo.at.get(w.join()), t = pass.get(i); if (i === undefined || t === undefined) return false;
  let a = i, z = i; while (a > i - 2 && pass.has(a - 1)) a--; while (z < i + 2 && pass.has(z + 1)) z++;
  const end = ft, f0 = Math.max(0, heard.length - Math.ceil(end - ((pass.get(a - 1) ?? pass.get(a) - .9) / .32))), f1 = Math.min(heard.length, heard.length - end + Math.ceil(pass.get(z) / .32) + 1);
  if (f1 - f0 < 2) return false;
  const c = heard.slice(f0, f1), lp = new Float32Array(c.reduce((n, x) => n + x.length, 0)); let o = 0; for (const x of c) { lp.set(x, o); o += x.length; }
  return fo.spoken(lp, lp.length / 45, a, i, z) > 0;
}
function scout() {
  const me = run, x = sc = spare.startFreeRecitation(); scAt = done;
  let one = null;   // seen once is not enough: «وما أدراك ما…» is in many surahs. He must go on there
  x.subscribe(e => {
    if (me !== run || sc !== x || e.type !== "position" || e.state !== "locked" || !e.observed[0]) return;
    const o = e.observed[0], a = o.span.start, w = o.word;
    if (basmala(a, w) || w.surah >= from && w.surah <= to || a.surah !== w.surah || o.per > 0.2 || o.confidence < 0.2 || a.ayah === w.ayah && w.word - a.word < 3) return;
    if (!one || one.s !== w.surah) { one = { s: w.surah, a: w.ayah, w: w.word, at: done }; return; }
    if (done - one.at < 0.5 || w.ayah < one.a || w.ayah === one.a && w.word <= one.w) return;
    say({ t: "else", id, soft: haze >= HAZY, w: [w.surah, w.ayah, w.word], b: [a.surah, a.ayah, a.word] });
  });
  // The last 4 seconds only: more would hold the phone
  let old = [], t = 0; for (let i = buf.length - 1; i >= 0 && t < 4; i--) { old.unshift(buf[i]); t += buf[i].pcm.length / buf[i].rate; }
  for (const b of old) x.pushAudio(b.pcm, b.rate).catch(() => {});
}
// Only his surah and the next ones: when a word is not clear, the engine does not look for him in the other surahs, so it does not leave words out
function local(a, b) {
  const k = a + "-" + b; if (loc.k !== k) loc = { k, e: createEngine({ model, reference: loadReferenceIndex({ ...refAll, packedAyahs: ayahs.filter(x => x[0] >= a && x[0] <= b) }), phrases: BUNDLED_PHRASES }) };
  return loc.e;
}

async function start(m) {
  close(); finding = false; id = m.id; reach(m.from.surah);
  let old = [], t = 0;   // only the last 6 seconds are heard again
  if (m.again) for (let i = buf.length - 1; i >= 0 && t < 6; i--) { old.unshift(buf[i]); t += buf[i].pcm.length / buf[i].rate; }
  buf = []; bufS = 0; keep = 6;
  begin(m.from);
  const i = fo.at.get((m.at || [m.from.surah, m.from.ayah, 1]).join());
  if (i >= 0 && (fo.cur < 0 || Math.abs(fo.cur - i) > 15)) { fo.set(i, true); fb = -1; fr = 0; pass = new Map(); }
  live = false; try { await Promise.all(old.map(b => push(b.pcm, b.rate))); } finally { live = true; }
}

// His surah and the three after it (short surahs are read one after the other)
const reach = s => { from = s; to = s === 1 ? 1 : Math.min(114, s + 3); };
function begin(at) {
  const me = run;
  ses = local(from, to).startMemorization({ from: at, to: { surah: to, ayah: ayahs.filter(x => x[0] === to).length } }, { confirm: { after: "next-word" }, confirmOmission: { afterWords: 1 } });
  ses.subscribe(e => {
    if (me !== run) return;
    // The follower stands still, and the engine is sure of a place: help it
    if (e.type === "position" && e.state === "locked" && e.observed[0] && e.observed[0].confidence >= 0.05 && live && done - posAt > 1.5) {
      const o = e.observed[0], b = o.span.start, w = [o.word.surah, o.word.ayah, o.word.word], i = fo.at.get(w.join()), j = fo.at.get([b.surah, b.ayah, b.word].join());
      if (i === undefined || i === fo.cur) return;
      pass = new Map([[i, ft * .32]]); fb = -1; fr = 4; fo.set(i); posAt = done; noScout(); say({ t: "pos", id, sure: true, w, b: fo.words[j ?? i] });
    } else if (e.type === "checker" && (e.state !== "suspected" || e.errorClass === "skipped_passage")) {
      const w = [e.location.surah, e.location.ayah, e.location.word];
      if (e.state !== "resolved" && (haze >= HAZY || e.errorClass !== "added_word" && said(w))) return;
      say({ t: "err", id, s: e.state, k: e.errorClass, w });
    }
  });
}

onmessage = async ({ data: m }) => {
  try {
    if (m.t === "load") { await load(m.files); say({ t: "ready" }); }
    else if (m.t === "find") find(m);
    else if (m.t === "start") await start(m);
    else if (m.t === "pcm") {
      if (!ses || m.id !== id) return;
      m.pcm = clean(m.pcm, m.rate);
      buf.push({ pcm: m.pcm, rate: m.rate }); bufS += m.pcm.length / m.rate;
      while (bufS > keep) { const b = buf.shift(); bufS -= b.pcm.length / b.rate; }
      await push(m.pcm, m.rate);
    } else if (m.t === "stop") { close(); id = 0; buf = []; bufS = 0; }
  } catch (e) { if (m.t !== "pcm" || m.id === id) say({ t: "fail", id: m.id || 0, at: m.t, m: String(e && e.message || e).slice(0, 200) }); }
};
