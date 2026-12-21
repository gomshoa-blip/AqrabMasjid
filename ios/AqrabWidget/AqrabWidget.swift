import WidgetKit
import SwiftUI

// MARK: - Timeline

struct PrayerEntry: TimelineEntry {
    let date: Date
    let state: WidgetState?
}

struct PrayerProvider: TimelineProvider {
    func placeholder(in context: Context) -> PrayerEntry { sample() }

    func getSnapshot(in context: Context, completion: @escaping (PrayerEntry) -> Void) {
        let now = Date()
        if let all = WidgetData.times(now: now) {
            completion(PrayerEntry(date: now, state: WidgetData.state(at: now, in: all)))
        } else {
            completion(sample())
        }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<PrayerEntry>) -> Void) {
        let now = Date()
        guard let all = WidgetData.times(now: now) else {
            // No place yet: try again in 30 minutes
            completion(Timeline(entries: [PrayerEntry(date: now, state: nil)],
                                policy: .after(now.addingTimeInterval(1800))))
            return
        }
        var entries = [PrayerEntry(date: now, state: WidgetData.state(at: now, in: all))]
        for d in WidgetData.changePoints(after: now, in: all) {
            entries.append(PrayerEntry(date: d, state: WidgetData.state(at: d.addingTimeInterval(1), in: all)))
        }
        completion(Timeline(entries: entries, policy: .atEnd))
    }

    /// Example for the widget gallery.
    private func sample() -> PrayerEntry {
        let now = Date()
        let list: [PrayerTime] = Prayer.allCases.enumerated().map { i, p in
            let a = now.addingTimeInterval(Double(i) * 3 * 3600 + 45 * 60)
            return PrayerTime(prayer: p, adhan: a, iqama: a.addingTimeInterval(20 * 60))
        }
        return PrayerEntry(date: now, state: WidgetState(name: list[0].prayer.ar, adhan: list[0].adhan, iqama: list[0].iqama,
                                                         jumuah: false, phase: .normal, today: list, nextIndex: 0))
    }
}

// MARK: - Look

private enum W {
    static let green = Color(red: 10 / 255, green: 74 / 255, blue: 55 / 255)
    static let deep = Color(red: 0.03, green: 0.20, blue: 0.15)
    static let gold = Color(red: 201 / 255, green: 162 / 255, blue: 39 / 255)
    static let cream = Color(red: 0.96, green: 0.91, blue: 0.69)
    static let red = Color(red: 1.0, green: 0.42, blue: 0.40)
    static let lime = Color(red: 0.45, green: 0.90, blue: 0.55)
    static func font(_ size: CGFloat) -> Font { .custom("Tajawal-Bold", size: size) }
    static let bg = LinearGradient(colors: [green, deep], startPoint: .topLeading, endPoint: .bottomTrailing)

    static let orange = Color(red: 0.98, green: 0.60, blue: 0.16)
    static let yellow = Color(red: 1.0, green: 0.86, blue: 0.30)

    /// 11 Dec 2026: before the adhan «متبقي على الأذان» (white); after the adhan «تقام الصلاة بعد» (red, to the iqama).
    static func label(_ s: WidgetState) -> String {
        if s.phase == .after { return s.jumuah ? "تبدأ الخطبة بعد" : "تقام الصلاة بعد" }
        return "متبقي على الأذان"
    }

    static func color(_ s: WidgetState) -> Color { s.phase == .after ? red : .white }

    static func iqamaLine(_ s: WidgetState) -> String {
        s.jumuah ? "خطبة الجمعة" : "الإقامة \(PrayerCalc.fmtTime(s.iqama))"
    }

    /// One line: Hijri (Umm Al-Qura) · Gregorian, digits 0-9.
    static func dates(_ d: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "ar_SA@numbers=latn")
        f.calendar = Calendar(identifier: .islamicUmmAlQura)
        f.dateFormat = "d MMMM y"
        let h = f.string(from: d) + " هـ"
        f.calendar = Calendar(identifier: .gregorian)
        return h + "  ·  " + f.string(from: d) + " م"
    }
}

/// Tajawal text on one line. The font sits high in its line, so it is moved down a little to look centered.
private struct Taj: ViewModifier {
    let size: CGFloat
    func body(content: Content) -> some View {
        content.font(W.font(size)).lineLimit(1).minimumScaleFactor(0.6).offset(y: size * 0.12)
    }
}

