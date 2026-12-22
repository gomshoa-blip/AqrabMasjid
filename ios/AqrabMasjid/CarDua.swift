import AppIntents
import Foundation

/// iPhone + car (10 Dec 2026): Apple does not let an app know by itself when the phone joins the car.
/// The user makes an automation in Apple's «Shortcuts» app (CarPlay or the car's Bluetooth → «دعاء الركوب»),
/// and this action plays the riding dua (human reader, Hisn Al-Muslim), then the adhkar of the time.
@MainActor
final class CarDua {
    static let shared = CarDua()

    static let duaURL = URL(string: "https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_096.mp3")!
    // Full recordings (IslamHouse): start from the first dhikr and stop at the end
    static let morning = URL(string: "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlSba7.mp3")!
    static let evening = URL(string: "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlMsa.mp3")!

    /// Played by the car's own player (RadioBridge), so the car screen shows it with a stop button
    /// and a station never plays on top of it.
    func play(withAdhkar: Bool) {
        let ar = !(UserDefaults.standard.string(forKey: "lang") ?? Locale.preferredLanguages.first ?? "ar").hasPrefix("en")
        let app = ar ? "أقرب مسجد" : "Aqrab Masjid"
        var after: (() -> Void)?
        if withAdhkar {
            let h = Calendar.current.component(.hour, from: Date())
            let part: (URL, String)? = (3...11).contains(h) ? (Self.morning, ar ? "أذكار الصباح" : "Morning adhkar")
                : (14...20).contains(h) ? (Self.evening, ar ? "أذكار المساء" : "Evening adhkar") : nil
            if let part {
                after = { RadioBridge.shared.playCar(urls: [part.0], title: part.1, artist: app, recording: true, giveBack: true) }
            }
        }
        RadioBridge.shared.playCar(urls: [Self.duaURL], title: ar ? "دعاء الركوب" : "Riding dua", artist: app,
                                   recording: true, duck: after == nil, giveBack: true, then: after)
    }
}

struct RidingDuaIntent: AppIntent {
    static var title: LocalizedStringResource = "دعاء الركوب"
    static var description: IntentDescription? = IntentDescription("يشغّل دعاء الركوب بصوت قارئ، ثم أذكار الصباح أو المساء حسب الوقت.")
    static var openAppWhenRun = true
    @Parameter(title: "مع الأذكار", default: true) var adhkar: Bool
    @MainActor
    func perform() async throws -> some IntentResult {
        CarDua.shared.play(withAdhkar: adhkar)
        return .result()
    }
}
