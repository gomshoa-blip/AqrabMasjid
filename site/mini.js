/* 22 Dec 2026: Quran mini player on the other pages (not on «الباقيات»: its mic pauses the recitation).
   The recitation keeps going when you leave the mushaf; this bar shows it at the bottom of the page:
   pause / play, close, and tap to go back to the mushaf.
   iPhone app: Apple's player keeps playing (ReciteBridge); we only show it and send pause/resume/stop.
   Website: the mushaf saves where it was (localStorage "qnow"); here we go on playing from that ayah. */
(function(){
  if (/^\/quran\//.test(location.pathname)) return;
  const NAMES = "الفاتحة|البقرة|آل عمران|النساء|المائدة|الأنعام|الأعراف|الأنفال|التوبة|يونس|هود|يوسف|الرعد|إبراهيم|الحجر|النحل|الإسراء|الكهف|مريم|طه|الأنبياء|الحج|المؤمنون|النور|الفرقان|الشعراء|النمل|القصص|العنكبوت|الروم|لقمان|السجدة|الأحزاب|سبإ|فاطر|يسٓ|الصافات|صٓ|الزمر|غافر|فصلت|الشوري|الزخرف|الدخان|الجاثية|الأحقاف|محمد|الفتح|الحجرات|قٓ|الذاريات|الطور|النجم|القمر|الرحمن|الواقعة|الحديد|المجادلة|الحشر|الممتحنة|الصف|الجمعة|المنافقون|التغابن|الطلاق|التحريم|الملك|القلم|الحاقة|المعارج|نوح|الجن|المزمل|المدثر|القيامة|الإنسان|المرسلات|النبإ|النازعات|عبس|التكوير|الانفطار|المطففين|الانشقاق|البروج|الطارق|الأعلى|الغاشية|الفجر|البلد|الشمس|الليل|الضحى|الشرح|التين|العلق|القدر|البينة|الزلزلة|العاديات|القارعة|التكاثر|العصر|الهمزة|الفيل|قريش|الماعون|الكوثر|الكافرون|النصر|المسد|الإخلاص|الفلق|الناس".split("|");
  const AYAS = [7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6];
  const p3 = n => String(n).padStart(3, "0");
  const AR = n => String(n).replace(/\d/g, d => "٠١٢٣٤٥٦٧٨٩"[d]);
  const RN = (window.webkit && webkit.messageHandlers && webkit.messageHandlers.recite) ? o => webkit.messageHandlers.recite.postMessage(JSON.stringify(o))
    : window.AqrabRecite ? o => AqrabRecite.cmd(JSON.stringify(o)) : null;
  let bar = null, st = {key: "", paused: true}, web = null;

  function ui(){
    if (!bar) {
      const css = document.createElement("style");
      css.textContent = "#qmini{position:fixed;left:50%;transform:translateX(-50%);bottom:calc(env(safe-area-inset-bottom) + 12px);z-index:9999;display:flex;align-items:center;gap:8px;direction:rtl;width:min(440px,calc(100% - 24px));box-sizing:border-box;padding:7px 8px;border:1.5px solid #C9A227;border-radius:999px;background:#0F3B2C;color:#fff;font:800 15px system-ui,sans-serif;box-shadow:0 4px 16px rgba(0,0,0,.35)}"
        + "#qmini button{flex:none;width:42px;height:42px;border-radius:50%;border:0;font-size:18px;cursor:pointer;display:flex;align-items:center;justify-content:center}"
        + "#qmini .pp{background:#C9A227;color:#fff}#qmini .x{background:transparent;color:#F3D77A;font-size:20px}"
        + "#qmini .t{flex:1;min-width:0;text-align:right;cursor:pointer;color:#fff;padding:0 4px;line-height:1.35}#qmini .t b{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
        + "body.qmini #toTop{bottom:100px}#qmini .t small{display:block;font:700 12px system-ui,sans-serif;color:#F3D77A}";
      document.head.appendChild(css);
      bar = document.createElement("div"); bar.id = "qmini";
      bar.innerHTML = '<button type="button" class="pp" aria-label="تشغيل أو إيقاف مؤقت"></button><div class="t" role="button" tabindex="0"></div><button type="button" class="x" aria-label="إغلاق التلاوة">✕</button>';
      document.body.appendChild(bar);
      document.body.style.paddingBottom = "76px"; document.body.classList.add("qmini");
      bar.querySelector(".pp").onclick = () => toggle();
      bar.querySelector(".t").onclick = () => { save(); location.href = "/quran/"; };
      bar.querySelector(".x").onclick = () => close();
    }
    const s = +st.key.slice(0, 3), a = +st.key.slice(3, 6), whole = st.whole;
    bar.querySelector(".pp").textContent = st.paused ? "▶" : "⏸";
    bar.querySelector(".t").innerHTML = "<b>📖 سورة " + (NAMES[s - 1] || "") + (whole || st.key.endsWith("b") ? "" : " – الآية " + AR(a)) + "</b><small>اضغط للعودة إلى المصحف</small>";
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