private extension View {
    func taj(_ size: CGFloat) -> some View { modifier(Taj(size: size)) }
}

/// Left-to-right piece inside Arabic text («5°C», not «C°5»).
private func ltr(_ t: String) -> String { "\u{2066}\(t)\u{2069}" }

/// Gold frame (all sizes): «متبقي على الأذان» / «تقام الصلاة بعد», the countdown under it, and a gold bar that fills up.
private struct CountBox: View {
    let s: WidgetState
    let size: CGFloat          // countdown text size
    var bar = true

    /// Start of the bar: previous adhan (or the adhan, after it, to the iqama).
    private var start: Date {
        if s.phase == .after { return s.adhan }
        if let i = s.nextIndex, i > 0 { return s.today[i - 1].adhan }
        // Fajr: from about last night's Isha
        if s.nextIndex == 0, s.today.count > 1, let last = s.today.last { return last.adhan.addingTimeInterval(-24 * 3600) }
        return s.adhan.addingTimeInterval(-6 * 3600)
    }

    var body: some View {
        let to = s.phase == .after ? s.iqama : s.adhan
        VStack(spacing: size * 0.08) {
            Text(W.label(s)).taj(max(11, size * 0.46)).foregroundColor(W.color(s).opacity(0.9))
            Text(timerInterval: Date()...max(Date(), to), countsDown: true)
                .monospacedDigit()
                .taj(size)
                .foregroundColor(W.color(s))
                .environment(\.locale, Locale(identifier: "en_US_POSIX"))
                .environment(\.layoutDirection, .leftToRight)
                .multilineTextAlignment(.center)
            if bar {
                ProgressView(timerInterval: min(start, to)...max(Date(), to), countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
                    .progressViewStyle(.linear)
                    .tint(W.gold)
                    .environment(\.layoutDirection, .rightToLeft)
                    .padding(.top, size * 0.12)
            }
        }
        .padding(.horizontal, 12)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(RoundedRectangle(cornerRadius: 12).fill(Color.black.opacity(0.18)))
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(W.gold, lineWidth: 1.5))
    }
}

/// Small dark box: title over the time.
private struct TimeCell: View {
    let title: String
    let time: Date
    let size: CGFloat
    var body: some View {
        VStack(spacing: size * 0.05) {
            Text(title).taj(size * 0.7).foregroundColor(W.cream.opacity(0.8))
            Text(PrayerCalc.fmtTime(time)).monospacedDigit().taj(size).foregroundColor(.white)
        }
        .padding(.horizontal, 6)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(RoundedRectangle(cornerRadius: 12).fill(Color.black.opacity(0.18)))
    }
}

/// Top of the large sizes (21 Dec 2026): title and date, then the prayer name beside its adhan and iqama.
private struct BigTop: View {
    let s: WidgetState
    let h: CGFloat             // height of the whole widget
    var body: some View {
        VStack(spacing: h * 0.025) {
            HStack {
                Text("الصلاة القادمة").taj(h * 0.04)
                Spacer(minLength: 8)
                Text(W.dates(s.adhan)).taj(h * 0.036)
            }
            .foregroundColor(W.gold)
            HStack(spacing: 8) {
                Text(s.name).taj(h * 0.125).foregroundColor(.white).frame(maxWidth: .infinity)
                TimeCell(title: "الأذان", time: s.adhan, size: h * 0.052).frame(width: h * 0.27)
                TimeCell(title: s.jumuah ? "الخطبة" : "الإقامة", time: s.iqama, size: h * 0.052).frame(width: h * 0.27)
            }
            .frame(height: h * 0.16)
        }
    }
}

private struct NoPlace: View {
    var body: some View {
        VStack(spacing: 6) {
            Text("🕌").font(.system(size: 26))
            Text("افتح التطبيق مرة ليعرف موقعك").font(W.font(14)).foregroundColor(W.cream)
                .multilineTextAlignment(.center)
        }
    }
}

