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
  window.AQ_NAMES = {
    ar:{Jordan:"وزارة الأوقاف الأردنية", Morocco:"وزارة الأوقاف المغربية", Algeria:"وزارة الشؤون الدينية الجزائرية", Tunisia:"تونس",
        JAKIM:"ماليزيا (JAKIM)", Kemenag:"إندونيسيا (KEMENAG)", Russia:"الإدارة الدينية لمسلمي روسيا", Gulf:"منطقة الخليج (عُمان والبحرين)", Lisbon:"البرتغال (لشبونة)"},
    en:{Jordan:"Jordan Ministry of Awqaf", Morocco:"Morocco Ministry of Awqaf", Algeria:"Algeria", Tunisia:"Tunisia",
        JAKIM:"Malaysia (JAKIM)", Kemenag:"Indonesia (KEMENAG)", Russia:"Russia (Spiritual Administration)", Gulf:"Gulf region (Oman, Bahrain)", Lisbon:"Portugal (Lisbon)"}};
})();
