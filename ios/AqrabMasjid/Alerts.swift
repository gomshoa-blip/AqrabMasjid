import Foundation
import UserNotifications

/// Alerts per prayer (same as Android): 1 before adhan, 2 at adhan, 3 after adhan (iqama reminder),
/// 4 at iqama (no iqama alerts for Jumuah). iPhone allows 64 waiting alerts, so we plan about
/// 2-3 days ahead and refresh every time the app opens. Alerts work even when the app is closed.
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

        let now = Date()
        var events: [(Date, String, PrayerTime)] = []
        for t in PrayerCalc.around(lat: loc.lat, lng: loc.lng, now: now, days: 0...6) {
            if preOn { events.append((t.adhan.addingTimeInterval(-Double(preMin) * 60), "pre", t)) }
            events.append((t.adhan, "adhan", t))
            if !isJumuah(t) {
                events.append((t.adhan.addingTimeInterval(Double(Config.iqamaAlertAfterMin) * 60), "iqama", t))
                if t.iqama > t.adhan.addingTimeInterval(Double(Config.iqamaAlertAfterMin) * 60 + 60) {
                    events.append((t.iqama, "iqnow", t))
                }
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
            if type == "pre" {
                content.title = "اقترب وقت أذان \(t.prayer.ar) (بعد \(preMin) د)"
            } else if type == "iqnow" {
                content.title = "أقيمت صلاة \(t.prayer.ar)"
            } else if type == "near" {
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
            // Plain beeps option (no music): 1 before adhan, 2 at adhan, 3 after adhan, 4 at iqama
            let beeps = UserDefaults.standard.bool(forKey: "beeps")
            let file = beeps ? (["pre": "tone_beep1.wav", "adhan": "tone_beep2.wav", "iqama": "tone_beep3.wav", "iqnow": "tone_beep4.wav"][type] ?? "tone_beep2.wav")
                             : "prayer_chime.wav"
            content.sound = type == "near" ? nil : UNNotificationSound(named: UNNotificationSoundName(file))
            content.userInfo = ["snd": type == "near" ? "" : file]
            content.threadIdentifier = "prayer"

            let comps = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: at)
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
            let id = "\(type)-\(t.prayer.rawValue)-\(Int(at.timeIntervalSince1970))"
            try? await center.add(UNNotificationRequest(identifier: id, content: content, trigger: trigger))
        }
    }

    /// Alert before adhan (on by default, minutes chosen on the site: 5/10/15/20, default 15).
    static var preOn: Bool { UserDefaults.standard.object(forKey: "pre_on") as? Bool ?? true }
    static var preMin: Int { let m = UserDefaults.standard.integer(forKey: "preMin"); return [5, 10, 15, 20].contains(m) ? m : 15 }

    /// Smart watch alert before iqama (on by default, 3 minutes).
    static var watchOn: Bool { UserDefaults.standard.object(forKey: "watch_on") as? Bool ?? true }
    static var watchNearMin: Int { let m = UserDefaults.standard.integer(forKey: "watch_near_min"); return m > 0 ? m : 3 }

    /// Friday Dhuhr = Jumuah: there is a khutbah, so no iqama alert.
    private static func isJumuah(_ t: PrayerTime) -> Bool {
        t.prayer == .dhuhr && Calendar.current.component(.weekday, from: t.adhan) == 6
    }
}
