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
  // Umm Al-Qura (16 Dec 2026): the printed calendar rounds prayers UP to the next minute (Fajr + 15 s) and sunrise DOWN.
  // The library rounds to the nearest minute, so we shift the point: 0.125 deg of longitude = 30 s.
  // Checked with two printed sheets (13 cities), all times match.
  const CITIES = [[21.4225,39.8262],[24.5172,39.6311],[24.6877,46.7219],[26.326,43.975],[26.4207,50.0888],[18.2164,42.5053],[28.3835,36.5662],[27.5014,41.7208],[30.9953,41.0181],[16.8892,42.5511],[17.4924,44.1377],[20.0129,41.4677],[29.9697,40.2064],[21.5433,39.1728],[21.2703,40.4158],[25.3833,49.5867],[27.0046,49.646],[24.0895,38.0618],[24.1556,47.3346],[28.4328,45.9708],[26.084,43.994],[18.3,42.73],[25.9,45.35],[24.5,44.39],[20.46,44.78],[20.0,42.6],[19.13,41.08],[22.8,39.03],[26.6,37.92],[31.33,37.34],[31.67,38.65],[29.63,43.5],[17.47,47.1],[20.15,40.27],[27.35,35.69],[25.02,37.27],[26.23,36.47],[17.15,42.63],[25.25,45.25],[26.3,44.8],[28.42,48.5],[29.3759,47.9774],[26.2235,50.5876],[25.2854,51.531],[24.4539,54.3773],[25.2048,55.2708],[25.3463,55.4209],[24.2075,55.7447],[23.588,58.3829],[17.0151,54.0924],[24.347,56.709],[15.3694,44.191],[12.7855,45.0187],[31.9454,35.9284],[32.5556,35.85],[32.0728,36.088],[29.532,35.0063],[30.0444,31.2357],[31.2001,29.9187],[25.6872,32.6396],[24.0889,32.8998],[31.2653,32.3019],[29.9668,32.5498],[31.0409,31.3785],[30.7865,31.0004],[27.181,31.1837],[15.5007,32.5599],[33.3152,44.3661],[30.5085,47.7804],[36.3489,43.1577],[36.1911,44.0092],[32.028,44.3419],[32.616,44.0249],[33.5138,36.2765],[36.2021,37.1343],[34.7324,36.7137],[33.8938,35.5018],[31.7781,35.2354],[31.5017,34.4668],[31.5326,35.0998],[32.2211,35.2544],[41.0082,28.9784],[39.9334,32.8597],[38.4237,27.1428],[40.1885,29.061],[37.8746,32.4932],[35.6892,51.389],[36.2605,59.6168],[24.8607,67.0011],[31.5204,74.3587],[33.6844,73.0479],[34.0151,71.5249],[31.4504,73.135],[30.1575,71.5249],[30.1798,66.975],[34.5553,69.2075],[28.6139,77.209],[19.076,72.8777],[17.385,78.4867],[12.9716,77.5946],[13.0827,80.2707],[22.5726,88.3639],[26.8467,80.9462],[23.8103,90.4125],[22.3569,91.7832],[3.139,101.6869],[-6.2088,106.8456],[-7.2575,112.7521],[-6.9175,107.6191],[3.5952,98.6722],[-5.1477,119.4327],[1.3521,103.8198],[34.0209,-6.8416],[33.5731,-7.5898],[34.0181,-5.0078],[31.6295,-7.9811],[35.7595,-5.834],[36.7538,3.0588],[35.6971,-0.6308],[36.365,6.6147],[36.8065,10.1815],[34.7406,10.7603],[32.8872,13.1913],[32.1167,20.0667],[18.0735,-15.9582],[14.7167,-17.4677],[6.5244,3.3792],[12.0022,8.592],[9.0765,7.3986],[2.0469,45.3182],[11.588,43.145],[-1.2921,36.8219],[-6.7924,39.2083],[40.4093,49.8671],[41.2995,69.2401],[43.222,76.8512],[55.7558,37.6173],[55.7963,49.1088],[51.5074,-0.1278],[52.4862,-1.8904],[53.4808,-2.2426],[48.8566,2.3522],[43.2965,5.3698],[45.764,4.8357],[43.6047,1.4442],[52.52,13.405],[53.5511,9.9937],[48.1351,11.582],[50.1109,8.6821],[50.9375,6.9603],[50.8503,4.3517],[52.3676,4.9041],[51.9244,4.4777],[40.4168,-3.7038],[41.3874,2.1686],[38.7223,-9.1393],[41.9028,12.4964],[45.4642,9.19],[48.2082,16.3738],[59.3293,18.0686],[59.9139,10.7522],[55.6761,12.5683],[40.7128,-74.006],[41.8781,-87.6298],[34.0522,-118.2437],[29.7604,-95.3698],[32.7767,-96.797],[42.3314,-83.0458],[38.9072,-77.0369],[43.6532,-79.3832],[45.5017,-73.5673],[-33.8688,151.2093],[-37.8136,144.9631]];
  window.AQ_CITY = function(lat, lng){
    let best = null, bd = 50;
    CITIES.forEach(c => { const dy = (c[0]-lat)*111, dx = (c[1]-lng)*111*Math.cos(lat*Math.PI/180), dk = Math.hypot(dx, dy); if (dk < bd) { bd = dk; best = c; } });
    return best ? best.slice() : [lat, lng];
  };
  window.AQ_PT = function(lat, lng, day, params, uq){
    const c = window.AQ_CITY(lat, lng);
    const pt = new adhan.PrayerTimes(new adhan.Coordinates(c[0], c[1]), day, params);
    if (uq) {
      const at = sh => new adhan.PrayerTimes(new adhan.Coordinates(c[0], c[1] + sh), day, params);
      const up = at(-0.125);
      pt.fajr = at(-0.1875).fajr; pt.sunrise = at(0.125).sunrise;
      pt.dhuhr = up.dhuhr; pt.asr = up.asr; pt.maghrib = up.maghrib; pt.isha = up.isha;
    }
    return pt;
  };
  window.AQ_NAMES = {
    ar:{Jordan:"وزارة الأوقاف الأردنية", Morocco:"وزارة الأوقاف المغربية", Algeria:"وزارة الشؤون الدينية الجزائرية", Tunisia:"تونس",
        JAKIM:"ماليزيا (JAKIM)", Kemenag:"إندونيسيا (KEMENAG)", Russia:"الإدارة الدينية لمسلمي روسيا", Gulf:"منطقة الخليج (عُمان والبحرين)", Lisbon:"البرتغال (لشبونة)"},
    en:{Jordan:"Jordan Ministry of Awqaf", Morocco:"Morocco Ministry of Awqaf", Algeria:"Algeria", Tunisia:"Tunisia",
        JAKIM:"Malaysia (JAKIM)", Kemenag:"Indonesia (KEMENAG)", Russia:"Russia (Spiritual Administration)", Gulf:"Gulf region (Oman, Bahrain)", Lisbon:"Portugal (Lisbon)"}};
})();
