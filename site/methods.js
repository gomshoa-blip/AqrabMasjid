// Official prayer-time methods by country (11 Dec 2026). Source of the angles: AlAdhan methods list
// (api.aladhan.com/v1/methods). Adds the missing ones to adhan.CalculationMethod and maps countries / time zones.
(function(){
  const CM = adhan.CalculationMethod;
  function mk(fajr, isha, ishaMin, maghribMin){
    const p = CM.Other(); p.fajrAngle = fajr; p.ishaAngle = isha || 0;
    if (ishaMin) p.ishaInterval = ishaMin;
    if (maghribMin) p.methodAdjustments.maghrib = maghribMin;
    p.methodAdjustments.dhuhr = 1;
    return p;
  }
  CM.Jordan = () => mk(18, 18, 0, 5);      // وزارة الأوقاف الأردنية
  CM.Morocco = () => mk(19, 17);           // وزارة الأوقاف المغربية
  CM.Algeria = () => mk(18, 17);
  CM.Tunisia = () => mk(18, 18);
  CM.JAKIM = () => mk(20, 18);             // ماليزيا
  CM.Kemenag = () => mk(20, 18);           // إندونيسيا
  CM.Russia = () => mk(16, 15);
  CM.Gulf = () => mk(19.5, 0, 90);         // عُمان والبحرين
  CM.Lisbon = () => mk(18, 0, 77, 3);      // البرتغال
  CM.France15 = () => mk(15, 15);
  CM.UOIF12 = () => mk(12, 12);
  // Country (ISO code) -> method
  window.AQ_CC = {SA:"UmmAlQura", YE:"UmmAlQura", EG:"Egyptian", SD:"Egyptian", LY:"Egyptian", SY:"Egyptian", LB:"Egyptian", PS:"Egyptian", IQ:"Egyptian",
    JO:"Jordan", MA:"Morocco", DZ:"Algeria", TN:"Tunisia", AE:"Dubai", OM:"Gulf", BH:"Gulf", KW:"Kuwait", QA:"Qatar", TR:"Turkey",
    PK:"Karachi", IN:"Karachi", BD:"Karachi", AF:"Karachi", IR:"Tehran", SG:"Singapore", BN:"Singapore", MY:"JAKIM", ID:"Kemenag",
    RU:"Russia", PT:"Lisbon", US:"NorthAmerica", CA:"NorthAmerica", FR:"France15"};
  // Time zone -> method (when the country is not known)
  window.AQ_TZ = {"Asia/Amman":"Jordan", "Africa/Casablanca":"Morocco", "Africa/El_Aaiun":"Morocco", "Africa/Algiers":"Algeria", "Africa/Tunis":"Tunisia",
    "Asia/Kuala_Lumpur":"JAKIM", "Asia/Kuching":"JAKIM", "Asia/Jakarta":"Kemenag", "Asia/Makassar":"Kemenag", "Asia/Jayapura":"Kemenag", "Asia/Pontianak":"Kemenag",
    "Europe/Moscow":"Russia", "Europe/Kazan":"Russia", "Asia/Muscat":"Gulf", "Asia/Bahrain":"Gulf", "Europe/Lisbon":"Lisbon", "Asia/Brunei":"Singapore"};
  // One time for the whole city (14 Dec 2026): like each country's official calendar, times are for the city,
  // not the exact GPS point. Within 50 km of a listed city we use the city point (Saudi official cities first).
  // Umm Al-Qura: see AQ_UQ below.
  const CITIES = [[21.426666,39.831666],[24.54,39.63],[24.67,46.69],[26.35,43.96],[26.44,50.1],[18.22,42.51],[28.4,36.58],[27.52,41.7],[30.99,41.02],[16.89,42.54],[17.52,44.2],[20.01,41.47],[29.97,40.2],[21.5,39.17],[21.25,40.4],[25.408,49.6132],[27.0,49.66],[24.09,38.07],[24.15,47.32],[28.4,45.97],[26.084,43.994],[18.31,42.73],[25.9,45.35],[24.5,44.39],[20.46,44.78],[20.0,42.6],[19.13,41.08],[22.8,39.03],[26.6,37.92],[31.33,37.34],[31.67,38.65],[29.63,43.5],[17.47,47.1],[20.15,40.27],[27.35,35.69],[25.02,37.27],[26.23,36.47],[17.15,42.63],[25.25,45.25],[26.3,44.8],[28.42,48.5],[29.3759,47.9774],[26.2235,50.5876],[25.2854,51.531],[24.4539,54.3773],[25.2048,55.2708],[25.3463,55.4209],[24.2075,55.7447],[23.588,58.3829],[17.0151,54.0924],[24.347,56.709],[15.3694,44.191],[12.7855,45.0187],[31.9454,35.9284],[32.5556,35.85],[32.0728,36.088],[29.532,35.0063],[30.0444,31.2357],[31.2001,29.9187],[25.6872,32.6396],[24.0889,32.8998],[31.2653,32.3019],[29.9668,32.5498],[31.0409,31.3785],[30.7865,31.0004],[27.181,31.1837],[15.5007,32.5599],[33.3152,44.3661],[30.5085,47.7804],[36.3489,43.1577],[36.1911,44.0092],[32.028,44.3419],[32.616,44.0249],[33.5138,36.2765],[36.2021,37.1343],[34.7324,36.7137],[33.8938,35.5018],[31.7781,35.2354],[31.5017,34.4668],[31.5326,35.0998],[32.2211,35.2544],[41.0082,28.9784],[39.9334,32.8597],[38.4237,27.1428],[40.1885,29.061],[37.8746,32.4932],[35.6892,51.389],[36.2605,59.6168],[24.8607,67.0011],[31.5204,74.3587],[33.6844,73.0479],[34.0151,71.5249],[31.4504,73.135],[30.1575,71.5249],[30.1798,66.975],[34.5553,69.2075],[28.6139,77.209],[19.076,72.8777],[17.385,78.4867],[12.9716,77.5946],[13.0827,80.2707],[22.5726,88.3639],[26.8467,80.9462],[23.8103,90.4125],[22.3569,91.7832],[3.139,101.6869],[-6.2088,106.8456],[-7.2575,112.7521],[-6.9175,107.6191],[3.5952,98.6722],[-5.1477,119.4327],[1.3521,103.8198],[34.0209,-6.8416],[33.5731,-7.5898],[34.0181,-5.0078],[31.6295,-7.9811],[35.7595,-5.834],[36.7538,3.0588],[35.6971,-0.6308],[36.365,6.6147],[36.8065,10.1815],[34.7406,10.7603],[32.8872,13.1913],[32.1167,20.0667],[18.0735,-15.9582],[14.7167,-17.4677],[6.5244,3.3792],[12.0022,8.592],[9.0765,7.3986],[2.0469,45.3182],[11.588,43.145],[-1.2921,36.8219],[-6.7924,39.2083],[40.4093,49.8671],[41.2995,69.2401],[43.222,76.8512],[55.7558,37.6173],[55.7963,49.1088],[51.5074,-0.1278],[52.4862,-1.8904],[53.4808,-2.2426],[48.8566,2.3522],[43.2965,5.3698],[45.764,4.8357],[43.6047,1.4442],[52.52,13.405],[53.5511,9.9937],[48.1351,11.582],[50.1109,8.6821],[50.9375,6.9603],[50.8503,4.3517],[52.3676,4.9041],[51.9244,4.4777],[40.4168,-3.7038],[41.3874,2.1686],[38.7223,-9.1393],[41.9028,12.4964],[45.4642,9.19],[48.2082,16.3738],[59.3293,18.0686],[59.9139,10.7522],[55.6761,12.5683],[40.7128,-74.006],[41.8781,-87.6298],[34.0522,-118.2437],[29.7604,-95.3698],[32.7767,-96.797],[42.3314,-83.0458],[38.9072,-77.0369],[43.6532,-79.3832],[45.5017,-73.5673],[-33.8688,151.2093],[-37.8136,144.9631]];
  window.AQ_CITY = function(lat, lng){
    let best = null, bd = 50;
    CITIES.forEach(c => { const dy = (c[0]-lat)*111, dx = (c[1]-lng)*111*Math.cos(lat*Math.PI/180), dk = Math.hypot(dx, dy); if (dk < bd) { bd = dk; best = c; } });
    return best ? best.slice() : [lat, lng];
  };
  // Umm Al-Qura, the same formula in the site, Android (PrayerCalc.kt) and iPhone (PrayerCalc.swift): change all three together.
  // Checked 24 Dec 2026 with ummulqura.org.sa (16 cities, every day of 2026 and 2027: 99% the same minute, the rest 1 minute off)
  // and with the printed calendar. The sun is taken at the time of the prayer itself (sunrise, Dhuhr, Maghrib) and at the end of the
  // day for Fajr and Asr. Prayers are rounded UP to the next minute, sunrise DOWN. City points: the ones the official site uses.
  // The official site repeats the day before on 1 or 2 days a month (e.g. 13 Dec 2026); the printed calendar does not, and we follow it.
  // Returns minutes after 00:00 UTC of that date: fajr, sunrise, dhuhr, asr, maghrib (null where the sun does not reach the angle).
  window.AQ_UQ = function(lat, lng, y, m, d){
    const D = Math.PI / 180, tz = lng > 30 && lng < 62 ? 3 : lng / 15, f = lat * D;
    const n0 = Date.UTC(y, m - 1, d) / 86400000 + 2440587.5 - 2451545;
    // Sun at hour ut (UTC): [declination, equation of time in hours]
    const sun = ut => {
      const n = n0 + ut / 24, g = (357.529 + 0.98560028 * n) * D, q = 280.459 + 0.98564736 * n;
      const l = (q + 1.915 * Math.sin(g) + 0.02 * Math.sin(2 * g)) * D, e = (23.439 - 0.00000036 * n) * D;
      const ra = Math.atan2(Math.cos(e) * Math.sin(l), Math.cos(l)) / D / 15;
      let eq = (q / 15 - ra + 12) % 24; if (eq < 0) eq += 24;
      return [Math.asin(Math.sin(e) * Math.sin(l)), eq - 12];
    };
    const mid = ut => 12 - lng / 15 - sun(ut)[1];
    const hour = (a, dec) => Math.acos((Math.sin(a * D) - Math.sin(f) * Math.sin(dec)) / (Math.cos(f) * Math.cos(dec))) / D / 15;
    const noon = mid(mid(12 - tz)); let rise = noon - 6, set = noon + 6;
    for (let i = 0; i < 3; i++) { rise = mid(rise) - hour(-0.8333, sun(rise)[0]); set = mid(set) + hour(-0.8333, sun(set)[0]); }
    const da = sun(24 - tz)[0], asr = Math.atan(1 / (1 + Math.tan(Math.abs(f - da)))) / D;
    const t = [noon - hour(-18.5, sun(24.5 - tz)[0]), rise, noon, noon + hour(asr, da), set].map(x => x * 60);
    if (t.some(x => !isFinite(x))) return null;
    return t.map((x, i) => Math.floor(x + (i === 1 ? 0.03 : 1.01)));
  };
  // Country (ISO code) first, then the phone's time zone; no official method -> Muslim World League
  const NA = /^America\/(New_York|Detroit|Kentucky\/.*|Indiana\/.*|Indianapolis|Louisville|Chicago|Menominee|North_Dakota\/.*|Denver|Boise|Phoenix|Los_Angeles|Anchorage|Juneau|Sitka|Metlakatla|Yakutat|Nome|Adak|Toronto|Montreal|Vancouver|Edmonton|Winnipeg|Halifax|St_Johns|Regina|Moncton|Glace_Bay|Goose_Bay|Iqaluit|Rankin_Inlet|Resolute|Cambridge_Bay|Yellowknife|Inuvik|Whitehorse|Dawson|Dawson_Creek|Fort_Nelson|Creston|Swift_Current|Thunder_Bay|Nipigon|Rainy_River|Atikokan|Pangnirtung)$|^Pacific\/Honolulu$/;
  const TZ = {"Asia/Riyadh":"UmmAlQura", "Asia/Aden":"UmmAlQura", "Africa/Cairo":"Egyptian", "Africa/Khartoum":"Egyptian", "Africa/Tripoli":"Egyptian",
    "Asia/Damascus":"Egyptian", "Asia/Beirut":"Egyptian", "Asia/Gaza":"Egyptian", "Asia/Hebron":"Egyptian", "Asia/Baghdad":"Egyptian", "Asia/Dubai":"Dubai",
    "Asia/Kuwait":"Kuwait", "Asia/Qatar":"Qatar", "Europe/Istanbul":"Turkey", "Asia/Karachi":"Karachi", "Asia/Kolkata":"Karachi", "Asia/Calcutta":"Karachi",
    "Asia/Dhaka":"Karachi", "Asia/Kabul":"Karachi", "Asia/Tehran":"Tehran", "Asia/Singapore":"Singapore", "Europe/Paris":"France15"};
  window.AQ_METHOD = function(cc, tz){
    if (cc) return window.AQ_CC[cc] || "MuslimWorldLeague";
    return window.AQ_TZ[tz] || TZ[tz] || (NA.test(tz || "") ? "NorthAmerica" : "MuslimWorldLeague");
  };
  window.AQ_PT = function(lat, lng, day, params, uq){
    const c = window.AQ_CITY(lat, lng);
    const pt = new adhan.PrayerTimes(new adhan.Coordinates(c[0], c[1]), day, params);
    const t = uq && window.AQ_UQ(c[0], c[1], day.getFullYear(), day.getMonth() + 1, day.getDate());
    if (t) {
      const a = params.adjustments || {}, base = Date.UTC(day.getFullYear(), day.getMonth(), day.getDate());
      const at = (min, k) => new Date(base + (min + (+a[k] || 0)) * 60000);
      pt.fajr = at(t[0], "fajr"); pt.sunrise = at(t[1], "sunrise"); pt.dhuhr = at(t[2], "dhuhr");
      pt.asr = at(t[3], "asr"); pt.maghrib = at(t[4], "maghrib"); pt.isha = at(t[4] + (params.ishaInterval || 90), "isha");
    }
    return pt;
  };
  window.AQ_NAMES = {
    ar:{Jordan:"وزارة الأوقاف الأردنية", Morocco:"وزارة الأوقاف المغربية", Algeria:"وزارة الشؤون الدينية الجزائرية", Tunisia:"تونس",
        JAKIM:"ماليزيا (JAKIM)", Kemenag:"إندونيسيا (KEMENAG)", Russia:"الإدارة الدينية لمسلمي روسيا", Gulf:"منطقة الخليج (عُمان والبحرين)", Lisbon:"البرتغال (لشبونة)"},
    en:{Jordan:"Jordan Ministry of Awqaf", Morocco:"Morocco Ministry of Awqaf", Algeria:"Algeria", Tunisia:"Tunisia",
        JAKIM:"Malaysia (JAKIM)", Kemenag:"Indonesia (KEMENAG)", Russia:"Russia (Spiritual Administration)", Gulf:"Gulf region (Oman, Bahrain)", Lisbon:"Portugal (Lisbon)"}};
})();