/// Order (11 Dec 2026): prayer name, adhan time, «متبقي على الأذان», countdown; after the adhan the iqama time and its countdown.
/// Fills the whole height; text size follows the widget size.
private struct NextBlock: View {
    let s: WidgetState
    var body: some View {
        GeometryReader { g in
            let h = g.size.height
            VStack(spacing: h * 0.035) {
                HStack {
                    Text("الصلاة القادمة").taj(h * 0.095)
                    if let t = Shared.temp(at: s.adhan) {
                        Spacer(minLength: 4)
                        Text(ltr(t)).taj(h * 0.095)
                    }
                }
                .foregroundColor(W.cream.opacity(0.85))
                Text(s.name).taj(h * 0.23).foregroundColor(W.gold)
                Text(verbatim: "\u{200F}" + (s.phase == .after ? "\(s.jumuah ? "الخطبة" : "الإقامة") \(PrayerCalc.fmtTime(s.iqama))" : "الأذان \(PrayerCalc.fmtTime(s.adhan))"))
                    .taj(h * 0.12).foregroundColor(.white)
                CountBox(s: s, size: h * 0.17, bar: false)
            }
            .frame(width: g.size.width, height: h)
        }
    }
}

/// Today's five prayers; the rows share the whole height.
private struct DayList: View {
    let s: WidgetState
    var body: some View {
        GeometryReader { g in
            let row = g.size.height / CGFloat(max(1, s.today.count))
            let f = min(20, row * 0.6)
            VStack(spacing: 0) {
                ForEach(Array(s.today.enumerated()), id: \.offset) { i, t in
                    let on = i == s.nextIndex
                    HStack(spacing: 6) {
                        Text(WidgetData.name(t)).taj(f)
                        Spacer(minLength: 4)
                        Text(PrayerCalc.fmtTime(t.adhan)).monospacedDigit().taj(f)
                    }
                    .foregroundColor(on ? W.deep : W.cream)
                    .padding(.horizontal, 10)
                    .frame(height: row)
                    .background(RoundedRectangle(cornerRadius: 8).fill(on ? W.gold : Color.clear))
                }
            }
        }
    }
}

/// Today's prayers side by side: name, adhan, iqama — uses the width, so nothing is squeezed.
private struct DayStrip: View {
    let s: WidgetState
    var body: some View {
        GeometryReader { g in
            let f = min(g.size.height * 0.23, g.size.width * 0.042)
            HStack(spacing: 5) {
                ForEach(Array(s.today.enumerated()), id: \.offset) { i, t in
                    let on = i == s.nextIndex
                    VStack(spacing: f * 0.12) {
                        Text(WidgetData.name(t)).taj(f)
                        Text(PrayerCalc.fmtTime(t.adhan)).monospacedDigit().taj(f)
                        Text(PrayerCalc.fmtTime(t.iqama)).monospacedDigit().taj(f * 0.85).opacity(0.75)
                    }
                    .foregroundColor(on ? W.deep : W.cream)
                    .padding(.horizontal, 3)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(RoundedRectangle(cornerRadius: 10).fill(on ? W.gold : Color.black.opacity(0.18)))
                }
            }
        }
    }
}

/// Table: prayer, adhan, iqama, temperature. Fills the whole space.
private struct DayTable: View {
    let list: [PrayerTime]
    let index: Int?
    var body: some View {
        GeometryReader { g in
            let row = g.size.height / (CGFloat(max(1, list.count)) + 0.8)
            let f = min(row * 0.6, g.size.width * 0.062)
            let hasTemp = list.contains { Shared.temp(at: $0.adhan) != nil }
            VStack(spacing: 0) {
                HStack(spacing: 4) {
                    Text("الصلاة").taj(f * 0.78).frame(maxWidth: .infinity, alignment: .leading)
                    Text("الأذان").taj(f * 0.78).frame(maxWidth: .infinity)
                    Text("الإقامة").taj(f * 0.78).frame(maxWidth: .infinity)
                    if hasTemp { Text("الحرارة").taj(f * 0.78).frame(width: g.size.width * 0.17) }
                }
                .foregroundColor(W.cream.opacity(0.8)).padding(.horizontal, 10).frame(height: row * 0.8)
                ForEach(Array(list.enumerated()), id: \.offset) { i, t in
                    let on = i == index
                    HStack(spacing: 4) {
                        Text(WidgetData.name(t)).taj(f).frame(maxWidth: .infinity, alignment: .leading)
                        Text(PrayerCalc.fmtTime(t.adhan)).monospacedDigit().taj(f).frame(maxWidth: .infinity)
                        Text(PrayerCalc.fmtTime(t.iqama)).monospacedDigit().taj(f).frame(maxWidth: .infinity)
                        if hasTemp { Text(ltr(Shared.temp(at: t.adhan) ?? "")).monospacedDigit().taj(f).frame(width: g.size.width * 0.17) }
                    }
                    .foregroundColor(on ? W.deep : W.cream)
                    .padding(.horizontal, 10)
                    .frame(height: row)
                    .background(RoundedRectangle(cornerRadius: 10).fill(on ? W.gold : Color.clear))
                    .overlay(alignment: .top) {
                        if i > 0, !on, i - 1 != index { Rectangle().fill(W.cream.opacity(0.12)).frame(height: 1).padding(.horizontal, 10) }
                    }
                }
            }
        }
    }
}

