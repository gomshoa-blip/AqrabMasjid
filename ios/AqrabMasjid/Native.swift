import Foundation
import WebKit
import AVFoundation
import CoreMotion
import UIKit

/// Settings from the site's «الإعدادات» go to the iPhone alerts:
/// alerts on/off, plain beeps (1-2-3-4), minutes before adhan, iqama minutes.
final class AppBridge: NSObject, WKScriptMessageHandler {
    static let js = """
    window.AqrabIOS = { post: function(m){ try { window.webkit.messageHandlers.app.postMessage(m); } catch(e){} } };
    """

    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let b = message.body as? [String: Any], (b["op"] as? String) == "sync" else { return }
        let d = UserDefaults.standard
        let wasOn = Prefs.alertsOn
        if let on = b["alerts"] as? Bool { Prefs.alertsOn = on }
        if let on = b["beeps"] as? Bool { d.set(on, forKey: "beeps") }
        if let m = (b["preMin"] as? NSNumber)?.intValue { d.set(m, forKey: "preMin") }
        if let iq = b["iq"] as? [String: Any] {
            for p in Prayer.allCases { if let v = (iq[p.rawValue] as? NSNumber)?.intValue { Prefs.setIqama(p, v) } }
        }
        Task {
            if Prefs.alertsOn && !wasOn { _ = await Alerts.requestPermission() }
            await Alerts.reschedule(nearest: nil)
        }
    }
}

/// While the app is open, the alert sound plays here, so turning the phone face down stops it
/// (like Android). When the app is closed, iPhone plays the sound itself.
final class AlertPlayer {
    static let shared = AlertPlayer()
    private var player: AVAudioPlayer?
    private let motion = CMMotionManager()
    private var downSince: Date?

    func play(_ file: String) {
        guard !file.isEmpty, let url = Bundle.main.url(forResource: file, withExtension: nil) else { return }
        try? AVAudioSession.sharedInstance().setCategory(.playback, options: [.duckOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
        player = try? AVAudioPlayer(contentsOf: url)
        player?.play()
        watchFlip()
    }

    func stop() {
        player?.stop(); player = nil
        motion.stopDeviceMotionUpdates(); downSince = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: [.notifyOthersOnDeactivation])
    }

    private func watchFlip() {
        guard motion.isDeviceMotionAvailable else { return }
        motion.deviceMotionUpdateInterval = 0.2
        motion.startDeviceMotionUpdates(to: .main) { [weak self] m, _ in
            guard let self, let m else { return }
            if self.player?.isPlaying != true { self.stop(); return }
            // Face down: gravity points out of the screen
            if m.gravity.z > 0.8 {
                if let s = self.downSince { if Date().timeIntervalSince(s) > 0.6 { self.stop() } } else { self.downSince = Date() }
            } else { self.downSince = nil }
        }
    }
}

/// After prayer, only at a mosque (≤ 80 m), 10–45 min after adhan: ask once per mosque for 1–5 stars.
/// «لا تسألني مرة أخرى» turns it off. The answer is emailed to the app email (FormSubmit). Same as Android.
@MainActor
enum MosqueRate {
    private static var busy = false

    static func maybeAsk() async {
        let d = UserDefaults.standard
        guard !busy, !d.bool(forKey: "mrate_stop"), let loc = Prefs.location else { return }
        let now = Date()
        let adhans = PrayerCalc.around(lat: loc.lat, lng: loc.lng, now: now, days: -1...0).map { $0.adhan }
        guard adhans.contains(where: { (600...2700).contains(now.timeIntervalSince($0)) }) else { return }
        busy = true; defer { busy = false }
        guard let m = await MosqueRepo.nearby(lat: loc.lat, lng: loc.lng)?.first,
              MosqueRepo.distanceKm(loc.lat, loc.lng, m.lat, m.lng) <= 0.08 else { return }
        let key = String(format: "%.4f,%.4f", m.lat, m.lng)
        guard !d.bool(forKey: "mrate_" + key) else { return }

        let a = UIAlertController(title: "قيّم المسجد", message: m.name, preferredStyle: .alert)
        for i in 1...5 {
            a.addAction(UIAlertAction(title: String(repeating: "⭐", count: i), style: .default) { _ in
                d.set(true, forKey: "mrate_" + key)
                send(name: m.name, key: key, stars: i)
            })
        }
        a.addAction(UIAlertAction(title: "لاحقًا", style: .cancel) { _ in d.set(true, forKey: "mrate_" + key) })
        a.addAction(UIAlertAction(title: "لا تسألني مرة أخرى", style: .destructive) { _ in d.set(true, forKey: "mrate_stop") })
        let root = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?.rootViewController
        var top = root
        while let p = top?.presentedViewController { top = p }
        top?.present(a, animated: true)
    }

    private static func send(name: String, key: String, stars: Int) {
        var r = URLRequest(url: URL(string: "https://formsubmit.co/ajax/aqrabmasjid.app@gmail.com")!)
        r.httpMethod = "POST"
        r.timeoutInterval = 10
        r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        r.setValue("application/json", forHTTPHeaderField: "Accept")
        let body: [String: Any] = ["_subject": "تقييم مسجد: \(name)", "mosque": name,
                                   "location": "https://maps.google.com/?q=\(key)", "stars": stars,
                                   "_template": "table", "platform": "iPhone"]
        r.httpBody = try? JSONSerialization.data(withJSONObject: body)
        URLSession.shared.dataTask(with: r).resume()
    }
}
