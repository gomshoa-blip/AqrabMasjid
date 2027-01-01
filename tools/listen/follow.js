// Follower: one Viterbi path over the words of the surahs in the trial. Each 40 ms frame gives the log-probability of every sound.
// A path goes word after word; any other move (back, skip, another surah) costs, and noise or talk costs a little each frame.
export const FOLLOW = { jNear: 7, jNext: 7, jAyah: 9, jSur: 14, jFar: 20, jPage: 7, jStart: 14, fill: 4, margin: 5, floor: -3 };
export function createFollower(ref, tokens, opt) {
  const P = { ...FOLLOW, ...opt }, id = new Map([...tokens].map((c, i) => [c, i + 1]));
  const words = [], tk = [], first = [], at = new Map();
  for (const [s, a, ws] of ref.packedAyahs) ws.forEach((d, k) => {
    const t = [...ref.dict[d][1]].map(c => id.get(c)).filter(x => x);
    at.set(s + "," + a + "," + (k + 1), words.length); first.push(tk.length); words.push([s, a, k + 1]); tk.push(...t);
  });
  const N = tk.length, W = words.length, last = new Int32Array(W), wOf = new Int32Array(N);
  for (let w = 0; w < W; w++) { last[w] = (w + 1 < W ? first[w + 1] : N) - 1; for (let i = first[w]; i <= last[w]; i++) wOf[i] = w; }
  const vow = new Uint8Array(N); { const q = new Set(["a", "i", "u"].map(c => id.get(c))); for (let w = 0; w < W; w++) if (last[w] > first[w] && q.has(tk[last[w]])) vow[last[w]] = 1; }   // a last vowel may go (stop)
  const V = tokens.length + 1, NEG = -1e9;
  let b = new Float64Array(N + 1), n = new Float64Array(N), bo = new Int32Array(N + 1), no = new Int32Array(N);   // b[i]: blank before token i; n[i]: in token i; o: the word where the path began
  let pcFor = -2, F, Fo, cur, page, early = true;
  const reset = (pageKeys, from) => {
    b.fill(NEG); n.fill(NEG); F = 0; Fo = -1; cur = from ?? -1; early = true; pcFor = -2;
    page = new Uint8Array(W); for (const v of pageKeys || []) { const [s, a] = v.split(":"); for (let k = 1; ; k++) { const i = at.get(s + "," + a + "," + k); if (i === undefined) break; page[i] = 1; } }
  };
  const bas = Array.from(words, x => x[0] === 1 && (x[1] === 1 || x[1] === 3) || x[0] === 59 && x[1] === 22 && x[2] > 11);   // the basmala: never a place to begin
  const pen = w => {
    if (bas[w] && !(cur >= 0 && words[cur][0] === words[w][0])) return 1e6;
    if (cur >= 0 && early && w !== cur + 1) return page[w] ? P.jPage : P.jStart;   // the first words: the place is not sure yet
    if (cur < 0) return page[w] ? P.jPage : P.jStart;
    const d = w - cur; if (d === 1) return 1;
    if (d > -16 && d < 4) return P.jNear;
    if (words[w][0] === words[cur][0] + 1 && words[w][1] === 1 && words[w][2] === 1) return P.jNext;   // the next surah begins
    if (d > 0 && d < 20 && words[w][2] === 1) return P.jAyah;   // the next ayahs
    return words[w][0] === words[cur][0] ? P.jSur : P.jFar;
  };
  const pc = new Float64Array(W);
  // lp: frames * V. Returns {w, b, lead}: the last word said, the word where this path began, and how much better it is than any other place
  const push = (lp, nf) => {
    let cost = 0;   // how far the sound is from the words: about 0 when the voice is clear
    for (let f = 0; f < nf; f++) {
      const o = f * V; let g = -1e9; for (let v = 0; v < V; v++) if (lp[o + v] > g) g = lp[o + v];
      const e = v => Math.max(P.floor, lp[o + v] - g), eb = e(0);
      if (pcFor !== cur) { for (let w = 0; w < W; w++) pc[w] = pen(w); pcFor = cur; }
      let pn = NEG, pno = -1, qn = NEG, qno = -1, top = NEG, topo = -1, pnTk = -1, bb0 = NEG;
      const Fs = F, Fso = Fo;
      for (let i = 0; i < N; i++) {
        const t = tk[i], w = wOf[i], st = first[w] === i; let bb = b[i], bbo = bo[i];
        // into the blank before token i: from itself, or from the token before
        let nb = bb, nbo = bbo; if (pn > nb) { nb = pn; nbo = pno; }
        // into token i: itself, the blank before it, or the token before (when it is another sound)
        let nn = n[i], nno = no[i]; if (bb > nn) { nn = bb; nno = bbo; } if (pn > nn && pnTk !== t) { nn = pn; nno = pno; }
        if (st && i && vow[i - 1]) { if (qn > nn) { nn = qn; nno = qno; } if (qn > nb) { nb = qn; nbo = qno; } }
        if (st) { const j = Fs - pc[w]; if (j > nn) { nn = j; nno = w === cur + 1 && Fso >= 0 ? Fso : w; } }
        qn = Math.max(pn, bb0); qno = pno; bb0 = bb; pn = n[i]; pno = no[i]; pnTk = t;
        b[i] = nb + eb; bo[i] = nbo; const x = nn + e(t); n[i] = x; no[i] = nno;
        if (x > top) { top = x; topo = nno; } if (b[i] > top) { top = b[i]; topo = nbo; }
      }
      const tb = Math.max(b[N], pn); bo[N] = pn > b[N] ? pno : bo[N]; b[N] = tb + eb;
      F = F - (eb > -0.1 ? 0.02 : P.fill); if (top > F) { F = top; Fo = topo; }
      // keep the numbers small
      const m = Math.max(F, top); cost -= m; F -= m; for (let i = 0; i < N; i++) { b[i] -= m; n[i] -= m; } b[N] -= m;
    }
    // the best state, and the best one of another place
    let s = NEG, si = -1, so = 0; for (let i = 0; i < N; i++) { if (n[i] > s) { s = n[i]; si = i * 2 + 1; so = no[i]; } if (b[i] > s) { s = b[i]; si = i * 2; so = bo[i]; } }
    const i = si >> 1, inTok = si & 1; let w = wOf[i];
    if (!(inTok && i >= last[w] - (vow[last[w]] || last[w] - first[w] > 3 ? 1 : 0))) w--;    // the word is said when its last sound is heard
    let alt = NEG; for (let j = 0; j < N; j++) { const q = wOf[j]; if (Math.abs(q - w) > 12) { const x = n[j] > b[j] ? n[j] : b[j]; if (x > alt) alt = x; } }
    return { w, b: so, lead: s - Math.max(alt, -60), lost: F - s, cost: cost / nf };
  };
  // Was this word said? The sound of some seconds, with the word and without it: above 0 = said
  const align = (lp, nf, t) => {
    const n = t.length; let x = new Float64Array(2 * n + 1).fill(NEG); x[0] = 0;
    for (let f = 0; f < nf; f++) {
      const o = f * V; let g = -1e9; for (let v = 0; v < V; v++) if (lp[o + v] > g) g = lp[o + v];
      const y = new Float64Array(2 * n + 1);
      for (let i = 0; i <= 2 * n; i++) {
        let q = x[i]; if (i && x[i - 1] > q) q = x[i - 1]; if (i & 1 && i > 1 && t[i >> 1] !== t[(i >> 1) - 1] && x[i - 2] > q) q = x[i - 2];
        y[i] = q + Math.max(-7, lp[o + (i & 1 ? t[i >> 1] : 0)] - g);
      }
      x = y;
    }
    return n ? Math.max(x[2 * n], x[2 * n - 1]) : x[0];
  };
  function spoken(lp, nf, a, w, z) {   // a..z: the words heard in this sound
    const t = (x, y) => tk.slice(first[x], last[y] + 1), A = a < w ? t(a, w - 1) : [], Z = w < z ? t(w + 1, z) : [];
    return align(lp, nf, [...A, ...t(w, w), ...Z]) - align(lp, nf, [...A, ...Z]);
  }
  return { words, at, reset, push, set: (w, e) => { cur = w; early = !!e; pcFor = -2; }, size: w => last[w] - first[w] + 1, spoken, get cur() { return cur; } };
}
