import SwiftUI
import AVFoundation
import MediaPlayer
import SafariServices

// MARK: - Links (same as the Android app and the site)
enum Links {
    static let quran = URL(string: "https://masjid.gomshoa.com/quran/")!
    static let calendar = URL(string: "https://masjid.gomshoa.com/hijri/")!
    static let rewards = URL(string: "https://masjid.gomshoa.com/rewards/")!
    static let suqya = URL(string: "https://masjid.gomshoa.com/suqya/")!
    static let addMosque = URL(string: "https://forms.gle/x7dxa6TpwfuavvsFA")!
    static let tarteel = URL(string: "https://apps.apple.com/sa/app/id1391009396")!
    static let wahy = URL(string: "https://apps.apple.com/sa/app/id1615454207")!
    static let mobasher = URL(string: "https://apps.apple.com/sa/app/id1602922387")!
    static let hisn = URL(string: "https://www.hisnmuslim.com/")!
    static let islam = URL(string: "https://byenah.com/en/discover-islam")!
    static let whatsapp = URL(string: "https://wa.me/966556512678")!
    static let telegram = URL(string: "https://t.me/+966556512678")!
    static let email = URL(string: "mailto:aqrabmasjid.app@gmail.com")!
    static let about = URL(string: "https://masjid.gomshoa.com/about/")!
    static let qibla = URL(string: "https://masjid.gomshoa.com/qibla/")!
    static let privacy = URL(string: "https://masjid.gomshoa.com/privacy/")!
}

// MARK: - Royal colors and font
extension Color {
    static let royalGreen = Color(red: 0.04, green: 0.24, blue: 0.18)
    static let royalCream = Color(red: 0.96, green: 0.91, blue: 0.69)
}
extension Font {
    /// Formal font: only big titles (prayer name, card titles)
    static func royal(_ size: CGFloat) -> Font { .custom("ReemKufi-Bold", size: size) }
    /// Clear, sharp font for all normal texts and numbers
    static func clear(_ size: CGFloat) -> Font { .custom("Tajawal-Bold", size: size) }
}

/// Sub tab: cream with a thin gold line, formal font, no icon.
struct SubTab: View {
    let title: String
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title).font(.clear(19)).foregroundColor(.royalGreen)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(Color.white)
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(Color.brandGold.opacity(0.6), lineWidth: 1.5))
        }
    }
}

// MARK: - Radio (same stations as the site)
struct Station: Identifiable { let id: Int; let name: String; let url: URL }

final class RadioPlayer: ObservableObject {
    static let stations: [Station] = [
        ("إذاعة القرآن الكريم – السعودية", "https://stream.radiojar.com/0tpy1h0kxtzuv"),
        ("إذاعة السنة – السعودية", "https://radiosunna.radioca.st/stream"),
        ("المختصر في تفسير القرآن", "https://backup.qurango.net/radio/mukhtasartafsir"),
        ("في ظلال السيرة النبوية", "https://backup.qurango.net/radio/fi_zilal_alsiyra"),
        ("قصص الأنبياء", "https://backup.qurango.net/radio/alanbiya"),
        ("ترجمة معاني القرآن بالأوردية", "https://backup.qurango.net/radio/translation_quran_urdu_basit"),
        ("ترجمة معاني القرآن بالإسبانية", "https://backup.qurango.net/radio/translation_quran_spanish_afs"),
        ("ترجمة معاني القرآن بالفرنسية", "https://backup.qurango.net/radio/translation_quran_french"),
    ].enumerated().map { Station(id: $0.offset, name: $0.element.0, url: URL(string: $0.element.1)!) }

    @Published var playing: Int?
    private var player: AVPlayer?

