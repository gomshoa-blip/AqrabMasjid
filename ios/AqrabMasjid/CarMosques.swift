import CoreLocation
import Foundation
import MapKit

/// Mosques for the car list: Apple's own map search (free, no key) + our list and the free map (MosqueRepo), nearest first.
enum CarMosques {
    /// Short reason code of the last empty search, shown to the driver to help us fix it (e.g. "A4 O0").
    static var lastReason = ""

    /// A mosque with its driving time. ahead: nil when the car is not moving or the direction is not known.
    struct Stop { let m: Mosque; let min: Int?; let km: Double?; let ahead: Bool? }

    // Last driving direction, kept 10 minutes so it still works at a red light
    private static var lastHeading: (deg: Double, at: Date)?
    static func heading(_ l: CLLocation?) -> Double? {
        if let l, -l.timestamp.timeIntervalSinceNow < 120, l.speed >= 3, l.course >= 0 { lastHeading = (l.course, l.timestamp) }
        guard let h = lastHeading, -h.at.timeIntervalSinceNow < 600 else { return nil }
        return h.deg
    }

    /// Fastest drive first, not the shortest straight line (a mosque across the highway can be a 5 km drive).
    /// While driving, mosques ahead come before mosques behind. No internet: straight distance, as before.
    static func byDriving(lat: Double, lng: Double, heading: Double?, _ list: [Mosque]) async -> [Stop] {
        let top = pick(lat: lat, lng: lng, heading: heading, list)
        let r = await Nearest.drive(lat: lat, lng: lng, to: top, heading: heading, timeout: 5)
        return rank(lat: lat, lng: lng, heading: heading, top, r)
    }

    /// The 10 mosques to compare. While driving, up to 7 of them are ahead: on a highway the 10 nearest can all be behind (24 Dec 2026).
    static func pick(lat: Double, lng: Double, heading: Double?, _ list: [Mosque]) -> [Mosque] {
        let all = list.sorted { $0.distKm < $1.distKm }
        guard let heading else { return Array(all.prefix(10)) }
        let ahead = all.filter { isAhead(lat, lng, $0.lat, $0.lng, heading) }
        let behind = all.filter { !isAhead(lat, lng, $0.lat, $0.lng, heading) }
        let first = Array(ahead.prefix(max(7, 10 - behind.count)))
        return (first + behind.prefix(10 - min(10, first.count))).prefix(10).sorted { $0.distKm < $1.distKm }
    }

    static func rank(lat: Double, lng: Double, heading: Double?, _ top: [Mosque], _ r: [(min: Int, km: Double)?]) -> [Stop] {
        // No driving times (weak signal): ahead before behind still works, then the straight distance
        let stops = top.indices.map { i in
            Stop(m: top[i], min: r[i]?.min, km: r[i]?.km, ahead: heading.map { isAhead(lat, lng, top[i].lat, top[i].lng, $0) })
        }
        return stops.sorted { a, b in
            let na = a.m.near && a.ahead != false, nb = b.m.near && b.ahead != false
            if na != nb { return na }          // you are at this mosque (not just passed it)
            let ba = a.ahead == false, bb = b.ahead == false
            if ba != bb { return bb }
            let ma = a.min ?? Int.max, mb = b.min ?? Int.max
            return ma != mb ? ma < mb : (a.km ?? a.m.distKm) < (b.km ?? b.m.distKm)
        }
    }

