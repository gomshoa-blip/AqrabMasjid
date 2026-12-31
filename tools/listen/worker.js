// «سمّع لي» without internet: the listening engine (Tilawa v6, MIT) in its own thread.
// The page sends the model files (kept on the phone) and the microphone sound; it gets back the word being read and the mistakes.
import * as ort from "onnxruntime-web/wasm";
import { createEngine, MODEL_REGISTRY, ortBackend, createV6Verifier, loadReferenceIndex, BUNDLED_PHRASES } from "tilawa-parts";

let model = null, ayahs = null, refAll = null, loc = { k: "", e: null };   // loc: an engine that knows only the surah being read and the next one
let sc = null, scAt = 0, posAt = 0;   // the scout: when he is not heard here for some seconds, it looks for him in the other surahs
let engine = null, ses = null, id = 0, got = 0, done = 0, run = 0;
let buf = [], bufS = 0, keep = 6;   // the last seconds of sound: heard again when the place is found
const say = m => postMessage(m);

async function load(f) {
  ort.env.wasm.numThreads = 1;
  ort.env.wasm.wasmBinary = f.wasm;
  const o = { executionProviders: ["wasm"] }, tier = MODEL_REGISTRY.tiers[0];
  const net = await ortBackend(ort, new Uint8Array(f.model), "onnxruntime-web/wasm", o);
  const ver = await ortBackend(ort, new Uint8Array(f.verifier), "onnxruntime-web/wasm", o);
  model = { manifest: tier.manifest, backend: net, supported: tier.supported, verifier: createV6Verifier(MODEL_REGISTRY.verifier.manifest, ver),
      gate: MODEL_REGISTRY.gate, shift10ms: tier.manifest.shift10ms, fallbacks: [] };
  const ref = JSON.parse(new TextDecoder().decode(f.ref));
  // On trial with the last parts only (from this surah on): fewer places to compare, so it knows the ayah sooner
  ref.packedAyahs = ref.packedAyahs.filter(a => a[0] >= (f.from || 1));
  ayahs = ref.packedAyahs; refAll = ref;
  engine = createEngine({ model, reference: loadReferenceIndex(ref), phrases: BUNDLED_PHRASES });
}

function noScout() { if (sc) try { sc.dispose(); } catch (_) {} sc = null; }
function close() { run++; noScout(); if (ses) try { ses.dispose(); } catch (_) {} ses = null; got = done = 0; scAt = posAt = 0; }

async function push(pcm, rate) {
  const me = run, n = pcm.length / rate; got += n;
  try { await ses.pushAudio(pcm, rate); } catch (e) { if (me === run) throw e; return; }
  if (me !== run) return;
  done += n; say({ t: "lag", id, s: got - done });
  if (!from) return;
  if (sc) { const x = sc; try { await x.pushAudio(pcm, rate); } catch (e) { if (sc === x) noScout(); } if (sc && (done - scAt > 15 || got - done > 2)) { noScout(); posAt = done; } }
  else if (done - posAt > 2 && got - done < 1) scout();
}

// The reader starts anywhere. The engine is sure only when one place fits, which can take long.
// So we choose earlier, and a place on the open page counts most.
// A wrong choice is not a problem: in the first words the page still moves to the right place.
function find(m) {
  close(); id = m.id; from = 0; buf = []; bufS = 0; keep = 45;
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
    const out = { id, w: [w.surah, w.ayah, w.word], b: [a.surah, a.ayah, a.word] };
    if (n >= 2 && (e.state === "locked" && top.per <= 0.2 || n >= (on ? 2 : 3) && max / sum >= 0.8 && top.confidence >= 0.3 && top.per <= 0.12 || n >= 4 && on && max / sum >= 0.9 && top.per <= 0.3)) return say({ t: "found", ...out });
    const k = out.b + ">" + out.w; if (n >= 2 && k !== was) { was = k; say({ t: "maybe", ...out }); }   // to show him that he is heard
  });
}

let from = 0, to = 0;
function scout() {
  const me = run, x = sc = engine.startFreeRecitation(); scAt = done;
  x.subscribe(e => {
    if (me !== run || sc !== x || e.type !== "position" || e.state !== "locked" || !e.observed[0]) return;
    const o = e.observed[0], a = o.span.start, w = o.word;
    if (w.surah >= from && w.surah <= to || a.surah !== w.surah || o.per > 0.2 || o.confidence < 0.2 || a.ayah === w.ayah && w.word - a.word < 3) return;
    say({ t: "else", id, w: [w.surah, w.ayah, w.word], b: [a.surah, a.ayah, a.word] });
  });
  // The last 4 seconds only: more would hold the phone
  let old = [], t = 0; for (let i = buf.length - 1; i >= 0 && t < 4; i--) { old.unshift(buf[i]); t += buf[i].pcm.length / buf[i].rate; }
  for (const b of old) x.pushAudio(b.pcm, b.rate).catch(() => {});
}
// Only his surah and the next one: when a word is not clear, the engine does not look for him in the other surahs, so it does not leave words out
function local(a, b) {
  const k = a + "-" + b; if (loc.k !== k) loc = { k, e: createEngine({ model, reference: loadReferenceIndex({ ...refAll, packedAyahs: ayahs.filter(x => x[0] >= a && x[0] <= b) }), phrases: BUNDLED_PHRASES }) };
  return loc.e;
}

function start(m) {
  close(); id = m.id; from = m.from.surah; to = m.to.surah;
  let old = [], t = 0;   // only the last 6 seconds are heard again
  if (m.again) for (let i = buf.length - 1; i >= 0 && t < 6; i--) { old.unshift(buf[i]); t += buf[i].pcm.length / buf[i].rate; }
  buf = []; bufS = 0; keep = 6;
  begin(m);
  return Promise.all(old.map(b => push(b.pcm, b.rate)));
}

function begin(m) {
  const me = run;
  ses = local(from, to).startMemorization({ from: m.from, to: m.to }, { confirm: { after: "next-word" }, confirmOmission: { afterWords: 1 } });
  ses.subscribe(e => {
    if (me !== run) return;
    if (e.type === "position") {
      const o = e.observed[0];
      if (o && e.state === "locked") { const sure = o.confidence >= 0.05; if (sure) { posAt = done; noScout(); } say({ t: "pos", id, sure, w: [o.word.surah, o.word.ayah, o.word.word], b: [o.span.start.surah, o.span.start.ayah, o.span.start.word] }); }
    } else if (e.type === "checker" && (e.state !== "suspected" || e.errorClass === "skipped_passage"))
      say({ t: "err", id, s: e.state, k: e.errorClass, w: [e.location.surah, e.location.ayah, e.location.word] });
  });
}

onmessage = async ({ data: m }) => {
  try {
    if (m.t === "load") { await load(m.files); say({ t: "ready" }); }
    else if (m.t === "find") find(m);
    else if (m.t === "start") await start(m);
    else if (m.t === "pcm") {
      if (!ses || m.id !== id) return;
      buf.push({ pcm: m.pcm, rate: m.rate }); bufS += m.pcm.length / m.rate;
      while (bufS > keep) { const b = buf.shift(); bufS -= b.pcm.length / b.rate; }
      await push(m.pcm, m.rate);
    } else if (m.t === "stop") { close(); id = 0; buf = []; bufS = 0; }
  } catch (e) { if (m.t !== "pcm" || m.id === id) say({ t: "fail", id: m.id || 0, at: m.t, m: String(e && e.message || e).slice(0, 200) }); }
};
