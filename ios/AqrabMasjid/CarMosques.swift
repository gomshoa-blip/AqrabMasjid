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
        let top = Array(list.prefix(10))
        let r = await Nearest.drive(lat: lat, lng: lng, to: top, heading: heading, timeout: 5)
        return rank(lat: lat, lng: lng, heading: heading, top, r)
    }

    static func rank(lat: Double, lng: Double, heading: Double?, _ top: [Mosque], _ r: [(min: Int, km: Double)?]) -> [Stop] {
        guard r.contains(where: { $0 != nil }) else { return top.map { Stop(m: $0, min: nil, km: nil, ahead: nil) } }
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

    private static func isAhead(_ lat: Double, _ lng: Double, _ lat2: Double, _ lng2: Double, _ heading: Double) -> Bool {
        let p1 = lat * .pi / 180, p2 = lat2 * .pi / 180, dl = (lng2 - lng) * .pi / 180
        let b = atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)) * 180 / .pi
        let d = abs((b + 360).truncatingRemainder(dividingBy: 360) - heading)
        return min(d, 360 - d) <= 90
    }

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
        let list = Array(out.sorted { $0.distKm < $1.distKm }.prefix(10))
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
