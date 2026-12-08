import Foundation

/// Data the app and the widgets both read (App Group).
/// If the group is not active, each side still works with its own copy.
enum Shared {
    static let group = "group.com.aqrabmasjid.app"
    static let defaults: UserDefaults = UserDefaults(suiteName: group) ?? .standard

    /// Prayer times the site planned (same method and iqama the user sees on screen).
    struct SiteTime: Codable {
        let k: String      // fajr, dhuhr, asr, maghrib, isha
        let a: Double      // adhan, ms since 1970
        let i: Double      // iqama, ms since 1970
    }

    static var siteTimes: [SiteTime] {
        get {
            guard let data = defaults.data(forKey: "site_times"),
                  let list = try? JSONDecoder().decode([SiteTime].self, from: data) else { return [] }
            return list
        }
        set { defaults.set(try? JSONEncoder().encode(newValue), forKey: "site_times") }
    }

    /// Copy old settings (saved before the widgets) into the shared place, once.
    static func migrate() {
        guard defaults !== UserDefaults.standard, !defaults.bool(forKey: "migrated") else { return }
        let old = UserDefaults.standard
        var keys = ["lat", "lng", "country", "alerts"]
        keys += ["fajr", "dhuhr", "asr", "maghrib", "isha"].map { "iq_" + $0 }
        for k in keys where defaults.object(forKey: k) == nil {
            if let v = old.object(forKey: k) { defaults.set(v, forKey: k) }
        }
        defaults.set(true, forKey: "migrated")
    }
}
