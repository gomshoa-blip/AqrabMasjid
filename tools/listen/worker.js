// «سمّع لي» without internet: the listening engine (Tilawa v6, MIT) in its own thread.
// The page sends the model files (kept on the phone) and the microphone sound; it gets back the word being read and the mistakes.
import * as ort from "onnxruntime-web/wasm";
import { createEngine, MODEL_REGISTRY, ortBackend, createV6Verifier, loadReferenceIndex, BUNDLED_PHRASES } from "tilawa-parts";

let engine = null, ses = null, id = 0, got = 0, done = 0;
const say = m => postMessage(m);

async function load(f) {
  ort.env.wasm.numThreads = 1;
  ort.env.wasm.wasmBinary = f.wasm;
  const o = { executionProviders: ["wasm"] }, tier = MODEL_REGISTRY.tiers[0];
  const model = await ortBackend(ort, new Uint8Array(f.model), "onnxruntime-web/wasm", o);
  const ver = await ortBackend(ort, new Uint8Array(f.verifier), "onnxruntime-web/wasm", o);
  engine = createEngine({
    model: { manifest: tier.manifest, backend: model, supported: tier.supported, verifier: createV6Verifier(MODEL_REGISTRY.verifier.manifest, ver),
      gate: MODEL_REGISTRY.gate, shift10ms: tier.manifest.shift10ms, fallbacks: [] },
    reference: loadReferenceIndex(JSON.parse(new TextDecoder().decode(f.ref))), phrases: BUNDLED_PHRASES,
  });
}

function start(m) {
  if (ses) try { ses.dispose(); } catch (_) {}
  id = m.id; got = done = 0;
  const me = id;
  ses = engine.startMemorization({ from: m.from, to: m.to }, { confirm: { after: "next-word" } });
  ses.subscribe(e => {
    if (me !== id) return;
    if (e.type === "position") {
      const o = e.observed[0];
      if (o && e.state === "locked") say({ t: "pos", id: me, w: [o.word.surah, o.word.ayah, o.word.word], b: [o.span.start.surah, o.span.start.ayah, o.span.start.word] });
    } else if (e.type === "checker" && (e.state !== "suspected" || e.errorClass === "skipped_passage"))
      say({ t: "err", id: me, s: e.state, k: e.errorClass, w: [e.location.surah, e.location.ayah, e.location.word] });
  });
}

onmessage = async ({ data: m }) => {
  try {
    if (m.t === "load") { await load(m.files); say({ t: "ready" }); }
    else if (m.t === "start") { start(m); say({ t: "started", id }); }
    else if (m.t === "pcm") {
      if (!ses || m.id !== id) return;
      const me = id, n = m.pcm.length / m.rate; got += n;
      await ses.pushAudio(m.pcm, m.rate);
      if (me !== id) return;
      done += n; say({ t: "lag", id: me, s: got - done });
    } else if (m.t === "stop") { id = 0; if (ses) ses.dispose(); ses = null; }
  } catch (e) { if (m.t !== "pcm" || m.id === id) say({ t: "fail", id: m.id || 0, at: m.t, m: String(e && e.message || e).slice(0, 200) }); }
};