extension View {
    @ViewBuilder func widgetBackground<B: View>(_ b: B) -> some View {
        if #available(iOSApplicationExtension 17.0, *) {
            containerBackground(for: .widget) { b }
        } else {
            background(b)
        }
    }
}

// MARK: - Home screen widget

struct HomeView: View {
    @Environment(\.widgetFamily) var family
    let entry: PrayerEntry
    var body: some View { HomeBody(family: family, entry: entry).widgetBackground(W.bg) }
}

/// 21 Dec 2026: Apple's wide empty margin is off (contentMarginsDisabled); our own 14-point margin instead.
struct HomeBody: View {
    let family: WidgetFamily
    let entry: PrayerEntry
    var body: some View {
        Group {
            if let s = entry.state {
                if family == .systemMedium {
                    HStack(spacing: 12) {
                        NextBlock(s: s)
                        VStack(spacing: 5) {
                            Text(W.dates(s.adhan)).taj(11).foregroundColor(W.gold)
                            DayList(s: s)
                        }
                        .frame(maxWidth: .infinity)
                    }
                } else if family == .systemLarge {
                    GeometryReader { g in
                        let h = g.size.height
                        VStack(spacing: h * 0.035) {
                            BigTop(s: s, h: h)
                            CountBox(s: s, size: h * 0.09).frame(height: h * 0.24)
                            DayTable(list: s.today, index: s.nextIndex)
                        }
                    }
                } else {
                    NextBlock(s: s)
                }
            } else {
                NoPlace().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .padding(14)
        .environment(\.layoutDirection, .rightToLeft)
    }
}

struct PrayerHomeWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "PrayerHome", provider: PrayerProvider()) { HomeView(entry: $0) }
            .configurationDisplayName("الصلاة القادمة")
            .description("اسم الصلاة القادمة، والعداد، ووقت الأذان والإقامة.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
            .contentMarginsDisabled()
    }
}

// MARK: - Whole day widget (14 Dec 2026): today's prayers with adhan and iqama, the coming one highlighted

struct DayView: View {
    @Environment(\.widgetFamily) var family
    let entry: PrayerEntry
    var body: some View { DayBody(family: family, entry: entry).widgetBackground(W.bg) }
}

struct DayBody: View {
    let family: WidgetFamily
    let entry: PrayerEntry
    var body: some View {
        Group {
            if let s = entry.state {
                // The gallery example has no day list: show its five prayers
                let list = s.dayList.isEmpty ? s.today : s.dayList
                VStack(spacing: family == .systemLarge ? 8 : 2) {
                    Text(W.dates(list.first?.adhan ?? s.adhan)).taj(family == .systemLarge ? 17 : 12).foregroundColor(W.gold)
                    DayTable(list: list, index: s.dayList.isEmpty ? s.nextIndex : s.dayIndex)
                }
            } else {
                NoPlace().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .padding(.horizontal, 14).padding(.vertical, family == .systemLarge ? 16 : 11)
        .environment(\.layoutDirection, .rightToLeft)
    }
}

struct PrayerDayWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "PrayerDay", provider: PrayerProvider()) { DayView(entry: $0) }
            .configurationDisplayName("صلوات اليوم")
            .description("أوقات الأذان والإقامة لكل صلوات اليوم.")
            .supportedFamilies([.systemMedium, .systemLarge])
            .contentMarginsDisabled()
    }
}

// MARK: - Lock screen widget

