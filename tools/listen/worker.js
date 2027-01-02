// «سمّع لي» without internet: the listening engine (Tilawa v6, MIT) in its own thread.
// The page sends the model files (kept on the phone) and the microphone sound; it gets back the word being read and the mistakes.
import * as ort from "onnxruntime-web/wasm";
import { createEngine, MODEL_REGISTRY, ortBackend, createV6Verifier, loadReferenceIndex, BUNDLED_PHRASES } from "tilawa-parts";
import { createFollower } from "./follow.js";
import { createChain } from "./chain.js";

let model = null, posAt = 0;
let fo = null, tap = null, fb = -1, fr = 0, ft = 0, rate1 = .11, heard = [], pass = new Map(), pc = new Map(), judged = new Set(), finding = false;
let sounds = [], lastS = 0;   // how many sounds of letters were heard in each piece
let hazes = [], haze = 0, hazeS = 0;   // how unclear the voice is (average of some seconds). Above HAZY we do not say «mistake»: he may have said it low
const HAZY = .28, CLEAR = .2, LOWG = 1.4, LOWN = 5, LOWX = 1.5, LOWO = .7;   // CLEAR: clear enough to speak up in the middle of a word   // the follower
let engine = null, ses = null, id = 0, got = 0, done = 0, run = 0;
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
  const plain = model, reference = loadReferenceIndex(ref);
  model = { ...plain, backend: { name: net.name, release: () => net.release(), run: async f => { const o = await net.run(f); if (tap && o.stream_phonemes) tap.push(Float32Array.from(o.stream_phonemes.data)); return o; } } };
  engine = createEngine({ model, reference, phrases: BUNDLED_PHRASES });
  { const s = engine.startFreeRecitation(); try { await s.pushAudio(new Float32Array(16000), 16000); } catch (_) {} try { s.dispose(); } catch (_) {} }   // the first run is slow: do it before he reads
  fo = createFollower(ref, tier.manifest.tokens); ch = createChain(fo, tier.manifest.tokens.length + 1);
}

function close() { run++; if (ses) try { ses.dispose(); } catch (_) {} ses = null; got = done = 0; posAt = 0; }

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
  tap = [];
  try { await ses.pushAudio(pcm, rate); } catch (e) { tap = null; if (me === run) throw e; return; }
  const lps = tap; tap = null; if (me !== run) return;
  if (lps) for (const lp of lps) follow(lp);
  done += n; say({ t: "lag", id, s: got - done, v: talked });
}

// The reader starts anywhere. The engine is sure only when one place fits, which can take long.
// So we choose earlier, and a place on the open page counts most.
// A wrong choice is not a problem: in the first words the page still moves to the right place.
// The basmala is also Al-Fatiha 1 and 3: it is Al-Fatiha only when he goes on to «الحمد لله»
const basmala = (a, w) => w.surah === 1 && (a.surah !== 1 || w.ayah === 1 || w.ayah === 2 && w.word < 2 || w.ayah === 3 && a.ayah === 3);
function find(m) {
  const on = ses && m.id === id; if (!on) { close(); heard = []; sounds = []; ft = 0; top = gtop = 0; seen.clear(); wait = []; } id = m.id; finding = true; sum = 0; mu = 1; dev = 0; good = -1; still = 0; ch.clear(); bad = new Map();   // the sound goes on: the same session
  fb = -1; fr = 0; pass = new Map(); pc = new Map(); judged = new Set(); haze = .15; hazes = []; hazeS = 0; fo.reset(m.near);
  if (on) return;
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
    const k = out.b + ">" + out.w; if (finding && n >= 2 && k !== was) { was = k; say({ t: "maybe", ...out }); }   // to show him that he is heard
  });
}

