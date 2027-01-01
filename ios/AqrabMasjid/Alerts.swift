import Foundation
import UserNotifications

/// Two alerts per prayer: at adhan, and 10 minutes later for iqama (not for Jumuah).
/// iPhone allows only 64 waiting alerts. Before, that was about 6 days, then alerts stopped.
/// Now: full alerts for the next 24 hours, then adhan-only alerts for many days after,
/// a reminder to open the app before the list ends, and a daily background refresh.
enum Alerts {
    static let soundName = UNNotificationSoundName("soft_ring.wav")   // 30 Dec 2026: the default, one soft ring
    private static let maxPending = 61          // + renew, day-5 and Quran wird reminders = Apple's 64
    private static let fullHours: Double = 24   // full alerts (adhan, iqama, watch) this far ahead
    private static let farDays = 0...14          // adhan-only alerts after that

    /// Beeps, only when turned on (not the default since 30 Dec 2026): 1 before adhan, 2 at adhan, 3 after adhan, 4 at iqama.
    private static var beepsOn: Bool { UserDefaults.standard.object(forKey: "beeps") as? Bool ?? false }
    private static func beep(_ n: Int) -> UNNotificationSoundName { UNNotificationSoundName("tone_beep\(min(max(n, 1), 4)).wav") }

    static func requestPermission() async -> Bool {
        (try? await UNUserNotificationCenter.current()
            .requestAuthorization(options: [.alert, .sound, .badge])) ?? false
    }

    /// One plan at a time: the app start, a new place and the site can all ask together,
    /// and two plans mixed together could ring twice.
    @MainActor private static var running: Task<Void, Never>?
    @MainActor static func reschedule(nearest: Mosque?) async {
        let before = running
        let job = Task { await before?.value; await plan(nearest: nearest) }
        running = job
        await job.value
    }

