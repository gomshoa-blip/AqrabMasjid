import CarPlay
import UIKit

/// CarPlay (Audio category): three tabs that always stay on the car screen — radio, adhkar, nearest mosque.
/// A tap plays a station on the same screen; a «stop» row shows at the top while sound is playing. Same stations and links as the site (RADIOS in site/index.html).
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate {
    private var ui: CPInterfaceController?
    private weak var carScene: CPTemplateApplicationScene?
    private var radioTab: CPListTemplate?
    private var adhkarTab: CPListTemplate?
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
        let radio = tab(arabic ? "الإذاعات" : "Radio", "radio", sections(recordings: false))
        let adhkar = tab(arabic ? "الأذكار" : "Adhkar", "book", sections(recordings: true))
        let mosque = tab(arabic ? "أقرب مسجد" : "Nearest mosque", "map", [mosqueSection()])
        radioTab = radio; adhkarTab = adhkar
        setupNowPlaying()
        controller.setRootTemplate(CPTabBarTemplate(templates: [radio, adhkar, mosque]), animated: false, completion: nil)
    }

    private func tab(_ title: String, _ icon: String, _ sections: [CPListSection]) -> CPListTemplate {
        let t = CPListTemplate(title: title, sections: sections)
        t.tabTitle = title
        t.tabImage = UIImage(systemName: icon)
        return t
    }

    /// Apple's «Now Playing» screen (opened from the car's own button): add «stop» and «back to the lists».
    private func setupNowPlaying() {
        var buttons: [CPNowPlayingButton] = []
        if let img = UIImage(systemName: "stop.fill") {
            buttons.append(CPNowPlayingImageButton(image: img) { [weak self] _ in self?.stopAndBack() })
        }
        if let img = UIImage(systemName: "list.bullet") {
            buttons.append(CPNowPlayingImageButton(image: img) { [weak self] _ in self?.backToLists() })
        }
        CPNowPlayingTemplate.shared.updateNowPlayingButtons(buttons)
    }

    private func stopAndBack() {
        RadioBridge.shared.stopCar()
        backToLists()
    }

    private func backToLists() {
        guard let ui, ui.templates.count > 1 else { return }
        ui.popToRootTemplate(animated: true, completion: nil)
    }

    func templateApplicationScene(_ scene: CPTemplateApplicationScene, didDisconnectInterfaceController controller: CPInterfaceController) {
        RadioBridge.shared.onPlaying = nil
        ui = nil; radioTab = nil; adhkarTab = nil
    }

    private func sections(recordings: Bool) -> [CPListSection] {
        let list = section(recordings: recordings)
        return RadioBridge.shared.isPlaying ? [stopSection(), list] : [list]
    }

    /// First row while sound is playing: one tap stops it.
    private func stopSection() -> CPListSection {
        let item = CPListItem(text: arabic ? "إيقاف الصوت" : "Stop", detailText: playing.map { arabic ? stations[$0].ar : stations[$0].en },
                              image: UIImage(systemName: "stop.circle.fill"))
        item.handler = { _, done in RadioBridge.shared.stopCar(); done() }
        return CPListSection(items: [item])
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

    private func section(recordings: Bool) -> CPListSection {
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
        return CPListSection(items: items)
    }

    private func refresh() {
        radioTab?.updateSections(sections(recordings: false))
        adhkarTab?.updateSections(sections(recordings: true))
    }

    private func play(_ i: Int) {
        let s = stations[i]
        playing = i
        RadioBridge.shared.playCar(urls: s.urls.compactMap { URL(string: $0) },
                                   title: arabic ? s.ar : s.en,
                                   artist: arabic ? "أقرب مسجد" : "Aqrab Masjid",
                                   recording: s.recording)
        refresh()
    }
}
