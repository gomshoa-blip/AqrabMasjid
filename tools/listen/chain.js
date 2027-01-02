// The words he should say now, one after the other. How much does the sound cost on this way, more than the best sounds heard?
export function createChain(fo, V, opt) {
  const P = { floor: -3.5, again: 5, back: 10, ahead: 30, skipv: true, leak: .12, ...opt };
  let T, wi, st, lastOf, vow, b, n, bp, np, w0, S = 0, base = .1, mark = -1, clean = -1, bw, nw;
  const isV = k => fo.vowels.has(k);
  function set(c, keepS) {   // he has said word c
    w0 = Math.max(0, c - P.back); const w1 = Math.min(fo.words.length - 1, c + P.ahead); T = []; wi = []; st = []; vow = [];
    for (let w = w0; w <= w1; w++) { const t = fo.toks(w); t.forEach((k, i) => { T.push(k); wi.push(w); st.push(i === 0); vow.push(i === t.length - 1 && t.length > 1 && isV(k)); }); }
    const N = T.length; b = new Float64Array(N + 1).fill(-1e9); n = new Float64Array(N).fill(-1e9);
    for (let i = 0; i <= N; i++) if (i === N || st[i] && wi[i] === c + 1) { b[i] = 0; break; }
    for (let i = 0; i < N; i++) if (wi[i] === c) n[i] = (i + 1 < N && wi[i + 1] === c) ? -3 : 0;
    if (!keepS) S = 0; mark = clean = c;
  }
  // one frame. Returns the cost of this frame
  function step(lp, o) {
    let g = -1e9; for (let v = 0; v < V; v++) if (lp[o + v] > g) g = lp[o + v];
    const e = k => Math.max(P.floor, lp[o + k] - g), eb = e(0), N = T.length;
    let F = -1e9, fi = 0; for (let i = 0; i < N; i++) { const q = Math.max(n[i], b[i]); if (q > F) { F = q; fi = i; } } if (b[N] > F) { F = b[N]; fi = N - 1; }
    const fw = wi[fi]; let pn = -1e9, qn = -1e9, pb = -1e9, top = -1e9, tk = -1;
    for (let i = 0; i < N; i++) {
      const bb = b[i], nn0 = n[i]; let nb = Math.max(bb, pn), nn = Math.max(nn0, bb, T[i] !== tk ? pn : -1e9);
      if (st[i] && i && vow[i - 1]) { nn = Math.max(nn, qn - .5); nb = Math.max(nb, qn - .5); }
      if (st[i] && wi[i] <= fw && fw - wi[i] <= P.back) nn = Math.max(nn, F - P.again);   // he says some words again
      qn = Math.max(pn, pb); pb = bb; pn = nn0; tk = T[i];
      b[i] = nb + eb; n[i] = nn + e(T[i]); top = Math.max(top, b[i], n[i]);
    }
    b[N] = Math.max(b[N], pn) + eb; top = Math.max(top, b[N]);
    for (let i = 0; i < N; i++) { b[i] -= top; n[i] -= top; } b[N] -= top;
    return F - top;
  }
  function place() {   // the last word said on this way
    let s = -1e9, k = 0, tok = 0; for (let i = 0; i < T.length; i++) { if (n[i] > s) { s = n[i]; k = i; tok = 1; } if (b[i] > s) { s = b[i]; k = i; tok = 0; } }
    const w = wi[k]; if (b[T.length] > s) return w; let e = k; while (e + 1 < T.length && wi[e + 1] === w) e++; return tok && e - k <= (vow[e] ? 1 : 0) ? w : w - 1;
  }
  return { set, step, place, clear() { T = null; }, get ready() { return !!T; } };
}