struct LockView: View {
    @Environment(\.widgetFamily) var family
    let entry: PrayerEntry
    var body: some View {
        Group {
            if let s = entry.state {
                // After the adhan: the iqama time and the countdown to it
                let after = s.phase == .after
                let time = after ? s.iqama : s.adhan
                switch family {
                case .accessoryCircular:
                    ZStack {
                        AccessoryWidgetBackground()
                        LockNextCircle(name: after ? "الإقامة" : s.name, time: time)
                    }
                case .accessoryInline:
                    Text(LockText.rtl("\(after ? "إقامة " : "")\(s.name) \(LockText.short(time))"))
                default:
                    LockNext(name: after ? "إقامة \(s.name)" : s.name, time: time, label: W.label(s), until: time)
                }
            } else {
                Text("افتح أقرب مسجد").font(W.font(13))
            }
        }
        .environment(\.layoutDirection, .rightToLeft)
        .widgetBackground(Color.clear)
    }
}

struct PrayerLockWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "PrayerLock", provider: PrayerProvider()) { LockView(entry: $0) }
            .configurationDisplayName("الصلاة القادمة – شاشة القفل")
            .description("الصلاة القادمة ووقتها على شاشة القفل.")
            .supportedFamilies([.accessoryRectangular, .accessoryCircular, .accessoryInline])
    }
}

// MARK: - Lock screen: the whole day, radio, qibla (16 Dec 2026)

struct LockDayView: View {
    let entry: PrayerEntry
    var body: some View {
        Group {
            if let s = entry.state {
                LockDay(items: s.dayList.map { .init(name: WidgetData.name($0), time: $0.adhan) }, next: s.dayIndex)
            } else {
                Text("افتح أقرب مسجد").font(W.font(13))
            }
        }
        .widgetBackground(Color.clear)
    }
}

struct PrayerDayLockWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "PrayerDayLock", provider: PrayerProvider()) { LockDayView(entry: $0) }
            .configurationDisplayName("كل الأوقات – شاشة القفل")
            .description("الصلوات الخمس، والصلاة القادمة داخل إطار.")
            .supportedFamilies([.accessoryRectangular])
    }
}

struct RadioLockWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "RadioLock", provider: NearOnlyProvider()) { _ in
            ZStack {
                AccessoryWidgetBackground()
                LockButton(title: "الإذاعة") { Image(systemName: "play.fill").font(.system(size: 22, weight: .bold)) }
            }
            .widgetBackground(Color.clear)
            .widgetURL(Go.radio)
        }
        .configurationDisplayName("الإذاعة")
        .description("ضغطة واحدة تفتح التطبيق وتشغّل آخر إذاعة اخترتها.")
        .supportedFamilies([.accessoryCircular])
    }
}

struct QiblaLockWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "QiblaLock", provider: NearOnlyProvider()) { _ in
            ZStack {
                AccessoryWidgetBackground()
                LockButton(title: "القبلة") { Image(systemName: "location.north.fill").font(.system(size: 22, weight: .bold)) }
            }
            .widgetBackground(Color.clear)
            .widgetURL(Go.qibla)
        }
        .configurationDisplayName("القبلة")
        .description("ضغطة واحدة تفتح اتجاه القبلة.")
        .supportedFamilies([.accessoryCircular])
    }
}

// MARK: - Nearest mosque widget (yellow button, car and walk) — same as Android

struct NearEntry: TimelineEntry {
    let date: Date
    let state: WidgetState?
    let mosque: SavedNearest?
}

struct NearProvider: TimelineProvider {
    func placeholder(in context: Context) -> NearEntry { sample() }

    func getSnapshot(in context: Context, completion: @escaping (NearEntry) -> Void) {
        let now = Date()
        guard let all = WidgetData.times(now: now) else { return completion(sample()) }
        completion(NearEntry(date: now, state: WidgetData.state(at: now, in: all), mosque: Nearest.saved ?? sample().mosque))
    }