    func toggle(_ i: Int) {
        if playing == i { stop(); return }
        try? AVAudioSession.sharedInstance().setCategory(.playback)
        try? AVAudioSession.sharedInstance().setActive(true)
        player = AVPlayer(url: Self.stations[i].url)
        player?.play()
        playing = i
        lockScreen()
    }
    func stop() { player?.pause(); player = nil; playing = nil; lockScreen() }
    private var last: Int?
    private var cmdsSet = false
    /// Lock screen control: station name with play / pause
    private func lockScreen() {
        if let p = playing { last = p }
        let c = MPNowPlayingInfoCenter.default()
        if let p = playing {
            c.nowPlayingInfo = [MPMediaItemPropertyTitle: Self.stations[p].name, MPMediaItemPropertyArtist: "أقرب مسجد",
                                MPNowPlayingInfoPropertyIsLiveStream: true, MPNowPlayingInfoPropertyPlaybackRate: 1.0]
        } else { c.nowPlayingInfo = nil }
        guard !cmdsSet else { return }
        cmdsSet = true
        let rc = MPRemoteCommandCenter.shared()
        rc.playCommand.addTarget { [weak self] _ in
            guard let self = self, self.playing == nil, let l = self.last else { return .commandFailed }
            DispatchQueue.main.async { self.toggle(l) }; return .success }
        rc.pauseCommand.addTarget { [weak self] _ in
            DispatchQueue.main.async { self?.stop() }; return .success }
        rc.togglePlayPauseCommand.addTarget { [weak self] _ in
            guard let self = self else { return .commandFailed }
            DispatchQueue.main.async { if self.playing != nil { self.stop() } else if let l = self.last { self.toggle(l) } }
            return .success }
    }
}

struct RadioList: View {
    @ObservedObject var radio: RadioPlayer
    var body: some View {
        VStack(spacing: 8) {
            ForEach(RadioPlayer.stations) { s in
                let on = radio.playing == s.id
                Button { radio.toggle(s.id) } label: {
                    HStack {
                        Text(s.name).font(.clear(17)).foregroundColor(on ? .royalGreen : .royalGreen)
                        Spacer()
                        // One clear round button: ▶ to play, ■ to stop
                        Image(systemName: on ? "stop.fill" : "play.fill")
                            .font(.system(size: 22, weight: .bold))
                            .foregroundColor(on ? .royalGreen : .brandGold)
                            .frame(width: 52, height: 52)
                            .background(Circle().fill(on ? Color.brandGold : Color.royalGreen))
                            .overlay(Circle().stroke(on ? Color.royalGreen : Color.brandGold, lineWidth: 2.5))
                            .shadow(color: .black.opacity(0.25), radius: 3, y: 2)
                            .accessibilityLabel(on ? "إيقاف" : "تشغيل")
                    }
                    .padding(.horizontal, 14)
                    .frame(maxWidth: .infinity, minHeight: 66)
                    .background(on ? Color.brandGold.opacity(0.35) : Color.white)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .overlay(RoundedRectangle(cornerRadius: 14).stroke(Color.brandGold.opacity(0.6), lineWidth: 1.5))
                }
            }
        }
    }
}

// MARK: - Adhkar (Hisn Al-Muslim, works without internet)
struct AdhkarView: View {
    @Environment(\.dismiss) private var dismiss
    let tab: Int
    @State private var left: [Int: Int] = [:]
    @State private var player: AVPlayer?
    @State private var playing = false
    @State private var cur: Double = 0
    @State private var dur: Double = 0
    @State private var dragging = false
    private let clock = Timer.publish(every: 0.5, on: .main, in: .common).autoconnect()
    private static let titles = ["أذكار الصباح", "أذكار المساء", "أذكار بعد الصلاة", "دعاء الركوب", "أذكار النوم"]
    /// Recordings: morning / evening (IslamHouse, full recordings), after prayer and riding (Hisn Al-Muslim)
    private static let audio = ["https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlSba7.mp3",
        "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/ar_1432_Azkar_AlMsa.mp3",
        "https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_026.mp3", "https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_096.mp3", "https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_029.mp3"]
    private var list: [Dhikr] { [AdhkarData.morning, AdhkarData.evening, AdhkarData.afterPrayer, AdhkarData.riding, AdhkarData.sleep][min(max(tab, 0), 4)] }

