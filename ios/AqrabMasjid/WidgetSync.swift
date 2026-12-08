import Foundation
import WidgetKit

/// Tell the home-screen and lock-screen widgets to redraw (new place or new times).
enum WidgetSync {
    private static var last = Date.distantPast

    static func reload(force: Bool = false) {
        // Not more than once every 30 seconds (the site can send many updates)
        if !force && Date().timeIntervalSince(last) < 30 { return }
        last = Date()
        WidgetCenter.shared.reloadAllTimelines()
    }
}
