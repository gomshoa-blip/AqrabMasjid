// «سمّع لي» without internet: the listening engine (Tilawa v6, MIT) in its own thread.
// The page sends the model files (kept on the phone) and the microphone sound; it gets back the word being read and the mistakes.
import * as ort from "onnxruntime-web/wasm";
import { createEngine, MODEL_REGISTRY, ortBackend, createV6Verifier, loadReferenceIndex, BUNDLED_PHRASES } from "tilawa-parts";

let engine = null, ses = null, id = 0, got = 0, done = 0, run = 0;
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
  const ref = JSON.parse(new TextDecoder().decode(f.ref));
  // On trial with the last parts only (from this surah on): fewer places to compare, so it knows the ayah sooner
  ref.packedAyahs = ref.packedAyahs.filter(a => a[0] >= (f.from || 1));
  engine = createEngine({ model, reference: loadReferenceIndex(ref), phrases: BUNDLED_PHRASES });
}

function close() { run++; if (ses) try { ses.dispose(); } catch (_) {} ses = null; got = done = 0; }

async function push(pcm, rate) {
  const me = run, n = pcm.length / rate; got += n;
  try { await ses.pushAudio(pcm, rate); } catch (e) { if (me === run) throw e; return; }
  if (me !== run) return;
  done += n; say({ t: "lag", id, s: got - done });
}

// The reader starts anywhere. The engine is sure only when one place fits, which can take long.
// So we choose earlier, and a place on the open page counts most.
// A wrong choice is not a problem: in the first words the page still moves to the right place.
function find(m) {
  close(); id = m.id; buf = []; bufS = 0; keep = 45;
  const me = run, near = new Set(m.near || []); let was = "";
  ses = engine.startFreeRecitation();
  ses.subscribe(e => {
    if (me !== run || e.type !== "position" || !e.observed[0]) return;
    let top = null, max = 0, sum = 0;
    for (const o of e.observed) {
      const q = o.confidence * (near.has(o.word.surah + ":" + o.word.ayah) ? 20 : 1);
      sum += q; if (q > max) { max = q; top = o; }
    }
    const a = top.span.start, w = top.word, on = near.has(w.surah + ":" + w.ayah), n = a.surah === w.surah && a.ayah === w.ayah ? w.word - a.word + 1 : 9;
    const out = { id, w: [w.surah, w.ayah, w.word], b: [a.surah, a.ayah, a.word] };
    if (n >= 2 && (e.state === "locked" && top.per <= 0.2 || n >= (on ? 2 : 3) && max / sum >= 0.8 && top.confidence >= 0.3 && top.per <= 0.12)) return say({ t: "found", ...out });
    const k = out.b + ">" + out.w; if (n >= 2 && k !== was) { was = k; say({ t: "maybe", ...out }); }   // to show him that he is heard
  });
}

function start(m) {
  close(); id = m.id;
  let old = [], t = 0;   // only the last 6 seconds are heard again
  if (m.again) for (let i = buf.length - 1; i >= 0 && t < 6; i--) { old.unshift(buf[i]); t += buf[i].pcm.length / buf[i].rate; }
  buf = []; bufS = 0; keep = 6;
  begin(m);
  return Promise.all(old.map(b => push(b.pcm, b.rate)));
}

function begin(m) {
  const me = run;
  ses = engine.startMemorization({ from: m.from, to: m.to }, { confirm: { after: "next-word" }, confirmOmission: { afterWords: 1 } });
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
      await push(m.pcm, m.rate);
    } else if (m.t === "stop") { close(); id = 0; buf = []; bufS = 0; }
  } catch (e) { if (m.t !== "pcm" || m.id === id) say({ t: "fail", id: m.id || 0, at: m.t, m: String(e && e.message || e).slice(0, 200) }); }
};
