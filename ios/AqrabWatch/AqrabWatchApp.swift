import SwiftUI
import WatchKit
import WatchConnectivity
import WidgetKit

/// Apple Watch app (1 Jan 2027): next prayer with the countdown, and today's five prayers with iqama.
/// The iPhone sends the times; alerts already reach the watch from the iPhone.
@main
struct AqrabWatchApp: App {
    @WKApplicationDelegateAdaptor(WatchDelegate.self) var delegate
    @Environment(\.scenePhase) private var phase
    var body: some Scene {
        WindowGroup { WatchHome() }
            .onChange(of: phase) { p in
                guard p == .active else { return }
                // Newest official Umm Al-Qura minutes, for the days after the iPhone's list
                Task { if await UqSync.run() { PhoneLink.shared.changed() } }
            }
    }
}

final class WatchDelegate: NSObject, WKApplicationDelegate {
    func applicationDidFinishLaunching() {
        #if DEBUG
        Demo.fill()
        #endif
        PhoneLink.shared.start()
    }

    func handle(_ tasks: Set<WKRefreshBackgroundTask>) {
        for t in tasks {
            // New times from the iPhone with the app closed: a few seconds to save them
            if t is WKWatchConnectivityRefreshBackgroundTask {
                DispatchQueue.main.asyncAfter(deadline: .now() + 4) { t.setTaskCompletedWithSnapshot(false) }
            } else { t.setTaskCompletedWithSnapshot(false) }
        }
    }
}

/// Takes what the iPhone sends and keeps it for the app and the watch face.
final class PhoneLink: NSObject, ObservableObject, WCSessionDelegate {
    static let shared = PhoneLink()
    @Published private(set) var version = 0

    func start() {
        WCSession.default.delegate = self
        WCSession.default.activate()
    }

    func changed() {
        DispatchQueue.main.async {
            self.version += 1
            WidgetCenter.shared.reloadAllTimelines()
        }
    }

    private func save(_ c: [String: Any]) {
        guard let lat = c["lat"] as? Double, let lng = c["lng"] as? Double else { return }
        let d = Shared.defaults
        Prefs.location = (lat, lng)
        d.set(c["country"] as? String, forKey: "country")
        d.set(c["lang"] as? String ?? "ar", forKey: "appLang")
        for p in Prayer.allCases { d.set(c["iq_" + p.rawValue] as? Int, forKey: "iq_" + p.rawValue) }
        d.set(c["times"] as? Data, forKey: "site_times")
        changed()
    }

    func session(_ s: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: Error?) {
        if !s.receivedApplicationContext.isEmpty { save(s.receivedApplicationContext) }
    }
    func session(_ s: WCSession, didReceiveApplicationContext c: [String: Any]) { save(c) }
    func session(_ s: WCSession, didReceiveUserInfo c: [String: Any]) { save(c) }
}

#if DEBUG
/// Tests in the simulator: -demo YES (Riyadh), -lang en, -page 1
enum Demo {
    static func fill() {
        let u = UserDefaults.standard
        guard u.bool(forKey: "demo") else { return }
        Prefs.location = (24.71, 46.68); Prefs.country = "SA"
        Shared.defaults.set(u.string(forKey: "lang") ?? "ar", forKey: "appLang")
        let s = WidgetData.times(now: Date()).flatMap { WidgetData.state(at: Date(), in: $0) }
        print("WATCH", s.map { "\($0.shown.prayer.rawValue) \($0.adhan) \($0.today.count)" } ?? "none"); fflush(stdout)
    }
}
#endif
