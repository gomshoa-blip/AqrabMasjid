import Foundation

/// Every day the phone has internet (no internet = tries again at the next chance): takes the newest official Umm Al-Qura minutes from our site (the site syncs with the official service every day),
/// so alerts and widgets stay right with no app update. No internet or a broken file: the last good copy stays.
enum UqSync {
    private static let url = URL(string: "https://masjid.gomshoa.com/uq-fix-1.txt")!

    /// True when the times changed (then plan the alerts again).
    static func run() async -> Bool {
        let d = Shared.defaults, now = Date().timeIntervalSince1970
        guard abs(now - d.double(forKey: "uq_at")) > 12 * 3600 else { return false }
        let ask = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 12)
        guard let (data, r) = try? await URLSession.shared.data(for: ask), (r as? HTTPURLResponse)?.statusCode == 200,
              let s = String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
              PrayerCalc.readFix(s) != nil else { return false }
        d.set(now, forKey: "uq_at")
        guard s != Prefs.uqFix else { return false }
        Prefs.uqFix = s
        return true
    }
}
