import Foundation
import Adhan

enum Prayer: String, CaseIterable, Identifiable {
    case fajr, dhuhr, asr, maghrib, isha
    var id: String { rawValue }

    var ar: String {
        switch self {
        case .fajr: return "الفجر"
        case .dhuhr: return "الظهر"
        case .asr: return "العصر"
        case .maghrib: return "المغرب"
        case .isha: return "العشاء"
        }
    }
}

struct PrayerTime: Identifiable {
    let prayer: Prayer
    let adhan: Date
    let iqama: Date
    var id: String { prayer.rawValue + "\(adhan.timeIntervalSince1970)" }
}

struct DayTimes {
    let list: [PrayerTime]
    let methodName: String
    let ramadan: Bool
}

/// What to show now: the current prayer (30 min after adhan, or 5 min after iqama if later) or the next one.
struct PrayerStatus {
    let time: PrayerTime
    let isCurrent: Bool
}

/// Same rules as the Android app and the website.
enum PrayerCalc {
    /// Saudi fixed iqama (same as Al-Moazin app).
    static let saudiIqama: [Prayer: Int] = [.fajr: 25, .dhuhr: 20, .asr: 20, .maghrib: 10, .isha: 20]
    static let defaultIqama = 20

    /// Country found from the place; before that, the neighbours of Saudi Arabia are known from the phone's time zone.
    private static let tzCC = ["Asia/Kuwait": "KW", "Asia/Qatar": "QA", "Asia/Bahrain": "BH", "Asia/Dubai": "AE", "Asia/Muscat": "OM",
                               "Asia/Amman": "JO", "Asia/Baghdad": "IQ", "Asia/Aden": "YE", "Africa/Cairo": "EG", "Africa/Khartoum": "SD"]
    private static var country: String? { Prefs.country ?? tzCC[TimeZone.current.identifier] }

    static func isSaudi(lat: Double, lng: Double) -> Bool {
        if let code = country { return code == "SA" }
        // Fallback: rough box around Saudi Arabia
        return (16.0...32.5).contains(lat) && (34.5...55.7).contains(lng)
    }

    static func iqamaMinutes(_ p: Prayer, lat: Double, lng: Double) -> Int {
        if let user = Prefs.iqama(p) { return user }
        return isSaudi(lat: lat, lng: lng) ? (saudiIqama[p] ?? 20) : defaultIqama
    }

    static func isRamadan(_ date: Date) -> Bool {
        let cal = Calendar(identifier: .islamicUmmAlQura)
        return cal.component(.month, from: date) == 9
    }

