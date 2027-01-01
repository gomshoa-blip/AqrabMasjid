import CarPlay
import CoreLocation
import Network
import UIKit

/// CarPlay (Audio category): three tabs that always stay on the car screen — radio, adhkar, nearest mosque.
/// A tap plays a station on the same screen; the first row of every tab names any sound of the app and plays / stops it. Same stations and links as the site (RADIOS in site/index.html).
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate, CPTabBarTemplateDelegate {
    private var ui: CPInterfaceController?
    private weak var carScene: CPTemplateApplicationScene?
    private var radioTab: CPListTemplate?
    private var adhkarTab: CPListTemplate?
    private var mosqueTab: CPListTemplate?
    private var state: RadioBridge.CarState { RadioBridge.shared.carState }
    /// The row of the station in the player now (also when the phone or the riding dua started it)
    private var station: Int? {
        let on = Set(RadioBridge.shared.nowURLs.map(\.absoluteString))
        return stations.firstIndex { !on.isDisjoint(with: $0.urls) }
    }
    private var pageSound: String?                // a sound of the phone page plays (its name, may be empty)
    private var shown: Now?                       // what the first row says now
    private lazy var tops: [CPListItem] = (0..<3).map { _ in
        let it = CPListItem(text: "", detailText: "")
        it.handler = { [weak self] _, done in self?.tapTop(); done() }
        return it
    }
    private var mosqueList: [CPListSection] = []
    private var pulse: Timer?
    private var rows: [Int: CPListItem] = [:]       // one row per station, kept (not made again on every change)
    private var finding: Task<Void, Never>?
    private var foundAt = Date.distantPast
    private let net = NWPathMonitor()
    private var online = true
    private weak var bar: CPTabBarTemplate?
    private var foundHere: CLLocation?            // where the last list was made
    private var watch: Timer?                     // looks again when the car has moved
    private var retried = false
    private let course = CarCourse()              // driving direction, only while the mosque list is on screen
    private var firstAhead: Mosque?               // the first mosque of the list, when it was ahead of the car

    private struct Station { let ar: String; let en: String; let urls: [String]; var recording = false
        /// Picture on the tile: an SF Symbol name, or short letters
        var icon = "radio"; var letters: String? = nil }
    private let stations: [Station] = [
        Station(ar: "إذاعة القرآن الكريم – السعودية", en: "Holy Quran Radio – Saudi Arabia",
                urls: ["https://stream.radiojar.com/0tpy1h0kxtzuv", "https://stream.radiojar.com/4wqre23fytzuv", "http://stream.radiojar.com/0tpy1h0kxtzuv"], icon: "book.fill"),
        Station(ar: "إذاعة السنة – المملكة العربية السعودية", en: "Sunnah Radio – Saudi Arabia", urls: ["https://radiosunna.radioca.st/stream"], icon: "quote.bubble.fill"),
        Station(ar: "ترجمة معاني القرآن بالأوردية", en: "Quran translation in Urdu", urls: ["https://backup.qurango.net/radio/translation_quran_urdu_basit"], letters: "UR"),
        Station(ar: "ترجمة معاني القرآن بالإسبانية", en: "Quran translation in Spanish", urls: ["https://backup.qurango.net/radio/translation_quran_spanish_afs"], letters: "ES"),
        Station(ar: "ترجمة معاني القرآن بالفرنسية", en: "Quran translation in French", urls: ["https://backup.qurango.net/radio/translation_quran_french"], letters: "FR"),
        Station(ar: "في ظلال السيرة النبوية", en: "In the shade of the Seerah", urls: ["https://backup.qurango.net/radio/fi_zilal_alsiyra"], icon: "moon.stars.fill"),
        Station(ar: "قصص الأنبياء", en: "Stories of the Prophets", urls: ["https://backup.qurango.net/radio/alanbiya"], icon: "books.vertical.fill"),
        Station(ar: "المختصر في تفسير القرآن الكريم", en: "Al-Mukhtasar in Quran Tafsir", urls: ["https://backup.qurango.net/radio/mukhtasartafsir"], icon: "text.book.closed.fill"),
        // Recordings (not live): own «الأذكار» section, they stop at the end
        Station(ar: "أذكار الصباح", en: "Morning adhkar", urls: ["https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlSba7.mp3", "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1419_Azkar_AlSba7.mp3"], recording: true, icon: "sunrise.fill"),
        Station(ar: "أذكار المساء", en: "Evening adhkar", urls: ["https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlMsa.mp3", "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1419_Azkar_AlMsa.mp3"], recording: true, icon: "moon.fill"),
        Station(ar: "دعاء الركوب", en: "Riding dua", urls: ["https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_096.mp3"], recording: true, icon: "car.fill"),
    ]

    private var arabic: Bool {
        let l = UserDefaults.standard.string(forKey: "lang") ?? Locale.preferredLanguages.first ?? "ar"
        return !l.hasPrefix("en")
    }

    func templateApplicationScene(_ scene: CPTemplateApplicationScene, didConnect controller: CPInterfaceController) {
        ui = controller
        carScene = scene
        Ga.ev("car", "", "open")
        listen()
        net.pathUpdateHandler = { [weak self] p in
            let on = p.status == .satisfied
            DispatchQueue.main.async { self?.online = on }
        }
        net.start(queue: .global(qos: .utility))
        setTop(now())
        let radio = tab(arabic ? "الإذاعات" : "Radio", "radio", sections(recordings: false))
        let adhkar = tab(arabic ? "الأذكار" : "Adhkar", "book", sections(recordings: true))
        let mosque = tab(arabic ? "أقرب مسجد" : "Mosques", "map", withTop(2, [note(arabic ? "جارٍ البحث عن المساجد القريبة…" : "Looking for mosques near you…")]))
        radioTab = radio; adhkarTab = adhkar; mosqueTab = mosque
        setupNowPlaying()
        let bar = CPTabBarTemplate(templates: [radio, adhkar, mosque])
        bar.delegate = self
        self.bar = bar
        controller.setRootTemplate(bar, animated: false, completion: nil)
        findMosques()
        pulse = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in self?.look() }
        // The list updates by itself: every 45 s, if the car moved 700 m or more, look again
        watch = Timer.scheduledTimer(withTimeInterval: 45, repeats: true) { [weak self] _ in self?.checkMoved() }
    }

    private func checkMoved() {
        guard let bar, bar.selectedTemplate === mosqueTab else { course.stop(); return }
        course.start()
        guard finding == nil else { return }
        Task { @MainActor [weak self] in
            let here: (lat: Double, lng: Double)?
            if let quick = OneShotLocation.fresh(CLLocationManager().location, maxAge: 40) { here = quick }
            else { here = await OneShotLocation().get(timeout: 6) }
            guard let self, let here else { return }
            let now = CLLocation(latitude: here.lat, longitude: here.lng)
            // Passed the first mosque of the list: do not wait for the 700 m
            let passed = self.firstAhead.map { m in
                CarMosques.heading(CLLocationManager().location).map { !CarMosques.isAhead(here.lat, here.lng, m.lat, m.lng, $0) } ?? false
            } ?? false
            if let old = self.foundHere, now.distance(from: old) < (passed ? 200 : 700) { return }
            self.findMosques()
        }
    }

    /// Open the mosque tab: look again if the list is older than 1 minute (the car moves).
    func tabBarTemplate(_ tabBarTemplate: CPTabBarTemplate, didSelect selectedTemplate: CPTemplate) {
        if selectedTemplate === mosqueTab { course.start() } else { course.stop() }
        if selectedTemplate === mosqueTab, Date().timeIntervalSince(foundAt) > 45 { findMosques() }
    }

    private func listen() {
        RadioBridge.shared.onState = { [weak self] st in
            DispatchQueue.main.async {
                #if DEBUG
                print("CAR \(self?.station ?? -1) \(st)")
                #endif
                self?.refresh()
            }
        }
        ReciteBridge.shared.onChange = { [weak self] in DispatchQueue.main.async { self?.refresh() } }
    }

    #if DEBUG
    /// Tests (-carTest YES): play every station like a tap in the car and print what happens, then the mosque list.
    func selfTest() async {
        listen()
        for i in stations.indices {
            play(i)
            for _ in 0..<50 { try? await Task.sleep(nanoseconds: 500_000_000); if state == .live || state == .stopped { break }; if case .failed = state { break } }
            print("CARTEST \(i) \(stations[i].en): \(state)")
            RadioBridge.shared.stopCar()
            try? await Task.sleep(nanoseconds: 500_000_000)
        }
        // Riding dua: the first row must name it, stop it, then offer play again
        CarDua.shared.play(withAdhkar: false)
        for _ in 0..<40 { try? await Task.sleep(nanoseconds: 250_000_000); if state != .connecting { break } }
        print("CARTEST dua row: \(now()?.text ?? "-") | \(now()?.detail ?? "-")")
        tapTop()
        print("CARTEST dua after tap: \(state) | \(now()?.text ?? "-")")
        tapTop()
        for _ in 0..<40 { try? await Task.sleep(nanoseconds: 250_000_000); if state != .connecting { break } }
        print("CARTEST dua again: \(state)")
        stopAll()
        // 12 mosques 1-2 km behind, 2 mosques 5 km ahead (driving north): a mosque ahead must come first, with or without driving times
        var far: [Mosque] = []
        for n in 0..<12 { let x = Double(n); far.append(Mosque(name: "B\(n)", lat: 24.70 - 0.0007 * x, lng: 46.6753, distKm: 1.5 + 0.08 * x)) }
        for n in 0..<2 { let x = Double(n); far.append(Mosque(name: "A\(n)", lat: 24.7586 + 0.002 * x, lng: 46.6753, distKm: 5 + 0.2 * x)) }
        let ten = CarMosques.pick(lat: 24.7136, lng: 46.6753, heading: 0, far)
        let none = [(min: Int, km: Double)?](repeating: nil, count: ten.count)
        let noTimes: [CarMosques.Stop] = CarMosques.rank(lat: 24.7136, lng: 46.6753, heading: 0, ten, none)
        let order: [String] = noTimes.map { $0.m.name }
        let good = ten.count == 10 && order.first == "A0"
        print("CARTEST ahead first: \(good ? "OK" : "BAD") " + order.joined(separator: " "))
        let list = await CarMosques.near(lat: 24.7136, lng: 46.6753, heading: 0)
        for h in [nil, 0.0, 180.0] as [Double?] {
            let s = await CarMosques.byDriving(lat: 24.7136, lng: 46.6753, heading: h, list)
            print("CARTEST drive \(h.map { "\($0)" } ?? "-"): " + s.map { "\($0.m.name) \($0.min ?? -1)min \(String(format: "%.1f", $0.km ?? -1))km line \(String(format: "%.2f", $0.m.distKm)) \($0.ahead.map { $0 ? "A" : "B" } ?? "-")" }.joined(separator: " | "))
        }
        print("CARTEST mosques \(list.count): " + list.map { "\($0.name) \(String(format: "%.2f", $0.distKm))" }.joined(separator: " | "))
        for m in list where !CarMosques.named(m) {
            let ar = await CarMosques.nameByStreet(m, arabic: true), en = await CarMosques.nameByStreet(m, arabic: false)
            print("CARTEST street \(m.name) -> \(ar ?? "-") | \(en ?? "-")")
        }
        print("CARTEST done")
    }
    #endif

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
        stopAll()
        refresh()
        backToLists()
    }

    private func backToLists() {
        guard let ui, ui.templates.count > 1 else { return }
        ui.popToRootTemplate(animated: true, completion: nil)
    }

    func templateApplicationScene(_ scene: CPTemplateApplicationScene, didDisconnectInterfaceController controller: CPInterfaceController) {
        RadioBridge.shared.onState = nil
        ReciteBridge.shared.onChange = nil
        pulse?.invalidate(); pulse = nil
        finding?.cancel(); finding = nil
        net.cancel()
        watch?.invalidate(); watch = nil
        course.stop()
        ui = nil; radioTab = nil; adhkarTab = nil; mosqueTab = nil
    }

    private func sections(recordings: Bool) -> [CPListSection] {
        withTop(recordings ? 1 : 0, [section(recordings: recordings)])
    }

    // MARK: First row on every tab: what plays, and play / stop

    private struct Now: Equatable { let text: String; let detail: String; let symbol: String }

    /// Any sound of the app: the car's or the phone's radio, adhkar, riding dua, the Quran, a saved recording, an alert, the phone page.
    private func now() -> Now? {
        let r = RadioBridge.shared, q = ReciteBridge.shared
        let stop = arabic ? "إيقاف الصوت" : "Stop", go = arabic ? "تشغيل" : "Play"
        func from(_ ar: String, _ en: String, _ name: String) -> String { (arabic ? ar : en) + (name.isEmpty ? "" : ": " + name) }
        let i = station
        let name = i.map { arabic ? stations[$0].ar : stations[$0].en } ?? r.nowTitle
        let radio = i.map { stations[$0].recording } == true ? from("الأذكار", "Adhkar", name) : from("الإذاعات", "Radio", name)
        let quran = from("القرآن", "Quran", q.nowTitle)
        if state == .connecting { return Now(text: arabic ? "جارٍ التشغيل… اضغط للإيقاف" : "Starting… tap to stop", detail: radio, symbol: "hourglass") }
        if state == .live { return Now(text: stop, detail: radio, symbol: "stop.fill") }
        if q.isRunning { return Now(text: stop, detail: quran, symbol: "stop.fill") }
        if r.clipOn { return Now(text: stop, detail: from("تسجيل محفوظ في الجوال", "Saved recording on the phone", ""), symbol: "stop.fill") }
        if FlipStop.shared.isOn { return Now(text: stop, detail: from("صوت التنبيه", "Alert sound", ""), symbol: "stop.fill") }
        if let pageSound { return Now(text: stop, detail: from("من شاشة الجوال", "From the phone screen", pageSound), symbol: "stop.fill") }
        if case .failed(let code) = state {
            // NSURLError -1009 / -1020: no internet or no mobile data
            let cut = code.contains("-1009") || code.contains("-1020")
            return Now(text: cut ? (arabic ? "لا يوجد إنترنت" : "No internet") : (arabic ? "لم يعمل الصوت" : "No sound"),
                       detail: (arabic ? "اضغط للمحاولة مرة أخرى" : "Tap to try again") + (cut ? "" : " (\(code))"),
                       symbol: cut ? "wifi.slash" : "exclamationmark.triangle.fill")
        }
        if q.isOn { return Now(text: go, detail: quran, symbol: "play.fill") }
        if r.canPlayAgain { return Now(text: go, detail: radio, symbol: "play.fill") }
        return nil
    }

    /// Stop whatever plays. False = nothing was playing.
    @discardableResult
    private func stopAll() -> Bool {
        let r = RadioBridge.shared, q = ReciteBridge.shared
        var did = false
        if r.isPlaying { r.stopCar(); did = true }
        if q.isRunning { q.toggle(); did = true }          // the Quran keeps its place
        if r.clipOn { r.quiet(); did = true }
        if FlipStop.shared.isOn { FlipStop.shared.stop(); did = true }
        if pageSound != nil { r.webView?.pauseAllMediaPlayback(completionHandler: nil); pageSound = nil; did = true }
        return did
    }

    private func tapTop() {
        if !stopAll() {
            if case .failed = state { RadioBridge.shared.again() }
            else if ReciteBridge.shared.isOn { ReciteBridge.shared.toggle() }
            else if RadioBridge.shared.canPlayAgain { RadioBridge.shared.again() }
        }
        refresh()
    }

    /// The first row of tab n (each tab has its own), then the tab's rows.
    private func withTop(_ n: Int, _ list: [CPListSection]) -> [CPListSection] {
        guard shown != nil else { return list }
        return [CPListSection(items: [tops[n]])] + list
    }

    private func setMosques(_ list: [CPListSection]) {
        mosqueList = [CPListSection(items: [googleRow])] + list   // also while looking, or when nothing is found
        mosqueTab?.updateSections(withTop(2, mosqueList))
    }

    /// Sounds that do not tell us when they start or end (phone page, alert, saved recording): look every 2 s.
    private func look() {
        guard let web = RadioBridge.shared.webView else { pageSound = nil; refresh(); return }
        web.requestMediaPlaybackState { [weak self] st in
            guard st == .playing else { self?.pageSound = nil; self?.refresh(); return }
            let js = "(function(){var a=document.getElementById('dkAudio'),t=document.getElementById('dkTitle');return a&&!a.paused&&t?t.textContent:''})()"
            web.evaluateJavaScript(js) { v, _ in
                self?.pageSound = v as? String ?? ""
                self?.refresh()
            }
        }
    }

    private func section(recordings: Bool) -> CPListSection {
        let items: [CPListItem] = stations.enumerated().filter { $0.element.recording == recordings }.map { i, s in
            let item = rows[i] ?? {
                let it = CPListItem(text: arabic ? s.ar : s.en,
                                    detailText: s.recording ? (arabic ? "تسجيل كامل" : "Full recording") : (arabic ? "بث مباشر" : "Live"),
                                    image: CarTile.image(symbol: s.icon, letters: s.letters))
                it.playingIndicatorLocation = .trailing
                it.handler = { [weak self] _, done in self?.play(i); done() }
                rows[i] = it
                return it
            }()
            item.isPlaying = station == i && state == .live
            return item
        }
        return CPListSection(items: items)
    }

    private func setTop(_ n: Now?) {
        guard let n, n != shown else { shown = n; return }
        if n.symbol != shown?.symbol { let img = CarTile.image(symbol: n.symbol, gold: true); tops.forEach { $0.setImage(img) } }
        tops.forEach { $0.setText(n.text); $0.setDetailText(n.detail) }
        shown = n
    }

    /// Change the words in place; make the lists again only when the first row comes or goes (the driver's place in the list stays).
    private func refresh() {
        let had = shown != nil
        setTop(now())
        let i = station
        for (n, it) in rows { let on = n == i && state == .live; if it.isPlaying != on { it.isPlaying = on } }
        guard had != (shown != nil) else { return }
        radioTab?.updateSections(sections(recordings: false))
        adhkarTab?.updateSections(sections(recordings: true))
        mosqueTab?.updateSections(withTop(2, mosqueList))
    }

    private func play(_ i: Int) {
        let s = stations[i]
        Ga.ev("car_radio", "\(i)", "play")
        RadioBridge.shared.playCar(urls: s.urls.compactMap { URL(string: $0) },
                                   title: arabic ? s.ar : s.en,
                                   artist: arabic ? "أقرب مسجد" : "Aqrab Masjid",
                                   recording: s.recording)
    }

    // MARK: Nearest mosque
    // 17 Dec 2026: Google Maps on the car screen opened an empty map for a search link WITHOUT a place (q only),
    // so we show the mosques here and send Google Maps one place to drive to.
    // 24 Dec 2026: the driver can also choose in Google Maps himself; the link now has the car's place (center + zoom). Needs a test in a car.
    // Our CarPlay category is Audio — if Apple App Review rejects this tab, remove it from the tab bar.

    private func note(_ text: String, _ detail: String? = nil, tap: (() -> Void)? = nil) -> CPListSection {
        let item = CPListItem(text: text, detailText: detail)
        item.handler = { _, done in tap?(); done() }
        return CPListSection(items: [item])
    }

    /// First row, as on Android Auto: Google Maps shows the mosques around the car and the driver chooses.
    private lazy var googleRow: CPListItem = {
        let it = CPListItem(text: arabic ? "ابحث في خرائط Google" : "Search in Google Maps",
                            detailText: arabic ? "اختر المسجد بنفسك من الخريطة" : "Choose the mosque yourself on the map",
                            image: CarTile.image(symbol: "magnifyingglass", gold: true))
        it.handler = { [weak self] _, done in self?.searchMaps(); done() }
        return it
    }()

    private func searchMaps() {
        Ga.ev("car", "maps", "search")
        guard let scene = carScene else { return }
        let here = OneShotLocation.fresh(CLLocationManager().location, maxAge: 120)
            ?? foundHere.map { (lat: $0.coordinate.latitude, lng: $0.coordinate.longitude) }
        // One word on purpose: «مسجد» already gives both مساجد and جوامع; «مسجد أو جامع» gave almost only big جوامع (checked in Google Maps, Riyadh, 24 Dec 2026)
        let q = "مسجد".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? "mosque"
        guard let google = URL(string: "comgooglemaps://?q=\(q)" + (here.map { "&center=\($0.lat),\($0.lng)&zoom=15" } ?? "")),
              let apple = URL(string: "maps://?q=\(q)" + (here.map { "&sll=\($0.lat),\($0.lng)&z=15" } ?? "")) else { return }
        if UIApplication.shared.canOpenURL(google) {
            scene.open(google, options: nil) { ok in if !ok { scene.open(apple, options: nil, completionHandler: nil) } }
        } else { scene.open(apple, options: nil, completionHandler: nil) }
    }

    private func findMosques() {
        finding?.cancel()
        Ga.ev("car", "mosques", "find")
        course.start()
        foundAt = Date()
        setMosques([note(arabic ? "جارٍ البحث عن المساجد القريبة…" : "Looking for mosques near you…")])
        finding = Task { [weak self] in
            let here: (lat: Double, lng: Double)?
            if let quick = OneShotLocation.fresh(CLLocationManager().location, maxAge: 30) { here = quick }
            else { here = await OneShotLocation().get(timeout: 8) }
            guard let self, !Task.isCancelled else { return }
            let again: () -> Void = { [weak self] in self?.findMosques() }
            guard let here else {
                self.finding = nil
                self.setMosques([self.note(self.arabic ? "لم نعرف موقعك – اضغط للمحاولة" : "Your place is not known – tap to try again",
                    self.arabic ? "اسمح للتطبيق بالموقع من إعدادات الجوال" : "Allow location for the app in the phone settings", tap: again)])
                return
            }
            let list = await CarMosques.near(lat: here.lat, lng: here.lng, heading: CarMosques.heading(CLLocationManager().location))
            guard !Task.isCancelled else { return }
            if list.isEmpty {
                // Weak signal for a moment: try once more by itself before asking the driver
                if !self.retried {
                    self.retried = true
                    try? await Task.sleep(nanoseconds: 3_000_000_000)
                    self.finding = nil
                    if !Task.isCancelled { self.findMosques() }
                    return
                }
                self.finding = nil
                self.setMosques([self.note(self.arabic ? "لم نجد مساجد الآن – اضغط للمحاولة" : "No mosques found now – tap to try again",
                    (self.arabic ? "قد تكون الشبكة ضعيفة في هذا المكان" : "The signal may be weak here") + " · " + CarMosques.lastReason, tap: again)])
                return
            }
            let stops = await CarMosques.byDriving(lat: here.lat, lng: here.lng,
                                                   heading: CarMosques.heading(CLLocationManager().location), list)
            guard !Task.isCancelled else { return }
            self.retried = false
            self.finding = nil
            self.foundHere = CLLocation(latitude: here.lat, longitude: here.lng)
            self.firstAhead = stops.first.flatMap { $0.ahead == true ? $0.m : nil }
            let items = stops.prefix(8).enumerated().map { n, s -> CPListItem in
                let m = s.m, km = s.km ?? m.distKm
                var parts: [String] = []
                if let t = s.min { parts.append(self.arabic ? Nearest.mins(t) : "\(t) min") }
                parts.append(self.arabic ? MosqueRepo.fmtDistance(km) : (km < 1 ? "\(Int(km * 1000)) m" : String(format: "%.1f km", km)))
                if let a = s.ahead { parts.append(self.arabic ? (a ? "أمامك" : "خلفك") : (a ? "Ahead" : "Behind")) }
                let far = parts.joined(separator: " · ")
                let item = CPListItem(text: m.name, detailText: m.near ? (self.arabic ? "أنت قريب من المسجد" : "You are near the mosque") : far,
                                      image: n == 0 ? CarTile.image(symbol: "mappin.and.ellipse", gold: true) : CarTile.image(symbol: "", letters: "\(n + 1)"))
                item.handler = { [weak self] _, done in self?.drive(to: m); done() }
                return item
            }
            let time = DateFormatter.localizedString(from: Date(), dateStyle: .none, timeStyle: .short)
            let refresh = CPListItem(text: self.arabic ? "تحديث القائمة" : "Refresh the list",
                                     detailText: (self.arabic ? "تتحدث تلقائيًا عند التحرك – آخر تحديث " : "Updates by itself as you move – last ") + time,
                                     image: CarTile.image(symbol: "arrow.clockwise", gold: true))
            refresh.handler = { _, done in again(); done() }
            self.setMosques([
                CPListSection(items: [refresh]),
                CPListSection(items: [items[0]], header: self.arabic ? "الأقرب إليك" : "Nearest to you", sectionIndexTitle: nil),
                CPListSection(items: Array(items.dropFirst()), header: self.arabic ? "مساجد أخرى" : "More mosques", sectionIndexTitle: nil)])
            // Mosques with no name: put their street in the row (the list is already on screen)
            for (item, s) in zip(items, stops) {
                guard let name = await CarMosques.nameByStreet(s.m, arabic: self.arabic) else { continue }
                if Task.isCancelled { return }
                // A real name in English only (Arabic app): the row gets the street, the English name stays under it
                if CarMosques.named(s.m), let d = item.detailText { item.setDetailText(s.m.name + " · " + d) }
                item.setText(name)
            }
        }
    }

    /// Google Maps on the car screen (Apple Maps if it is not on the phone) with the way to this mosque.
    private func drive(to m: Mosque) {
        Ga.ev("car", "mosque", "go")
        // Counter: going to a mosque we added (only the number, never which mosque)
        if MosqueRepo.isOwn(lat: m.lat, lng: m.lng) { Ga.ev("own", "mosque", "go") }
        // With a trip on: mosque first, then the trip's place (one trip, no new start after the prayer)
        guard let scene = carScene, let google = Trip.googleURL(mosqueLat: m.lat, lng: m.lng, here: foundHere),
              let apple = URL(string: "maps://?daddr=\(m.lat),\(m.lng)&dirflg=d") else { return }
        if UIApplication.shared.canOpenURL(google) {
            scene.open(google, options: nil) { ok in if !ok { scene.open(apple, options: nil, completionHandler: nil) } }
        } else { scene.open(apple, options: nil, completionHandler: nil) }
    }
}