    static func isAhead(_ lat: Double, _ lng: Double, _ lat2: Double, _ lng2: Double, _ heading: Double) -> Bool {
        let p1 = lat * .pi / 180, p2 = lat2 * .pi / 180, dl = (lng2 - lng) * .pi / 180
        let b = atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)) * 180 / .pi
        let d = abs((b + 360).truncatingRemainder(dividingBy: 360) - heading)
        return min(d, 360 - d) <= 90
    }

    static func near(lat: Double, lng: Double, heading: Double? = nil) async -> [Mosque] {
        async let repo = repoList(lat: lat, lng: lng)
        // Apple gives about 25 places per search, the famous ones first: ask a few ways, near and far, to get the small mosques too.
        // One after another: many searches at the same time can be refused by Apple (too many requests).
        var apple: [Mosque] = []
        var appleFails = 0
        for (q, m) in [("مسجد", 1500.0), ("جامع", 1500.0), ("مسجد", 5000.0), ("mosque", 3000.0)] {
            if let l = await appleList(lat: lat, lng: lng, query: q, meters: m) { apple += l } else { appleFails += 1 }
        }
        // While driving: also look around a point 4 km ahead
        if let h = heading {
            let p = ahead(lat, lng, h, km: 4)
            if let l = await appleList(lat: lat, lng: lng, query: "مسجد", meters: 5000, around: p) { apple += l } else { appleFails += 1 }
        }
        let fromRepo = await repo
        var out: [Mosque] = []
        // The same mosque from two maps can be ~80 m apart: keep the first one that has a real name
        // (and, in the Arabic app, an Arabic name before an English one)
        let ar = !(UserDefaults.standard.string(forKey: "lang") ?? Locale.preferredLanguages.first ?? "ar").hasPrefix("en")   // same rule as the car screen
        func rank(_ m: Mosque) -> Int { !named(m) ? 2 : ar && !hasArabic(m.name) ? 1 : 0 }
        for m in (0...2).flatMap({ r in (apple + fromRepo).filter { rank($0) == r } }) where !out.contains(where: {
            MosqueRepo.distanceKm($0.lat, $0.lng, m.lat, m.lng) < 0.08
        }) { out.append(m) }
        let list = pick(lat: lat, lng: lng, heading: heading, out)
        if !list.isEmpty { save(list); return list }
        lastReason = "A\(appleFails) O\(fromRepo.isEmpty ? 0 : 1)"
        return saved(lat: lat, lng: lng)
    }

    // Last good list on the phone: used when the network fails (only if you are still within 5 km of it)
    private static let key = "carMosquesLast"
    private static func save(_ l: [Mosque]) {
        UserDefaults.standard.set(l.map { ["n": $0.name, "a": $0.lat, "o": $0.lng] as [String: Any] }, forKey: key)
    }
    private static func saved(lat: Double, lng: Double) -> [Mosque] {
        let raw = UserDefaults.standard.array(forKey: key) as? [[String: Any]] ?? []
        let l = raw.compactMap { d -> Mosque? in
            guard let n = d["n"] as? String, let a = d["a"] as? Double, let o = d["o"] as? Double else { return nil }
            return Mosque(name: n, lat: a, lng: o, distKm: MosqueRepo.distanceKm(lat, lng, a, o))
        }.sorted { $0.distKm < $1.distKm }
        return (l.first?.distKm ?? 99) <= 5 ? l : []
    }

    /// The point `km` away in the driving direction.
    private static func ahead(_ lat: Double, _ lng: Double, _ heading: Double, km: Double) -> (lat: Double, lng: Double) {
        let h = heading * .pi / 180
        return (lat + km / 111.2 * cos(h), lng + km / (111.2 * max(0.1, cos(lat * .pi / 180))) * sin(h))
    }

    /// false for «مسجد», "Masjid Mosque"…: a kind of place, not a name.
    static func hasArabic(_ t: String) -> Bool { t.unicodeScalars.contains { (0x600...0x6FF).contains($0.value) } }

    static func named(_ m: Mosque) -> Bool {
        let kinds: Set<String> = ["مسجد", "المسجد", "جامع", "الجامع", "مصلى", "المصلى", "masjid", "mosque", "jami", "jame", "musalla", "al", "the"]
        return !m.name.lowercased().split(whereSeparator: { !$0.isLetter }).allSatisfy { kinds.contains(String($0)) }
    }

    // Streets already asked for (Apple limits how many times we may ask)
    @MainActor private static var streets: [String: String] = [:]

    /// «مسجد – شارع …» for a mosque with no name (same as Android Auto); nil = it has a name, or no street is known.
    @MainActor
    static func nameByStreet(_ m: Mosque, arabic: Bool) async -> String? {
        guard !named(m) || (arabic && !hasArabic(m.name)) else { return nil }
        let key = "\(arabic):\(m.lat),\(m.lng)"
        // Apple's search answers in the phone's language: use its street only when that is the app's language
        let given = clean(m.street).flatMap { t in t.unicodeScalars.contains { (0x600...0x6FF).contains($0.value) } == arabic ? t : nil }
        var street = streets[key] ?? given
        if street == nil {
            let p = try? await CLGeocoder().reverseGeocodeLocation(CLLocation(latitude: m.lat, longitude: m.lng),
                                                                  preferredLocale: Locale(identifier: arabic ? "ar" : "en")).first
            street = clean(p?.thoroughfare) ?? clean(p?.subLocality) ?? clean(m.street)
        }
        guard let street else { return nil }
        streets[key] = street
        let room = m.name.contains("مصلى") || m.name.lowercased().contains("musalla")
        let kind = arabic ? (room ? "مصلى" : m.name.contains("جامع") ? "جامع" : "مسجد") : (room ? "Prayer room" : "Mosque")
        return kind + " – " + street
    }

    /// No "Unnamed Road", no plus codes (JJ5Q+8F) and no bare numbers (12215).
    private static func clean(_ s: String?) -> String? {
        guard let t = s?.trimmingCharacters(in: .whitespaces), t.contains(where: \.isLetter), !t.contains("+"),
              !t.lowercased().contains("unnamed"), !t.contains("بدون اسم") else { return nil }
        return t
    }

    /// The free map can be slow: the driver waits 6 seconds at most.
    private static func repoList(lat: Double, lng: Double) async -> [Mosque] {
        await withTaskGroup(of: [Mosque].self) { g in
            g.addTask { await MosqueRepo.nearby(lat: lat, lng: lng) ?? [] }
            g.addTask { try? await Task.sleep(nanoseconds: 6_000_000_000); return [] }
            let first = await g.next() ?? []
            g.cancelAll()
            return first
        }
    }

    @MainActor
    /// nil = Apple's search failed (no network, too many requests); [] = it worked but found nothing.
    private static func appleList(lat: Double, lng: Double, query: String, meters: Double, around: (lat: Double, lng: Double)? = nil) async -> [Mosque]? {
        let r = MKLocalSearch.Request()
        r.naturalLanguageQuery = query
        r.resultTypes = .pointOfInterest
        r.region = MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: around?.lat ?? lat, longitude: around?.lng ?? lng), latitudinalMeters: meters, longitudinalMeters: meters)
        let res: MKLocalSearch.Response
        do { res = try await MKLocalSearch(request: r).start() }
        catch { return (error as? MKError)?.code == .placemarkNotFound ? [] : nil }
        let words = ["مسجد", "جامع", "مصلى", "mosque", "masjid", "jami", "jame", "islamic", "cami"]
        return res.mapItems.compactMap { i in
            // Only real mosques, not a shop on «شارع المسجد» far away
            guard let n = i.name, words.contains(where: { n.lowercased().contains($0) }) else { return nil }
            let c = i.placemark.coordinate
            let d = MosqueRepo.distanceKm(lat, lng, c.latitude, c.longitude)
            return d <= 10 ? Mosque(name: n, lat: c.latitude, lng: c.longitude, distKm: d, street: i.placemark.thoroughfare) : nil
        }
    }
}

/// Keeps the car's driving direction fresh while the mosque list is on the car screen.
/// Without it iOS often gives a place with no direction, and after a turn we kept the old one (a mosque behind came first).
final class CarCourse: NSObject, CLLocationManagerDelegate {
    private let gps = CLLocationManager()
    private var on = false

    override init() {
        super.init()
        gps.delegate = self
        gps.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
        gps.distanceFilter = 25
        gps.activityType = .automotiveNavigation
    }

    func start() {
        guard !on, gps.authorizationStatus == .authorizedWhenInUse || gps.authorizationStatus == .authorizedAlways else { return }
        on = true
        gps.startUpdatingLocation()
    }

    func stop() {
        guard on else { return }
        on = false
        gps.stopUpdatingLocation()
    }

    func locationManager(_ m: CLLocationManager, didUpdateLocations locs: [CLLocation]) { _ = CarMosques.heading(locs.last) }
    func locationManager(_ m: CLLocationManager, didFailWithError error: Error) {}
}
