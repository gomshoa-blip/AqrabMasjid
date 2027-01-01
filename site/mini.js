/* 22 Dec 2026: ONE bar at the bottom of every page for any sound of ours: radio, adhkar, Quran.
   Radio / adhkar: the main page keeps what plays in sessionStorage "snow"; the other pages show it and go on from there.
     iPhone app: the radio is Apple's player and never stops between pages (we only show and command it).
     Website, and adhkar everywhere: this page plays on from the same place.
   Main page: its own players do the work, window.pageSound() tells us what to show.
   Quran mini player on the other pages (not on «الباقيات»: its mic pauses the recitation).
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
      // After a pause the iPhone may start the text again from zero: keep the old text first (same rule as /baqiyat/)
      let lastAt = 0, parts = [];
      const wn = s => (s || "").trim().split(/\s+/).filter(Boolean).length;
      window.spPartial = t => { if (wn(t) && t !== lastP) { if (wn(lastP) > 1 && wn(t) * 2 <= wn(lastP) && Date.now() - lastAt >= 700) parts.push(lastP); lastAt = Date.now(); lastP = t; } if (p0) try { p0(t); } catch(_){} };
      window.spFinal = t => { const pw = wn(parts.join(" "));
        if (!(pw && t && wn(t) - wn(lastP) >= Math.max(2, pw * .8))) parts.forEach(keep);   // else the final text has them too
        parts = []; keep(wn(t) < wn(lastP) ? lastP : t); lastP = ""; if (f0) try { f0(t); } catch(_){} };
      window.spState = s => { if (s === "stopped" || s === "denied" || s === "none" || s === "busy") { set("live", false); if (dock) dock.remove(); } if (s0) try { s0(s); } catch(_){} };
      const css = document.createElement("style");
      css.textContent = "#bqmic{position:fixed;left:16px;bottom:calc(env(safe-area-inset-bottom) + 16px);z-index:10000;display:flex;flex-direction:column;align-items:center;gap:4px;font:800 13px system-ui,sans-serif;color:#fff}"
        + "body.qmini #bqmic{bottom:calc(env(safe-area-inset-bottom) + 108px)}"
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
  const DUAS = /^\/duas\//.test(location.pathname);
  const QPAGE = /^\/quran\//.test(location.pathname), MAIN = /^\/(index\.html)?$/.test(location.pathname);
  const T2 = (a, e) => (document.documentElement.lang || "ar").startsWith("ar") ? a : e;
  const NAMES = "الفاتحة|البقرة|آل عمران|النساء|المائدة|الأنعام|الأعراف|الأنفال|التوبة|يونس|هود|يوسف|الرعد|إبراهيم|الحجر|النحل|الإسراء|الكهف|مريم|طه|الأنبياء|الحج|المؤمنون|النور|الفرقان|الشعراء|النمل|القصص|العنكبوت|الروم|لقمان|السجدة|الأحزاب|سبإ|فاطر|يسٓ|الصافات|صٓ|الزمر|غافر|فصلت|الشوري|الزخرف|الدخان|الجاثية|الأحقاف|محمد|الفتح|الحجرات|قٓ|الذاريات|الطور|النجم|القمر|الرحمن|الواقعة|الحديد|المجادلة|الحشر|الممتحنة|الصف|الجمعة|المنافقون|التغابن|الطلاق|التحريم|الملك|القلم|الحاقة|المعارج|نوح|الجن|المزمل|المدثر|القيامة|الإنسان|المرسلات|النبإ|النازعات|عبس|التكوير|الانفطار|المطففين|الانشقاق|البروج|الطارق|الأعلى|الغاشية|الفجر|البلد|الشمس|الليل|الضحى|الشرح|التين|العلق|القدر|البينة|الزلزلة|العاديات|القارعة|التكاثر|العصر|الهمزة|الفيل|قريش|الماعون|الكوثر|الكافرون|النصر|المسد|الإخلاص|الفلق|الناس".split("|");
  const AYAS = [7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6];
  const p3 = n => String(n).padStart(3, "0");
  const AR = n => String(n).replace(/\d/g, d => "٠١٢٣٤٥٦٧٨٩"[d]);
  const RN = (window.webkit && webkit.messageHandlers && webkit.messageHandlers.recite) ? o => webkit.messageHandlers.recite.postMessage(JSON.stringify(o))
    : window.AqrabRecite ? o => AqrabRecite.cmd(JSON.stringify(o)) : null;
  let bar = null, st = {key: "", paused: true}, web = null, qOn = false, shown = "", shown2 = "";

  const PLAY = '<svg viewBox="0 0 24 24" width="30" height="30" aria-hidden="true"><path fill="currentColor" d="M8 5.5v13a1 1 0 0 0 1.5.86l10.5-6.5a1 1 0 0 0 0-1.72L9.5 4.64A1 1 0 0 0 8 5.5z"/></svg>';
  const PAUSE = '<svg viewBox="0 0 24 24" width="30" height="30" aria-hidden="true"><rect x="6" y="5" width="4.2" height="14" rx="1.2" fill="currentColor"/><rect x="13.8" y="5" width="4.2" height="14" rx="1.2" fill="currentColor"/></svg>';
  const STOP = '<svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true"><path fill="none" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" d="M6 6l12 12M18 6L6 18"/></svg>';
  function build(){
    if (!document.getElementById("qminiCss")) {
      const css = document.createElement("style"); css.id = "qminiCss";
      // Thin bar with big buttons: easy to find and to stop, also while driving
      css.textContent = "#qmini{position:fixed;left:50%;transform:translateX(-50%);bottom:calc(env(safe-area-inset-bottom) + 10px);z-index:9999;direction:rtl;width:min(520px,calc(100% - 20px));box-sizing:border-box;padding:8px 10px;border:2px solid #C9A227;border-radius:999px;background:linear-gradient(180deg,#145A41,#0B3D2E);color:#fff;font-family:system-ui,sans-serif;box-shadow:0 8px 24px rgba(0,0,0,.45);display:flex;align-items:center;gap:10px}"
        + "#qmini{transition:opacity .22s,transform .22s,visibility 0s}#qmini.away{opacity:0;visibility:hidden;pointer-events:none;transform:translateX(-50%) translateY(60%);transition:opacity .28s,transform .28s,visibility 0s .28s}"
        + "#qmini .t{flex:1;min-width:0;cursor:pointer;text-align:center;padding:4px 0}#qmini .t b{display:block;font:800 17px/1.35 system-ui,sans-serif;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
        + "#qmini .t small{display:block;margin-top:1px;font:700 13px/1.35 system-ui,sans-serif;color:#F3D77A;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
        + "#qmini button{flex:none;width:56px;height:56px;padding:0;margin:0;border:0;border-radius:50%;cursor:pointer;display:flex;align-items:center;justify-content:center;-webkit-tap-highlight-color:transparent}"
        + "#qmini .pp{background:linear-gradient(180deg,#E2C25A,#B8901E);color:#0B3D2E}"
        + "#qmini .x{background:#B3261E;color:#fff}"
        + "#qmini button:active{transform:scale(.94)}"
        + "body.qmini #toTop{bottom:100px}body.qmini .toast,body.qmini #toast{bottom:calc(env(safe-area-inset-bottom) + 100px)}"
        + "body.qmini .modal>.sheet{padding-bottom:calc(env(safe-area-inset-bottom) + 100px)}"
        // Pages with their own buttons at the bottom (maps, dhikr counter, riwaya): keep those above the bar
        + "body.qmini>.bottom,body.qmini #sumBar{padding-bottom:calc(env(safe-area-inset-bottom) + 92px)}"
        + "body.qmini:not(.p2) #micDock{margin-bottom:88px}body.qmini.p2 #micDock{bottom:calc(env(safe-area-inset-bottom) + 108px)!important}"
        + "body.qmini #micCap{bottom:calc(env(safe-area-inset-bottom) + 184px)}body.qmini #st{bottom:calc(env(safe-area-inset-bottom) + 238px)}"
        + "body.qmini:has(>.bot) #qmini{bottom:calc(env(safe-area-inset-bottom) + 64px)}body.qmini>.bot~#view,body.qmini:has(>.bot) #view{bottom:calc(env(safe-area-inset-bottom) + 144px)}"
        // Mushaf: above its bottom buttons, and it hides with them
        + "body.qminiQ #qmini{z-index:4;bottom:calc(env(safe-area-inset-bottom) + 82px)}body.qminiQ.calm #qmini{display:none}";
      document.head.appendChild(css);
    }
    bar = document.createElement("div"); bar.id = "qmini"; bar.setAttribute("role", "region"); bar.setAttribute("aria-label", T2("المشغّل", "Player"));
    bar.innerHTML = '<button type="button" class="pp"></button><div class="t" role="button" tabindex="0"><b></b><small></small></div><button type="button" class="x">' + STOP + '</button>';
    document.body.appendChild(bar);
    if (QPAGE) document.body.classList.add("qminiQ"); else { if (document.documentElement.scrollHeight > innerHeight + 4) document.body.style.paddingBottom = "100px"; document.body.classList.add("qmini"); }
    bar.querySelector(".x").setAttribute("aria-label", T2("إيقاف", "Stop"));
  }
  // ---- The bar floats over the page: it hides after a few seconds and a touch brings it back ----
  // Not in the mushaf (it goes with its buttons) and not where the page's own bottom buttons sit above it (it covers nothing).
  const STAY = 4000;
  let awayT = null, backT = null, shownAt = 0;
  const floats = () => !QPAGE && !document.querySelector("body>.bottom,body>.bot,#sumBar");
  function wake(){
    clearTimeout(awayT); if (!bar) return;
    if (bar.classList.contains("away")) { bar.classList.remove("away"); shownAt = Date.now(); }
    if (floats()) awayT = setTimeout(() => { if (bar && !bar.querySelector(":focus-visible")) bar.classList.add("away"); }, STAY);
  }
  const ready = () => Date.now() - shownAt > 400;          // a quick second tap on the page must not press it
  addEventListener("pointerdown", () => clearTimeout(awayT), {capture: true, passive: true});
  // It comes when the finger is lifted (or starts to scroll), so it never takes that touch
  ["pointerup", "pointercancel"].forEach(n => addEventListener(n, () => { clearTimeout(backT); backT = setTimeout(wake, 80); }, {capture: true, passive: true}));
  addEventListener("keydown", () => wake(), {capture: true, passive: true});
  function unbuild(){ clearTimeout(awayT); if (bar) { bar.remove(); bar = null; shown = shown2 = ""; document.body.classList.remove("qmini", "qminiQ"); if (!QPAGE) document.body.style.paddingBottom = ""; } }
  // What to show: the radio / adhkar first, then the recitation
  function draw(){
    let v = null;
    try { v = (MAIN && window.pageSound ? window.pageSound() : null) || (S ? sView() : null); } catch(_){}
    if (S && S.k === "dua" && DUAS) { unbuild(); return; }   // its own player is on the screen
    if (!v && qOn && !QPAGE) v = qView();
    if (!v) { unbuild(); return; }
    if (!bar) build();
    bar.querySelector(".pp").onclick = () => { if (!ready()) return; v.toggle(); draw(); };
    bar.querySelector(".x").onclick = () => { if (!ready()) return; v.stop(); draw(); };
    bar.querySelector(".t").onclick = () => { if (ready()) v.open(); };
    const k = v.title + "|" + v.sub + "|" + v.paused;
    if (k === shown) return;
    shown = k;
    const k2 = v.title.replace(/ – .*/, "") + "|" + v.paused;       // another sound, or paused / playing: show it again (not at every ayah)
    if (k2 !== shown2) { shown2 = k2; wake(); }
    bar.querySelector(".pp").innerHTML = v.paused ? PLAY : PAUSE;
    bar.querySelector(".pp").setAttribute("aria-label", v.paused ? T2("تشغيل", "Play") : T2("إيقاف مؤقت", "Pause"));
    bar.querySelector(".t b").textContent = v.title;
    bar.querySelector(".t small").textContent = v.sub;
  }
  window.miniDraw = draw;
  function qView(){
    const s = +st.key.slice(0, 3), a = +st.key.slice(3, 6);
    return {title: "سورة " + (NAMES[s - 1] || "") + (st.whole || st.key.endsWith("b") ? "" : " – الآية " + a), sub: T2("القرآن الكريم · افتح المصحف", "Holy Quran · open the mushaf"),
      paused: st.paused, toggle, stop: close, open: () => { save(); location.href = "/quran/"; }};
  }
  function ui(){ qOn = true; if (S && !S.paused && !st.paused) sEnd(false); draw(); }
  function hide(){ qOn = false; draw(); }

  // ---- Radio and adhkar on the pages other than the main one ----
  const RAD = window.webkit && webkit.messageHandlers && webkit.messageHandlers.radio;
  const sGet = () => { try { return JSON.parse(sessionStorage.getItem("snow") || "null"); } catch(_) { return null; } };
  const sPut = o => { try { o ? sessionStorage.setItem("snow", JSON.stringify(o)) : sessionStorage.removeItem("snow"); } catch(_){} };
  let S = null, au = null, sBad = 0, sWait = null;
  const sNat = () => !!(S && S.k === "radio" && RAD);
  function sView(){
    return {title: S.title, sub: S.paused ? T2("متوقف مؤقتًا", "Paused") : S.wait ? T2("جاري الاتصال…", "Connecting…") : S.k === "radio" ? T2("الإذاعة · يعمل الآن", "Radio · playing") : S.k === "dua" ? T2("أدعية مسجلة · يعمل الآن", "Recorded duas · playing") : T2("الأذكار · يعمل الآن", "Adhkar · playing"),
      paused: !!S.paused, toggle: () => S.paused ? sPlay() : sPause(), stop: () => sEnd(true),
      open: () => { if (S.k === "dua") { sSave(); location.href = "/duas/"; return; } S.open = true; sSave(); location.href = "/"; }};
  }
  function sSave(){ if (!S) return; if (au && S.k !== "radio" && au.getAttribute("src")) S.t = au.currentTime || S.t || 0; S.at = Date.now(); sPut(S); }
  function sPlay(){
    S.paused = false; S.fail = false; clearTimeout(sWait); sWait = null;
    qQuiet();
    if (sNat()) { S.gen = (S.gen || 0) + 1; S.wait = true; try { RAD.postMessage({cmd: "play", gen: S.gen, urls: S.urls, title: S.title, artist: S.artist || ""}); } catch(_){} sSave(); return; }
    if (!au) {
      au = new Audio();
      au.addEventListener("playing", () => { sBad = 0; if (S) { S.wait = false; draw(); } });
      au.addEventListener("pause", () => { if (S && !S.paused && au.paused && !au.ended && !sWait) { S.paused = true; sSave(); draw(); } });
      au.addEventListener("ended", () => { if (S && S.k !== "radio") sEnd(false); else sRetry(); });
      au.addEventListener("error", () => { if (S && !S.paused && au.getAttribute("src")) sRetry(); });
    }
    if (S.k === "radio" || !au.getAttribute("src")) {
      S.wait = true;
      au.src = S.urls[(S.u || 0) % S.urls.length];
      if (S.k !== "radio" && S.t > 1) { const o = S; au.addEventListener("loadedmetadata", () => { if (S === o) try { au.currentTime = S.t; } catch(_){} }, {once: true}); }
    }
    au.play().catch(e => { if (S && e && e.name === "NotAllowedError") { S.paused = true; S.wait = false; draw(); } });   // the browser wants a tap first: ▶
    if (S.k === "dua") sMedia();
    sSave();
  }
  // The link broke: next link, then again (6 times)
  function sRetry(){
    if (!S || sWait) return;
    if (++sBad > (S.k === "dua" ? 3 : 6)) { sBad = 0; S.paused = true; S.fail = true; au.removeAttribute("src"); S.wait = false; sSave(); draw(); return; }
    if (S.k !== "radio") S.t = au.currentTime || S.t || 0;
    S.u = (S.u || 0) + 1; S.wait = true; draw();
    au.removeAttribute("src");
    sWait = setTimeout(() => { sWait = null; if (S && !S.paused) sPlay(); }, Math.min(1000 * sBad, 5000));
  }
  function sPause(){
    S.paused = true; S.wait = false; clearTimeout(sWait); sWait = null;
    if (sNat()) { try { RAD.postMessage({cmd: "stop"}); } catch(_){} }
    else if (au) { au.pause(); if (S.k === "radio") au.removeAttribute("src"); }
    sSave();
  }
  function sEnd(tell){
    if (tell && sNat() && !S.paused) try { RAD.postMessage({cmd: "stop"}); } catch(_){}
    S = null; clearTimeout(sWait); sWait = null; sPut(null);
    if (au) { au.pause(); au.removeAttribute("src"); }
    draw();
  }
  function sStart(){
    const o = sGet(); if (!o || !Array.isArray(o.urls) || !o.urls.length) return;
    S = o; S.open = false;
    if (sNat() || S.paused) { draw(); return; }
    if (Date.now() - (o.at || 0) > 60000) { S = null; sPut(null); return; }
    sPlay(); draw();
  }
  function qQuiet(){ if (RN && !QPAGE) RN({c: "stop"}); if (web) close(); qOn = false; }
  window.miniQuiet = () => { if (S && S.k === "dua") sEnd(false); qQuiet(); draw(); };       // the main page starts its radio / adhkar
  // ---- 1 Jan 2027: recorded duas (/duas/). That page shows the list; the sound is played here and goes on in every page ----
  function sMedia(){
    try {
      const ms = navigator.mediaSession; if (!ms) return;
      ms.metadata = new MediaMetadata({title: S.title, artist: T2("أقرب مسجد", "Aqrab Masjid"), artwork: [{src: "/icon-512.png", sizes: "512x512", type: "image/png"}]});
      if (MAIN) return;                                       // the main page has its own buttons for the radio
      ms.setActionHandler("play", () => { if (S && S.paused) { sPlay(); draw(); } });
      ms.setActionHandler("pause", () => { if (S && !S.paused) { sPause(); draw(); } });
    } catch(_){}
  }
  window.miniPlay = o => { sEnd(true); sBad = 0; S = {k: "dua", id: o.id, title: o.title, urls: o.urls, t: 0}; sPlay(); draw(); };
  window.miniToggle = () => { if (!S) return; if (S.paused) sPlay(); else sPause(); draw(); };
  window.miniSeek = t => { if (!S || S.k !== "dua") return; S.t = t; if (au && au.readyState > 0) try { au.currentTime = t; } catch(_){} sSave(); };
  window.miniNow = () => S && S.k === "dua" ? {id: S.id, title: S.title, paused: !!S.paused, wait: !!S.wait, fail: !!S.fail,
    t: au && au.readyState > 0 && !au.seeking ? au.currentTime : S.t || 0, d: au && isFinite(au.duration) ? au.duration : 0} : null;
  const sLeave = () => { if (!S) return; sSave(); if (au) { S = null; clearTimeout(sWait); sWait = null; au.pause(); au.removeAttribute("src"); } };
  if (MAIN) {
    const back = () => { const o = sGet(); if (o && o.k === "dua") sStart(); };
    back();
    addEventListener("pagehide", sLeave);
    addEventListener("pageshow", e => { if (e.persisted) { S = null; back(); draw(); } });
  }
  if (!MAIN) {
    // Answers of the iPhone radio
    if (RAD && !window.rNative) window.rNative = (ev, gen) => {
      if (!S || S.k !== "radio") return;
      if (ev === "stopped") { S.paused = true; S.wait = false; sSave(); draw(); return; }
      if (gen !== S.gen) return;
      if (ev === "live") S.wait = false; else if (ev === "lost" || ev === "call") S.wait = true; else if (ev === "error") { S.paused = true; S.wait = false; }
      sSave(); draw();
    };
    sStart();
    addEventListener("pagehide", sLeave);
    addEventListener("pageshow", e => { if (!e.persisted) return; S = null; sStart(); draw(); });
    // Only one sound: the mushaf recites, or the dhikr microphone listens
    setInterval(() => {
      if (!S) return;
      try { if (QPAGE && typeof player !== "undefined" && active && !player.paused) { sEnd(true); return; } } catch(_){}
      try { if (/^\/baqiyat\//.test(location.pathname) && typeof listening !== "undefined" && listening === true && !S.paused) { sPause(); draw(); } } catch(_){}
    }, 400);
    if (QPAGE && S) setTimeout(() => { try { showChrome(); } catch(_){} }, 600);   // show once what is playing
  } else {
    // Cards scroll and windows open: keep the bar right
    setInterval(() => { if (!document.hidden) draw(); }, 400);
    draw();
  }
  if (QPAGE || /^\/baqiyat\//.test(location.pathname)) return;   // الباقيات: its mic pauses the recitation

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