    // No internet work inside the widget: it made iOS stop the widget (black box).
    // The app finds the nearest mosque and tells the widget to redraw.
    func getTimeline(in context: Context, completion: @escaping (Timeline<NearEntry>) -> Void) {
        let now = Date()
        let mosque = Nearest.saved
        let all = WidgetData.times(now: now) ?? []
        var entries = [NearEntry(date: now, state: WidgetData.state(at: now, in: all), mosque: mosque)]
        for d in WidgetData.changePoints(after: now, in: all) {
            entries.append(NearEntry(date: d, state: WidgetData.state(at: d.addingTimeInterval(1), in: all), mosque: mosque))
        }
        completion(Timeline(entries: entries, policy: .after(now.addingTimeInterval(1800))))
    }

    private func sample() -> NearEntry {
        let a = Date().addingTimeInterval(40 * 60)
        let t = PrayerTime(prayer: .asr, adhan: a, iqama: a.addingTimeInterval(20 * 60))
        return NearEntry(date: Date(),
                         state: WidgetState(name: t.prayer.ar, adhan: a, iqama: t.iqama, jumuah: false, phase: .normal, today: [t], nextIndex: 0),
                         mosque: SavedNearest(name: "مسجد الحي", lat: 0, lng: 0, distKm: 0.6, carMin: 3, roadKm: 0.9,
                                              fromLat: 0, fromLng: 0, time: 0))
    }
}

private enum Go {
    static let car = URL(string: "aqrabmasjid://go?mode=car")!
    static let walk = URL(string: "aqrabmasjid://go?mode=walk")!
    static let list = URL(string: "aqrabmasjid://go?mode=list")!
    static let radio = URL(string: "aqrabmasjid://go?mode=radio")!
    static let qibla = URL(string: "aqrabmasjid://go?mode=qibla")!
    static let yellow = Color(red: 0.97, green: 0.84, blue: 0.38)
}

/// Green half of the medium «أقرب مسجد» widget: name beside its adhan and iqama, the countdown, then the date.
private struct NearBlock: View {
    let s: WidgetState

    private var hijri: String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "ar_SA@numbers=latn")
        f.calendar = Calendar(identifier: .islamicUmmAlQura)
        f.dateFormat = "EEEE d MMMM"
        return f.string(from: s.adhan)
    }

    private func line(_ title: String, _ time: Date, _ size: CGFloat) -> some View {
        HStack(spacing: 4) {
            Text(title).taj(size * 0.9).foregroundColor(W.cream.opacity(0.8))
            Spacer(minLength: 2)
            Text(PrayerCalc.fmtTime(time)).monospacedDigit().taj(size).foregroundColor(.white)
        }
    }

    var body: some View {
        GeometryReader { g in
            let h = g.size.height
            VStack(spacing: h * 0.05) {
                HStack {
                    Text("الصلاة القادمة")
                        .taj(h * 0.09)
                    Spacer(minLength: 4)
                    Text(hijri).taj(h * 0.09)
                }
                .foregroundColor(W.gold)
                HStack(spacing: 10) {
                    Text(s.name).taj(h * 0.22).foregroundColor(.white).frame(maxWidth: .infinity)
                    VStack(spacing: h * 0.03) {
                        line("الأذان", s.adhan, h * 0.105)
                        line(s.jumuah ? "الخطبة" : "الإقامة", s.iqama, h * 0.105)
                    }
                    .frame(width: g.size.width * 0.53)
                }
                CountBox(s: s, size: h * 0.19)
            }
            .frame(width: g.size.width, height: h)
        }
    }
}

struct NearView: View {
    @Environment(\.widgetFamily) var family
    let entry: NearEntry
    var body: some View { NearBody(family: family, entry: entry).widgetBackground(W.bg) }
}

struct NearBody: View {
    let family: WidgetFamily
    let entry: NearEntry
    var body: some View {
        Group {
            if family == .systemLarge { large } else { medium }
        }
        .padding(family == .systemLarge ? 14 : 12)
        .environment(\.layoutDirection, .rightToLeft)
    }

