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
        return hours.enumerated().map { i, h in Int((h * 60 + (i == 1 ? 0.03 : 1.01)).rounded(.down)) }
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
