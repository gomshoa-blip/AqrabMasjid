import Foundation

/// The nearest mosque for the widget's yellow button (same rule as Android:
/// walkable mosques by distance first, the rest by driving time).
struct SavedNearest: Codable {
    let name: String
    let lat: Double
    let lng: Double
    let distKm: Double
    let carMin: Int?      // driving minutes (from the road map), nil if not known
    let roadKm: Double?   // road distance
    let fromLat: Double   // where it was looked up
    let fromLng: Double
    let time: Double      // when, seconds since 1970

    var near: Bool { distKm < 0.15 }
    /// Walking: streets are not straight lines (x1.2), about 80 m a minute
    var walkKm: Double { distKm * 1.2 }
    var walkMin: Int { max(1, Int((walkKm * 1000 / 80).rounded())) }
    /// No road time: rough guess (about 30 km/h in town)
    var carGuess: Int { carMin ?? max(1, Int((distKm * 1.3 / 30 * 60).rounded())) }

    func isFresh(lat: Double, lng: Double, maxAge: Double = 6 * 3600) -> Bool {
        MosqueRepo.distanceKm(lat, lng, fromLat, fromLng) < 0.3 && Date().timeIntervalSince1970 - time < maxAge
    }
}

enum Nearest {
    static var saved: SavedNearest? {
        get {
            guard let d = Shared.defaults.data(forKey: "nearest") else { return nil }
            return try? JSONDecoder().decode(SavedNearest.self, from: d)
        }
        set { Shared.defaults.set(try? JSONEncoder().encode(newValue), forKey: "nearest") }
    }

    private static var lastTry: Double {
        get { Shared.defaults.double(forKey: "nearest_try") }
        set { Shared.defaults.set(newValue, forKey: "nearest_try") }
    }

    /// Look up the nearest mosque from this place (at most every 5 minutes unless forced).
    @discardableResult
    static func refresh(lat: Double, lng: Double, force: Bool = false) async -> SavedNearest? {
        if !force, let s = saved, s.isFresh(lat: lat, lng: lng) { return s }
        let now = Date().timeIntervalSince1970
        if !force && now - lastTry < 300 { return saved }
        lastTry = now
        guard let list = await MosqueRepo.nearby(lat: lat, lng: lng), !list.isEmpty else { return nil }
        let top = Array(list.prefix(10))
        let routes = await drive(lat: lat, lng: lng, to: top)
        let ranked = top.indices.sorted { a, b in
            let wa = top[a].walkable, wb = top[b].walkable
            if wa != wb { return wa }
            if wa { return top[a].distKm < top[b].distKm }
            let ma = routes[a]?.min ?? Int.max, mb = routes[b]?.min ?? Int.max
            return ma != mb ? ma < mb : top[a].distKm < top[b].distKm
        }
        guard let i = ranked.first else { return nil }
        let m = top[i]
        let s = SavedNearest(name: m.name, lat: m.lat, lng: m.lng, distKm: m.distKm,
                             carMin: routes[i]?.min, roadKm: routes[i]?.km,
                             fromLat: lat, fromLng: lng, time: now)
        saved = s
        return s
    }

    /// Driving minutes and road km to each mosque (free OSRM road map). Nil items when not known.
    static func drive(lat: Double, lng: Double, to list: [Mosque], heading: Double? = nil, timeout: Double = 9) async -> [(min: Int, km: Double)?] {
        let none = [(min: Int, km: Double)?](repeating: nil, count: list.count)
        let pts = ([(lat, lng)] + list.map { ($0.lat, $0.lng) }).map { "\($0.1),\($0.0)" }.joined(separator: ";")
        // Start on the side of the road we are driving on, so the U-turn is counted
        let side = heading.map { "&bearings=\(Int($0.rounded()) % 360),60" + String(repeating: ";", count: list.count) } ?? ""
        guard let url = URL(string: "https://router.project-osrm.org/table/v1/driving/\(pts)?sources=0&annotations=duration,distance\(side)") else { return none }
        var req = URLRequest(url: url, timeoutInterval: timeout)
        req.setValue("AqrabMasjid-iOS/1.1", forHTTPHeaderField: "User-Agent")
        guard let (data, resp) = try? await URLSession.shared.data(for: req) else { return none }
        let code = (resp as? HTTPURLResponse)?.statusCode
        // No road in that direction here (parking, GPS error): ask again without the direction
        if code == 400, heading != nil { return await drive(lat: lat, lng: lng, to: list, timeout: timeout) }
        guard code == 200,
              let j = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              j["code"] as? String == "Ok",
              let du = (j["durations"] as? [[Any]])?.first,
              let ds = (j["distances"] as? [[Any]])?.first else { return none }
        return list.indices.map { i in
            guard i + 1 < du.count, let s = (du[i + 1] as? NSNumber)?.doubleValue else { return nil }
            let km = ((i + 1 < ds.count ? ds[i + 1] : nil) as? NSNumber)?.doubleValue ?? 0
            return (min: max(1, Int((s / 60).rounded())), km: km / 1000)
        }
    }

    static func mins(_ n: Int) -> String { "\(n) \((3...10).contains(n) ? "دقائق" : "دقيقة")" }
}
