const C = "masjid-v81";
// Inside the iPhone/Android app: always take the newest page from the internet (saved copy only with no internet)
const APP = /AqrabMasjid|; wv\)/.test(self.navigator.userAgent);
const KEEP = ["quran-offline"];   // the mushaf saved from «التحميلات»: never deleted on update
const FILES = ["/", "/icon-192.png", "/icon-512.png", "/manifest.webmanifest", "/adhan.js", "/qr.png", "/ga.js", "/baqiyat/"];
self.addEventListener("install", e => { e.waitUntil(caches.open(C).then(c => c.addAll(FILES))); self.skipWaiting(); });
self.addEventListener("activate", e => {
  e.waitUntil(caches.keys().then(k => Promise.all(k.filter(x => x !== C && !KEEP.includes(x)).map(x => caches.delete(x)))));
  self.clients.claim();
});
self.addEventListener("fetch", e => {
  const u = new URL(e.request.url);
  if (e.request.method !== "GET" || u.origin !== location.origin) return;
  const save = r => { if (r.ok) { const copy = r.clone(); caches.open(C).then(c => c.put(e.request, copy)); } return r; };
  // Fonts and pictures rarely change: show them from the phone at once
  if (/\/fonts\/|\.(png|jpg|svg|woff2)$/.test(u.pathname)) {
    e.respondWith(caches.match(e.request).then(r => r || fetch(e.request).then(save)));
    return;
  }
  // «الباقيات الصالحات»: newest page from the internet; with no internet (or a slow line, 4 s) the saved page opens
  if (u.pathname === "/baqiyat/" || u.pathname === "/baqiyat") {
    const saved = () => caches.open(C).then(c => c.match("/baqiyat/"));
    const fresh = fetch(e.request).then(r => { if (r.ok && !r.redirected) { const copy = r.clone(); caches.open(C).then(c => c.put("/baqiyat/", copy)); } return r; });
    const late = new Promise(res => setTimeout(() => saved().then(r => r && res(r)), 4000));
    e.respondWith(Promise.race([fresh, late]).catch(() => saved().then(r => r || Response.error())));
    return;
  }
  // Pages: try the internet, but on a slow line show the saved copy after 4 seconds
  const net = fetch(e.request).then(save);
  if (APP) { e.respondWith(net.catch(() => caches.match(e.request, {ignoreVary: true}).then(r => r || caches.match("/")))); return; }
  const slow = new Promise(res => setTimeout(() => caches.match(e.request, {ignoreVary: true}).then(r => r && res(r)), 4000));
  e.respondWith(Promise.race([net, slow])
    .catch(() => caches.match(e.request, {ignoreVary: true}).then(r => r || caches.match("/"))));
});
self.addEventListener("notificationclick", e => {
  e.notification.close();
  e.waitUntil(self.clients.matchAll({ type: "window", includeUncontrolled: true }).then(list => {
    for (const c of list) { if ("focus" in c) return c.focus(); }
    return self.clients.openWindow("/");
  }));
});
