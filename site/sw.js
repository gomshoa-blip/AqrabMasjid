const C = "masjid-v201";
// Inside the iPhone/Android app: always take the newest page from the internet (saved copy only with no internet)
const APP = /AqrabMasjid|; wv\)/.test(self.navigator.userAgent);
const KEEP = ["quran-offline", "quran-tajweed"];   // the mushaf saved from «التحميلات»: never deleted on update
// Saved by itself on the first visit, so these pages open with no internet
const FILES = ["/", "/quran/", "/quran/sources/", "/qibla/", "/baqiyat/", "/rewards/", "/cal/", "/hijri/", "/suqya/", "/posters/", "/duas/", "/about/", "/privacy/", "/offline/",
  "/adhan.js", "/methods.js", "/offline.js", "/mini.js", "/ga.js", "/quran/topics.json", "/manifest.webmanifest", "/icon-192.png", "/icon-512.png", "/qr.png", "/qr-islam.png"];
// Big or fixed files: copied from the last version when already on the phone
const FIXED = ["/quran/mushaf.json", "/quran/text.json", "/fonts/reem-kufi-400.woff2", "/fonts/reem-kufi-700.woff2",
  "/fonts/tajawal-ar-500.woff2", "/fonts/tajawal-ar-800.woff2", "/fonts/tajawal-la-500.woff2", "/fonts/tajawal-la-800.woff2", "/fonts/amiri-quran-400.woff2"];
// Maps need the internet: without it show the «needs internet» page
const ONLINE_ONLY = /^\/(map|pick|qibla\/map)(\/|$)/;

self.addEventListener("install", e => {
  e.waitUntil((async () => {
    const c = await caches.open(C);
    const get = async (f, old) => { const r = (old && await caches.match(f)) || await fetch(f, {cache: "no-cache"}); if (r.ok && !r.headers.has("X-Saved-Copy")) await c.put(f, r); };
    // One missing file must not stop the others
    await Promise.allSettled([...FILES.map(f => get(f)), ...FIXED.map(f => get(f, true))]);
  })());
  self.skipWaiting();
});
self.addEventListener("activate", e => {
  e.waitUntil(caches.keys().then(k => Promise.all(k.filter(x => x !== C && !KEEP.includes(x)).map(x => caches.delete(x)))));
  self.clients.claim();
});
self.addEventListener("fetch", e => {
  const u = new URL(e.request.url);
  if (e.request.method !== "GET" || u.origin !== location.origin) return;
  if (/^\/quran\/(tafsir|listen)\//.test(u.pathname)) return;   // big books and «سمّع لي» files: the Quran page saves them itself
  const nav = e.request.mode === "navigate";
  // A page is saved once, without its ?lat=…&lang=… part (so /qibla/?lat=… finds the saved /qibla/)
  const key = nav ? u.origin + u.pathname : e.request;
  const opt = {ignoreVary: true, ignoreSearch: nav};
  const saved = async () => (await (await caches.open(C)).match(key, opt)) || caches.match(key, opt);   // this version first
  const save = r => { if (r.ok && !r.headers.has("X-Saved-Copy")) { const copy = r.clone(); caches.open(C).then(c => c.put(key, copy)).catch(() => {}); } return r; };
  // Fonts and pictures rarely change: show them from the phone at once
  if (/\/fonts\/|\.(png|jpg|svg|woff2)$/.test(u.pathname)) {
    e.respondWith(saved().then(r => r || fetch(e.request).then(save)));
    return;
  }
  const none = async () => nav ? (await caches.match("/offline/")) || (await caches.match("/")) || Response.error() : Response.error();
  // The app gives its own (older) copy with no internet: ours here may be newer
  const net = fetch(e.request).then(async r => r.headers.has("X-Saved-Copy") && !(nav && ONLINE_ONLY.test(u.pathname)) ? (await saved()) || r : save(r));
  if (nav && ONLINE_ONLY.test(u.pathname)) { e.respondWith(net.catch(none)); return; }
  // Try the internet, but on a slow line show the saved copy (4 seconds; 8 inside the app)
  const slow = new Promise(res => setTimeout(() => saved().then(r => r && res(r)), APP ? 8000 : 4000));
  e.respondWith(Promise.race([net, slow]).catch(() => saved().then(r => r || none())));
});
self.addEventListener("notificationclick", e => {
  e.notification.close();
  // «اضغط لأقرب مسجد»: open the Google Maps mosque search
  const url = e.notification.data && e.notification.data.url;
  if (url) { e.waitUntil(self.clients.openWindow(url)); return; }
  // Adhkar alert: open that adhkar page
  const dk = e.notification.data && e.notification.data.dk;
  e.waitUntil(self.clients.matchAll({ type: "window", includeUncontrolled: true }).then(list => {
    if (dk) { for (const c of list) if (new URL(c.url).pathname === "/" && "focus" in c) { c.postMessage({dk: dk}); return c.focus(); }
      return self.clients.openWindow("/?dk=" + dk); }
    for (const c of list) { if ("focus" in c) return c.focus(); }
    return self.clients.openWindow("/");
  }));
});