    var body: some View {
        NavigationView {
            ScrollView {
                VStack(spacing: 10) {
                    if player == nil {
                        Button { listen() } label: {
                            Label("استمع للأذكار", systemImage: "play.fill").font(.clear(19))
                                .foregroundColor(.royalGreen)
                                .frame(maxWidth: .infinity, minHeight: 54)
                                .background(LinearGradient(colors: [Color(red: 1, green: 0.96, blue: 0.82), Color(red: 0.96, green: 0.84, blue: 0.49), Color(red: 0.89, green: 0.71, blue: 0.29)], startPoint: .top, endPoint: .bottom))
                                .clipShape(RoundedRectangle(cornerRadius: 14))
                                .overlay(RoundedRectangle(cornerRadius: 14).stroke(Color.brandGold, lineWidth: 1.5))
                        }
                    } else {
                        // Player: play/pause, seek with time, stop
                        HStack(spacing: 10) {
                            Button { if playing { player?.pause() } else { player?.play() }; playing.toggle() } label: {
                                Image(systemName: playing ? "pause.fill" : "play.fill").font(.system(size: 22, weight: .bold))
                                    .foregroundColor(.royalGreen).frame(width: 52, height: 52)
                                    .background(Circle().fill(LinearGradient(colors: [Color(red: 1, green: 0.96, blue: 0.82), Color(red: 0.89, green: 0.71, blue: 0.29)], startPoint: .top, endPoint: .bottom)))
                            }.accessibilityLabel(playing ? "إيقاف مؤقت" : "تشغيل")
                            VStack(spacing: 2) {
                                Slider(value: $cur, in: 0...max(dur, 1), onEditingChanged: { e in
                                    dragging = e
                                    if !e { player?.seek(to: CMTime(seconds: cur, preferredTimescale: 600)) } })
                                    .tint(Color.brandGold)
                                HStack { Text(Self.fmt(cur)); Spacer(); Text(dur > 0 ? Self.fmt(dur) : "--:--") }
                                    .font(.clear(14)).foregroundColor(.royalCream)
                            }
                            Button { stop() } label: {
                                Image(systemName: "stop.fill").font(.system(size: 18, weight: .bold))
                                    .foregroundColor(.royalCream).frame(width: 44, height: 44)
                                    .background(Circle().fill(Color.royalCream.opacity(0.15)))
                                    .overlay(Circle().stroke(Color.royalCream.opacity(0.4), lineWidth: 1))
                            }.accessibilityLabel("إيقاف")
                        }
                        .padding(10)
                        .background(Color.royalGreen)
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(Color.brandGold, lineWidth: 1.5))
                    }
                    ForEach(Array(list.enumerated()), id: \.offset) { i, d in
                        let n = left[i] ?? d.count
                        Button { if n > 0 { left[i] = n - 1; UIImpactFeedbackGenerator(style: .light).impactOccurred() } } label: {
                            VStack(alignment: .leading, spacing: 8) {
                                Text(d.text).font(.custom("Tajawal-Bold", size: 19)).lineSpacing(6).foregroundColor(.primary)
                                    .multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                                Text(n > 0 ? "اضغط للعد · بقي \(n)" : "تم").font(.clear(15))
                                    .foregroundColor(.royalGreen)
                            }
                            .padding(14)
                            .background(n > 0 ? Color.white : Color.brandGold.opacity(0.2))
                            .clipShape(RoundedRectangle(cornerRadius: 14))
                            .overlay(RoundedRectangle(cornerRadius: 14).stroke(Color.brandGold.opacity(0.5), lineWidth: 1))
                        }
                    }
                    Text("المصدر: حصن المسلم").font(.caption).foregroundColor(.secondary)
                }
                .padding()
            }
            .background(Color.brandBg.ignoresSafeArea())
            .navigationTitle(Self.titles[min(max(tab, 0), 4)]).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button { stop(); dismiss() } label: { Image(systemName: "xmark.circle.fill") } } }
            .onAppear { if tab == 3, player == nil { listen() } }   // riding dua plays at once
            .onReceive(NotificationCenter.default.publisher(for: .AVPlayerItemDidPlayToEndTime)) { n in
                if let it = n.object as? AVPlayerItem, it === player?.currentItem { stop() }
            }
            .onReceive(clock) { _ in
                guard let it = player?.currentItem, !dragging else { return }
                cur = it.currentTime().seconds.isFinite ? it.currentTime().seconds : 0
                let d = it.duration.seconds; if d.isFinite, d > 0 { dur = d }
            }
            .onDisappear { stop() }
        }
        .environment(\.layoutDirection, .rightToLeft)
    }

    private func listen() {
        guard let u = URL(string: Self.audio[min(max(tab, 0), 4)]) else { return }
        try? AVAudioSession.sharedInstance().setCategory(.playback); try? AVAudioSession.sharedInstance().setActive(true)
        let p = AVPlayer(url: u); cur = 0; dur = 0; player = p; p.play(); playing = true
    }

    private func stop() { player?.pause(); player = nil; playing = false; cur = 0; dur = 0 }

    private static func fmt(_ t: Double) -> String {
        guard t.isFinite, t >= 0 else { return "0:00" }
        return String(format: "%d:%02d", Int(t) / 60, Int(t) % 60)
    }
}

