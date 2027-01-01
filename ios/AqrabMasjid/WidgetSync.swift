import Foundation
import WidgetKit

/// Tell the home-screen and lock-screen widgets to redraw (new place or new times).
/// Redraw only when something the widget shows has really changed:
/// iOS gives each app a small daily budget of redraws, and many redraws use battery.
enum WidgetSync {
    private static var lastSig = ""

    static func reload(force: Bool = false) {
        WatchLink.shared.send()
        let sig = signature()
        if !force && sig == lastSig { return }
        lastSig = sig
        WidgetCenter.shared.reloadAllTimelines()
    }

    /// Place (about 1 km), today's date, prayer times and the saved nearest mosque.
    private static func signature() -> String {
        var s = ""
        if let l = Prefs.location { s += String(format: "%.2f,%.2f|", l.lat, l.lng) }
        let f = DateFormatter(); f.dateFormat = "yyyyMMdd"
        s += f.string(from: Date()) + "|"
        if let d = try? JSONEncoder().encode(Shared.siteTimes) { s += String(d.hashValue) }
        if let m = Nearest.saved { s += "|\(m.lat),\(m.lng)" }
        return s
    }
}