    private func gold<V: View>(_ v: V) -> some View {
        v.frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(RoundedRectangle(cornerRadius: 14).fill(
                LinearGradient(colors: [W.yellow, W.orange], startPoint: .top, endPoint: .bottom)))
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(W.gold, lineWidth: 1.5))
    }

    /// 21 Dec 2026: prayer and countdown on top, today's prayers side by side, yellow «أقرب مسجد» bar at the bottom.
    private var large: some View {
        GeometryReader { g in
            let h = g.size.height
            VStack(spacing: h * 0.035) {
                if let s = entry.state {
                    BigTop(s: s, h: h)
                    CountBox(s: s, size: h * 0.11)
                    DayStrip(s: s).frame(height: h * 0.205)
                } else {
                    NoPlace().frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                Link(destination: Go.list) {
                    gold(HStack(spacing: 12) {
                        Text("أقرب مسجد").taj(h * 0.08).foregroundColor(W.deep)
                        Image("LogoPin").resizable().scaledToFit().frame(height: h * 0.14)
                            .shadow(color: .black.opacity(0.25), radius: 2, y: 1)
                    })
                }
                .frame(height: h * 0.18)
            }
        }
    }

    private var medium: some View {
        GeometryReader { g in
            HStack(spacing: 10) {
                Group {
                    if let s = entry.state { NearBlock(s: s) } else { NoPlace() }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                // Yellow-orange part (11 Dec 2026, like Android): «أقرب مسجد» on top, the app icon under it — opens the map
                Link(destination: Go.list) {
                    gold(VStack(spacing: g.size.height * 0.06) {
                        Text("أقرب مسجد").taj(g.size.height * 0.155).foregroundColor(W.deep)
                        Image("LogoPin").resizable().scaledToFit().frame(height: g.size.height * 0.52)
                            .shadow(color: .black.opacity(0.25), radius: 2, y: 1)
                    }
                    .padding(.horizontal, 8))
                }
                .frame(width: g.size.width * 0.35)
            }
        }
    }
}

struct NearestMosqueWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "NearestMosque", provider: NearProvider()) { NearView(entry: $0) }
            .configurationDisplayName("أقرب مسجد")
            .description("الصلاة القادمة، وزر أقرب مسجد يفتح الخريطة.")
            .supportedFamilies([.systemMedium, .systemLarge])
            .contentMarginsDisabled()
    }
}

// MARK: - «أقرب مسجد» only (14 Dec 2026): one big yellow button, small home + lock-screen circle

struct NearOnlyProvider: TimelineProvider {
    func placeholder(in context: Context) -> SimpleEntry { SimpleEntry(date: Date()) }
    func getSnapshot(in context: Context, completion: @escaping (SimpleEntry) -> Void) { completion(SimpleEntry(date: Date())) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<SimpleEntry>) -> Void) {
        completion(Timeline(entries: [SimpleEntry(date: Date())], policy: .never))
    }
}

struct SimpleEntry: TimelineEntry { let date: Date }

struct NearOnlyView: View {
    @Environment(\.widgetFamily) var family
    var body: some View {
        Group {
            if family == .accessoryCircular {
                ZStack {
                    AccessoryWidgetBackground()
                    LockButton(title: "أقرب مسجد") { MosqueIcon() }
                }
                .widgetBackground(Color.clear)
            } else {
                GeometryReader { g in
                    VStack(spacing: g.size.height * 0.05) {
                        Text("أقرب مسجد").font(W.font(g.size.height * 0.17)).foregroundColor(W.deep)
                            .lineLimit(1).minimumScaleFactor(0.5)
                        Image("LogoPin").resizable().scaledToFit().frame(maxHeight: g.size.height * 0.58)
                            .shadow(color: .black.opacity(0.25), radius: 2, y: 1)
                    }
                    .frame(width: g.size.width, height: g.size.height)
                }
                .widgetBackground(LinearGradient(colors: [W.yellow, W.orange], startPoint: .top, endPoint: .bottom))
            }
        }
        .widgetURL(Go.list)
    }
}

struct NearOnlyWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "NearOnly", provider: NearOnlyProvider()) { _ in NearOnlyView() }
            .configurationDisplayName("زر أقرب مسجد")
            .description("ضغطة واحدة تفتح خرائط قوقل على المساجد القريبة.")
            .supportedFamilies([.systemSmall, .accessoryCircular])
    }
}

@main
struct AqrabWidgets: WidgetBundle {
    var body: some Widget {
        NearestMosqueWidget()
        NearOnlyWidget()
        PrayerHomeWidget()
        PrayerDayWidget()
        PrayerLockWidget()
        PrayerDayLockWidget()
        RadioLockWidget()
        if #available(iOS 16.1, *) { BaqiyatLiveWidget() }
        QiblaLockWidget()
    }
}