    private static func plan(nearest: Mosque?) async {
        let center = UNUserNotificationCenter.current()
        // An alert due in the next 6 seconds stays: the new plan starts after it
        let edge = Date().addingTimeInterval(6)
        let old = await center.pendingNotificationRequests().filter { r in
            guard let at = (r.trigger as? UNCalendarNotificationTrigger)?.nextTriggerDate() else { return true }
            return at > edge
        }
        center.removePendingNotificationRequests(withIdentifiers: old.map(\.identifier))
        // Old prayer alerts already shown: clear them, so they do not pile up (iPhone and watch)
        center.removeAllDeliveredNotifications()
        await WirdBridge.add()   // keep the daily Quran wird reminder
        guard Prefs.alertsOn, let loc = Prefs.location else { return }
        let settings = await center.notificationSettings()
        guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else { return }
        let now = Date()
        var planned: [Planned] = sitePlan(now: now)
        let far = siteFar()
        // The site already sent the user's choices: never replace them with our own full plan
        let fromSite = !planned.isEmpty || far != nil

        var events: [(Date, String, PrayerTime)] = []
        for t in PrayerCalc.around(lat: loc.lat, lng: loc.lng, now: now, days: 0...1) {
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
        if !fromSite { planned = events.map { e in Planned(at: e.0, kind: e.1, content: content(e.1, e.2, e.0, nearest, loc)) } }
        await schedule(center, planned, far: far, now: now, loc: loc)
    }

    struct Planned { let at: Date; let kind: String; let content: UNMutableNotificationContent }

    private static func content(_ type: String, _ t: PrayerTime, _ at: Date, _ nearest: Mosque?, _ loc: (lat: Double, lng: Double)) -> UNMutableNotificationContent {
            let content = UNMutableNotificationContent()
            if type == "near" {
                let left = Int((t.iqama.timeIntervalSince(at) / 60).rounded())
                content.title = "إقامة \(t.prayer.ar) بعد \(left) د"
            } else if type == "iqama" {
                let left = Int((t.iqama.timeIntervalSince(at) / 60).rounded())
                content.title = left > 0 ? "تبقى على إقامة صلاة \(t.prayer.ar) \(left) دقيقة" : "حان وقت إقامة \(t.prayer.ar)"
            } else {
                content.title = "حان الآن وقت أذان \(t.prayer.ar)"
            }
            // No mosque name: our free list misses some mosques and the saved one can be old
            let body = "اضغط لأقرب مسجد"
            // After adhan: the dua for entering the mosque
            content.body = type == "iqama" ? "دعاء دخول المسجد: «اللهم افتح لي أبواب رحمتك»" : body + " · الإقامة \(PrayerCalc.fmtTime(t.iqama))"
            if type == "adhan" {
                if let dua = iftarDua(t, en: false) { content.body = dua }
                content.userInfo = ["go": "mosque"]
            }
            // "near" has no sound: only a tap on the Apple Watch (or a quiet banner on the iPhone)
            // Plain beeps (default): 2 beeps at adhan, 3 for the iqama reminder
            let beeps = beepsOn
            let snd = beeps ? beep(type == "adhan" ? 2 : 3) : soundName
            content.sound = type == "near" ? nil : UNNotificationSound(named: snd)
            if type != "near" { content.userInfo["snd"] = snd.rawValue }   // app open: we play it, flip face down stops it
            content.threadIdentifier = "prayer"
            return content
    }

    /// Full alerts for 24 hours, then adhan-only alerts for later days, then one reminder.
    private static func schedule(_ center: UNUserNotificationCenter, _ planned: [Planned], far: [FarAdhan]?, now: Date, loc: (lat: Double, lng: Double)) async {
        let cut = now.addingTimeInterval(fullHours * 3600)
        var list = planned.filter { $0.at > now.addingTimeInterval(5) && $0.at <= cut }
        let lang = UserDefaults.standard.string(forKey: "appLang") ?? "ar"
        let beeps = beepsOn
        // Later days: the site's own adhan list (the user's times, sounds and only the prayers left on).
        // It starts where the full list ends, so no adhan is missed or doubled.
        let next = far.map { _ in min(cut, planned.map(\.at).max() ?? now) } ?? cut
        for f in far ?? [] where f.at > next && f.at > now.addingTimeInterval(5) {
            list.append(Planned(at: f.at, kind: "far", content: content(site: f.item)))
        }
        // After the site's list (30 days), or an old page that sends none: our own times
        let ownFrom = max(next, far?.map(\.at).max() ?? next)
        let allowed = far.map { Set($0.map(\.prayer)) }
        for t in PrayerCalc.around(lat: loc.lat, lng: loc.lng, now: now, days: farDays)
        where t.adhan > ownFrom.addingTimeInterval(60) && (allowed?.contains(t.prayer.rawValue) ?? true) {
            let c = UNMutableNotificationContent()
            let jum = isJumuah(t)
            if lang == "en" {
                c.title = jum ? "It is time for Jumuah" : "It is time for \(t.prayer.rawValue.capitalized) prayer"
            } else {
                c.title = jum ? "حان الآن وقت صلاة الجمعة" : "حان الآن وقت أذان \(t.prayer.ar)"
            }
            if let dua = iftarDua(t, en: lang == "en") { c.body = dua }
            c.sound = UNNotificationSound(named: beeps ? beep(2) : soundName)
            c.threadIdentifier = "prayer"
            list.append(Planned(at: t.adhan, kind: "adhan", content: c))
        }
        list.sort { $0.at < $1.at }
        let final = Array(list.prefix(maxPending))
        for (n, p) in final.enumerated() {
            // Prayer alerts break through Focus and show as a banner on top (Time Sensitive)
            // App name first, so a smart watch shows which app sent the alert
            // Modern look (19 Dec): no app name and no emoji in the title (iPhone already shows the app icon)
            for brand in ["Aqrab Masjid | ", "أقرب مسجد | "] where p.content.title.hasPrefix(brand) { p.content.title.removeFirst(brand.count) }
            p.content.title = String(p.content.title.drop { !$0.isLetter && !$0.isNumber })
            if #available(iOS 15.0, *) { p.content.interruptionLevel = .timeSensitive; p.content.relevanceScore = 1 }
            let comps = when(p.at)
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
            try? await center.add(UNNotificationRequest(identifier: "\(p.kind)-\(n)-\(Int(p.at.timeIntervalSince1970))",
                                                        content: p.content, trigger: trigger))
        }
        // Reminder one day before the list ends (the app was not opened for many days)
        if let last = final.last?.at {
            let at = last.addingTimeInterval(-24 * 3600)
            if at > now.addingTimeInterval(3600) {
                let c = UNMutableNotificationContent()
                c.title = Say.t("renewT")
                c.body = Say.t("renewB")
                c.sound = .default
                c.threadIdentifier = "prayer"
                let comps = when(at)
                try? await center.add(UNNotificationRequest(identifier: "renew",
                    content: c, trigger: UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)))
            }
        }
        // Day 5 without opening the app: one gentle "we miss you" reminder at 8 PM.
        // Based on the last real open (not the daily background refresh), so it moves only when the user opens the app.
        let lastOpen = UserDefaults.standard.double(forKey: "lastOpen")
        if lastOpen > 0 {
            let day5 = Calendar.current.date(byAdding: .day, value: 5, to: Date(timeIntervalSince1970: lastOpen))!
            if let at = Calendar.current.date(bySettingHour: 20, minute: 0, second: 0, of: day5), at > now.addingTimeInterval(3600) {
                let c = UNMutableNotificationContent()
                c.title = Say.t("missT")
                c.body = Say.t("missB")
                c.sound = .default
                c.threadIdentifier = "prayer"
                let comps = when(at)
                try? await center.add(UNNotificationRequest(identifier: "missYou",
                    content: c, trigger: UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)))
            }
        }
    }

    struct FarAdhan { let at: Date; let prayer: String; let item: [String: Any] }

    /// Adhan list from the site for 30 days. Nil = the site never sent one; empty = all adhan alerts are off.
    private static func siteFar() -> [FarAdhan]? {
        guard let data = UserDefaults.standard.data(forKey: "site_far"),
              let items = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return nil }
        return items.compactMap { i in
            guard let ms = (i["t"] as? NSNumber)?.doubleValue, let k = i["k"] as? String else { return nil }
            return FarAdhan(at: Date(timeIntervalSince1970: ms / 1000), prayer: k, item: i)
        }
    }

    /// Alerts the site planned (user's method, minutes, iqama and before-adhan choice). Empty = none left.
    private static func sitePlan(now: Date) -> [Planned] {
        guard let data = UserDefaults.standard.data(forKey: "site_alerts"),
              let items = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return [] }
        let list = items.compactMap { i -> (Date, [String: Any])? in
            guard let ms = (i["t"] as? NSNumber)?.doubleValue else { return nil }
            let d = Date(timeIntervalSince1970: ms / 1000)
            return d > now.addingTimeInterval(5) ? (d, i) : nil
        }.sorted { $0.0 < $1.0 }
        return list.map { (at, i) in Planned(at: at, kind: "site", content: content(site: i)) }
    }

    /// Text and sound of one alert from the site.
    private static func content(site i: [String: Any]) -> UNMutableNotificationContent {
            let beeps = beepsOn
            let content = UNMutableNotificationContent()
            content.title = i["title"] as? String ?? ""
            content.body = i["body"] as? String ?? ""
            // «اضغط لأقرب مسجد»: a tap opens Google Maps
            // "dk:sabah" / "dk:masa" / "dk:sleep": a tap opens these adhkar
            if let g = i["go"] as? String, g == "mosque" || g.hasPrefix("dk:") { content.userInfo = ["go": g] }
            let kind = i["kind"] as? String ?? "adhan"
            var snd = beeps ? beep(["adhan": 2, "iqama": 3, "iqnow": 4][kind] ?? 1) : soundName
            // Sound chosen for this alert on the alerts page ("none" = silent, e.g. the countdown)
            if let s = i["snd"] as? String, !s.isEmpty { snd = UNNotificationSoundName(s) }
            // Beeps: the site sends how many (1-4)
            if let n = (i["beep"] as? NSNumber)?.intValue { snd = beep(n) }
            content.sound = (i["snd"] as? String) == "none" ? nil : UNNotificationSound(named: snd)
            if (i["snd"] as? String) != "none" { content.userInfo["snd"] = snd.rawValue }
            content.threadIdentifier = "prayer"
            return content
    }

    /// Smart watch alert before iqama (on by default, 3 minutes).
    static var watchOn: Bool { UserDefaults.standard.object(forKey: "watch_on") as? Bool ?? true }
    static var watchNearMin: Int { let m = UserDefaults.standard.integer(forKey: "watch_near_min"); return m > 0 ? m : 3 }

    /// Date for a waiting alert, always in the Gregorian calendar (the phone's own calendar can be Hijri or Buddhist).
    private static func when(_ d: Date) -> DateComponents {
        let cal = Calendar(identifier: .gregorian)
        var c = cal.dateComponents([.year, .month, .day, .hour, .minute, .second], from: d)
        c.calendar = cal
        return c
    }

    /// Ramadan Maghrib: the iftar dua is the text of the alert. (The site sends its own text; this is for our own alerts.)
    private static func iftarDua(_ t: PrayerTime, en: Bool) -> String? {
        guard t.prayer == .maghrib, PrayerCalc.isRamadan(t.adhan) else { return nil }
        return en ? "Iftar dua: “The thirst is gone, the veins are moist, and the reward is sure, if Allah wills” (Abu Dawud)"
                  : "دعاء الإفطار: «ذهب الظمأ، وابتلّت العروق، وثبت الأجر إن شاء الله» رواه أبو داود"
    }

    /// Friday Dhuhr = Jumuah: there is a khutbah, so no iqama alert.
    private static func isJumuah(_ t: PrayerTime) -> Bool {
        t.prayer == .dhuhr && Calendar.current.component(.weekday, from: t.adhan) == 6
    }
}
