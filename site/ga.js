/* Google Analytics (GA4) for every page of the site, and for pages opened inside the app.
   One naming rule for all events:  <section>_<button>_<action>   e.g. quran_play_tap, map_search_tap
   Params: section, button, action, platform (web | android | iphone). Nothing personal is sent. */
(function () {
  var ID = "G-5LHD95P9HE";
  window.dataLayer = window.dataLayer || [];
  /* Where the visit comes from. Sent with every event, page views too.
     The same rule is in the head of /, /map/ and qirat (they start Google Analytics before this file). */
  var platform = (function (u) {
    return /AqrabMasjidiOS/.test(u) ? "iphone" : /; wv\)/.test(u) && !/FBAN|FBAV|FB_IAB|Instagram|Snapchat|TikTok|musical_ly|Bytedance|Line\/|Twitter|WhatsApp/i.test(u) ? "android" : "web";
  })(navigator.userAgent);
  if (!window.gtag) {
    window.gtag = function () { dataLayer.push(arguments); };
    var s = document.createElement("script");
    s.async = true; s.src = "https://www.googletagmanager.com/gtag/js?id=" + ID;
    document.head.appendChild(s);
    gtag("js", new Date());
    gtag("set", { platform: platform });
    gtag("config", ID);
  }
  var os = platform === "iphone" ? "ios" : platform;
  var path = location.pathname.replace(/index\.html$/, "").replace(/^\/|\/$/g, "");
  var page = (document.documentElement.getAttribute("data-ga") || path.replace(/\//g, "_") || "home");

  function clean(x) {
    return String(x || "").replace(/([a-z0-9])([A-Z])/g, "$1_$2").toLowerCase()
      .replace(/[^a-z0-9]+/g, "_").replace(/^_+|_+$/g, "").replace(/^(btn|button)_/, "");
  }
  /* GA4 event names: letters, digits, _ ; max 40 chars; start with a letter */
  function name(section, button, action) {
    var n = [clean(section), clean(button), clean(action)].filter(Boolean).join("_");
    if (!/^[a-z]/.test(n)) n = "x_" + n;
    return n.slice(0, 40);
  }
  /* Public helper: GA.ev("radio", "fav", "set") */
  window.GA = {
    ev: function (section, button, action, extra) {
      try {
        var p = { section: clean(section), button: clean(button), action: clean(action), platform: platform, os: os };
        if (extra) for (var k in extra) p[k] = extra[k];
        gtag("event", name(section, button, action), p);
      } catch (_) {}
    },
    platform: platform, os: os
  };
  function label(el) {
    var t = el.getAttribute("aria-label") || el.getAttribute("title") || el.value || el.textContent || "";
    return String(t).replace(/\s+/g, " ").trim().slice(0, 40);
  }
  function where(el) {
    var secEl = el.closest("[data-ga-sec]");
    var dlg = el.closest("[id$=Modal],dialog[id]");
    return secEl ? secEl.getAttribute("data-ga-sec") : (dlg && dlg.id ? page + "_" + dlg.id.replace(/Modal$/, "") : page);
  }
  function key(el) { return el.getAttribute("data-ga") || el.id || el.name || (el.classList && el.classList[0]) || "item"; }
  var SEL = "button,a,[role=button],[onclick],input,select,textarea,.go,.tile,.chip,.card,summary,[data-ga]";

  /* Every tap on a button or link is counted, with no extra code per button.
     Section = data-ga-sec on a parent (or the open dialog id), else the page.
     Button  = data-ga on the element, else its id, else its class, else "item". */
  var lastLong = 0;
  document.addEventListener("click", function (e) {
    var el = e.target.closest && e.target.closest(SEL);
    if (!el || el.hasAttribute("data-ga-off")) return;
    if (Date.now() - lastLong < 700) return;               // the click right after a long press
    if (/^(text|search|email|tel|number|range)$/.test(el.type) || el.tagName === "TEXTAREA" || el.tagName === "SELECT") return; // counted on change
    var action = el.type === "checkbox" ? (el.checked ? "on" : "off") : el.tagName === "SUMMARY" ? (el.parentNode.open ? "close" : "open") : "tap";
    var x = { label: label(el) };
    if (el.tagName === "A" && el.href && el.host !== location.host) x.link = el.host;
    GA.ev(where(el), key(el), action, x);
  }, true);

  /* Changes: lists, sliders, number boxes (the chosen value, never typed text) */
  document.addEventListener("change", function (e) {
    var el = e.target;
    if (!el || !el.tagName || el.hasAttribute("data-ga-off") || el.type === "checkbox" || el.type === "radio") return;
    var x = {};
    if (el.tagName === "SELECT" || /^(range|number|time)$/.test(el.type)) x.value = String(el.value).slice(0, 40);
    GA.ev(where(el), key(el), "change", x);
  }, true);

  /* Forms sent */
  document.addEventListener("submit", function (e) {
    var f = e.target; GA.ev(where(f), key(f), "submit");
  }, true);

  /* Long press (hold 0.6 s) */
  var hold = null;
  document.addEventListener("pointerdown", function (e) {
    var el = e.target.closest && e.target.closest(SEL);
    clearTimeout(hold);
    if (!el || el.hasAttribute("data-ga-off")) return;
    var x0 = e.clientX, y0 = e.clientY;
    hold = setTimeout(function () { lastLong = Date.now(); GA.ev(where(el), key(el), "long", { label: label(el) }); }, 600);
    hold.x = x0; hold.y = y0;
  }, true);
  ["pointerup", "pointercancel"].forEach(function (t) { document.addEventListener(t, function () { clearTimeout(hold); }, true); });
  document.addEventListener("pointermove", function (e) {
    if (hold && (Math.abs(e.clientX - hold.x) > 12 || Math.abs(e.clientY - hold.y) > 12)) clearTimeout(hold);
  }, true);

  /* Sound: radio, Quran, adhkar, tones — play / pause / ended / error */
  var media = {};
  ["play", "pause", "ended", "error"].forEach(function (t) {
    document.addEventListener(t, function (e) {
      var m = e.target; if (!m || !/^(AUDIO|VIDEO)$/.test(m.tagName)) return;
      var src = String(m.currentSrc || m.src || "");
      var k = t + src;
      if (media[k] && Date.now() - media[k] < 3000) return;  // no repeats
      media[k] = Date.now();
      var host = ""; try { host = new URL(src, location.href).host; } catch (_) {}
      GA.ev(m.getAttribute("data-ga-sec") || page, m.getAttribute("data-ga") || m.id || "audio", t, { link: host });
    }, true);
  });

  /* Errors on the page (to find crashes) — max 5 per page */
  var errs = 0;
  window.addEventListener("error", function (e) {
    if (e.target && e.target !== window) return;            // files that failed to load: skip
    if (errs++ >= 5) return;
    GA.ev(page, "js", "error", { label: String(e.message || "").slice(0, 90) });
  });

  /* Moving to another tab of the page (#hash), app back to front */
  window.addEventListener("hashchange", function () { GA.ev(page, location.hash.slice(1) || "top", "view"); });
  document.addEventListener("visibilitychange", function () { if (!document.hidden) GA.ev(page, "", "back"); });

  /* Page open (once per page view) */
  GA.ev(page, "", "open");
})();
