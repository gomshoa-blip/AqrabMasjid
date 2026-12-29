# «سمّع لي» engine (site/quran/listen)
Open source, works on the phone with no internet: Tilawa v6 (code and models MIT, github.com/yazinsai/tilawa), ONNX Runtime Web 1.30.0 (MIT), Quran reference from Tanzil (CC-BY-3.0).

Build again:
1. `npm i @tilawa/core@3.0.0 onnxruntime-web@1.30.0 esbuild` in an empty folder, copy `worker.js` there.
2. `parts.js`: `export * from "<core>/dist/index.js"; export { BUNDLED_PHRASES } from "<core>/dist/tilawa.js";`
3. `npx esbuild worker.js --bundle --minify --format=iife --alias:tilawa-parts=./parts.js --define:import.meta.url=self.location.href --outfile=engine.js`
4. model.onnx and verifier.onnx: release `models-v6` of the Tilawa repo (tilawa-v6-lite-int8-2.onnx, tilawa-v6-verifier-int8-2.onnx). ort.wasm: `ort-wasm-simd-threaded.wasm`. ref.json: `ref-v6-45.json` from the package.
5. Changed a file? Raise ENG_V and the sizes in ENG_F in site/quran/index.html. Each file must stay under 25 MB (Cloudflare).

Test: `node test.js <clip.wav> [strict|find|move]` (Chromium with a real recitation played as the microphone).
