// Follower: one Viterbi path over the words of the surahs in the trial. Each 40 ms frame gives the log-probability of every sound.
// A path goes word after word; any other move (back, skip, another surah) costs, and noise or talk costs a little each frame.
export const FOLLOW = { half: .5, jNear: 7, jNext: 7, jAyah: 9, jSur: 14, jFar: 20, jPage: 7, jStart: 14, fill: 4, margin: 5, floor: -3 };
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
  let pcFor = -2, F, Fo, cur, page, early = true, home = -1;
  const reset = (pageKeys, from) => {
    b.fill(NEG); n.fill(NEG); F = 0; Fo = -1; cur = from ?? -1; early = true; pcFor = -2; home = -1;
    page = new Uint8Array(W); for (const v of pageKeys || []) { const [s, a] = v.split(":"); for (let k = 1; ; k++) { const i = at.get(s + "," + a + "," + k); if (i === undefined) break; page[i] = 1; } }
  };
  const bas = Array.from(words, x => x[0] === 1 && (x[1] === 1 || x[1] === 3) || x[0] === 59 && x[1] === 22 && x[2] > 11);   // the basmala: never a place to begin
  const start = w => page[w] ? P.jPage : P.jStart;
  const pen = w => {
    if (bas[w] && !(cur >= 0 && words[cur][0] === words[w][0])) return 1e6;
    if (home >= 0 && w > home - 16 && w < home + 12) return P.jNear;
    if (cur >= 0 && early && w !== cur + 1) return start(w);   // the first words: the place is not sure yet
    if (cur < 0) return start(w);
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
    if (!(inTok && i >= last[w] - (vow[last[w]] || last[w] - first[w] > 3 ? 1 : 0)) && !(i - first[w] + (inTok ? 1 : 0) >= (last[w] - first[w] + 1) * P.half)) w--;    // the word is said when its last sound is heard
    let alt = NEG; for (let j = 0; j < N; j++) { const q = wOf[j]; if (Math.abs(q - w) > 12) { const x = n[j] > b[j] ? n[j] : b[j]; if (x > alt) alt = x; } }
    return { w, b: so, lead: s - Math.max(alt, -60), lost: F - s, cost: cost / nf };
  };
  // Was the word itself right? The sound of the words around it, with this word in the middle against «anything» in the middle.
  // loss: what this word costs more than anything else, per sound of it. About 0 = he said it; high = he said another word. Both ends are free
  function around(lp, nf, A, M, Z) {   // M: the sounds of the word, or null = anything
    const t = [...A, ...(M || [-1]), ...Z], n = t.length, S = 2 * n + 1; let x = new Float64Array(S).fill(NEG), best = NEG;
    for (let f = 0; f < nf; f++) {
      const o = f * V; let g = -1e9; for (let v = 0; v < V; v++) if (lp[o + v] > g) g = lp[o + v];
      const y = new Float64Array(S); x[0] = 0;
      for (let i = 0; i < S; i++) {
        const k = i & 1 ? t[i >> 1] : 0; let q = x[i];
        if (i && x[i - 1] > q) q = x[i - 1];
        if (i & 1 && i > 1 && k !== t[(i >> 1) - 1] && x[i - 2] > q) q = x[i - 2];
        y[i] = k < 0 ? q : q + Math.max(-7, lp[o + k] - g);
      }
      x = y; if (x[2 * n - 1] > best) best = x[2 * n - 1];
    }
    return best;
  }
  const size = w => last[w] - first[w] + 1;
  const OT = new Map(), other = n => {   // about 80 different words of n sounds
    if (!OT.has(n)) { const m = new Map(); for (let w = 0; w < W; w++) if (size(w) === n) { const t = tk.slice(first[w], last[w] + 1); m.set(t.join(), t); } const v = [...m.values()], k = Math.max(1, v.length / 80); OT.set(n, v.filter((_, i) => Math.floor(i / k) !== Math.floor((i - 1) / k))); }
    return OT.get(n);
  };
  function judge(lp, nf, a, w, z) {
    const t = (x, y) => tk.slice(first[x], last[y] + 1), A = a < w ? t(a, w - 1) : [], n = last[w] - first[w] + 1, m = t(w, w);
    // the word after it may be only half said yet
    let Z = w < z ? t(w + 1, z) : []; if (w < z) Z = Z.slice(0, Z.length - (size(z) >> 1));
    // the other ways to say it: the end at a stop, and the beginning when joined
    const forms = [m]; if (vow[last[w]] && n > 2) forms.push(m.slice(0, -1)); if (n > 4) forms.push(m.slice(0, -2), m.slice(1)); if (n > 5) forms.push(m.slice(2));
    const any = around(lp, nf, A, null, Z), it = Math.max(...forms.map(f => around(lp, nf, A, f, Z)));
    // against other words as long as it: how much better does it fit than they do, per sound? This works for a low voice too, where nothing fits well
    let g = 99; if ((any - it) / n > 2) { const C = other(n); let mu = 0; for (const q of C) mu += around(lp, nf, A, q, Z); g = (it - mu / C.length) / n; }
    return { loss: (any - it) / n, tot: any - it, any: -any / Math.max(1, A.length + Z.length), g };
  }
  // Words i..j were passed over, and then b..w were heard. Were i..j in the sound after all? Loss per sound: about 0 = he said them
  function inside(lp, nf, i, j, b, w) {
    const M = tk.slice(first[i], last[j] + 1); let Z = tk.slice(first[b], last[w] + 1); Z = Z.slice(0, Z.length - (size(w) >> 1));
    return nf < M.length ? 99 : (around(lp, nf, [], null, Z) - around(lp, nf, [], M, Z)) / M.length;
  }
  // Was word w somewhere in this sound? loss per sound, and g: how much better it fits than about 80 other words as long as it
  function was(lp, nf, w) {
    const n = size(w), m = tk.slice(first[w], last[w] + 1), L = q => around(lp, nf, [], q, []), any = L(null);
    const F = [m]; if (vow[last[w]] && n > 2) F.push(m.slice(0, -1)); if (n > 4) F.push(m.slice(1), m.slice(0, -2));
    const it = Math.max(...F.map(L)); let mu = 0, r = 0; const C = other(n); for (const q of C) { const x = L(q); mu += x; if (x > it) r++; }
    return { loss: (any - it) / n, g: (it - mu / C.length) / n, r: r / C.length };
  }
  // Letter by letter, for a clear voice: a word with one or two other letters («خبيرا» for «بصيرا») fits well as a whole. Letters that sound
  // near each other, and the vowels, do not count. The answer is how much the wrong letters cost together: 0 = every letter was there
  const KIN = (() => { const g = ["صسزث", "طتدضظDT", "ذزظث", "قكQ", "لɫنر", "رʀل", "نمŋɱ§ل", "ءع", "حه", "بB", "جJشيد", "aāiīuūوي"], L = new Map(); for (const [c, i] of id) { const s = new Set([i]); for (const x of g) if (x.includes(c)) for (const y of x) if (id.has(y)) s.add(id.get(y)); L.set(i, [...s]); } return L; })();
  const hold = new Set(["ء", "ه", "§", "Q", "T", "D", "B", "J", "a", "i", "u", "ā", "ī", "ū"].map(c => id.get(c)));   // weak sounds: may be missing
  function spell(lp, nf, w) {
    let m = tk.slice(first[w], last[w] + 1); if (m.length > 4 && hold.has(m[m.length - 1])) m = m.slice(0, -1); if (m.length > 4 && !hold.has(m[m.length - 1])) m = m.slice(0, -1);   // the end of a word is often weak
    const n = m.length, S = 2 * n + 1; let x = new Float64Array(S).fill(NEG), best = NEG;
    for (let f = 0; f < nf; f++) {
      const o = f * V; let g = -1e9; for (let v = 0; v < V; v++) if (lp[o + v] > g) g = lp[o + v];
      const y = new Float64Array(S), e = k => { let q = -1e9; for (const v of KIN.get(k)) if (lp[o + v] > q) q = lp[o + v]; return Math.max(-5, q - g); }, eb = Math.max(-5, lp[o] - g); x[0] = 0;
      for (let i = 0; i < S; i++) {
        let q = x[i]; if (i && x[i - 1] > q) q = x[i - 1]; if (i & 1 && i > 1 && x[i - 2] > q) q = x[i - 2];
        if (i > 1 && hold.has(m[(i - (i & 1 ? 3 : 2)) / 2]) ) { const p = i - (i & 1 ? 3 : 2); if (p >= 0 && x[p] - .5 > q) q = x[p] - .5; }
        y[i] = q + (i & 1 ? e(m[i >> 1]) : eb);
      }
      x = y; for (let i = Math.max(1, S - 4); i < S; i++) { const end = i >= S - 2 || hold.has(m[n - 1]); if (end && x[i] > best) best = x[i]; }
    }
    return -best;
  }
  // The word he is saying now (w), heard only in part: loss per sound of its first part, after the word before it
  function part(lp, nf, w, share) {
    const A = tk.slice(first[w - 1], last[w - 1] + 1), n = Math.max(2, Math.ceil(size(w) * share)), m = tk.slice(first[w], first[w] + n), any = around(lp, nf, A, null, []);
    return { loss: (any - Math.max(around(lp, nf, A, m, []), n > 2 ? around(lp, nf, A, m.slice(1), []) : NEG)) / n, any: -any / A.length };
  }
  return { vowels: new Set(["a", "i", "u"].map(c => id.get(c))), judge, inside, was, spell, part, again: (lp, nf, w) => (around(lp, nf, [], null, []) - Math.max(around(lp, nf, [], tk.slice(first[w], last[w] + 1), []), vow[last[w]] ? around(lp, nf, [], tk.slice(first[w], last[w]), []) : NEG)) / size(w), toks: w => tk.slice(first[w], last[w] + 1), onPage: w => !!page[w], words, at, reset, push, set: (w, e) => { cur = w; early = !!e; pcFor = -2; }, size, get cur() { return cur; }, get home() { return home; }, set home(h) { if (h !== home) { home = h; pcFor = -2; } } };
}