/// Small green and gold tiles for the car rows (Apple draws the rest of the CarPlay screen itself).
enum CarTile {
    static func image(symbol: String, letters: String? = nil, gold: Bool = false) -> UIImage {
        let side = CPListItem.maximumImageSize.width > 10 ? CPListItem.maximumImageSize.width : 44
        let box = CGRect(x: 0, y: 0, width: side, height: side)
        let green = [UIColor(red: 0.07, green: 0.40, blue: 0.30, alpha: 1), UIColor(red: 0.02, green: 0.22, blue: 0.16, alpha: 1)]
        let yellow = [UIColor(red: 0.96, green: 0.80, blue: 0.42, alpha: 1), UIColor(red: 0.80, green: 0.58, blue: 0.18, alpha: 1)]
        let ink = gold ? green[1] : yellow[0]
        let f = UIGraphicsImageRendererFormat()
        f.scale = 3; f.opaque = false
        return UIGraphicsImageRenderer(size: box.size, format: f).image { c in
            let shape = UIBezierPath(roundedRect: box.insetBy(dx: 1, dy: 1), cornerRadius: side * 0.24)
            c.cgContext.saveGState()
            shape.addClip()
            if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: (gold ? yellow : green).map(\.cgColor) as CFArray, locations: [0, 1]) {
                c.cgContext.drawLinearGradient(g, start: .zero, end: CGPoint(x: 0, y: side), options: [])
            }
            c.cgContext.restoreGState()
            yellow[1].setStroke(); shape.lineWidth = 1.5; shape.stroke()
            if let t = letters {
                let a: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: side * 0.42, weight: .bold), .foregroundColor: ink]
                let z = (t as NSString).size(withAttributes: a)
                (t as NSString).draw(at: CGPoint(x: (side - z.width) / 2, y: (side - z.height) / 2), withAttributes: a)
            } else if let i = UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: side * 0.46, weight: .semibold))?
                        .withTintColor(ink, renderingMode: .alwaysOriginal) {
                i.draw(at: CGPoint(x: (side - i.size.width) / 2, y: (side - i.size.height) / 2))
            }
        }
    }
}
