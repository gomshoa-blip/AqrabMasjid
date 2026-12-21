import CoreLocation
import Foundation
import MapKit

/// Mosques for the car list: Apple's own map search (free, no key) + our list and the free map (MosqueRepo), nearest first.
enum CarMosques {
    /// Short reason code of the last empty search, shown to the driver to help us fix it (e.g. "A4 O0").
    static var lastReason = ""

    static func near(lat: Double, lng: Double, arabic _: Bool) async -> [Mosque] {
        async let repo = repoList(lat: lat, lng: lng)
        // Apple gives about 25 places per search, the famous ones first: ask a few ways, near and far, to get the small mosques too.
        // One after another: many searches at the same time can be refused by Apple (too many requests).
        var apple: [Mosque] = []
        var appleFails = 0
        for (q, m) in [("مسجد", 1500.0), ("جامع", 1500.0), ("مسجد", 5000.0), ("mosque", 3000.0)] {
            if let l = await appleList(lat: lat, lng: lng, query: q, meters: m) { apple += l } else { appleFails += 1 }
        }
        let fromRepo = await repo
        var out: [Mosque] = []
        // The same mosque from two maps can be ~80 m apart: keep the first one that has a real name
        for m in (apple + fromRepo).sorted(by: { named($0) && !named($1) }) where !out.contains(where: {
            MosqueRepo.distanceKm($0.lat, $0.lng, m.lat, m.lng) < 0.08
        }) { out.append(m) }
        let list = Array(out.sorted { $0.distKm < $1.distKm }.prefix(8))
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

    private static func named(_ m: Mosque) -> Bool { m.name != "مسجد" }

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
    private static func appleList(lat: Double, lng: Double, query: String, meters: Double) async -> [Mosque]? {
        let r = MKLocalSearch.Request()
        r.naturalLanguageQuery = query
        r.resultTypes = .pointOfInterest
        r.region = MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: lat, longitude: lng), latitudinalMeters: meters, longitudinalMeters: meters)
        let res: MKLocalSearch.Response
        do { res = try await MKLocalSearch(request: r).start() }
        catch { return (error as? MKError)?.code == .placemarkNotFound ? [] : nil }
        let words = ["مسجد", "جامع", "مصلى", "mosque", "masjid", "jami", "jame", "islamic", "cami"]
        return res.mapItems.compactMap { i in
            // Only real mosques, not a shop on «شارع المسجد» far away
            guard let n = i.name, words.contains(where: { n.lowercased().contains($0) }) else { return nil }
            let c = i.placemark.coordinate
            let d = MosqueRepo.distanceKm(lat, lng, c.latitude, c.longitude)
            return d <= 10 ? Mosque(name: n, lat: c.latitude, lng: c.longitude, distKm: d) : nil
        }
    }
}

/// Mosques ahead on the road, for a driver at prayer time (same rule as Android Auto).
/// The phone does not know the route, so «ahead» = in the driving direction (±60°).
/// A mosque very close (200 m) stays, even a little to the side.
enum CarAhead {
    static let lookKm = 2.5
    private static let cone = 60.0
    private static let closeKm = 0.2

    /// Driving direction in degrees, or nil when not moving (under ~10 km/h) or the fix is old.
    static func heading() -> Double? {
        guard let l = CLLocationManager().location, -l.timestamp.timeIntervalSinceNow < 120,
              l.speed >= 3, l.course >= 0 else { return nil }
        return l.course
    }

    static func point(lat: Double, lng: Double, bearing: Double, km: Double) -> (lat: Double, lng: Double) {
        let r = km / 6371.0, b = bearing * .pi / 180, la = lat * .pi / 180, lo = lng * .pi / 180
        let la2 = asin(sin(la) * cos(r) + cos(la) * sin(r) * cos(b))
        let lo2 = lo + atan2(sin(b) * sin(r) * cos(la), cos(r) - sin(la) * sin(la2))
        return (lat: la2 * 180 / .pi, lng: lo2 * 180 / .pi)
    }

    private static func bearing(_ lat1: Double, _ lng1: Double, _ lat2: Double, _ lng2: Double) -> Double {
        let p1 = lat1 * .pi / 180, p2 = lat2 * .pi / 180, dl = (lng2 - lng1) * .pi / 180
        let y = sin(dl) * cos(p2), x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (atan2(y, x) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360)
    }

    /// Distance again from the car, nearest first. Driving: only the ones ahead (true);
    /// if none is ahead, the nearest ones (false), better than an empty list.
    static func filter(_ list: [Mosque], lat: Double, lng: Double, heading: Double?) -> ([Mosque], Bool) {
        let all = list.map { m -> Mosque in var c = m; c.distKm = MosqueRepo.distanceKm(lat, lng, m.lat, m.lng); return c }
            .sorted { $0.distKm < $1.distKm }
        guard let heading else { return (all, false) }
        let front = all.filter { m in
            if m.distKm <= closeKm { return true }
            let d = abs((bearing(lat, lng, m.lat, m.lng) - heading + 540).truncatingRemainder(dividingBy: 360) - 180)
            return d <= cone
        }
        return front.isEmpty ? (all, false) : (front, true)
    }
}
