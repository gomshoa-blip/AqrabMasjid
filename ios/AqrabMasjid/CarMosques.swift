import Foundation
import MapKit

/// Mosques for the car list: Apple's own map search (free, no key) + our list and the free map (MosqueRepo), nearest first.
enum CarMosques {
    static func near(lat: Double, lng: Double, arabic _: Bool) async -> [Mosque] {
        async let repo = repoList(lat: lat, lng: lng)
        // Apple gives about 25 places per search, the famous ones first: ask a few ways, near and far, to get the small mosques too
        async let a1 = appleList(lat: lat, lng: lng, query: "مسجد", meters: 1500)
        async let a2 = appleList(lat: lat, lng: lng, query: "جامع", meters: 1500)
        async let a3 = appleList(lat: lat, lng: lng, query: "مسجد", meters: 5000)
        async let a4 = appleList(lat: lat, lng: lng, query: "mosque", meters: 3000)
        var out: [Mosque] = []
        // The same mosque from two maps can be ~80 m apart: keep the first one that has a real name
        let all = (await a1) + (await a2) + (await a3) + (await a4) + (await repo)
        for m in all.sorted(by: { named($0) && !named($1) }) where !out.contains(where: {
            MosqueRepo.distanceKm($0.lat, $0.lng, m.lat, m.lng) < 0.08
        }) { out.append(m) }
        return Array(out.sorted { $0.distKm < $1.distKm }.prefix(8))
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
    private static func appleList(lat: Double, lng: Double, query: String, meters: Double) async -> [Mosque] {
        let r = MKLocalSearch.Request()
        r.naturalLanguageQuery = query
        r.resultTypes = .pointOfInterest
        r.region = MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: lat, longitude: lng), latitudinalMeters: meters, longitudinalMeters: meters)
        guard let res = try? await MKLocalSearch(request: r).start() else { return [] }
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