// One more piece of sound (320 ms) for the follower: where is he now?
function follow(lp) {
  const nf = Math.min(8, lp.length / 45 | 0); heard.push(lp.subarray(0, nf * 45)); if (heard.length > 50) heard.shift(); ft++;
  const r = fo.push(lp, nf), c = fo.cur, W = fo.words, w = r.w;
  let talk = 0, sn = 0; for (let k = 0; k < nf; k++) { let b = 0; for (let v = 1; v < 45; v++) if (lp[k * 45 + v] > lp[k * 45 + b]) b = v; if (b) { talk++; if (b !== lastS) sn++; } lastS = b; }
  talked = sn > 0; still = sn ? 0 : still + 1; if (still === 25 && !finding && !dev) dev = 2;   // a long silence (a new rakah): what comes now may be another thing
  sounds.push(sn); if (sounds.length > 50) sounds.shift();
  if (talk > 1) { hazes.push(haze); if (hazes.length > 7) hazes.shift(); haze = haze * .9 + r.cost * .1; hazeS = haze > HAZY ? hazeS + .32 : 0; if (hazeS > 5 && !finding) { hazeS = -30; say({ t: "low", id }); } }
  way(lp, nf, c, w, r);
  if (!sn && (still === 1 || still === 3)) ended(c);
  if (WAY.ea && w === c && pc.has(c) && ft - 1 - pc.get(c) === 1) early1(c, .7, 2, 2);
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
    const dim = haze >= CLEAR, sure = !dim && WAY.tm && ins > 2.5 && gone > 6;   // a low voice: more proof
    if (back < 0 && (!dim || ins > WAY.in && gone > WAY.gone) && e < gone * (dim ? WAY.e : .4) && (sure || now - last - (q - gone + fo.size(c) * .5) * rate1 < gone * rate1 * (dim ? WAY.e : .5))) tell(c + 1, "skip", { k: r.b - c > 2 ? "skipped_passage" : "omitted_word", wt: W[r.b - 1] });
  }
  // He went over a word or two: he said something else there, or left them out. Ask the sound about them too
  const over = !seq && !early && !finding && r.b > c + 1 && r.b - c < 4 && W[r.b][0] === W[c][0];
  if (!seq && !over) { pc = new Map(); judged = new Set(); }
  for (let j = seq || over ? c + 1 : w; j <= w; j++) { pc.set(j, ft - 1); judged.delete(j); }
  // A word marked wrong: after the mark he said it right (or the mark was too quick)? Then it turns green
  for (const [j, t] of bad) { if (j > w || w - j > 6) { if (w - j > 6) bad.delete(j); continue; } const k = heard.slice(-Math.min(12, Math.max(2, ft - t))), x = new Float32Array(k.reduce((n, y) => n + y.length, 0)); let o = 0; for (const y of k) { x.set(y, o); o += y.length; }
    if (fo.again(x, o / 45, j) < 1) { bad.delete(j); say({ t: "err", id, s: "resolved", k: "wrong_word", w: W[j], own: 1 }); } }
  const fr0 = fr, ask = [];
  // A wrong word makes the sound «unclear» by itself: look at how clear it was 2 seconds before. No clear answer now = ask again with the next word
  if ((seq || over) && fr > 3) for (let j = Math.max(0, c - 2); j < w; j++) if (pc.has(j) && !judged.has(j) && !(W[j][1] === 1 && W[j][2] < 4)) { const q = judge(j); if (q === null) continue; judged.add(j); if (q > 2.5) ask.push(j); }
  if (seq) { let q = 0; for (let j = c + 1; j <= w; j++) { q += fo.size(j); pass.set(j, last + (now - last) * (j - c) / (w - c)); } if (now - last < 3) rate1 = Math.min(.2, Math.max(.05, rate1 * .9 + (now - last) / q * .1)); fr += w - c; }
  else { pass = new Map([[w, now]]); fr = w - r.b + 1; }
  if (!seq && !early && !finding && c >= 0 && fr > 5 && (W[w][0] !== W[c][0] || Math.abs(w - c) > 20)) fo.home = c;   // he jumped from steady reading: the way back stays easy
  else if (fo.home >= 0 && Math.abs(w - fo.home) < 20) fo.home = -1;
  if (!seq && !early && !finding && dev !== 1 && fr0 > 4 && W[w][0] !== 1 && (W[w][0] !== W[c][0] ? !(W[r.b][0] === W[c][0] + 1 && W[r.b][1] === 1 && lastOf(c)) : r.b - c > 20)) mark(good >= 0 && Math.abs(good - c) < 6 ? good + 1 : c + 1);
  if (w > top || w < top - 40 || W[w][0] !== W[top][0]) top = w;
  sync(w, seq);
  const fb0 = fb; fb = r.b; fo.set(w, fr < 4); posAt = done;
  const out = { id, sure: true, soft: haze >= HAZY, w: W[w], b: W[back >= 0 ? back : seq && r.b !== fb0 && r.b < c ? c + 1 : r.b] };
  if (finding) { finding = false; say({ t: "found", ...out }); } else say({ t: "pos", ...out });
  if (WAY.ea && seq) early1(w, .5, 2.5, 1);
  if (seq && fr > 4 && haze < WAY.hz) for (let j = Math.max(1, c - 1); j < w; j++) if (!ask.includes(j) && can(j) && pc.has(j - 1) && miss(j) > WAY.flow) ask.push(j);
  for (const j of ask) if (can(j) && miss(j) > WAY.veto) markOne(j);
}
// The mistake at once. ch: the way he should read, word after word. When the sound costs much on this way for about a second, he left it:
// another word, words left out, another ayah. The mistake is at the word after the last one that was on the way
let ch = null, dev = 0, sum = 0, mu = 1, good = -1, goodT = 0, bad = new Map();   // bad: words marked wrong, and when
const WAY = { t2: 1, t3: 1, t4: 1, za: 1.6, la: 2, ha: .45, lb: 1.5, hb: .3, bk: 1, hz: .33, sl: 1, sp: 4.9, ea: 0, rest: 4, next: 1.5, end: 1.8, flow: 1.9, veto: 1, lo: 6, off: 3, tm: 1, d: 1.5, dm: 1, lim: 4, lm: 2.5, a: .04, ok: 1.5, slur: 2.5, left: 4, in: 2.5, gone: 7, e: .2 };
function way(lp, nf, c, at, r) {
  if (wait.length) weigh();
  if (finding || !ch.ready || dev) return;
  let x = 0; for (let f = 0; f < nf; f++) x += ch.step(lp, f * 45);
  const p = ch.place(), W = fo.words; if (good > gtop || good < gtop - 40 || good >= 0 && W[good][0] !== W[gtop][0]) gtop = Math.max(0, good);
  if (sum <= 0 && x < 3) { good = p; goodT = ft; }
  sum = Math.max(0, sum + x - WAY.d - WAY.dm * mu); mu += (Math.min(x, 6) - mu) * (talked ? WAY.a : 0);
  if (sum <= 0) { if (x < 3) { good = p; goodT = ft; } return; }
  // The follower hears him in another place: half the proof is enough
  const off = at >= 0 && c >= 0 && at !== c && (at < c - 15 || at > c + 3) && r.b >= 0 && at > r.b && r.lead > WAY.off;
  if (sum < (off ? WAY.lo : WAY.lim + WAY.lm * mu) || fr < 4) return;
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
  // He went back before, and now he goes on from where he was: not a mistake
  // Or he says again some words before it
  if (WAY.bk && at >= 0 && at < k - 2 && at > k - 14 && W[at][0] === W[k][0] && r.lead > 0 && is(at - 1).loss < .8) { left = 0; dev = 2; }
  if (gtop > good + 1) for (let j = k + 1; j <= gtop + 2 && j < k + 14 && j < W.length; j++) if (fo.size(j) > 2 && is(j).loss < .8 && is(j).r < .01) { left = 0; k = j; dev = 2; break; }
  if (left < WAY.left) { sum = 0; good = Math.max(good, k - 1); goodT = ft; return; }
  if (k >= W.length || good < 0) return;
  sum = 0; if (W[k][0] !== W[Math.max(0, k - 1)][0] || W[k][1] === 1 && W[k][2] < 4) { dev = 1; return; }   // a new surah: «بسم الله» comes before it
  dev = 1; tell(k, "way", { k: "wrong_word", now: 1 });
}
// Is c in the last ayah of its surah?
const lastOf = c => { const W = fo.words; for (let j = c; j < W.length && j < c + 40; j++) { if (W[j][0] !== W[c][0]) return true; if (W[j][1] !== W[c][1]) return false; } return true; };
function mark(k) { const W = fo.words; if (k >= W.length) return; dev = 1; sum = 0; tell(k, "jump", { k: "wrong_word", now: 1 }); }
// Was word j in the sound since the word before it? The loss per sound: 0 = clearly said, 2 and more = something else was said
function miss(j) {
  const t0 = Math.max(pc.get(j - 1) ?? ft - 9, seen.get(j) ?? 0), q = heard.slice(-Math.min(heard.length, Math.max(2, ft - t0 + 1))), X = new Float32Array(q.reduce((n, y) => n + y.length, 0)); let o = 0; for (const y of q) { X.set(y, o); o += y.length; }
  const z = fo.was(X, o / 45, j); spelt = haze < WAY.hz && z.loss >= WAY.sl && fo.size(j) > 4 ? fo.spell(X, o / 45, j) : 0;
  return spelt > WAY.sp ? Math.max(z.loss, 2) : z.loss;   // one wrong letter is enough when the voice is clear
}
let spelt = 0;
const seen = new Map();   // word -> when it was marked: after that only the new sound counts
const can = j => { const W = fo.words[j]; for (const [q, t] of seen) if (Math.abs(q - j) < 4 && ft - t < (q === j ? 4 : 8)) return false;   // one mistake = one mark
  return dev !== 1 && pc.has(j) && fo.size(j) > 3 && !(W[0] === 1 && W[1] === 4 && W[2] === 1); };   // «مالك» and «ملك» are both right
