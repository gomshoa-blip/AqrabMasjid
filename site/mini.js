/* 22 Dec 2026: Quran mini player on the other pages (not on «الباقيات»: its mic pauses the recitation).
   The recitation keeps going when you leave the mushaf; this bar shows it at the bottom of the page:
   pause / play, close, and tap to go back to the mushaf.
   iPhone app: Apple's player keeps playing (ReciteBridge); we only show it and send pause/resume/stop.
   Website: the mushaf saves where it was (localStorage "qnow"); here we go on playing from that ayah. */
(function(){
  // ---- 22 Dec 2026: الباقيات الصالحات mic still on (iPhone app): a floating mic on the other pages ----
  // The phone keeps listening; what it hears is kept (bq_q) and counted when الباقيات opens again.
  if (window.IOSSpeech && !window.AndroidSpeech && !/^\/baqiyat\//.test(location.pathname)) {
    const get = (k, d) => { try { const v = localStorage.getItem("bq_" + k); return v === null ? d : JSON.parse(v); } catch(_) { return d; } };
    const set = (k, v) => { try { localStorage.setItem("bq_" + k, JSON.stringify(v)); } catch(_) {} };
    if (get("live", false)) {
      let lastP = "", dock = null;
      const keep = t => { t = (t || "").trim(); if (!t) return; const q = get("q", []); q.push(t); set("q", q.slice(-400)); };
      const p0 = window.spPartial, f0 = window.spFinal, s0 = window.spState;
      window.spPartial = t => { lastP = t; if (p0) try { p0(t); } catch(_){} };
      window.spFinal = t => { keep(t || lastP); lastP = ""; if (f0) try { f0(t); } catch(_){} };
      window.spState = s => { if (s === "stopped" || s === "denied" || s === "none") { set("live", false); if (dock) dock.remove(); } if (s0) try { s0(s); } catch(_){} };
      const css = document.createElement("style");
      css.textContent = "#bqmic{position:fixed;left:16px;bottom:calc(env(safe-area-inset-bottom) + 16px);z-index:10000;display:flex;flex-direction:column;align-items:center;gap:4px;font:800 13px system-ui,sans-serif;color:#fff}"
        + "body.qmini #bqmic{bottom:calc(env(safe-area-inset-bottom) + 200px)}"
        + "#bqmic .m{width:72px;height:72px;border-radius:50%;border:3px solid #C9A227;background:linear-gradient(160deg,#13704F,#0B3D2E);color:#F8E7B0;display:flex;align-items:center;justify-content:center;box-shadow:0 6px 18px rgba(0,0,0,.4);animation:bqp 1.6s ease-in-out infinite;cursor:pointer}"
        + "#bqmic .m svg{width:34px;height:34px;fill:currentColor}"
        + "#bqmic .l{background:#0B3D2E;border:1.5px solid #C9A227;border-radius:999px;padding:3px 10px;white-space:nowrap}"
        + "#bqmic .x{position:absolute;top:-6px;right:-6px;width:30px;height:30px;border-radius:50%;border:2px solid #fff;background:#B3261E;color:#fff;font:800 15px/1 system-ui;display:flex;align-items:center;justify-content:center;cursor:pointer}"
        + "@keyframes bqp{0%,100%{box-shadow:0 6px 18px rgba(0,0,0,.4),0 0 0 0 rgba(201,162,39,.6)}50%{box-shadow:0 6px 18px rgba(0,0,0,.4),0 0 0 12px rgba(201,162,39,0)}}";
      const draw = () => {
        if (!document.body) { addEventListener("DOMContentLoaded", draw); return; }
        document.head.appendChild(css);
        dock = document.createElement("div"); dock.id = "bqmic";
        dock.innerHTML = '<div style="position:relative"><button type="button" class="m" aria-label="فتح الباقيات الصالحات"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 15a3 3 0 0 0 3-3V6a3 3 0 0 0-6 0v6a3 3 0 0 0 3 3zm5-3a5 5 0 0 1-10 0H5a7 7 0 0 0 6 6.9V21h2v-2.1A7 7 0 0 0 19 12z"/></svg></button><button type="button" class="x" aria-label="إيقاف المايك">✕</button></div><span class="l">الباقيات · يعدّ الآن</span>';
        document.body.appendChild(dock);
        dock.querySelector(".m").onclick = () => { location.href = "/baqiyat/"; };
        dock.querySelector(".x").onclick = () => { try { IOSSpeech.stop(); } catch(_){} set("live", false); dock.remove(); };
      };
      draw();
    }
  }
  if (/^\/quran\//.test(location.pathname)) return;
  const NAMES = "الفاتحة|البقرة|آل عمران|النساء|المائدة|الأنعام|الأعراف|الأنفال|التوبة|يونس|هود|يوسف|الرعد|إبراهيم|الحجر|النحل|الإسراء|الكهف|مريم|طه|الأنبياء|الحج|المؤمنون|النور|الفرقان|الشعراء|النمل|القصص|العنكبوت|الروم|لقمان|السجدة|الأحزاب|سبإ|فاطر|يسٓ|الصافات|صٓ|الزمر|غافر|فصلت|الشوري|الزخرف|الدخان|الجاثية|الأحقاف|محمد|الفتح|الحجرات|قٓ|الذاريات|الطور|النجم|القمر|الرحمن|الواقعة|الحديد|المجادلة|الحشر|الممتحنة|الصف|الجمعة|المنافقون|التغابن|الطلاق|التحريم|الملك|القلم|الحاقة|المعارج|نوح|الجن|المزمل|المدثر|القيامة|الإنسان|المرسلات|النبإ|النازعات|عبس|التكوير|الانفطار|المطففين|الانشقاق|البروج|الطارق|الأعلى|الغاشية|الفجر|البلد|الشمس|الليل|الضحى|الشرح|التين|العلق|القدر|البينة|الزلزلة|العاديات|القارعة|التكاثر|العصر|الهمزة|الفيل|قريش|الماعون|الكوثر|الكافرون|النصر|المسد|الإخلاص|الفلق|الناس".split("|");
  const AYAS = [7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6];
  const p3 = n => String(n).padStart(3, "0");
  const AR = n => String(n).replace(/\d/g, d => "٠١٢٣٤٥٦٧٨٩"[d]);
  const RN = (window.webkit && webkit.messageHandlers && webkit.messageHandlers.recite) ? o => webkit.messageHandlers.recite.postMessage(JSON.stringify(o))
    : window.AqrabRecite ? o => AqrabRecite.cmd(JSON.stringify(o)) : null;
  let bar = null, st = {key: "", paused: true}, web = null;

  const PLAY = '<svg viewBox="0 0 24 24" width="30" height="30" aria-hidden="true"><path fill="currentColor" d="M8 5.5v13a1 1 0 0 0 1.5.86l10.5-6.5a1 1 0 0 0 0-1.72L9.5 4.64A1 1 0 0 0 8 5.5z"/></svg>';
  const PAUSE = '<svg viewBox="0 0 24 24" width="30" height="30" aria-hidden="true"><rect x="6" y="5" width="4.2" height="14" rx="1.2" fill="currentColor"/><rect x="13.8" y="5" width="4.2" height="14" rx="1.2" fill="currentColor"/></svg>';
  const STOP = '<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><rect x="5" y="5" width="14" height="14" rx="2.5" fill="currentColor"/></svg>';
  function ui(){
    if (!bar) {
      const css = document.createElement("style");
      // Big floating card in the middle of the bottom: easy to find and to stop, also while driving
      css.textContent = "#qmini{position:fixed;left:50%;transform:translateX(-50%);bottom:calc(env(safe-area-inset-bottom) + 14px);z-index:9999;direction:rtl;width:min(460px,calc(100% - 24px));box-sizing:border-box;padding:12px 14px 14px;border:2px solid #C9A227;border-radius:26px;background:linear-gradient(180deg,#145A41,#0B3D2E);color:#fff;font-family:system-ui,sans-serif;box-shadow:0 10px 30px rgba(0,0,0,.45);text-align:center}"
        + "#qmini .t{display:block;cursor:pointer;padding:2px 6px 10px}#qmini .t b{display:block;font:800 19px system-ui,sans-serif;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
        + "#qmini .t small{display:block;margin-top:3px;font:700 13px system-ui,sans-serif;color:#F3D77A}"
        + "#qmini .row{display:flex;align-items:center;justify-content:center;gap:18px}"
        + "#qmini button{border:0;cursor:pointer;display:flex;align-items:center;justify-content:center;-webkit-tap-highlight-color:transparent}"
        + "#qmini .pp{width:72px;height:72px;border-radius:50%;background:linear-gradient(180deg,#E2C25A,#B8901E);color:#0B3D2E;box-shadow:0 4px 12px rgba(0,0,0,.35),inset 0 0 0 3px rgba(255,255,255,.35)}"
        + "#qmini .x{gap:8px;height:56px;padding:0 22px;border-radius:999px;background:#B3261E;color:#fff;font:800 18px system-ui,sans-serif;box-shadow:0 3px 10px rgba(0,0,0,.3)}"
        + "#qmini button:active{transform:scale(.94)}"
        + "body.qmini #toTop{bottom:200px}";
      document.head.appendChild(css);
      bar = document.createElement("div"); bar.id = "qmini";
      bar.innerHTML = '<div class="t" role="button" tabindex="0"></div><div class="row"><button type="button" class="x" aria-label="إيقاف التلاوة">' + STOP + 'إيقاف</button><button type="button" class="pp" aria-label="تشغيل أو إيقاف مؤقت"></button></div>';
      document.body.appendChild(bar);
      document.body.style.paddingBottom = "190px"; document.body.classList.add("qmini");
      bar.querySelector(".pp").onclick = () => toggle();
      bar.querySelector(".t").onclick = () => { save(); location.href = "/quran/"; };
      bar.querySelector(".x").onclick = () => close();
    }
    const s = +st.key.slice(0, 3), a = +st.key.slice(3, 6), whole = st.whole;
    bar.querySelector(".pp").innerHTML = st.paused ? PLAY : PAUSE;
    bar.querySelector(".t").innerHTML = "<b>📖 سورة " + (NAMES[s - 1] || "") + (whole || st.key.endsWith("b") ? "" : " – الآية " + AR(a)) + "</b><small>اضغط هنا للعودة إلى المصحف</small>";
  }
  function hide(){ if (bar) { bar.remove(); bar = null; document.body.style.paddingBottom = ""; document.body.classList.remove("qmini"); } }

  // ---- In the app: the phone's own player ----
  if (RN) {
    const old = window.rcNative;
    window.rcNative = o => {
      if (o.st === "gone" || o.st === "end") { hide(); return; }
      if (!o.key) return;
      st = {key: o.key, paused: !!o.paused, whole: /^SURAH:/.test(o.rid || "")}; ui();
      if (old) try { old(o); } catch(_){}
    };
    const toggle0 = () => RN({c: st.paused ? "resume" : "pause"});
    window.__qminiToggle = toggle0;
    const ask = () => { try { RN({c: "sync"}); } catch(_){} };
    ask(); setInterval(() => { if (!document.hidden) ask(); }, 1500);
    document.addEventListener("visibilitychange", () => { if (!document.hidden) ask(); });
  }
  function toggle(){
    if (RN) { window.__qminiToggle(); st.paused = !st.paused; ui(); return; }
    if (!web) return;
    if (web.a.paused) web.a.play().catch(() => {}); else web.a.pause();
  }
  function close(){
    if (RN) RN({c: "stop"});
    if (web) { web.a.pause(); web = null; }
    try { localStorage.removeItem("qnow"); } catch(_){}
    hide();
  }
  // ---- Website: play on from where the mushaf stopped ----
  function save(){
    if (!web) return;
    try { localStorage.setItem("qnow", JSON.stringify({rid: web.rid, v: web.s + ":" + web.v, bas: web.bas, t: web.a.currentTime, at: Date.now(), play: !web.a.paused})); } catch(_){}
  }
  // Also when the page comes back with the browser's «back» (it was kept in memory, so the script does not run again)
  if (!RN) { webStart(); addEventListener("pageshow", e => { if (e.persisted && !web) webStart(); }); addEventListener("pagehide", save); }
  function webStart(){
    let q = null; try { q = JSON.parse(localStorage.getItem("qnow") || "null"); } catch(_){}
    if (q && q.play && Date.now() - q.at < 60000 && q.rid) {
      const [s, v] = q.v.split(":").map(Number), whole = q.rid.startsWith("SURAH:");
      web = {rid: q.rid, s, v, bas: !!q.bas, a: new Audio()};
      const a = web.a, url = () => whole ? q.rid.slice(6) + p3(web.s) + ".mp3"
        : "https://everyayah.com/data/" + q.rid + "/" + (web.bas ? "001001" : p3(web.s) + p3(web.v)) + ".mp3";
      const show = () => { st = {key: p3(web.s) + p3(web.v) + (web.bas ? "b" : ""), paused: a.paused, whole}; ui(); };
      const next = () => {
        if (web.bas) web.bas = false;
        else if (whole || web.v >= AYAS[web.s - 1]) { if (web.s >= 114) { close(); return; } web.s++; web.v = 1; web.bas = !whole && web.s !== 1 && web.s !== 9; }
        else web.v++;
        a.src = url(); a.play().catch(() => {}); show();
      };
      a.addEventListener("ended", next);
      a.addEventListener("play", show); a.addEventListener("pause", show);
      let bad = 0;   // no internet: stop after 3 failed ayahs (do not run through the whole Quran)
      a.addEventListener("playing", () => { bad = 0; });
      a.addEventListener("error", () => { if (!web) return; if (++bad >= 3) { a.pause(); show(); return; } setTimeout(next, 800); });
      a.src = url();
      a.addEventListener("loadedmetadata", () => { if (q.t) try { a.currentTime = q.t; } catch(_){} }, {once: true});
      a.play().catch(() => {});   // the browser may ask for a tap first: the bar shows ▶
      show();
    }
    try { localStorage.removeItem("qnow"); } catch(_){}
  }
})();
