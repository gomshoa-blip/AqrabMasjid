import Foundation
import CoreLocation

/// What the widget shows at one moment.
struct WidgetState {
    enum Phase { case normal, before, after }
    let name: String          // prayer name (الجمعة on Friday Dhuhr)
    let adhan: Date
    let iqama: Date
    let jumuah: Bool
    let phase: Phase
    let today: [PrayerTime]   // today's 5 prayers, for the bigger widget
    let nextIndex: Int?       // which of today's prayers is shown
    // Whole-day table (20 Dec 2026): after Isha, keep today's list with Isha marked until midnight
    var dayList: [PrayerTime] = []
    var dayIndex: Int? = nil
    /// The prayer shown (always one of `today`)
    var shown: PrayerTime { today[nextIndex ?? 0] }
}

enum WidgetData {
    /// All prayer times from yesterday to after tomorrow: the site's times first, our own math if missing.
    static func times(now: Date) -> [PrayerTime]? {
        let site = Shared.siteTimes.compactMap { t -> PrayerTime? in
            guard let p = Prayer(rawValue: t.k) else { return nil }
            return PrayerTime(prayer: p, adhan: Date(timeIntervalSince1970: t.a / 1000),
                              iqama: Date(timeIntervalSince1970: t.i / 1000))
        }.sorted { $0.adhan < $1.adhan }
        guard let loc = location() else { return nil }
        #if os(watchOS)
        let moved = false   // the iPhone sends the place and the times together
        #else
        // Use the site list only if it still covers the next day and you did not travel far (30 km)
        let moved = Prefs.location.map { MosqueRepo.distanceKm($0.lat, $0.lng, loc.lat, loc.lng) > 30 } ?? true
        #endif
        if !moved, let last = site.last, last.adhan > now.addingTimeInterval(24 * 3600),
           let first = site.first, first.adhan < now {
            return site
        }
        return PrayerCalc.around(lat: loc.lat, lng: loc.lng, now: now, days: -1...3)
    }

    /// The iPhone's recent place (last 30 min) if the widget may use it, else the app's saved place.
    static func location() -> (lat: Double, lng: Double)? {
        #if os(watchOS)
        return Prefs.location
        #else
        let m = CLLocationManager()
        if m.isAuthorizedForWidgetUpdates, let l = m.location, Date().timeIntervalSince(l.timestamp) < 1800 {
            return (l.coordinate.latitude, l.coordinate.longitude)
        }
        if let l = Prefs.location { return l }
        if let c = m.location?.coordinate { return (c.latitude, c.longitude) }
        return nil
        #endif
    }

    static func isJumuah(_ t: PrayerTime) -> Bool {
        t.prayer == .dhuhr && Calendar.current.component(.weekday, from: t.adhan) == 6
    }

    static func name(_ t: PrayerTime) -> String { isJumuah(t) ? "الجمعة" : t.prayer.ar }

    /// Countdown to the adhan shown from 60 min before.
    static func beforeWindow(_ t: PrayerTime) -> TimeInterval { 3600 }
    /// After the adhan: countdown to the iqama (at least 1 min).
    static func afterEnd(_ t: PrayerTime) -> Date { max(t.iqama, t.adhan.addingTimeInterval(60)) }

    /// 23 Dec 2026 (same as Android): in the whole-day tables a prayer stays marked for 1 hour from its adhan
    /// (Maghrib 40 min), and never less than to its iqama. Isha stays marked until midnight.
    static func markEnd(_ t: PrayerTime) -> Date {
        max(t.adhan.addingTimeInterval((t.prayer == .maghrib ? 40 : 60) * 60), t.iqama)
    }

    static func marked(_ day: [PrayerTime], at now: Date) -> Int {
        guard let i = day.lastIndex(where: { $0.adhan <= now }) else { return 0 }
        return i == day.count - 1 || now < markEnd(day[i]) ? i : i + 1
    }

    static func state(at now: Date, in all: [PrayerTime]) -> WidgetState? {
        let shown: PrayerTime
        let phase: WidgetState.Phase
        if let cur = all.last(where: { now >= $0.adhan && now < afterEnd($0) }) {
            shown = cur; phase = .after
        } else if let next = all.first(where: { $0.adhan > now }) {
            shown = next
            phase = next.adhan.timeIntervalSince(now) <= beforeWindow(next) ? .before : .normal
        } else { return nil }
        let cal = Calendar.current
        let today = all.filter { cal.isDate($0.adhan, inSameDayAs: shown.adhan) }
        let idx = today.firstIndex { $0.adhan == shown.adhan }
        var dayList = today, dayIdx = idx
        let own = all.filter { cal.isDate($0.adhan, inSameDayAs: now) }
        if !own.isEmpty { dayList = own; dayIdx = marked(own, at: now) }
        return WidgetState(name: name(shown), adhan: shown.adhan, iqama: shown.iqama, jumuah: isJumuah(shown),
                           phase: phase, today: today, nextIndex: idx, dayList: dayList, dayIndex: dayIdx)
    }

    /// Moments when the widget must change (start/end of red and green parts, the mark in the tables).
    static func changePoints(after now: Date, in all: [PrayerTime], hours: Double = 26) -> [Date] {
        let end = now.addingTimeInterval(hours * 3600)
        var pts: [Date] = []
        for t in all {
            pts += [t.adhan.addingTimeInterval(-beforeWindow(t)), t.adhan, afterEnd(t), markEnd(t)]
        }
        pts += (1...2).compactMap { Calendar.current.date(byAdding: .day, value: $0, to: Calendar.current.startOfDay(for: now)) }
        return Array(Set(pts.filter { $0 > now && $0 <= end })).sorted()
    }
}