function markOne(j) { tell(j, "one", { k: "wrong_word", now: 1 }); }
// 2 Jan 2027, his rule: red only when it is surely wrong; a word not heard well gets no line and no sound. So each mark waits about half a second
// and is heard again with the sound that came after it. Red: he left the way (the word is not there, and the next one is not there either), or
// the voice is clear and the letters of the word are others. Anything else is a doubt
let wait = [];
function tell(j, src, more) {
  if (seen.size > 40) seen.clear(); seen.set(j, ft); judged.add(j);
  if (!wait.some(p => p.j === j)) wait.push({ j, src, more, at: ft, from: Math.max(0, Math.min(ft - 3, (pc.get(j - 1) ?? ft - 7) - 1)) });
}
function weigh() {
  const W = fo.words;
  wait = wait.filter(p => {
    const age = ft - p.at; if (age < 1) return true;
    const q = heard.slice(-Math.min(heard.length, ft - p.from)), X = new Float32Array(q.reduce((n, y) => n + y.length, 0)); let o = 0; for (const y of q) { X.set(y, o); o += y.length; }
    const was = j => j >= 0 && j < W.length ? fo.was(X, o / 45, j) : { loss: 9, r: 1 }, a = was(p.j), z = was(p.j + 1);
    let red = 0;
    if (age === 1) red = haze < .3 && a.loss > 2.5 && a.r > .02 && z.loss > 2 && was(p.j - 1).loss < .8;   // very clear: no need to wait more
    else if (z.loss >= WAY.za && haze < WAY.ha && (a.loss >= WAY.la || p.src === "way" && a.loss < 1.1)) red = 1;
    else if (haze < WAY.hb && a.loss >= WAY.lb && fo.spell(X, o / 45, p.j) >= 4.5 && was(p.j - 1).loss < 1) red = 1;
    if (age > 1 && !red) {
      if (WAY.t2 && z.loss >= 2.2 && a.loss >= 2.2 && haze < .6) red = 1;
      else if (WAY.t3 && p.src === "skip" && a.loss >= 2 && haze < .35 && z.loss < 1) red = 1;   // words left out, and the one after them is clear
      else if (WAY.t4 && z.loss >= 1.6 && a.loss >= 1.15 && haze < .33 && fo.spell(X, o / 45, p.j) >= 4.9) red = 1;   // «خبيرا» for «بصيرا», then he stopped
    }
    if (!red && age < 2) return true;
    const j = red && p.src === "way" && a.loss < 1.1 && p.j + 1 < W.length ? p.j + 1 : p.j;   // the word itself was said: the mistake is the one after it
    if (red) { seen.set(j, ft); bad.set(j, ft); say({ t: "err", id, s: "confirmed", w: W[j], ...p.more }); }
    else { if (dev === 1) dev = 2; sum = 0; say({ t: "err", id, s: "doubt", k: "not_clear", w: W[p.j] }); }
    return false;
  });
}
// He stopped after word c (the end of an ayah, a breath): was it this word?
function ended(c) {
  if (finding || fr < 4 || c < 1 || dev === 1) return;
  if (still === 1) { if (can(c) && pc.has(c - 1) && haze < WAY.hz && miss(c) > WAY.end) markOne(c); return; }
  // Or he said something after word c, and it is not the next word and not word c again
  const W = fo.words, k = c + 1; if (k >= W.length || W[k][0] !== W[c][0] || W[k][1] === 1 && W[k][2] < 4 || !pc.has(c) ) return; for (const [q, t] of seen) if (Math.abs(q - k) < 4 && ft - t < 8) return;
  const n = ft - pc.get(c); let left = -fo.size(c) * .4; for (const s of sounds.slice(-Math.max(1, n))) left += s;
  if (left < WAY.rest || n > 28) return;
  const q = heard.slice(-Math.min(heard.length, n)), X = new Float32Array(q.reduce((m, y) => m + y.length, 0)); let o = 0; for (const y of q) { X.set(y, o); o += y.length; }
  if (fo.was(X, o / 45, c).loss < 1) left -= fo.size(c) * .6; if (left < WAY.rest) return;   // most of it was word c itself
  for (let j = Math.max(0, c - 6); j <= Math.min(top > c + 1 ? top + 1 : c, W.length - 1); j++) if (j !== c && j !== k && fo.size(j) > 3 && fo.was(X, o / 45, j).loss < 1) return;   // he says the last words again
  const z = fo.was(X, o / 45, k), m = fo.size(k); if (z.loss > WAY.next && (left > m * .6 || z.loss > 2.5) && (haze < WAY.hz || z.loss > 2.5)) markOne(k);
}
let talked = false, still = 0, top = 0, gtop = 0;   // top: the farthest word of this reading 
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
  tell(w, "one", { k: "wrong_word", now: 1 });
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
// The page knows the place now (or he chose an ayah): only the place is set, the listening goes on
function start(m) {
  const i = fo.at.get((m.at || [m.from.surah, m.from.ayah, 1]).join());
  if (!ses || m.id !== id) { find({ id: m.id, near: [m.from.surah + ":" + m.from.ayah] }); if (i > 0) fo.set(i - 1, true); return; }
  finding = false; fo.home = -1;
  if (i >= 0 && (fo.cur < 0 || Math.abs(fo.cur - i) > 15)) { fo.set(i, true); fb = -1; fr = 0; pass = new Map(); pc = new Map(); judged = new Set(); ch.clear(); }
}

onmessage = async ({ data: m }) => {
  try {
    if (m.t === "load") { await load(m.files); say({ t: "ready" }); }
    else if (m.t === "find") find(m);
    else if (m.t === "start") start(m);
    else if (m.t === "pcm") {
      if (!ses || m.id !== id) return;
      m.pcm = clean(m.pcm, m.rate);
      await push(m.pcm, m.rate);
    } else if (m.t === "gap") { if (m.id === id && dev !== 1) dev = 2; sum = 0; pc = new Map(); heard = []; sounds = [];   // the microphone was closed while he heard the word
    } else if (m.t === "stop") { close(); id = 0; }
  } catch (e) { if (m.t !== "pcm" || m.id === id) say({ t: "fail", id: m.id || 0, at: m.t, m: String(e && e.message || e).slice(0, 200) }); }
};
