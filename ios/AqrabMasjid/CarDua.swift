import AppIntents
import AVFoundation

/// iPhone + car (10 Dec 2026): Apple does not let an app know by itself when the phone joins the car.
/// The user makes an automation in Apple's «Shortcuts» app (CarPlay or the car's Bluetooth → «دعاء الركوب»),
/// and this action plays the riding dua (human reader, Hisn Al-Muslim), then the adhkar of the time.
@MainActor
final class CarDua {
    static let shared = CarDua()
    private var player: AVQueuePlayer?

    static let duaURL = URL(string: "https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_096.mp3")!
    // Full recordings (IslamHouse): start from the first dhikr and stop at the end
    static let morning = URL(string: "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlSba7.mp3")!
    static let evening = URL(string: "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlMsa.mp3")!

    func play(withAdhkar: Bool) {
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio, options: [.duckOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
        var items = [AVPlayerItem(url: Self.duaURL)]
        if withAdhkar {
            let h = Calendar.current.component(.hour, from: Date())
            if (3...11).contains(h) { items.append(AVPlayerItem(url: Self.morning)) }
            else if (14...20).contains(h) { items.append(AVPlayerItem(url: Self.evening)) }
        }
        player?.pause()
        player = AVQueuePlayer(items: items)
        player?.play()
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
