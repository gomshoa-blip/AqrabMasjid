import AppIntents
import UIKit

// Section 17: Siri. "Hey Siri, next prayer in Aqrab Masjid" (or the Arabic phrases below).
// Answers are spoken by Siri; the mosque search opens Maps.

enum VoicePrayer: String, AppEnum {
    case fajr, dhuhr, asr, maghrib, isha
    static var typeDisplayRepresentation: TypeDisplayRepresentation = "الصلاة"
    static var caseDisplayRepresentations: [VoicePrayer: DisplayRepresentation] = [
        .fajr: "الفجر", .dhuhr: "الظهر", .asr: "العصر", .maghrib: "المغرب", .isha: "العشاء"
    ]
    var prayer: Prayer { Prayer(rawValue: rawValue)! }
}

private func answer(_ want: Prayer?) -> String {
    guard let loc = Prefs.location else { return "افتح التطبيق مرة ليعرف موقعك، ثم اسأل مرة ثانية." }
    let now = Date()
    let t: PrayerTime?
    if let p = want {
        t = PrayerCalc.around(lat: loc.lat, lng: loc.lng, now: now, days: 0...1)
            .first { $0.prayer == p && $0.iqama.addingTimeInterval(600) > now }
    } else {
        t = PrayerCalc.status(lat: loc.lat, lng: loc.lng, now: now)?.time
    }
    guard let t else { return "لم أجد الوقت." }
    let left = { (d: Date) in PrayerCalc.fmtLeft(d.timeIntervalSince(now))
        .replacingOccurrences(of: " س", with: " ساعة").replacingOccurrences(of: " د", with: " دقيقة") }
    if now < t.adhan {
        return "أذان \(t.prayer.ar) الساعة \(PrayerCalc.fmtTime(t.adhan))، بعد \(left(t.adhan)). الإقامة \(PrayerCalc.fmtTime(t.iqama))."
    }
    if now < t.iqama {
        return "دخل وقت \(t.prayer.ar). باقي على الإقامة \(left(t.iqama))."
    }
    return "أقيمت صلاة \(t.prayer.ar)."
}

struct NextPrayerIntent: AppIntent {
    static var title: LocalizedStringResource = "الصلاة القادمة"
    func perform() async throws -> some IntentResult & ProvidesDialog {
        .result(dialog: IntentDialog(stringLiteral: answer(nil)))
    }
}

struct PrayerTimeIntent: AppIntent {
    static var title: LocalizedStringResource = "وقت الأذان والإقامة"
    @Parameter(title: "الصلاة") var prayer: VoicePrayer
    func perform() async throws -> some IntentResult & ProvidesDialog {
        .result(dialog: IntentDialog(stringLiteral: answer(prayer.prayer)))
    }
}

struct HijriIntent: AppIntent {
    static var title: LocalizedStringResource = "التاريخ الهجري"
    func perform() async throws -> some IntentResult & ProvidesDialog {
        .result(dialog: IntentDialog(stringLiteral: "اليوم " + PrayerCalc.hijriText(Date())))
    }
}

struct NearestMosqueIntent: AppIntent {
    static var title: LocalizedStringResource = "أقرب مسجد"
    static var openAppWhenRun = true
    @MainActor
    func perform() async throws -> some IntentResult {
        let q = "مسجد".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? ""
        let g = URL(string: "comgooglemaps://?q=\(q)")!
        if UIApplication.shared.canOpenURL(g) { await UIApplication.shared.open(g) }
        else { await UIApplication.shared.open(URL(string: "http://maps.apple.com/?q=\(q)")!) }
        return .result()
    }
}

struct AqrabShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: NextPrayerIntent(), phrases: [
            "الصلاة القادمة في \(.applicationName)", "كم بقي على الأذان في \(.applicationName)",
            "Next prayer in \(.applicationName)"
        ], shortTitle: "الصلاة القادمة", systemImageName: "clock")
        AppShortcut(intent: PrayerTimeIntent(), phrases: [
            "متى أذان \(\.$prayer) في \(.applicationName)", "كم بقي على إقامة \(\.$prayer) في \(.applicationName)",
            "\(\.$prayer) time in \(.applicationName)"
        ], shortTitle: "وقت الصلاة", systemImageName: "bell")
        AppShortcut(intent: NearestMosqueIntent(), phrases: [
            "أقرب مسجد في \(.applicationName)", "Nearest mosque in \(.applicationName)"
        ], shortTitle: "أقرب مسجد", systemImageName: "location")
        AppShortcut(intent: RidingDuaIntent(), phrases: [
            "دعاء الركوب في \(.applicationName)", "Riding dua in \(.applicationName)"
        ], shortTitle: "دعاء الركوب", systemImageName: "car")
        AppShortcut(intent: HijriIntent(), phrases: [
            "التاريخ الهجري في \(.applicationName)", "Hijri date in \(.applicationName)"
        ], shortTitle: "التاريخ الهجري", systemImageName: "calendar")
    }
}
