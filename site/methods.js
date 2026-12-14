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
  // Saudi official calendar (Umm Al-Qura, 14 Dec 2026): times are for the city, not the exact GPS point.
  // Within 40 km of an official city we use the city point; nearest-minute rounding; sunrise 70 s earlier
  // (0.2917 deg east) to match the printed Umm Al-Qura calendar.
  const SA_CITIES = [[21.4225,39.8262],[24.4672,39.6111],[24.6877,46.7219],[26.326,43.975],[26.4207,50.0888],[18.2164,42.5053],
    [28.3835,36.5662],[27.5114,41.7208],[30.9753,41.0381],[16.8892,42.5511],[17.4924,44.1277],[20.0129,41.4677],[29.9697,40.2064],
    [21.5433,39.1728],[21.2703,40.4158],[25.3833,49.5867],[27.0046,49.646],[24.0895,38.0618],[24.1556,47.3346],[28.4328,45.9708]];
  window.AQ_SA_PT = function(lat, lng){
    let best = null, bd = 40;
    SA_CITIES.forEach(c => { const dy = (c[0]-lat)*111, dx = (c[1]-lng)*111*Math.cos(lat*Math.PI/180), dk = Math.hypot(dx, dy); if (dk < bd) { bd = dk; best = c; } });
    return best ? best.slice() : [lat, lng];
  };
  window.AQ_UQ_PT = function(lat, lng, day, params){
    const c = window.AQ_SA_PT(lat, lng);
    const pt = new adhan.PrayerTimes(new adhan.Coordinates(c[0], c[1]), day, params);
    pt.sunrise = new adhan.PrayerTimes(new adhan.Coordinates(c[0], c[1] + 0.2917), day, params).sunrise;
    return pt;
  };
  window.AQ_NAMES = {
    ar:{Jordan:"وزارة الأوقاف الأردنية", Morocco:"وزارة الأوقاف المغربية", Algeria:"وزارة الشؤون الدينية الجزائرية", Tunisia:"تونس",
        JAKIM:"ماليزيا (JAKIM)", Kemenag:"إندونيسيا (KEMENAG)", Russia:"الإدارة الدينية لمسلمي روسيا", Gulf:"منطقة الخليج (عُمان والبحرين)", Lisbon:"البرتغال (لشبونة)"},
    en:{Jordan:"Jordan Ministry of Awqaf", Morocco:"Morocco Ministry of Awqaf", Algeria:"Algeria", Tunisia:"Tunisia",
        JAKIM:"Malaysia (JAKIM)", Kemenag:"Indonesia (KEMENAG)", Russia:"Russia (Spiritual Administration)", Gulf:"Gulf region (Oman, Bahrain)", Lisbon:"Portugal (Lisbon)"}};
})();
