/* Google Analytics (GA4) for every page of the site, and for pages opened inside the app.
   One naming rule for all events:  <section>_<button>_<action>   e.g. quran_play_tap, map_search_tap
   Params: section, button, action, platform (site | app). Nothing personal is sent. */
(function () {
  var ID = "G-5LHD95P9HE";
  window.dataLayer = window.dataLayer || [];
  if (!window.gtag) {
    window.gtag = function () { dataLayer.push(arguments); };
    var s = document.createElement("script");
    s.async = true; s.src = "https://www.googletagmanager.com/gtag/js?id=" + ID;
    document.head.appendChild(s);
    gtag("js", new Date());
    gtag("config", ID);
  }
  var platform = /; wv\)|AqrabMasjid/.test(navigator.userAgent) || /[?&]app=1/.test(location.search) ? "app" : "site";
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
        var p = { section: clean(section), button: clean(button), action: clean(action), platform: platform };
        if (extra) for (var k in extra) p[k] = extra[k];
        gtag("event", name(section, button, action), p);
      } catch (_) {}
    },
    platform: platform
  };

  /* Every tap on a button or link is counted, with no extra code per button.
     Section = data-ga-sec on a parent (or the open dialog id), else the page.
     Button  = data-ga on the element, else its id, else its class, else "item". */
  document.addEventListener("click", function (e) {
    var el = e.target.closest && e.target.closest("button,a,[role=button],[onclick],input[type=checkbox],input[type=radio],select,.go,.tile,.chip,[data-ga]");
    if (!el || el.hasAttribute("data-ga-off")) return;
    var secEl = el.closest("[data-ga-sec]");
    var dlg = el.closest("[id$=Modal],dialog[id]");
    var section = secEl ? secEl.getAttribute("data-ga-sec") : (dlg && dlg.id ? page + "_" + dlg.id.replace(/Modal$/, "") : page);
    var button = el.getAttribute("data-ga") || el.id || (el.classList && el.classList[0]) || "item";
    var action = el.type === "checkbox" ? (el.checked ? "on" : "off") : "tap";
    GA.ev(section, button, action);
  }, true);

  /* Page open (once per page view) */
  GA.ev(page, "", "open");
})();