// MARK: - In-app web page (Quran, calendar, rewards…)
struct WebPage: Identifiable { let id = UUID(); let url: URL }

struct SafariView: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> SFSafariViewController {
        let c = SFSafariViewController(url: url)
        c.preferredControlTintColor = UIColor(red: 0.04, green: 0.24, blue: 0.18, alpha: 1)
        return c
    }
    func updateUIViewController(_ vc: SFSafariViewController, context: Context) {}
}

// MARK: - Temperature next to each prayer (free Open-Meteo). Mode: c (default), f, off
final class WeatherStore: ObservableObject {
    @Published var mode: String = UserDefaults.standard.string(forKey: "wMode") ?? "c" {
        didSet { UserDefaults.standard.set(mode, forKey: "wMode") }
    }
    @Published private var hours: [Double] = []
    private var temps: [Double] = []
    private var key = "", at = Date.distantPast, busy = false

    func label(_ d: Date) -> String {
        guard mode != "off", !hours.isEmpty else { return "" }
        let s = d.timeIntervalSince1970
        guard let i = hours.indices.min(by: { abs(hours[$0] - s) < abs(hours[$1] - s) }), abs(hours[i] - s) <= 3600 else { return "" }
        let v = mode == "f" ? temps[i] * 9 / 5 + 32 : temps[i]
        return "\(Int(v.rounded()))°" + (mode == "f" ? "F" : "")
    }
    var modeName: String { mode == "f" ? "فهرنهايت °F" : mode == "off" ? "مخفية" : "مئوية °C" }
    func cycle() { mode = ["c": "f", "f": "off", "off": "c"][mode] ?? "c" }

    func load(lat: Double, lng: Double) {
        let k = String(format: "%.2f,%.2f", lat, lng)
        guard mode != "off", !busy, !(k == key && Date().timeIntervalSince(at) < 3 * 3600) else { return }
        busy = true
        let u = URL(string: String(format: "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&hourly=temperature_2m&timeformat=unixtime&forecast_days=2", lat, lng))!
        URLSession.shared.dataTask(with: u) { data, _, _ in
            var h: [Double] = [], t: [Double] = []
            if let data = data, let j = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
               let hr = j["hourly"] as? [String: Any], let a = hr["time"] as? [NSNumber], let b = hr["temperature_2m"] as? [NSNumber] {
                h = a.map { $0.doubleValue }; t = b.map { $0.doubleValue }
            }
            DispatchQueue.main.async {
                self.busy = false; self.key = k; self.at = Date()
                if h.count == t.count, !h.isEmpty { self.temps = t; self.hours = h }
            }
        }.resume()
    }
}
