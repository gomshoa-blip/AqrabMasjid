import Foundation
import UserNotifications

/// Two alerts per prayer: at adhan, and 10 minutes later for iqama (not for Jumuah).
/// iPhone allows 64 waiting alerts, so we plan about 6 days ahead and refresh
/// every time the app opens. Alerts work even when the app is closed.
enum Alerts {
    static let soundName = UNNotificationSoundName("prayer_chime.wav")
    private static let maxPending = 60

    static func requestPermission() async -> Bool {
        (try? await UNUserNotificationCenter.current()
            .requestAuthorization(options: [.alert, .sound, .badge])) ?? false
    }

    static func reschedule(nearest: Mosque?) async {
        let center = UNUserNotificationCenter.current()
        center.removeAllPendingNotificationRequests()
        guard Prefs.alertsOn, let loc = Prefs.location else { return }
        let settings = await center.notificationSettings()
        guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else { return }
        if await scheduleFromSite(center) { return }

        let now = Date()
        var events: [(Date, String, PrayerTime)] = []
        for t in PrayerCalc.around(lat: loc.lat, lng: loc.lng, now: now, days: 0...6) {
            events.append((t.adhan, "adhan", t))
            if !isJumuah(t) {
                events.append((t.adhan.addingTimeInterval(Double(Config.iqamaAlertAfterMin) * 60), "iqama", t))
                // Apple Watch: silent tap a few minutes before iqama (iPhone notifications show on the watch)
                let near = t.iqama.addingTimeInterval(-Double(watchNearMin) * 60)
                if watchOn && near > t.adhan.addingTimeInterval(Double(Config.iqamaAlertAfterMin) * 60 + 60) {
                    events.append((near, "near", t))
                }
            }
        }
        events = events.filter { $0.0 > now.addingTimeInterval(5) }.sorted { $0.0 < $1.0 }
        for (at, type, t) in events.prefix(maxPending) {
            let content = UNMutableNotificationContent()
            if type == "near" {
                let left = Int((t.iqama.timeIntervalSince(at) / 60).rounded())
                content.title = "⌚ إقامة \(t.prayer.ar) بعد \(left) د"
            } else if type == "iqama" {
                let left = Int((t.iqama.timeIntervalSince(at) / 60).rounded())
                content.title = left > 0 ? "إقامة \(t.prayer.ar) بعد \(left) د" : "حان وقت إقامة \(t.prayer.ar)"
            } else {
                content.title = "حان الآن وقت أذان \(t.prayer.ar)"
            }
            var body = "اضغط للذهاب لأقرب مسجد"
            if let m = nearest, MosqueRepo.distanceKm(loc.lat, loc.lng, m.lat, m.lng) <= 5 {
                body = "أقرب مسجد: \(m.name) على بعد \(MosqueRepo.fmtDistance(m.distKm))"
            }
            content.body = body + " · الإقامة \(PrayerCalc.fmtTime(t.iqama))"
            // "near" has no sound: only a tap on the Apple Watch (or a quiet banner on the iPhone)
            // Plain beeps option (no music): 2 beeps at adhan, 3 for the iqama reminder
            let beeps = UserDefaults.standard.bool(forKey: "beeps")
            let snd = beeps ? UNNotificationSoundName(type == "adhan" ? "tone_beep2.wav" : "tone_beep3.wav") : soundName
            content.sound = type == "near" ? nil : UNNotificationSound(named: snd)
            content.threadIdentifier = "prayer"

            let comps = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: at)
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
            let id = "\(type)-\(t.prayer.rawValue)-\(Int(at.timeIntervalSince1970))"
            try? await center.add(UNNotificationRequest(identifier: id, content: content, trigger: trigger))
        }
    }

    /// Alerts the site planned (user's method, minutes, iqama and before-adhan choice). False = none left.
    private static func scheduleFromSite(_ center: UNUserNotificationCenter) async -> Bool {
        guard let data = UserDefaults.standard.data(forKey: "site_alerts"),
              let items = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return false }
        let now = Date()
        let list = items.compactMap { i -> (Date, [String: Any])? in
            guard let ms = (i["t"] as? NSNumber)?.doubleValue else { return nil }
            let d = Date(timeIntervalSince1970: ms / 1000)
            return d > now.addingTimeInterval(5) ? (d, i) : nil
        }.sorted { $0.0 < $1.0 }
        // Old list (app not opened for days): use our own plan until the site sends a new one
        guard list.count >= 3 else { return false }
        let beeps = UserDefaults.standard.bool(forKey: "beeps")
        for (n, (at, i)) in list.prefix(maxPending).enumerated() {
            let content = UNMutableNotificationContent()
            content.title = i["title"] as? String ?? ""
            content.body = i["body"] as? String ?? ""
            let kind = i["kind"] as? String ?? "adhan"
            let snd = beeps ? UNNotificationSoundName(kind == "adhan" ? "tone_beep2.wav" : "tone_beep3.wav") : soundName
            content.sound = UNNotificationSound(named: snd)
            content.threadIdentifier = "prayer"
            let comps = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: at)
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
            try? await center.add(UNNotificationRequest(identifier: "site-\(n)-\(Int(at.timeIntervalSince1970))", content: content, trigger: trigger))
        }
        return true
    }

    /// Smart watch alert before iqama (on by default, 3 minutes).
    static var watchOn: Bool { UserDefaults.standard.object(forKey: "watch_on") as? Bool ?? true }
    static var watchNearMin: Int { let m = UserDefaults.standard.integer(forKey: "watch_near_min"); return m > 0 ? m : 3 }

    /// Friday Dhuhr = Jumuah: there is a khutbah, so no iqama alert.
    private static func isJumuah(_ t: PrayerTime) -> Bool {
        t.prayer == .dhuhr && Calendar.current.component(.weekday, from: t.adhan) == 6
    }
}
