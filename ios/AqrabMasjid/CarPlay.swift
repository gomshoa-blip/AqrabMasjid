import CarPlay
import UIKit

/// CarPlay (Audio category): the car screen shows the radio stations; a tap plays one
/// and opens Apple's «Now Playing» screen. Same stations and links as the site (RADIOS in site/index.html).
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate {
    private var ui: CPInterfaceController?
    private weak var carScene: CPTemplateApplicationScene?
    private var list: CPListTemplate?
    private var playing: Int?

    private struct Station { let ar: String; let en: String; let urls: [String]; var recording = false }
    private let stations: [Station] = [
        Station(ar: "إذاعة القرآن الكريم – السعودية", en: "Holy Quran Radio – Saudi Arabia",
                urls: ["https://stream.radiojar.com/0tpy1h0kxtzuv", "https://stream.radiojar.com/4wqre23fytzuv", "http://stream.radiojar.com/0tpy1h0kxtzuv"]),
        Station(ar: "إذاعة السنة – المملكة العربية السعودية", en: "Sunnah Radio – Saudi Arabia", urls: ["https://radiosunna.radioca.st/stream"]),
        Station(ar: "ترجمة معاني القرآن بالأوردية", en: "Quran translation in Urdu", urls: ["https://backup.qurango.net/radio/translation_quran_urdu_basit"]),
        Station(ar: "ترجمة معاني القرآن بالإسبانية", en: "Quran translation in Spanish", urls: ["https://backup.qurango.net/radio/translation_quran_spanish_afs"]),
        Station(ar: "ترجمة معاني القرآن بالفرنسية", en: "Quran translation in French", urls: ["https://backup.qurango.net/radio/translation_quran_french"]),
        Station(ar: "في ظلال السيرة النبوية", en: "In the shade of the Seerah", urls: ["https://backup.qurango.net/radio/fi_zilal_alsiyra"]),
        Station(ar: "قصص الأنبياء", en: "Stories of the Prophets", urls: ["https://backup.qurango.net/radio/alanbiya"]),
        Station(ar: "المختصر في تفسير القرآن الكريم", en: "Al-Mukhtasar in Quran Tafsir", urls: ["https://backup.qurango.net/radio/mukhtasartafsir"]),
        // Recordings (not live): own «الأذكار» section, they stop at the end
        Station(ar: "أذكار الصباح", en: "Morning adhkar", urls: ["https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlSba7.mp3", "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1419_Azkar_AlSba7.mp3"], recording: true),
        Station(ar: "أذكار المساء", en: "Evening adhkar", urls: ["https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlMsa.mp3", "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1419_Azkar_AlMsa.mp3"], recording: true),
        Station(ar: "دعاء الركوب", en: "Riding dua", urls: ["https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_096.mp3"], recording: true),
    ]

    private var arabic: Bool {
        let l = UserDefaults.standard.string(forKey: "lang") ?? Locale.preferredLanguages.first ?? "ar"
        return !l.hasPrefix("en")
    }

    func templateApplicationScene(_ scene: CPTemplateApplicationScene, didConnect controller: CPInterfaceController) {
        ui = controller
        carScene = scene
        RadioBridge.shared.onPlaying = { [weak self] on in
            DispatchQueue.main.async {
                if !on { self?.playing = nil }
                self?.refresh()
            }
        }
        let t = CPListTemplate(title: arabic ? "أقرب مسجد – الإذاعات" : "Aqrab Masjid – Radio", sections: sections())
        t.tabTitle = arabic ? "الإذاعات" : "Radio"
        list = t
        controller.setRootTemplate(t, animated: false, completion: nil)
    }

    func templateApplicationScene(_ scene: CPTemplateApplicationScene, didDisconnectInterfaceController controller: CPInterfaceController) {
        RadioBridge.shared.onPlaying = nil
        ui = nil; list = nil
    }

    private func sections() -> [CPListSection] {
        [mosqueSection(), section(recordings: false, arabic ? "الإذاعات" : "Radio"), section(recordings: true, arabic ? "الأذكار" : "Adhkar")]
    }

    // «أقرب مسجد» row: opens Google Maps (or Apple Maps) on the car screen searching «مسجد».
    // Our CarPlay category is Audio — if Apple App Review rejects this row, delete mosqueSection().
    private func mosqueSection() -> CPListSection {
        let item = CPListItem(text: arabic ? "أقرب مسجد" : "Nearest mosque",
                              detailText: arabic ? "يفتح الخريطة ويبحث عن «مسجد»" : "Opens the map and searches «mosque»")
        item.handler = { [weak self] _, done in self?.openMosques(); done() }
        return CPListSection(items: [item])
    }

    private func openMosques() {
        let q = "مسجد".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? ""
        guard let scene = carScene, let google = URL(string: "comgooglemaps://?q=\(q)"),
              let apple = URL(string: "maps://?q=\(q)") else { return }
        scene.open(google, options: nil) { ok in
            if !ok { scene.open(apple, options: nil, completionHandler: nil) }
        }
    }

    private func section(recordings: Bool, _ header: String) -> CPListSection {
        let items: [CPListItem] = stations.enumerated().filter { $0.element.recording == recordings }.map { i, s in
            let item = CPListItem(text: arabic ? s.ar : s.en, detailText: nil)
            item.isPlaying = (playing == i)
            item.playingIndicatorLocation = .trailing
            item.handler = { [weak self] _, done in
                self?.play(i)
                done()
            }
            return item
        }
        return CPListSection(items: items, header: header, sectionIndexTitle: nil)
    }

    private func refresh() { list?.updateSections(sections()) }

    private func play(_ i: Int) {
        let s = stations[i]
        playing = i
        RadioBridge.shared.playCar(urls: s.urls.compactMap { URL(string: $0) },
                                   title: arabic ? s.ar : s.en,
                                   artist: arabic ? "أقرب مسجد" : "Aqrab Masjid",
                                   recording: s.recording)
        refresh()
        // Apple's Now Playing screen (stop button, station name)
        let np = CPNowPlayingTemplate.shared
        if ui?.topTemplate !== np { ui?.pushTemplate(np, animated: true, completion: nil) }
    }
}
