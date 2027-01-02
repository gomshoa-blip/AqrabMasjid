// «سمّع لي» without internet: the listening engine (Tilawa v6, MIT) in its own thread.
// The page sends the model files (kept on the phone) and the microphone sound; it gets back the word being read and the mistakes.
import * as ort from "onnxruntime-web/wasm";
import { createEngine, MODEL_REGISTRY, ortBackend, createV6Verifier, loadReferenceIndex, BUNDLED_PHRASES } from "tilawa-parts";
import { createFollower } from "./follow.js";
import { createChain } from "./chain.js";

let model = null, ayahs = null, refAll = null, loc = { k: "", e: null };   // loc: an engine that knows only the surah being read and the next one
let sc = null, scAt = 0, posAt = 0;   // the scout: when he is not heard here for some seconds, it looks for him in the other surahs
let spare = null;   // the same engine for the scout, its sound scores do not go to the follower
let fo = null, tap = null, live = true, fb = -1, fr = 0, ft = 0, rate1 = .11, heard = [], pass = new Map(), pc = new Map(), judged = new Set(), finding = false;
let sounds = [], lastS = 0;   // how many sounds of letters were heard in each piece
let hazes = [], haze = 0, hazeS = 0;   // how unclear the voice is (average of some seconds). Above HAZY we do not say «mistake»: he may have said it low
const HAZY = .28, CLEAR = .2, LOWG = 1.4, LOWN = 5, LOWX = 1.5, LOWO = .7;   // CLEAR: clear enough to speak up in the middle of a word   // the follower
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
  fo = createFollower(ref, tier.manifest.tokens); ch = createChain(fo, tier.manifest.tokens.length + 1);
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
  close(); id = m.id; from = 0; buf = []; bufS = 0; keep = 45; finding = true; fb = -1; fr = 0; pass = new Map(); pc = new Map(); judged = new Set(); haze = .15; hazes = []; hazeS = 0; fo.reset(m.near);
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
  talked = sn > 0;
  sounds.push(sn); if (sounds.length > 50) sounds.shift();
  if (talk > 1) { hazes.push(haze); if (hazes.length > 7) hazes.shift(); haze = haze * .9 + r.cost * .1; hazeS = haze > HAZY ? hazeS + .32 : 0; if (hazeS > 5 && !finding) { hazeS = -30; say({ t: "low", id }); } }
  way(lp, nf);
  if (w === c && pc.has(c) && ft - 1 - pc.get(c) === 1) early1(c, .7, 2, 2);
  if (w < 0 || w === c || w < r.b || r.lost > 1) return;
  const early = fr < 4, seq = c >= 0 && w > c && (r.b === fb || r.b <= c + 1 && r.b >= 0 && w - c < 4);
  if (!seq) {
    if (w < c && r.b === fb) return;   // the same reading, seen a little differently: not a step back
    // A little farther on, or the first words of the next surah: the natural way, it needs less proof (in a car many words are not heard)
    const on = c >= 0 && r.b > c && (W[r.b][0] === W[c][0] ? r.b - c < 20 : W[r.b][0] === W[c][0] + 1 && W[r.b][1] === 1);
    const again = c >= 0 && r.b <= c && c - r.b < 16;   // he says the last words again
    if (r.lead < (on ? 2 : again ? 3 : early ? fo.onPage(w) ? 3 : 3.6 : 8) || w - r.b < 1) return;
  }
  const now = ft * .32, last = pass.get(c) ?? now;
  // Words passed over: listen to these seconds again. When the words are in the sound, they are read (green), not left out
  let back = -1, ins = 9;
  if (!seq && !early && !finding && r.b > c + 1 && r.b - c < 30 && W[r.b][0] === W[c][0] && pass.has(c)) {
    const k = heard.slice(-Math.max(2, Math.round((now - last) / .32) + 2)), x = new Float32Array(k.reduce((n, y) => n + y.length, 0)); let o = 0; for (const y of k) { x.set(y, o); o += y.length; }
    ins = fo.inside(x, o / 45, c + 1, r.b - 1, r.b, w); if (ins < 1.8) back = c + 1;
  }
  if (!seq && !early && !finding && r.b > c + 1 && W[r.b][0] === W[c][0] && r.b - c < 30) {
    // He is farther on. If there was no time to say the words between, he left them out. If there was time, we only did not hear them: no mark
    let q = 0, gone = 0; for (let j = c + 1; j <= w; j++) { q += fo.size(j); if (j < r.b) gone += fo.size(j); }
    let e = gone - q; for (const x of sounds.slice(-Math.max(1, Math.round((now - last) / .32)))) e += x;   // the sounds heard more than the words of the new place: he said something there
    const dim = haze >= CLEAR;   // a low voice: more proof
    if (back < 0 && (!dim || ins > WAY.in && gone > WAY.gone) && e < gone * (dim ? WAY.e : .4) && now - last - (q - gone + fo.size(c) * .5) * rate1 < gone * rate1 * (dim ? WAY.e : .5)) say({ t: "err", id, s: "confirmed", k: r.b - c > 2 ? "skipped_passage" : "omitted_word", w: W[c + 1], wt: W[r.b - 1] });
  }
  // He went over a word or two: he said something else there, or left them out. Ask the sound about them too
  const over = !seq && !early && !finding && r.b > c + 1 && r.b - c < 4 && W[r.b][0] === W[c][0];
  if (!seq && !over) { pc = new Map(); judged = new Set(); }
  for (let j = seq || over ? c + 1 : w; j <= w; j++) { pc.set(j, ft - 1); judged.delete(j); }
  // A word marked wrong: after the mark he said it right (or the mark was too quick)? Then it turns green
  for (const [j, t] of bad) { if (j > w || w - j > 6) { if (w - j > 6) bad.delete(j); continue; } const k = heard.slice(-Math.min(12, Math.max(2, ft - t))), x = new Float32Array(k.reduce((n, y) => n + y.length, 0)); let o = 0; for (const y of k) { x.set(y, o); o += y.length; }
    if (fo.again(x, o / 45, j) < 1) { bad.delete(j); say({ t: "err", id, s: "resolved", k: "wrong_word", w: W[j], own: 1 }); } }
  const ask = [];
  // A wrong word makes the sound «unclear» by itself: look at how clear it was 2 seconds before. No clear answer now = ask again with the next word
  if ((seq || over) && fr > 3) for (let j = Math.max(0, c - 2); j < w; j++) if (pc.has(j) && !judged.has(j) && !(W[j][1] === 1 && W[j][2] < 4)) { const q = judge(j); if (q === null) continue; judged.add(j); if (q > 2.5) ask.push(j); }
  if (seq) { let q = 0; for (let j = c + 1; j <= w; j++) { q += fo.size(j); pass.set(j, last + (now - last) * (j - c) / (w - c)); } if (now - last < 3) rate1 = Math.min(.2, Math.max(.05, rate1 * .9 + (now - last) / q * .1)); fr += w - c; }
  else { pass = new Map([[w, now]]); fr = w - r.b + 1; }
  if (!seq && !early && !finding && c >= 0 && fr > 5 && (W[w][0] !== W[c][0] || Math.abs(w - c) > 20)) fo.home = c;   // he jumped from steady reading: the way back stays easy
  else if (fo.home >= 0 && Math.abs(w - fo.home) < 20) fo.home = -1;
  sync(w, seq);
  const fb0 = fb; fb = r.b; fo.set(w, fr < 4); posAt = done; noScout();
  const out = { id, sure: true, soft: haze >= HAZY, w: W[w], b: W[back >= 0 ? back : seq && r.b !== fb0 && r.b < c ? c + 1 : r.b] };
  if (finding) { finding = false; say({ t: "found", ...out }); } else say({ t: "pos", ...out });
  if (seq) early1(w, .5, 2.5, 1);
  for (const j of ask) bad.set(j, ft);
  for (const j of ask) say({ t: "err", id, s: "confirmed", k: "wrong_word", w: W[j] });
}
// The mistake at once. ch: the way he should read, word after word. When the sound costs much on this way for about a second, he left it:
// another word, words left out, another ayah. The mistake is at the word after the last one that was on the way
let ch = null, dev = 0, sum = 0, mu = 1, good = -1, goodT = 0, bad = new Map();   // bad: words marked wrong, and when
const WAY = { d: 1.5, dm: 1, lim: 7, lm: 2, a: .04, ok: 1.5, slur: 2.5, left: 4, in: 2.5, gone: 7, e: .2 };
function way(lp, nf) {
  if (finding || !ch.ready || dev) return;
  let x = 0; for (let f = 0; f < nf; f++) x += ch.step(lp, f * 45);
  const p = ch.place(), W = fo.words;
  if (sum <= 0 && x < 3) { good = p; goodT = ft; }
  sum = Math.max(0, sum + x - WAY.d - WAY.dm * mu); mu += (Math.min(x, 6) - mu) * (talked ? WAY.a : 0);
  if (sum <= 0) { if (x < 3) { good = p; goodT = ft; } return; }
  if (sum < WAY.lim + WAY.lm * mu || fr < 4) return;
  // Is it really a mistake? Listen again from the last good word: the words that are there are right. What is left is another thing he said
  const back = Math.max(1, ft - goodT), q = heard.slice(-Math.min(heard.length, back + 2)), X = new Float32Array(q.reduce((n, y) => n + y.length, 0)); let o = 0; for (const y of q) { X.set(y, o); o += y.length; }
  let left = 0; for (const s of sounds.slice(-back)) left += s;
  const B = new Map(), is = j => { if (!B.has(j)) B.set(j, j < W.length ? fo.was(X, o / 45, j) : { loss: 9, r: 1 }); return B.get(j); };
  let k = good + 1;
  for (let m = 0; m < 6 && k < W.length; m++, k++) {
    const a = is(k); if (a.loss < WAY.ok && a.r < .04) { left -= fo.size(k); continue; }
    const z = is(k + 1); if (z.loss < 1 && z.r < .01 && (fo.size(k) < 5 || a.loss < WAY.slur && a.r < .07)) { left -= fo.size(k); continue; }   // not clear, and he is already in the next one
    break;
  }
  if (left < WAY.left) { sum = 0; good = Math.max(good, k - 1); goodT = ft; return; }
  if (k >= W.length || good < 0) return;
  sum = 0; if (W[k][0] !== W[Math.max(0, k - 1)][0] || W[k][1] === 1 && W[k][2] < 4) { dev = 1; return; }   // a new surah: «بسم الله» comes before it
  dev = 1; say({ t: "err", id, s: "confirmed", k: "wrong_word", w: W[k], now: 1 }); bad.set(k, ft); judged.add(k);
}
let talked = false; 
// The follower is sure of word w: begin the way again from there
function sync(w, seq) {
  if (finding) return;
  if (!ch.ready || dev && (fr > 1) || !dev && (!seq && Math.abs(ch.place() - w) > 3 || sum <= 0 && Math.abs(ch.place() - w) > 4)) { ch.set(w); good = w; goodT = ft; sum = 0; dev = 0; }
}
// The same while he is still in the word: its first part is not what he says. Not for the first word of an ayah (the sound before it is a stop)
function early1(w, share, lim, ctx) {
  const W = fo.words; if (finding || fr < 4 || judged.has(w) || W[w][2] === 1 || W[w][1] === 1 && W[w][2] < 4 || fo.size(w) < 4 || !pc.has(w - 1) || Math.min(haze, hazes[0] ?? 1) >= CLEAR) return;
  const k = heard.slice(-Math.max(2, ft - Math.max(0, pc.get(w - 2) ?? pc.get(w - 1) - 3))), x = new Float32Array(k.reduce((n, y) => n + y.length, 0)); let o = 0; for (const y of k) { x.set(y, o); o += y.length; }
  const q = fo.part(x, o / 45, w, share); if (q.any > ctx || q.loss < lim) return;
  judged.add(w); say({ t: "err", id, s: "confirmed", k: "wrong_word", w: W[w], now: 1 }); bad.set(w, ft - 2);
}
// Was this word right? The sound itself is asked: the word against anything else in its place. null = the words around it are not clear, no answer
function judge(i) {
  if (!pc.has(i) || !pc.has(i - 1) || fo.size(i) < 4) return null;   // only between words that were heard; a word of 2 or 3 sounds is too short to judge
  const a = i - 1, z = pc.has(i + 1) ? i + 1 : i, c0 = pc.get(a - 1) ?? pc.get(a) - 4;
  const k = heard.slice(Math.max(0, heard.length - (ft - Math.max(0, c0))), undefined);
  const lp = new Float32Array(k.reduce((n, x) => n + x.length, 0)); let o = 0; for (const x of k) { lp.set(x, o); o += x.length; }
  if (o < 6 * 45) return null;
  const q = fo.judge(lp, o / 45, a, i, z);
  if (Math.min(haze, hazes[0] ?? 1) < CLEAR) return q.any < 1.5 ? q.loss : null;
  // A low or unclear voice: the word must also fit no better than any other word would
  return q.any < 2 ? q.g < LOWG || q.loss < 2.5 ? q.loss : 2.4 : null;
}
const said = w => { const q = judge(fo.at.get(w.join()) ?? -1); return q === null || q < 2.5; };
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
  buf = []; bufS = 0; keep = 6; fo.home = -1;
  begin(m.from);
  const i = fo.at.get((m.at || [m.from.surah, m.from.ayah, 1]).join());
  if (i >= 0 && (fo.cur < 0 || Math.abs(fo.cur - i) > 15)) { fo.set(i, true); fb = -1; fr = 0; pass = new Map(); pc = new Map(); judged = new Set(); }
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
      pass = new Map([[i, ft * .32]]); pc = new Map(); judged = new Set(); fb = -1; fr = 4; fo.set(i); posAt = done; noScout(); say({ t: "pos", id, sure: true, w, b: fo.words[j ?? i] });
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
