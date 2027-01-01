import Foundation
import WatchConnectivity

/// Sends the place, the prayer times on the screen, the iqama choices and the language to the Apple Watch app.
/// The watch keeps the last copy, so it also works when the iPhone is far away.
final class WatchLink: NSObject, WCSessionDelegate {
    static let shared = WatchLink()
    private var last: NSDictionary?            // main thread only
    private var lastPlace: (Double, Double)?

    func start() {
        guard WCSession.isSupported() else { return }
        WCSession.default.delegate = self
        WCSession.default.activate()
    }

    func send() { DispatchQueue.main.async { self.sendNow() } }

    private func sendNow() {
        guard WCSession.isSupported() else { return }
        let s = WCSession.default
        guard s.activationState == .activated, s.isPaired, s.isWatchAppInstalled, let loc = Prefs.location else { return }
        // About 1 km is enough for prayer times, and the watch is not woken at every step
        let lat = (loc.lat * 100).rounded() / 100, lng = (loc.lng * 100).rounded() / 100
        var c: [String: Any] = ["lat": lat, "lng": lng, "lang": UserDefaults.standard.string(forKey: "appLang") ?? "ar"]
        if let cc = Prefs.country { c["country"] = cc }
        for p in Prayer.allCases { if let m = Prefs.iqama(p) { c["iq_" + p.rawValue] = m } }
        if let d = Shared.defaults.data(forKey: "site_times") { c["times"] = d }
        guard last != c as NSDictionary else { return }
        do { try s.updateApplicationContext(c) } catch { return }   // not sent: try again at the next chance
        last = c as NSDictionary
        // New city: wake the watch now so the watch face changes too (iOS gives a small daily budget for this)
        let far = lastPlace.map { MosqueRepo.distanceKm($0.0, $0.1, lat, lng) > 30 } ?? true
        if far, s.isComplicationEnabled, s.remainingComplicationUserInfoTransfers > 0 { s.transferCurrentComplicationUserInfo(c) }
        lastPlace = (lat, lng)
    }

    func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: Error?) { send() }
    func sessionWatchStateDidChange(_ session: WCSession) {   // watch app just installed: send everything again
        DispatchQueue.main.async { self.last = nil; self.lastPlace = nil; self.sendNow() }
    }
    func sessionDidBecomeInactive(_ session: WCSession) {}
    func sessionDidDeactivate(_ session: WCSession) { session.activate() }   // the user changed to another watch
}