    static func hijriText(_ date: Date) -> String {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .islamicUmmAlQura)
        f.locale = Locale(identifier: "ar_SA@numbers=latn")
        f.dateFormat = "d MMMM y"
        return f.string(from: date) + " هـ"
    }

    /// Official method of the user's country (same list as the site and Android); else Muslim World League.
    /// Returns base method, name, and custom angles (fajr, isha, isha minutes, maghrib minutes) when needed.
    private static func method(lat: Double, lng: Double) -> (CalculationMethod, String, (Double, Double, Int, Int)?) {
        if isSaudi(lat: lat, lng: lng) { return (.ummAlQura, "أم القرى", nil) }
        switch country ?? "" {
        case "YE": return (.ummAlQura, "أم القرى", nil)
        case "EG", "SD", "LY", "SY", "LB", "PS", "IQ": return (.egyptian, "الهيئة المصرية العامة للمساحة", nil)
        case "AE": return (.dubai, "دبي", nil)
        case "KW": return (.kuwait, "الكويت", nil)
        case "QA": return (.qatar, "قطر", nil)
        case "TR": return (.turkey, "تركيا", nil)
        case "IR": return (.tehran, "طهران", nil)
        case "PK", "IN", "BD", "AF": return (.karachi, "كراتشي", nil)
        case "SG", "BN": return (.singapore, "سنغافورة", nil)
        case "US", "CA": return (.northAmerica, "أمريكا الشمالية", nil)
        case "JO": return (.other, "وزارة الأوقاف الأردنية", (18, 18, 0, 5))
        case "MA": return (.other, "وزارة الأوقاف المغربية", (19, 17, 0, 0))
        case "DZ": return (.other, "وزارة الشؤون الدينية الجزائرية", (18, 17, 0, 0))
        case "TN": return (.other, "تونس", (18, 18, 0, 0))
        case "MY": return (.other, "ماليزيا (JAKIM)", (20, 18, 0, 0))
        case "ID": return (.other, "إندونيسيا (KEMENAG)", (20, 18, 0, 0))
        case "RU": return (.other, "الإدارة الدينية لمسلمي روسيا", (16, 15, 0, 0))
        case "OM", "BH": return (.other, "منطقة الخليج (عُمان والبحرين)", (19.5, 0, 90, 0))
        case "PT": return (.other, "البرتغال (لشبونة)", (18, 0, 77, 3))
        case "FR": return (.other, "فرنسا 15°", (15, 15, 0, 0))
        default: return (.muslimWorldLeague, "رابطة العالم الإسلامي", nil)
        }
    }

    /// One time for the whole city (like each country's official calendar): within 50 km of a listed city, use the city point.
    private static let cities: [(Double, Double)] = [(21.426666,39.831666),(24.54,39.63),(24.67,46.69),(26.35,43.96),(26.44,50.1),(18.22,42.51),(28.4,36.58),(27.52,41.7),(30.99,41.02),(16.89,42.54),(17.52,44.2),(20.01,41.47),(29.97,40.2),(21.5,39.17),(21.25,40.4),(25.408,49.6132),(27.0,49.66),(24.09,38.07),(24.15,47.32),(28.4,45.97),(26.084,43.994),(18.31,42.73),(25.9,45.35),(24.5,44.39),(20.46,44.78),(20.0,42.6),(19.13,41.08),(22.8,39.03),(26.6,37.92),(31.33,37.34),(31.67,38.65),(29.63,43.5),(17.47,47.1),(20.15,40.27),(27.35,35.69),(25.02,37.27),(26.23,36.47),(17.15,42.63),(25.25,45.25),(26.3,44.8),(28.42,48.5),(29.3759,47.9774),(26.2235,50.5876),(25.2854,51.531),(24.4539,54.3773),(25.2048,55.2708),(25.3463,55.4209),(24.2075,55.7447),(23.588,58.3829),(17.0151,54.0924),(24.347,56.709),(15.3694,44.191),(12.7855,45.0187),(31.9454,35.9284),(32.5556,35.85),(32.0728,36.088),(29.532,35.0063),(30.0444,31.2357),(31.2001,29.9187),(25.6872,32.6396),(24.0889,32.8998),(31.2653,32.3019),(29.9668,32.5498),(31.0409,31.3785),(30.7865,31.0004),(27.181,31.1837),(15.5007,32.5599),(33.3152,44.3661),(30.5085,47.7804),(36.3489,43.1577),(36.1911,44.0092),(32.028,44.3419),(32.616,44.0249),(33.5138,36.2765),(36.2021,37.1343),(34.7324,36.7137),(33.8938,35.5018),(31.7781,35.2354),(31.5017,34.4668),(31.5326,35.0998),(32.2211,35.2544),(41.0082,28.9784),(39.9334,32.8597),(38.4237,27.1428),(40.1885,29.061),(37.8746,32.4932),(35.6892,51.389),(36.2605,59.6168),(24.8607,67.0011),(31.5204,74.3587),(33.6844,73.0479),(34.0151,71.5249),(31.4504,73.135),(30.1575,71.5249),(30.1798,66.975),(34.5553,69.2075),(28.6139,77.209),(19.076,72.8777),(17.385,78.4867),(12.9716,77.5946),(13.0827,80.2707),(22.5726,88.3639),(26.8467,80.9462),(23.8103,90.4125),(22.3569,91.7832),(3.139,101.6869),(-6.2088,106.8456),(-7.2575,112.7521),(-6.9175,107.6191),(3.5952,98.6722),(-5.1477,119.4327),(1.3521,103.8198),(34.0209,-6.8416),(33.5731,-7.5898),(34.0181,-5.0078),(31.6295,-7.9811),(35.7595,-5.834),(36.7538,3.0588),(35.6971,-0.6308),(36.365,6.6147),(36.8065,10.1815),(34.7406,10.7603),(32.8872,13.1913),(32.1167,20.0667),(18.0735,-15.9582),(14.7167,-17.4677),(6.5244,3.3792),(12.0022,8.592),(9.0765,7.3986),(2.0469,45.3182),(11.588,43.145),(-1.2921,36.8219),(-6.7924,39.2083),(40.4093,49.8671),(41.2995,69.2401),(43.222,76.8512),(55.7558,37.6173),(55.7963,49.1088),(51.5074,-0.1278),(52.4862,-1.8904),(53.4808,-2.2426),(48.8566,2.3522),(43.2965,5.3698),(45.764,4.8357),(43.6047,1.4442),(52.52,13.405),(53.5511,9.9937),(48.1351,11.582),(50.1109,8.6821),(50.9375,6.9603),(50.8503,4.3517),(52.3676,4.9041),(51.9244,4.4777),(40.4168,-3.7038),(41.3874,2.1686),(38.7223,-9.1393),(41.9028,12.4964),(45.4642,9.19),(48.2082,16.3738),(59.3293,18.0686),(59.9139,10.7522),(55.6761,12.5683),(40.7128,-74.006),(41.8781,-87.6298),(34.0522,-118.2437),(29.7604,-95.3698),(32.7767,-96.797),(42.3314,-83.0458),(38.9072,-77.0369),(43.6532,-79.3832),(45.5017,-73.5673),(-33.8688,151.2093),(-37.8136,144.9631)]
    static func cityPoint(_ lat: Double, _ lng: Double) -> (Double, Double) {
        var best: (Double, Double)? = nil; var bd = 50.0
        for c in cities {
            let dy = (c.0 - lat) * 111, dx = (c.1 - lng) * 111 * cos(lat * .pi / 180)
            let dk = (dx * dx + dy * dy).squareRoot(); if dk < bd { bd = dk; best = c }
        }
        return best ?? (lat, lng)
    }

    /// Umm Al-Qura, the same formula in the site (methods.js), Android (PrayerCalc.kt) and iPhone: change all three together.
    /// Checked 24 Dec 2026 with ummulqura.org.sa (16 cities, 2026 and 2027) and the printed calendar: see the notes in methods.js.
    /// The sun is taken at the time of the prayer itself (sunrise, Dhuhr, Maghrib) and at the end of the day for Fajr and Asr.
    /// Prayers are rounded UP to the next minute, sunrise DOWN.
    /// Returns minutes after 00:00 UTC of that date: fajr, sunrise, dhuhr, asr, maghrib (nil where the sun does not reach the angle).
    static func uqMinutes(lat: Double, lng: Double, utcDay: Date) -> [Int]? {
        let r = Double.pi / 180
        let tz: Double = lng > 30 && lng < 62 ? 3 : lng / 15
        let f = lat * r
        let n0 = utcDay.timeIntervalSince1970 / 86_400 + 2440587.5 - 2451545
        // Sun at hour ut (UTC): declination, equation of time in hours
        func sun(_ ut: Double) -> (dec: Double, eq: Double) {
            let n = n0 + ut / 24
            let g = (357.529 + 0.98560028 * n) * r
            let q = 280.459 + 0.98564736 * n
            let l = (q + 1.915 * sin(g) + 0.02 * sin(2 * g)) * r
            let e = (23.439 - 0.00000036 * n) * r
            let ra = atan2(cos(e) * sin(l), cos(l)) / r / 15
            var eq = (q / 15 - ra + 12).truncatingRemainder(dividingBy: 24)
            if eq < 0 { eq += 24 }
            return (asin(sin(e) * sin(l)), eq - 12)
        }
        func mid(_ ut: Double) -> Double { 12 - lng / 15 - sun(ut).eq }
        func hour(_ a: Double, _ dec: Double) -> Double {
            let top = sin(a * r) - sin(f) * sin(dec)
            return acos(top / (cos(f) * cos(dec))) / r / 15
        }
        let noon = mid(mid(12 - tz))
        var rise = noon - 6, set = noon + 6
        for _ in 0..<3 {
            rise = mid(rise) - hour(-0.8333, sun(rise).dec)
            set = mid(set) + hour(-0.8333, sun(set).dec)
        }
        let da = sun(24 - tz).dec
        let asr = atan(1 / (1 + tan(abs(f - da)))) / r
        let fajr = noon - hour(-18.5, sun(24.5 - tz).dec)
        let hours: [Double] = [fajr, rise, noon, noon + hour(asr, da), set]
        if hours.contains(where: { !$0.isFinite }) { return nil }
        let city = cities.firstIndex { $0.0 == lat && $0.1 == lng } ?? -1
        let f1 = fixes(), step = (Int((utcDay.timeIntervalSince1970 / 86_400).rounded()) - f1.first) * 5
        let fix: [Int: Int] = step >= 0 && f1.cities.indices.contains(city) ? f1.cities[city] : [:]
        return hours.enumerated().map { i, h in Int((h * 60 + (i == 1 ? 0.03 : 1.01)).rounded(.down)) + (fix[step + i] ?? 0) }
    }
    /// The official minute (25 Dec 2026): the whole official Umm Al-Qura tables of every Saudi city point, 2026 to 2030, kept as small fixes
    /// (+1 or -1 minute) to the calculation. Written by tools/times/build.js: do not change by hand. After 2030: the calculation alone.
    private static let UQ_FIX: String = "3y,k,7s,48,1k,1m,7y,1g,4i,20,76,6,5i,1u,cn,d,2b,59,1r,75,1j,jc,go,2a,15e,k1,qc,a,6e,pk,1u,58,3q,2,10,5c,q,7g,6,2s,5k,u,53,dl,d,2r,h,1l,1l,r,95,78,e6,4k,52,5g,12,2a,4i,1g,q,1i,s,14,2u,m,3e,48,e,m,1e,i,5c,6t,7v,3t,39,h,7f,25,7,l,ac,1o,j3,hv,q4,q4,o2,6i,85,7d,6x,2k,bu,7u,cw|5c,58,k,20,34,2i,70,3i,6,20,k,o,2s,62,1q,1q,o,ar,1x,1u,2v,51,4r,33,37,9,jf,d,6b,4y,72,aw,bl,m,1o,45,15,7n,fj,6k,1v,5y,cr,3,7t,r6,1a,84,c,5e,8o,2i,w,38,u,1u,d1,8h,n,6j,11,3,2p,r,23,2t,17,2p,az,9,36,8o,4s,3s,u,3o,2c,3s,y,2y,24,74,q,1s,2c,3c,16,o,5y,dd,7n,2r,7p,63,l,d,5q,ge,e,bh,4n,t,2h,h,87,as,qq,c,bf,1b,a2,a,a,bb,2m,d1,66,f0,5s,24,2u,kb|30,f0,1k,10,10,3e,3y,6u,3u,rb,9z,bz,d,65,f,3b,bu,6m,p0,lj,5e,d2,3p,1n,fb,f,dk,2,80,g,6,2p,4,1y,2w,gc,1s,96,2o,28,4,2g,6g,3d,83,d,n,6d,1z,3,29,2f,d,19,t,l,h,5,5h,3d,ha,a,28,16,w,4i,2s,2q,1q,w,m,i,1w,52,8y,5g,1g,3i,1i,74,8v,it,am,3v,5k,no,1l,7u,78,b4,nk,1r,a5,4y,pj,kw,1s,4u,1a,e,68,9e,1m,2a,9d|iy,46,4q,a,a,a,m,2s,40,5e,m,1c,hq,2p,3,6n,27,aj,71,9,51,m2,ia,5k,e,p2,2s,5s,4x,iy,4h,4m,2,47,bw,7w,1c,62,68,2i,1s,3y,1w,i,g,o,2s,2a,1m,2m,6g,3z,3g,5p,5l,x,57,1r,1b,l,3v,f,fy,1y,6y,1o,w,1o,4,7o,12,40,c,8e,4c,46,3g,1i,14,12,2u,34,w,cl,93,t,2j,8z,c0,a9,2,hx,oa,j8,ab,5,48,ke,i5,f,73,cg,ee,80,k|b2,3c,6s,2k,5q,20,q,42,i,16,2,ey,3z,nl,p,f,4v,vt,7q,18,5a,hk,ga,t9,k0,46,aa,aw,82,2,c,22,1g,36,18,10,32,3m,2,2,1u,4g,1q,ch,2r,h,2d,23,h,i5,d,cu,9c,i,46,m,12,i,1e,1c,2s,22,90,2i,46,s,14,1o,4a,6a,1m,u,2,c9,1p,2d,2v,8f,21,t,9w,8y,s,iv,6b,vu,6q,4d,29,97,20,4d,et,e0,rc,20,1y,1s,7e,26,dq,49|a4,26,m,2i,e,3w,2,3k,2g,2k,14,m,78,34,a6,ib,21,2h,1n,1h,27,15,1j,5,51,13,7j,2n,6r,58,g,6k,4l,cc,1y,6o,51,26,1q,i,w,5s,22,4,jj,x9,l,3g,ea,k,k,8s,6,6y,w,o,2,4a,g,s,8k,3k,3u,en,35,3b,1t,b,5,9,h,47,p,n,27,3,2v,9,j,45,4k,6e,j2,c,4q,1i,3k,4a,14,6,s,2,u,16,3o,2w,6,12,c,5c,in,11,3,g5,p,1b,x,9y,w,72,dt,8b,v,aa,3t,j,8j,ig,a4,cf,o7,4y,29,d,1x,63,29,d,8h,8,67,5m,4e,2s,6w|is,1y,q,62,2,2,14,4i,10,1u,1e,3w,kj,2b,b,6b,p,37,l,9r,bt,1z,ks,44,by,3l,cy,g8,74,bv,3u,u,3d,11,a1,b6,68,ao,1w,ig,3o,4,4y,1g,e,up,7d,2z,3h,4w,u,aa,2u,2k,g,34,4o,5a,3g,12,3o,30,e,5k,20,5w,26,6,o,c,74,4v,d,81,7b,3h,81,8h,ie,o,4l,7x,3x,9r,2l,1e,ra,ad,27,5n,9,n,kc,j5,82,cs,36,4m,4w,20,2k,2q,5c,61,n|1i,g6,1o,26,2s,s,2g,o,s,a,a,a,a,48,1s,1w,6,6w,a,2u,36,18,67,cj,5,23,x,51,1z,29,3,37,fe,4,fq,4,6,a,do,ae,tg,5a,b1,c6,5a,k,9g,7u,3a,js,1k,54,2g,2y,2,w,46,12,o,22,u,ih,2n,4p,1p,2f,23,99,1r,2c,t,8u,3g,52,2u,1o,1u,1s,c,2g,1m,2u,3o,5y,2w,2o,2e,c,48,79,2,fj,1h,3b,5p,1p,2b,68,4x,49,33,j,3m,5y,1e,82,46,2n,1u,qm,7w,31,on,3g,a0,3j,3u,5f,dl,1x,iu,20,2a,64,s,98|1q,m,7c,68,4q,m,40,i,26,m,i,y,1o,u,3a,a,1o,7q,5a,ht,l3,7b,25,cu,52,30,1e,3e,e,9k,4b,2e,8g,9k,ey,4v,6p,1f,4c,rl,4a,8e,6,2u,4i,1e,cm,70,3a,2s,1y,6o,1o,7d,21,p,1r,e1,33,1j,r,3,2f,25,5l,2,3o,26,1i,24,14,1s,1c,1q,q,5s,q,a,2,1c,6,10,6w,2m,m,o,9g,o,16,6,1c,q,46,i,cv,cl,6l,3p,2h,84,8y,2s,2g,1g,8p,l,ox,7e,20,7q,5f,nj,cl,4,9i,7o,y,3r,ex,5e,74,9y,24,7s|3k,7s,o,5a,1y,14,g,60,24,s,g,6,18,10,a4,1a,a,70,8,8i,3t,c9,1h,4z,1p,51,7t,23,3i,6o,4t,5w,e2,16,a3,10v,he,dx,1m,i,6y,30,2i,4u,9m,b8,4e,g,16,5m,gf,2b,19,p,81,1z,f,7l,4b,c1,3a,3s,bi,24,i,6q,u,2,1u,28,3m,s,i,58,48,38,m5,2t,5x,1n,3f,51,l,6k,4g,do,4v,mk,2l,f,nj,50,cf,5,9f,w5,13,73,8d,3e,78,g,3y,7c|7e,1e,6a,10,3q,1q,2s,3w,64,4k,o,1y,rp,3z,3,8d,21,cl,2j,7j,6t,ja,os,9s,m,ch,13,7h,d0,c7,2y,76,5e,7m,24,y,70,4e,2a,38,90,3g,54,i,at,2d,27,1h,2v,1p,4h,z,f,r,dv,kc,1y,5q,1g,1i,20,2c,c,3o,26,44,3c,o,6w,a2,ap,4b,27,ma,ng,63,nf,ca,es,6d,ra,4t,f9,jo,bu|2w,1w,4g,c,12,52,1w,6s,2o,2,w,o,16,4,2o,1a,20,4i,18,14,12,i,e,5g,ai,10l,7j,su,as,5s,hq,kr,79,7,54,6c,a,dm,7u,58,1s,am,e,1a,3q,2u,c,20,m,5o,bg,27,7n,21,1v,f,1z,3,4b,r,11,cd,h,11,79,c6,6,88,18,1g,1g,1q,2q,1e,b8,32,o,16,u,5w,1c,26,gz,17,9n,j6,2v,5q,5g,4,5z,4i,2j,15,cg,8u,vw,4j,4a,a,3b,ab,48,5m,o,39,e9,f2,d2,1g,7q,2s,84,5p|1i,7w,1o,9q,3i,1i,1e,10,64,e,1s,24,36,1e,10,1e,ei,89,1v,3n,9t,6b,cm,cl,ag,1e,8c,9z,rl,i,dp,1h,6j,b,aj,6u,46,54,1w,cg,5a,14,48,6o,20,q,9i,12,1y,9l,cp,11,1f,11,1d,d,p,2d,2l,f,9,4v,3j,3,d,h0,2s,16,3u,k,a,1i,6c,aq,4o,5m,1y,42,k,1g,2,jh,p,5t,1t,1j,s0,7v,9i,9h,u2,8i,bf,4c,cl,5y,3o,hf,7f,gw,9u,30,4m,e,74|92,22,1m,14,58,1q,1o,o,2m,u,4,a,1g,18,1k,16,1q,1o,1y,1m,3i,o,kl,15,1z,3d,3p,4x,29,47,x,3f,1b,f7,3c,ea,c,2a,i,8,6e,32,2p,hq,1s,ed,ch,6i,2v,ea,7o,jh,kk,7u,24,7i,37,65,59,2l,33,2h,6f,d,1p,dh,x,4m,4e,6,6w,2y,1c,1a,ey,2m,2c,1e,a0,sv,h,j,1v,3x,5,93,ci,3x,ix,aa,2z,9d,167,20,1e,37,b2,dp,2h,3r,2z,kg,u,26,aw,e9|2k,5u,4a,1m,40,30,20,24,1y,e,8,1g,6,3i,16,82,2s,4o,6h,9h,bp,2f,h,7d,z,1h,t,5x,f,nn,bu,2g,t,y,cm,1c,gq,4z,dv,9x,gl,10,ic,1e,2a,3u,12,4w,k,ai,s,1e,2c,ql,l,3b,l,4d,8j,13,1j,4d,1v,51,au,2i,4w,9i,2c,8q,4o,50,1s,14,16,c,9c,9r,3l,6v,6x,11,a9,52,4s,o,24,46,m5,1p,9,ho,63,b4,dr,7x,iy,ao,33,py,eo,42,8i,53|be,66,2s,2q,2e,12,1q,2,2w,4i,1g,m,g,5c,12,jr,j,mp,7r,1p,i7,m,hm,37,16,3g,6,lr,gn,fx,1j,ju,7o,c,y,s,2h,54,3a,1g,s,a0,1e,46,1u,w,66,8,1o,28,cb,5z,15,9h,3,3f,13,l,3,83,1p,jm,24,6i,8,5k,7q,2m,1c,6,5e,q,m,ag,m,2g,4g,u,h,2t,6f,51,2v,63,3v,9k,4j,7y,f7,lo,as,6c,3o,gv,f,75,1b,do,jn,iw,9c,22,68,2y,ip|3g,5s,3c,3i,4k,g,2c,32,4q,2m,12,4,18,8,30,d4,mt,53,an,51,eg,kh,n9,46,z5,4j,2i,c5,3q,3v,l,40,8q,g,44,3w,8w,eu,en,1m,3z,7h,3,bh,6b,oy,10,40,1m,12,9c,4e,36,1k,2a,28,5y,2,16,7u,64,f5,l,2v,3n,7x,v,1q,m7,f5,5q,b7,d4,kh,8h,67,ce,6o,ed,7,aj,58,u,2k,4u,58,aw,4o,5f|28,dy,2u,e,1y,4u,3w,1o,2o,1m,7u,bb,19,a7,6n,67,39,5f,w6,cs,e,1c,m4,qw,pe,ms,7q,2o,72,4w,2e,1i,10,4,3y,u,22,9c,89,1p,87,z,6r,d,9,l,9,d,13,2d,2b,6i,3v,2c,bc,2w,1a,o,mo,32,w,6k,28,2,5g,2o,rf,3h,dc,7g,p1,av,1m,1k,eg,2m,zr,d2,jp,kg,s,4s|ce,1g,30,26,1m,a,a,a,a,a,a,3w,a,2e,54,u,q,k,18,1c,60,12,10,5m,2v,at,a7,39,37,j,7b,3h,1p,og,2h,40,s5,38,8u,s,lj,gr,bc,f4,tm,e,4k,5a,bt,d,1d,1t,d,67,71,l,l,l,87,j,1f,ie,1k,1k,5q,86,1c,6g,14,1u,4,s,1o,2y,10,2,1y,52,1q,ij,v,g7,7z,fc,4o,6n,x,6n,7f,kq,7q,3h,hd,71,6z,5q,7,he,6y,g8,1c,8w,ee,1u,68|2w,16,42,1g,i,10,2w,1q,1a,w,10,2k,4s,w,m,m,5a,1e,26,40,2m,5a,12,30,8z,al,3x,5,c5,7t,7h,ks,10,43,3q,gq,1i,kn,6p,30,6j,7p,4a,2f,q8,36,3z,52,1y,1s,46,24,3o,q,7w,2,3i,5s,1k,df,63,59,x,9l,19,z,6b,2q,w,2k,6,9w,4c,10,4u,28,g,96,s,2g,28,y,7q,34,k3,51,3t,fx,a2,7s,a,1n,at,8b,cc,by,qj,1h,d7,d6,1b,f9,3x,bo,3k,cm,16,2o,8c,66,4v,d,h|d6,6g,38,4a,16,1m,ak,1e,9g,w,c1,6t,2b,1v,2j,97,67,21,8v,29,p,6i,3s,1i,84,57,c2,5e,6,9s,70,ha,br,1n,59,2j,lc,l2,1e,e,y,4,38,26,28,1c,54,6m,79,a1,3,5h,7,3,11,h,1n,2j,2d,5j,13,3,7w,eq,3w,2m,1c,g,5m,c,c,1e,6,86,4c,2y,c,32,7m,82,33,7b,v,7,h,9h,8l,2o,2r,jm,e9,7z,er,f2,ch,n,5t,gr,1a,1o,fa,6j,8p,hk,32,1o,4,aq,k,3m,i,6,6c,1m,47|42,64,o,68,3c,2o,16,1c,1c,16,6,28,k,k,14,c8,6o,lv,1p,9,2l,29,110,15m,eh,186,2i,2o,9a,34,3q,3u,6s,1i,1u,2s,1m,6s,80,14,c1,13,35,4n,1d,47,3z,n,1r,n,hk,2e,26,5w,4u,7s,1m,c,4m,18,e,c,12,76,8m,o,mf,15,3z,1v,65,f,65,29,de,68,b7,i7,1z,g5,co,al,d,10g,k1,5q,9k,40,1w,4u,gj|2y,6e,q,q,1c,16,2m,6,1w,y,4u,4,1s,1w,6,1s,c,1s,4o,16,i,e,3q,86,lf,7j,1d,6n,aj,x,34,4j,38,eg,22,cy,hg,ri,1h,3b,km,oa,4l,w,20,82,3w,2w,36,i,6o,g,1e,pr,7z,2n,c8,5k,1y,10,du,26,1e,4c,y,20,8c,y,s,3s,6,3k,2k,q,o,s,5e,26,5d,83,f,6l,3,9b,3p,27,9t,2a,2u,62,1s,dd,8j,i8,24,kv,3u,e5,d9,ax,2e,na,9s,2y,2i,6o,g,4,24,1i,b9,l|3k,cm,1i,as,s,40,14,s,1a,54,as,4j,63,99,1t,85,83,73,3a,31,1j,89,8e,a,a,a,4u,6w,o4,4l,8n,3c,8t,7w,jr,4m,4,2e,a0,a,a,4q,2s,58,4y,1a,9i,18,1o,o,22,4o,70,l9,n,45,z,l,r,3x,1x,1f,lk,m,4o,w,c,1s,c,1u,46,1q,2s,2e,u,o,6y,a,a,a,3o,4g,jf,41,8f,x,6x,1f,4d,l,d,iq,40,37,jg,u,17,37,9,d,6b,3u,aa,6,31,4w,41,89,15,5,jq,6m,6d,cn,5g,8i,8y,8s,e,5g,k,3v,40,3t,11|as,8g,o,7y,e,58,bc,5s,6h,f,f7,n,6j,n,7r,gh,4s,4n,7,7n,k4,kl,99,17w,2s,4y,9q,8i,p2,5c,5z,4k,2t,v,8h,j,2x,1l,1v,15,1n,13,3d,1j,1b,1t,5t,as,16,7i,1g,1e,4i,36,44,2k,1w,2g,2i,2c,1a,k,k,2c,2c,o,7g,dx,15,3n,35,3f,i6,2b,92,v1,l2,th,44,7s,2g,2y,1y,82,bd,9n,4g,54,1i,8w,8q,f9|4c,6k,14,5q,u,i,e,4a,2g,1o,2i,1k,26,26,1o,24,i,o,o,2,i,4i,ff,4v,5r,z,4v,13,p,3,2b,bx,nk,4q,be,ow,23,1t,ae,lb,f8,lm,6o,2k,22,5y,2,60,jy,a5,1f,hp,9,65,2x,w,5k,5a,7s,6m,1i,1e,5a,e,2g,40,1e,1u,2m,36,2,8g,u,8e,ip,x,41,33,oi,1o,2i,3q,a3,9l,dh,13,v,3u,q,52,5x,fp,23,nl,3a,1a,o,38,3m,16,lf,2g,du,9q,d7,l,l|5m,4k,1y,10,6y,1o,3m,c,1y,14,m,46,9g,w,70,cf,6b,j,p,1x,47,1j,f,d,2z,19,31,1n,5,18q,u,8m,ey,8m,rj,8e,bn,7u,6k,3c,56,34,pe,4,9e,9v,2x,j,d,2p,91,p,9t,3,ii,8,5w,m,c,a6,3c,6c,c,1c,38,34,k,k,k,52,g,8y,dd,t,6v,25,l,3l,33,f,dv,7k,40,dr,2n,dn,an,6v,4u,1l,4q,j6,cs,1e,o,8s,d7,fh,8k,u,n5,89,l|2e,4w,64,ce,m,6,6,3i,2w,c,4,e,2c,3y,y,4,2i,dn,6l,3d,5x,5f,3h,29,55,6h,v,ey,1t,9,h,4e,tx,36,e2,m,k,k,8,5z,5b,ua,6g,1a,1i,1v,ba,38,6u,7g,48,1m,m,3w,1e,64,if,1d,49,t,2z,5,1d,3r,39,5,1n,h,23,1b,2t,44,bg,2s,2q,3y,2m,3a,6m,6o,1i,2k,2u,s,1i,3g,1a,2y,m,3k,jp,3r,bt,67,9a,23q,45,kg,64,5j,ua,e,eg,1i,c|4i,5e,24,4w,36,10,k,k,18,18,2y,1y,s,22,c,2,6k,4k,k7,15,d,4z,j,7j,7v,o4,do,2s,ah,af,1u,82,kn,7b,nm,2v,4g,55,9y,k,6w,56,4k,40,1q,1y,5s,c,2s,56,69,gz,29,1z,h,1d,1v,j,3,5,1z,p,e1,1v,30,q,5e,y,dc,ca,12,38,52,1y,i,12,y,2e,54,gn,41,49,5v,2h,7,i2,1w,2o,2i,2w,4v,f7,11u,bz,nf,6f,2h,71,37,5j,17,9u,gs,62,2q,1y|jg,w,m,y,4e,a,2i,s,1e,5a,a,a,a,30,94,1m,18,8u,2z,8j,2t,3,3,3h,2b,x,1d,67,dt,27,7c,50,7i,14,4p,bg,me,20,bp,4t,e1,1a,l4,z,5c,62,6u,w,a,b4,4k,1i,5e,cc,c1,57,j,1l,1p,x,2n,1r,43,13,3x,15,r,83,aq,8,e,18,y,10,10,5o,2,7o,6,12,3q,6,c,1i,u,g,2q,2e,18,2y,2c,30,4m,56,56,br,4r,1d,2z,2x,9,5l,2v,d8,74,m1,no,5r,hb,69,fy,3c,36,k3,aw,3c,4y,20,6o,8,4i,u,52,2y,6h|9q,1q,2u,1m,36,6c,16,s,28,1i,6e,1c,1k,12,g,6,1s,2o,2i,h3,1i,cn,1v,7x,6p,lc,3v,3u,3,s,u,s,4g,19,i,2e,3j,lv,54,1o,fs,1l,4u,6n,f3,3q,a,a,go,e,1m,4k,7i,1g,38,34,10,10,2,2c,u,ao,bo,4j,3n,29,4r,6f,z,p,19,f,2j,2w,6o,4q,46,1a,u,i,c,6i,7e,q,1s,4,2g,26,2u,5q,u,2,3o,2w,14,2o,64,1o,e,1i,41,3,47,25,6z,x,3l,6z,8x,5c,6e,2,46,bv,4h,5x,5,11,3q,1v,4r,6,f5,1i,e,1o,1r,pp,3h,6p,pr,ct,aw,o,i,28,4w,e,1k,4i,2a,1i|do,40,14,1e,1u,e,s,8,24,g,i,18,44,1y,3g,46,10,9k,i1,r,6p,3p,2r,3n,13,bg,7d,32,p,5v,1c,i6,je,ai,6,m7,99,io,b9,5w,14,2s,l8,80,9p,33,e1,6b,h,1n,5x,ly,y,20,2m,5a,4k,66,2c,36,2,18,4s,2,g,1k,y,50,2w,5a,5b,8t,r,ct,75,ew,s,1m,70,j9,eu,6c,1c,eu,bt,r,84,cu,i,8c,cp,h,5l,2f,p0,2y,2c,2c,22,22|44,jm,m,3s,1a,28,4m,m,12,c2,s3,z,1h,9l,9f,26,37,54,mm,9c,90,8e,8q,9r,ek,6w,kh,4w,3s,82,24,2e,82,3w,42,4o,34,4q,gl,23,j,31,1b,z,3d,2f,4l,1z,1z,1r,s0,28,12,1e,7u,c,1i,54,4g,1i,e,1g,m,2u,1m,2,7y,2i,cx,43,2h,u0,rr,gp,3s,1u,5e,er,r,j4,2h,58,ho,cd,n,3,1c,3m,27,2k,7o,2q,56,c,m1,l|2c,1m,7s,i,90,2,6m,2,10,2,2u,2e,1s,1u,2w,2,1e,1c,1w,5a,m,dt,7n,f1,95,89,bs,3k,48,xg,mj,fd,pb,22,4e,3m,38,6,2f,5q,aq,s,5c,1m,12,e5,7h,19,5z,25,p,fv,d,8f,2y,2,2c,2m,52,4,2,w,2i,2o,o,12,g,2,5y,4g,1o,28,3c,d6,3o,4y,3j,5e,3z,5h,2n,2t,l,6j,7p,l,n,b8,3w,12,28,o,lf,se,id,bd,9e,a2,6k,5f,qs,u,78,14,14,4,a4,5w,63|96,8,a6,5s,e,4i,12,1a,70,1w,2o,lh,7x,8z,6d,h,li,43,2,1cd,7n,13,dl,6s,dr,7u,j,2m,1c,40,7o,hy,dw,6g,32,ff,8d,4v,1h,j,3,h,t,l,1x,2l,1l,1p,9r,84,5u,4a,28,5o,y,22,3m,10,8,1c,3s,3i,1w,g,5y,84,b7,9z,73,n,1d,7l,x,15,ho,a6,ee,8w,4j,co,1q,3c,28,4b,h9,bm,2i,1gk,1a,k,12,1q,6,c,3m,a0|9,24,1s,a0,4q,2e,1w,o,2k,1k,1c,5i,w,8e,1e,5a,1c,1y,bp,6p,29,f,x,1j,31,31,b9,j,d,p,t,k0,7s,o,1i,2i,jy,1k,70,9g,dh,30,dh,bm,9q,a9,5y,4y,1u,8m,o,5q,2c,1c,co,b3,4t,3h,t,1p,8h,j,43,2h,x,z,75,2g,2,1k,72,o,o,2,ja,74,5e,16,1a,5s,5i,fp,2x,21,4p,ft,aw,y,8,fh,4z,2h,4h,cw,7i,p4,a7,ab,3g,8u,14g,46,2a,2g,a,a,a,6,s,74,6g,2w,17,19,l,1d|9k,4i,1m,9g,4,1u,g,4i,2c,7e,20,1e,uj,6b,fn,4a,f4,8g,wi,e,2c,1l,8n,15,7p,f9,z,3q,5r,5,9u,32,5u,45,3s,2k,6m,6g,3q,1w,1s,1a,12,5i,u,2k,4m,1o,4r,x,f1,83,7,f,7,8z,7,4h,2n,3o,8m,6,1i,2o,2y,10,5u,e,14,6a,w,14,5k,4q,a,a,4,5m,m,16,f7,cf,1x,5z,11,71,1h,bg,ed,1s,e3,6n,15,o,5k,4u,mh,8t,36,37,1f,ag,1d,72,fr,3j,31,5q,4m,36,52,y,88,8,f0,g|am,4g,16,2i,18,2,1c,4g,5o,4,12,s,20,12,36,1o,1w,1i,dj,2e,9z,1p,t,x,45,13,9f,9t,tq,1c,ft,99,d,fx,9r,dv,k8,1u,4u,36,42,3c,9k,i,s,58,3e,32,12,24,y,q,i,2c,4,2c,1i,3c,9b,fl,5f,1r,l,39,3r,1b,3,j,6p,6a,e,q,5m,ac,2,u,1i,c,2o,2,26,14,2,2,36,q,eo,q,o,5k,26,3m,57,dl,13,4n,1x,1z,d,d8,2p,34,ln,v,5f,1l,8t,ko,dx,1g,o,1c,2n,3q,5n,p,or,fb,cm,2e,96,48,7i,3a,42|cu,4w,k,1m,14,26,8,1k,6u,1y,m,q,g,40,2u,u5,8f,5,19,23,4p,2p,69,63,3d,ik,10,o,1e,7x,mi,2z,b,3u,fg,fl,3u,al,68,68,2,hi,12,3m,78,10,2g,1w,1s,1k,1m,2q,kf,7r,f,n,sg,8a,4,2c,32,6y,4c,1u,1m,12,2w,10,2u,1i,2q,m,4,1o,28,au,w,cl,6x,t,n,4j,br,b2,8m,3a,4g,kz,6s,dm,82,8w,4d,7b,n,bs,4o,3m,1a,9z,2h,5l,19,bg,g,3v,42,k,60,2a,u,1q,2m,20,bd|b8,a,a,3c,42,y,4,k,8,a,a,a,8,2s,s,24,3w,2g,1q,8k,c,a7,9r,6n,17,6j,b,1l,r,7z,6r,v,9,ds,2p,v,9u,wq,gy,i,6,9i,u8,a,4e,4u,u,76,du,3c,4,1e,1w,12,ba,1c,4,u,3m,73,8f,23,2n,9v,29,f,6b,27,d,3s,3z,2q,da,3w,2o,2y,ca,6,1u,4m,28,3o,12,1k,c,18,ei,57,t,6r,f5,r,l,aa,8k,cp,9h,a2,1o,im,qp,1f,20,9a,u,2d,op,48,6o,a0,a0|1u,lc,4,o,1y,1i,1k,2i,c,1y,34,5i,kt,7t,2f,7n,3,i3,k7,m,xx,3c,24,74,h2,28,5m,u,3z,81,am,rs,ey,14,3k,1c,1w,1e,28,bi,el,4p,3d,1x,4z,85,46,s,1a,3w,1u,72,12,d6,o,2q,26,6,u,3y,e,e,2c,2,36,14,2s,82,c5,7,9f,9f,13,h6,8m,j5,58,96,hg,3y,1k,bd,4j,88,9i,3h,ab,5x,7x,j2,8,m,3m,80,1q,1s,3y,7o,4n"
    private static let UQ_FIRST = 20454
    typealias Fix = (first: Int, cities: [[Int: Int]])
    /// "first day|city 1|city 2|..." -> fixes; nil when the text is not complete.
    static func readFix(_ text: String) -> Fix? {
        var parts = text.split(separator: "|", omittingEmptySubsequences: false)
        guard parts.count == UQ_CITIES + 1, let first = Int(parts.removeFirst()), first > 20_000 else { return nil }
        var all: [[Int: Int]] = []
        for t in parts {
            var p = 0; var o: [Int: Int] = [:]
            for v in t.split(separator: ",") {
                guard let x = Int(v, radix: 36), x >= 0 else { return nil }
                p += x / 2; o[p] = x % 2 == 1 ? 1 : -1
            }
            all.append(o)
        }
        return (first, all)
    }
    private static let UQ_CITIES = 41
    private static let lock = NSLock()
    private static var inUse: (text: String?, fix: Fix)?
    /// The newest copy from our site (UqSync), else the one inside the app.
    private static func fixes() -> Fix {
        let saved = Prefs.uqFix
        lock.lock(); defer { lock.unlock() }
        if let u = inUse, u.text == saved { return u.fix }
        let f = saved.flatMap(readFix) ?? readFix("\(UQ_FIRST)|" + UQ_FIX) ?? (0, [])
        inUse = (saved, f)
        return f
    }

    /// Prayer times for the day that contains `day`.
    static func day(lat: Double, lng: Double, day: Date) -> DayTimes? {
        let (m, name, cu) = method(lat: lat, lng: lng)
        var params = m.params
        if let cu = cu {
            params.fajrAngle = cu.0; params.ishaAngle = cu.1
            if cu.2 > 0 { params.ishaInterval = cu.2 }
            params.adjustments.maghrib = cu.3; params.adjustments.dhuhr = 1
        }
        params.madhab = country == "PK" ? .hanafi : .shafi   // Pakistan: Asr is Hanafi
        params.highLatitudeRule = .middleOfTheNight           // same rule as the site and Android (north Europe)
        let ramadan = isRamadan(day)
        // Saudi: in Ramadan, Isha is 2 hours after Maghrib
        if m == .ummAlQura && ramadan { params.ishaInterval = 120 }

        let comps = Calendar(identifier: .gregorian).dateComponents([.year, .month, .day], from: day)
        let pnt = cityPoint(lat, lng)
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(secondsFromGMT: 0)!
        let adhans: [(Prayer, Date)]
        if m == .ummAlQura, let base = utc.date(from: comps), let t = uqMinutes(lat: pnt.0, lng: pnt.1, utcDay: base) {
            func at(_ min: Int) -> Date { base.addingTimeInterval(Double(min) * 60) }
            adhans = [(.fajr, at(t[0])), (.dhuhr, at(t[2])), (.asr, at(t[3])), (.maghrib, at(t[4])),
                      (.isha, at(t[4] + (ramadan ? 120 : 90)))]
        } else {
            // Singapore rounds up: nearest minute + 30 s (0.125 deg of longitude), the same way as Android
            if m == .singapore { params.rounding = .nearest }
            guard let pt = PrayerTimes(coordinates: Coordinates(latitude: pnt.0, longitude: pnt.1 - (m == .singapore ? 0.125 : 0)),
                                       date: comps, calculationParameters: params) else { return nil }
            adhans = [(.fajr, pt.fajr), (.dhuhr, pt.dhuhr), (.asr, pt.asr), (.maghrib, pt.maghrib), (.isha, pt.isha)]
        }
        let list = adhans.map { p, d in
            PrayerTime(prayer: p, adhan: d,
                       iqama: d.addingTimeInterval(Double(iqamaMinutes(p, lat: lat, lng: lng)) * 60))
        }
        return DayTimes(list: list, methodName: name, ramadan: ramadan)
    }

    /// Yesterday + today + tomorrow (+ after tomorrow), sorted.
    static func around(lat: Double, lng: Double, now: Date = Date(), days: ClosedRange<Int> = -1...2) -> [PrayerTime] {
        days.flatMap { d -> [PrayerTime] in
            let date = now.addingTimeInterval(Double(d) * 86_400)
            return day(lat: lat, lng: lng, day: date)?.list ?? []
        }.sorted { $0.adhan < $1.adhan }
    }

    static func status(lat: Double, lng: Double, now: Date = Date()) -> PrayerStatus? {
        let all = around(lat: lat, lng: lng, now: now, days: -1...1)
        if let cur = all.last(where: { now >= $0.adhan &&
            now < max($0.adhan.addingTimeInterval(30 * 60), $0.iqama.addingTimeInterval(5 * 60)) }) {
            return PrayerStatus(time: cur, isCurrent: true)
        }
        guard let next = all.first(where: { $0.adhan > now }) else { return nil }
        return PrayerStatus(time: next, isCurrent: false)
    }

    static func fmtTime(_ d: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "ar@numbers=latn")
        f.dateFormat = "h:mm a"
        return f.string(from: d)
    }

    static func fmtLeft(_ seconds: TimeInterval) -> String {
        let totalMin = max(0, Int((seconds + 59) / 60))
        let h = totalMin / 60, m = totalMin % 60
        if h > 0 && m > 0 { return "\(h) س \(m) د" }
        if h > 0 { return "\(h) س" }
        return "\(m) د"
    }
}
