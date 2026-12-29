// «سمّع لي» without internet: the listening engine (Tilawa v6, MIT) in its own thread.
// The page sends the model files (kept on the phone) and the microphone sound; it gets back the word being read and the mistakes.
import * as ort from "onnxruntime-web/wasm";
import { createEngine, MODEL_REGISTRY, ortBackend, createV6Verifier, loadReferenceIndex, BUNDLED_PHRASES } from "tilawa-parts";

const SHORT = 58, LOUD = 0.008, WIDE = 8;   // first surah of the last three parts; voice level; seconds of voice before looking in the whole Quran
let engine = null, short = null, ses = null, id = 0, got = 0, done = 0, run = 0;
let buf = [], bufS = 0, keep = 6;   // the last seconds of sound: heard again when the place is found
const say = m => postMessage(m);

async function load(f) {
  ort.env.wasm.numThreads = 1;
  ort.env.wasm.wasmBinary = f.wasm;
  const o = { executionProviders: ["wasm"] }, tier = MODEL_REGISTRY.tiers[0];
  const net = await ortBackend(ort, new Uint8Array(f.model), "onnxruntime-web/wasm", o);
  const ver = await ortBackend(ort, new Uint8Array(f.verifier), "onnxruntime-web/wasm", o);
  const model = { manifest: tier.manifest, backend: net, supported: tier.supported, verifier: createV6Verifier(MODEL_REGISTRY.verifier.manifest, ver),
      gate: MODEL_REGISTRY.gate, shift10ms: tier.manifest.shift10ms, fallbacks: [] };
  const ref = JSON.parse(new TextDecoder().decode(f.ref)), make = r => createEngine({ model, reference: loadReferenceIndex(r), phrases: BUNDLED_PHRASES });
  engine = make(ref);
  short = make({ ...ref, packedAyahs: ref.packedAyahs.filter(a => a[0] >= SHORT) });   // «آخر ٣ أجزاء»: the last three parts
}

function close() { run++; if (ses) try { ses.dispose(); } catch (_) {} ses = null; got = done = 0; }

async function push(pcm, rate) {
  const me = run, n = pcm.length / rate; got += n;
  try { await ses.pushAudio(pcm, rate); } catch (e) { if (me === run) throw e; return; }
  if (me !== run) return;
  done += n; say({ t: "lag", id, s: got - done });
}

// The reader starts anywhere: listen until only one place in the Quran fits.
// «آخر ٣ أجزاء» on: look there first; after 8 seconds of voice with no result, look in the whole Quran with the same sound.
let wide = true, voice = 0;
function find(m) { id = m.id; buf = []; bufS = 0; keep = 45; voice = 0; look(!m.short); }
function look(all) {
  close(); wide = all;
  const me = run, order = {}; let n = 0;
  ses = (all ? engine : short).startFreeRecitation();
  ses.subscribe(e => {
    if (me !== run || e.type !== "position" || e.state !== "locked" || !e.observed[0]) return;
    const o = e.observed[0], a = o.span.start, w = o.word;
    // Few places to compare with: ask for 4 clear words, as the same short words may be in other surahs
    if (!all && (o.confidence < 0.9 || o.per > 0.15 || (a.surah === w.surah && a.ayah === w.ayah && w.word - a.word < 3))) return;
    say({ t: "found", id, w: [w.surah, w.ayah, w.word], b: [a.surah, a.ayah, a.word] });
  });
}
function heard(b) {   // still looking in the short surahs: count the voice
  let q = 0; for (let i = 0; i < b.pcm.length; i += 4) q += b.pcm[i] * b.pcm[i];
  if (Math.sqrt(q * 4 / b.pcm.length) > LOUD) voice += b.pcm.length / b.rate;
  return voice >= WIDE;
}

function start(m) {
  close(); id = m.id;
  let old = [], t = 0;   // only the last 6 seconds are heard again
  if (m.again) for (let i = buf.length - 1; i >= 0 && t < 6; i--) { old.unshift(buf[i]); t += buf[i].pcm.length / buf[i].rate; }
  wide = true; buf = []; bufS = 0; keep = 6;
  begin(m);
  return Promise.all(old.map(b => push(b.pcm, b.rate)));
}

function begin(m) {
  const me = run;
  ses = engine.startMemorization({ from: m.from, to: m.to }, { confirm: { after: "next-word" } });
  ses.subscribe(e => {
    if (me !== run) return;
    if (e.type === "position") {
      const o = e.observed[0];
      if (o && e.state === "locked") say({ t: "pos", id, w: [o.word.surah, o.word.ayah, o.word.word], b: [o.span.start.surah, o.span.start.ayah, o.span.start.word] });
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
      if (!wide && heard(m)) { look(true); await Promise.all(buf.map(b => push(b.pcm, b.rate))); }
      else await push(m.pcm, m.rate);
    } else if (m.t === "stop") { close(); id = 0; buf = []; bufS = 0; }
  } catch (e) { if (m.t !== "pcm" || m.id === id) say({ t: "fail", id: m.id || 0, at: m.t, m: String(e && e.message || e).slice(0, 200) }); }
};
