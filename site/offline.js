/* Mushaf saved on the phone, for reading with no internet. Used by the main page and the mushaf page.
   Android app: the phone keeps the files (window.AqrabOffline).
   iPhone app: the phone keeps the files (webkit.messageHandlers.offline).
   Site: the browser keeps them (Cache "quran-offline"). */
(function () {
  const CDN = "https://cdn.jsdelivr.net/npm/quran-qcf4@1.1.0/fonts-woff2/", CACHE = "quran-offline", NF = 47;
  const A = window.AqrabOffline || null;
  const I = (window.webkit && webkit.messageHandlers && webkit.messageHandlers.offline) || null;
  const tell = m => I.postMessage(m);   // iPhone: gives a Promise
  const files = () => {
    const f = []; for (let n = 1; n <= NF; n++) f.push(CDN + "QCF4_Hafs_" + String(n).padStart(2, "0") + "_W.woff2");
    return f.concat([CDN + "QCF4_QBSML.woff2"], ["/quran/mushaf.json", "/quran/text.json", "/quran/topics.json", "/quran/"].map(p => location.origin + p));
  };
  const web = {busy: false, stop: false, done: 0, failed: 0};
  const P = window.OFFP = {
    can: !!(A || I || "caches" in window),
    /** {have, total, busy, failed} */
    async status() {
      if (A) return JSON.parse(A.status());
      if (I) return tell({op: "status"});
      const list = files();
      if (web.busy) return {have: web.done, total: list.length, busy: true, failed: web.failed};
      const keys = new Set((await (await caches.open(CACHE)).keys()).map(r => r.url));
      return {have: list.filter(u => keys.has(u)).length, total: list.length, busy: false, failed: web.failed};
    },
    async start() {
      if (A) return void A.start();
      if (I) return void (await tell({op: "start"}));
      if (web.busy) return;
      Object.assign(web, {busy: true, stop: false, done: 0, failed: 0});
      (async () => {
        try {
          try { navigator.storage && navigator.storage.persist && navigator.storage.persist().catch(() => {}); } catch (_) {}
          const c = await caches.open(CACHE);
          for (const u of files()) {
            if (web.stop) break;
            if (!(await c.match(u))) {
              try { const r = await fetch(u, {cache: "no-cache"}); if (r.ok) await c.put(u, r); else web.failed++; } catch (_) { web.failed++; }
            }
            web.done++;
          }
        } catch (_) { web.failed++; }
        web.busy = false;
      })();
    },
    async stop() { if (A) A.stop(); else if (I) await tell({op: "stop"}); else web.stop = true; },
    async remove() { if (A) A.remove(); else if (I) await tell({op: "remove"}); else await caches.delete(CACHE); },
    /** iPhone: a mushaf font from the phone (it is kept after the first time). Other places: null. */
    async font(file) {
      if (!I) return null;
      try { const b = await tell({op: "font", name: file}); if (!b) return null; const s = atob(b), a = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) a[i] = s.charCodeAt(i); return a.buffer; } catch (_) { return null; }
    },
    /** iPhone: a text file of the site saved inside the app. Other places: null. */
    async text(path) { if (!I) return null; try { return await tell({op: "file", path}); } catch (_) { return null; } }
  };

  // ---------- The question on opening the app: [title, text, download, later, saving, done, failed] ----------
  const T = {
    ar: ["القرآن بدون إنترنت", "أوقات الصلاة والقبلة والأذكار تعمل بدون إنترنت. هل تريد تحميل المصحف أيضًا لتقرأه بدون إنترنت؟ الحجم تقريبًا 38 ميجابايت، والأفضل على واي فاي.", "حمّل الآن", "لاحقًا", "جاري تحميل المصحف", "اكتمل تحميل المصحف", "لم يكتمل التحميل. أعد المحاولة من المصحف ثم «التحميلات»."],
    en: ["Quran without internet", "Prayer times, Qibla and adhkar work without internet. Do you also want to download the mushaf, to read it without internet? About 38 MB, better on Wi-Fi.", "Download now", "Later", "Downloading the mushaf", "The mushaf is saved", "Download not complete. Try again from the mushaf page, Downloads."],
    ur: ["انٹرنیٹ کے بغیر قرآن", "نماز کے اوقات، قبلہ اور اذکار انٹرنیٹ کے بغیر چلتے ہیں۔ کیا آپ مصحف بھی ڈاؤن لوڈ کرنا چاہتے ہیں؟ تقریباً 38 ایم بی، وائی فائی بہتر ہے۔", "ابھی ڈاؤن لوڈ کریں", "بعد میں", "مصحف ڈاؤن لوڈ ہو رہا ہے", "مصحف محفوظ ہو گیا", "ڈاؤن لوڈ مکمل نہیں ہوا۔ دوبارہ کوشش کریں۔"],
    id: ["Al-Qur'an tanpa internet", "Waktu salat, kiblat, dan zikir bisa dipakai tanpa internet. Mau mengunduh mushaf juga? Sekitar 38 MB, sebaiknya lewat Wi-Fi.", "Unduh sekarang", "Nanti", "Mengunduh mushaf", "Mushaf tersimpan", "Unduhan belum selesai. Coba lagi."],
    bn: ["ইন্টারনেট ছাড়া কুরআন", "নামাজের সময়, কিবলা ও জিকির ইন্টারনেট ছাড়াই চলে। মুসহাফও ডাউনলোড করতে চান? প্রায় 38 এমবি, ওয়াই-ফাই ভালো।", "এখন ডাউনলোড", "পরে", "মুসহাফ ডাউনলোড হচ্ছে", "মুসহাফ সংরক্ষিত হয়েছে", "ডাউনলোড শেষ হয়নি। আবার চেষ্টা করুন।"],
    tr: ["İnternetsiz Kur'an", "Namaz vakitleri, kıble ve zikirler internetsiz çalışır. Mushafı da indirmek ister misiniz? Yaklaşık 38 MB, Wi-Fi önerilir.", "Şimdi indir", "Sonra", "Mushaf indiriliyor", "Mushaf kaydedildi", "İndirme tamamlanmadı. Tekrar deneyin."],
    fr: ["Coran sans internet", "Les horaires, la Qibla et les adhkar fonctionnent sans internet. Voulez-vous aussi télécharger le mushaf ? Environ 38 Mo, de préférence en Wi-Fi.", "Télécharger", "Plus tard", "Téléchargement du mushaf", "Mushaf enregistré", "Téléchargement incomplet. Réessayez."],
    it: ["Corano senza internet", "Orari, Qibla e adhkar funzionano senza internet. Vuoi scaricare anche il mushaf? Circa 38 MB, meglio con il Wi-Fi.", "Scarica ora", "Più tardi", "Download del mushaf", "Mushaf salvato", "Download non completato. Riprova."],
    es: ["Corán sin internet", "Los horarios, la Qibla y los adhkar funcionan sin internet. ¿Quieres descargar también el mushaf? Unos 38 MB, mejor con Wi-Fi.", "Descargar ahora", "Más tarde", "Descargando el mushaf", "Mushaf guardado", "Descarga incompleta. Inténtalo de nuevo."],
    ru: ["Коран без интернета", "Время намаза, кибла и азкары работают без интернета. Скачать также мусхаф? Около 38 МБ, лучше по Wi-Fi.", "Скачать", "Позже", "Загрузка мусхафа", "Мусхаф сохранён", "Загрузка не завершена. Повторите."],
    sw: ["Qur'ani bila intaneti", "Nyakati za swala, Kibla na adhkari hufanya kazi bila intaneti. Je, unataka kupakua msahafu pia? Takriban MB 38, ni bora kwa Wi-Fi.", "Pakua sasa", "Baadaye", "Msahafu unapakuliwa", "Msahafu umehifadhiwa", "Upakuaji haujakamilika. Jaribu tena."],
    fa: ["قرآن بدون اینترنت", "اوقات نماز، قبله و اذکار بدون اینترنت کار می‌کنند. آیا می‌خواهید مصحف را هم دانلود کنید؟ حدود 38 مگابایت، با وای‌فای بهتر است.", "دانلود", "بعداً", "در حال دانلود مصحف", "مصحف ذخیره شد", "دانلود کامل نشد. دوباره امتحان کنید."],
    ms: ["Al-Quran tanpa internet", "Waktu solat, kiblat dan zikir berfungsi tanpa internet. Mahu muat turun mushaf juga? Kira-kira 38 MB, lebih baik guna Wi-Fi.", "Muat turun", "Kemudian", "Memuat turun mushaf", "Mushaf disimpan", "Muat turun tidak lengkap. Cuba lagi."],
    ha: ["Alƙur'ani ba tare da intanet ba", "Lokutan salla, Alƙibla da zikiri suna aiki ba tare da intanet ba. Kana so ka sauke mushafi ma? Kusan MB 38, Wi-Fi ya fi.", "Sauke yanzu", "Daga baya", "Ana sauke mushafi", "An ajiye mushafi", "Saukewa bai cika ba. Sake gwadawa."],
    fil: ["Quran kahit walang internet", "Gumagana ang oras ng dasal, Qibla at dhikr kahit walang internet. Gusto mo bang i-download din ang mushaf? Mga 38 MB, mas mainam sa Wi-Fi.", "I-download", "Mamaya", "Dina-download ang mushaf", "Na-save ang mushaf", "Hindi natapos ang download. Subukan muli."]
  };
  const ls = (k, v) => { try { if (v === undefined) return localStorage.getItem(k); localStorage.setItem(k, v); } catch (_) {} return null; };
  let bar = null;
  function follow(t, rtl) {
    if (bar) return;
    bar = document.createElement("div");
    bar.id = "offBar"; bar.dir = rtl ? "rtl" : "ltr"; bar.setAttribute("role", "status");
    bar.style.cssText = "position:fixed;left:14px;right:14px;bottom:calc(env(safe-area-inset-bottom) + 14px);z-index:998;max-width:460px;margin:0 auto;background:#0A4A37;color:#fff;border:2px solid #C9A227;border-radius:14px;padding:10px 14px;font-weight:700;text-align:center;pointer-events:none";
    document.body.appendChild(bar);
    const end = m => { bar.textContent = m; setTimeout(() => { bar.remove(); bar = null; }, 4000); };
    const tick = async () => {
      let s; try { s = await P.status(); } catch (_) { return end(t[6]); }
      if (!s.busy) return end(s.have >= s.total ? t[5] : t[6]);
      bar.textContent = t[4] + " " + Math.round(s.have * 100 / s.total) + "%";
      setTimeout(tick, 1000);
    };
    bar.textContent = t[4]; setTimeout(tick, 700);
  }
  /** Ask once the page is calm. «Later» = ask again after 3 days, 3 times at most. */
  P.ask = async function (lang) {
    if (!P.can || navigator.onLine === false || document.getElementById("offAsk")) return;
    let s; try { s = await P.status(); } catch (_) { return; }
    const t = T[lang] || T.en, rtl = /^(ar|ur|fa)$/.test(lang);
    if (s.have >= s.total) return;
    if (s.busy) return follow(t, rtl);
    if (ls("offYes") === "1") { await P.start(); return follow(t, rtl); }   // said yes before, the download was cut
    const n = +ls("offN") || 0;
    if (n >= 3 || Date.now() - (+ls("offT") || 0) < 3 * 864e5) return;
    const o = document.createElement("div");
    o.id = "offAsk"; o.dir = rtl ? "rtl" : "ltr";
    o.style.cssText = "position:fixed;inset:0;z-index:9998;background:rgba(0,0,0,.6);display:flex;align-items:center;justify-content:center;padding:18px";
    o.innerHTML = '<div role="dialog" aria-modal="true" style="background:#FFF8E7;color:#0B3D2E;border:2px solid #C9A227;border-radius:18px;padding:20px 18px;max-width:420px;width:100%;box-sizing:border-box"><b style="display:block;font-size:1.25rem;margin-bottom:8px"></b><p style="margin:0 0 16px;font-size:1.05rem;line-height:1.7"></p><button type="button" style="display:block;width:100%;min-height:52px;border-radius:14px;border:2px solid #C9A227;background:#0F6B4F;color:#fff;font:inherit;font-weight:800;font-size:1.1rem;margin-bottom:10px"></button><button type="button" style="display:block;width:100%;min-height:48px;border-radius:14px;border:2px solid #0F6B4F;background:transparent;color:#0B3D2E;font:inherit;font-weight:700;font-size:1.05rem"></button></div>';
    o.querySelector("b").textContent = t[0]; o.querySelector("p").textContent = t[1];
    const [yes, no] = o.querySelectorAll("button"); yes.textContent = t[2]; no.textContent = t[3];
    yes.onclick = async () => { ls("offYes", "1"); o.remove(); await P.start(); follow(t, rtl); };
    no.onclick = () => { ls("offN", String(n + 1)); ls("offT", String(Date.now())); o.remove(); };
    document.body.appendChild(o);
  };
})();
