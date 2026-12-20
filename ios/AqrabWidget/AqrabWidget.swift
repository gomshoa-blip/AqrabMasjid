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

/// Countdown to the adhan, then to the iqama — inside a gold frame (all widgets).
private struct Counter: View {
    let s: WidgetState
    let size: CGFloat
    var framed = true
    var body: some View {
        let to = s.phase == .after ? s.iqama : s.adhan
        Text(timerInterval: Date()...max(Date(), to), countsDown: true)
            .font(W.font(size))
            .monospacedDigit()
            .lineLimit(1).minimumScaleFactor(0.5)
            .foregroundColor(W.color(s))
            .environment(\.locale, Locale(identifier: "en_US_POSIX"))
            .environment(\.layoutDirection, .leftToRight)
            .multilineTextAlignment(.center)
            .padding(.horizontal, framed ? size * 0.45 : 0).padding(.vertical, framed ? size * 0.10 : 0)
            .background(Group { if framed { Capsule().fill(Color.black.opacity(0.18)) } })
            .overlay(Group { if framed { Capsule().stroke(W.gold, lineWidth: 2) } })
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

/// Order (11 Dec 2026): prayer name, adhan time, «متبقي على الأذان», countdown; after the adhan the countdown is to the iqama.
/// Text size follows the widget size (bigger screens, bigger text).
private struct NextBlock: View {
    let s: WidgetState
    var nameColor: Color = W.gold
    var body: some View {
        GeometryReader { g in
            let h = g.size.height
            VStack(spacing: h * 0.02) {
                // 14 Dec 2026: small «الصلاة القادمة», prayer name, then adhan time — after the adhan, the iqama time
                Text("الصلاة القادمة").font(W.font(h * 0.08)).foregroundColor(W.cream.opacity(0.85))
                    .lineLimit(1).minimumScaleFactor(0.6)
                Text(s.name).font(W.font(h * 0.22)).foregroundColor(nameColor).lineLimit(1).minimumScaleFactor(0.5)
                Text((s.phase == .after ? "الإقامة \(PrayerCalc.fmtTime(s.iqama))" : "الأذان \(PrayerCalc.fmtTime(s.adhan))")
                     + (Shared.temp(at: s.adhan).map { "  ·  \($0)" } ?? ""))
                    .font(W.font(h * 0.11)).foregroundColor(.white)
                    .lineLimit(1).minimumScaleFactor(0.6)
                Text(W.label(s)).font(W.font(h * 0.095)).foregroundColor(W.color(s).opacity(0.95))
                    .lineLimit(1).minimumScaleFactor(0.6)
                Counter(s: s, size: h * 0.14)
            }
            .frame(width: g.size.width, height: h)
        }
    }
}

private struct DayList: View {
    let s: WidgetState
    var body: some View {
        VStack(spacing: 2) {
            Text(W.dates(s.adhan)).font(W.font(11)).foregroundColor(W.gold).lineLimit(1).minimumScaleFactor(0.6)
                .padding(.bottom, 2)
            ForEach(Array(s.today.enumerated()), id: \.offset) { i, t in
                let on = i == s.nextIndex
                HStack {
                    Text(WidgetData.name(t)).font(W.font(13))
                    Spacer(minLength: 4)
                    Text(PrayerCalc.fmtTime(t.adhan)).font(W.font(13)).monospacedDigit()
                }
                .foregroundColor(on ? W.deep : W.cream)
                .padding(.horizontal, 8).padding(.vertical, 1)
                .background(RoundedRectangle(cornerRadius: 7).fill(on ? W.gold : Color.clear))
            }
        }
        .frame(maxWidth: .infinity)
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
    var body: some View {
        Group {
            if let s = entry.state {
                if family == .systemMedium {
                    HStack(spacing: 10) {
                        NextBlock(s: s)
                        Rectangle().fill(W.gold.opacity(0.5)).frame(width: 1).padding(.vertical, 6)
                        DayList(s: s)
                    }
                } else if family == .systemLarge {
                    // 18 Dec 2026: large size — next prayer on top, today's times under it
                    VStack(spacing: 8) {
                        NextBlock(s: s).frame(maxHeight: .infinity)
                        Rectangle().fill(W.gold.opacity(0.5)).frame(height: 1).padding(.horizontal, 10)
                        DayList(s: s).scaleEffect(1.15).padding(.vertical, 12)
                    }
                } else {
                    NextBlock(s: s)
                }
            } else {
                NoPlace()
            }
        }
        .padding(family == .systemSmall ? 0 : 4)
        .environment(\.layoutDirection, .rightToLeft)
        .widgetBackground(W.bg)
    }
}

struct PrayerHomeWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "PrayerHome", provider: PrayerProvider()) { HomeView(entry: $0) }
            .configurationDisplayName("الصلاة القادمة")
            .description("اسم الصلاة القادمة، والعداد، ووقت الأذان والإقامة.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

// MARK: - Whole day widget (14 Dec 2026): today's prayers with adhan and iqama, the coming one highlighted

struct DayView: View {
    @Environment(\.widgetFamily) var family
    let entry: PrayerEntry
    var body: some View {
        Group {
            if let s = entry.state {
                GeometryReader { g in
                    let rows = CGFloat(max(1, s.dayList.count)) + 2
                    let f = min(22, g.size.height / rows * 0.62)
                    let hasTemp = s.dayList.contains { Shared.temp(at: $0.adhan) != nil }
                    VStack(spacing: f * 0.25) {
                        Text(W.dates(s.dayList.first?.adhan ?? s.adhan)).font(W.font(f * 0.8)).foregroundColor(W.gold)
                            .lineLimit(1).minimumScaleFactor(0.6)
                        HStack {
                            Text("الصلاة").frame(maxWidth: .infinity, alignment: .leading)
                            Text("الأذان").frame(maxWidth: .infinity)
                            Text("الإقامة").frame(maxWidth: .infinity)
                            if hasTemp { Text("الحرارة").frame(maxWidth: .infinity) }
                        }
                        .font(W.font(f * 0.75)).foregroundColor(W.cream.opacity(0.8)).padding(.horizontal, 8)
                        ForEach(Array(s.dayList.enumerated()), id: \.offset) { i, t in
                            let on = i == s.dayIndex
                            HStack {
                                Text(WidgetData.name(t)).frame(maxWidth: .infinity, alignment: .leading)
                                Text(PrayerCalc.fmtTime(t.adhan)).monospacedDigit().frame(maxWidth: .infinity)
                                Text(PrayerCalc.fmtTime(t.iqama)).monospacedDigit().frame(maxWidth: .infinity)
                                if hasTemp { Text(Shared.temp(at: t.adhan) ?? "").monospacedDigit().frame(maxWidth: .infinity) }
                            }
                            .font(W.font(f)).lineLimit(1).minimumScaleFactor(0.6)
                            .foregroundColor(on ? W.deep : W.cream)
                            .padding(.horizontal, 8).padding(.vertical, f * 0.08)
                            .background(RoundedRectangle(cornerRadius: 8).fill(on ? W.gold : Color.clear))
                        }
                    }
                    .frame(width: g.size.width, height: g.size.height)
                }
            } else {
                NoPlace()
            }
        }
        .padding(4)
        .environment(\.layoutDirection, .rightToLeft)
        .widgetBackground(W.bg)
    }
}

struct PrayerDayWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "PrayerDay", provider: PrayerProvider()) { DayView(entry: $0) }
            .configurationDisplayName("صلوات اليوم")
            .description("أوقات الأذان والإقامة لكل صلوات اليوم.")
            .supportedFamilies([.systemMedium, .systemLarge])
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

private struct GoCell: View {
    let icon: String
    let top: String
    let bottom: String
    var body: some View {
        VStack(spacing: 1) {
            Image(systemName: icon).font(.system(size: 17, weight: .bold))
            Text(top).font(W.font(14)).lineLimit(1).minimumScaleFactor(0.6)
            Text(bottom).font(W.font(11)).lineLimit(1).minimumScaleFactor(0.6).opacity(0.8)
        }
        .foregroundColor(W.deep)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(RoundedRectangle(cornerRadius: 12).fill(Color.white.opacity(0.35)))
    }
}

/// Green half of the «أقرب مسجد» widget (18 Dec 2026): Hijri date, prayer name, adhan + iqama boxes,
/// countdown with a gold bar that fills up, then «بعدها» with the prayer after it.
private struct NearBlock: View {
    let s: WidgetState
    var showAfter = true

    private var hijri: String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "ar_SA@numbers=latn")
        f.calendar = Calendar(identifier: .islamicUmmAlQura)
        f.dateFormat = "EEEE d MMMM"
        return f.string(from: s.adhan)
    }

    /// Start of the bar: previous adhan (or the adhan, after it, to the iqama).
    private var start: Date {
        if s.phase == .after { return s.adhan }
        if let i = s.nextIndex {
            return i > 0 ? s.today[i - 1].adhan : s.adhan.addingTimeInterval(-6 * 3600)
        }
        return s.today.last?.adhan ?? s.adhan.addingTimeInterval(-6 * 3600)
    }

    private var after: String? {
        guard let i = s.nextIndex, i + 1 < s.today.count else { return nil }
        let t = s.today[i + 1]
        return "بعدها: \(WidgetData.name(t)) \(PrayerCalc.fmtTime(t.adhan))"
    }

    private func cell(_ title: String, _ value: String, _ h: CGFloat) -> some View {
        VStack(spacing: 0) {
            Text(title).font(W.font(h * 0.075)).foregroundColor(W.cream.opacity(0.75))
            Text(value).font(W.font(h * 0.105)).foregroundColor(.white).monospacedDigit()
        }
        .lineLimit(1).minimumScaleFactor(0.6)
        .frame(maxWidth: .infinity).padding(.vertical, 2)
        .background(RoundedRectangle(cornerRadius: 8).fill(Color.black.opacity(0.2)))
    }

    var body: some View {
        GeometryReader { g in
            let h = g.size.height
            let to = s.phase == .after ? s.iqama : s.adhan
            VStack(spacing: h * 0.03) {
                HStack {
                    Text("الصلاة القادمة")
                    Spacer(minLength: 4)
                    Text(hijri)
                }
                .font(W.font(h * 0.075)).foregroundColor(W.gold).lineLimit(1).minimumScaleFactor(0.6)
                Text(s.name).font(W.font(h * (showAfter ? 0.2 : 0.17))).foregroundColor(.white).lineLimit(1).minimumScaleFactor(0.5)
                HStack(spacing: 6) {
                    cell("الأذان", PrayerCalc.fmtTime(s.adhan), h)
                    cell(s.jumuah ? "الخطبة" : "الإقامة", PrayerCalc.fmtTime(s.iqama), h)
                }
                VStack(spacing: 1) {
                    // 19 Dec 2026: bigger «متبقي على الأذان» and countdown (were too small on medium)
                    Text(W.label(s)).font(W.font(h * (showAfter ? 0.075 : 0.1))).foregroundColor(W.color(s).opacity(0.9))
                        .lineLimit(1).minimumScaleFactor(0.7)
                    Counter(s: s, size: h * (showAfter ? 0.13 : 0.19), framed: false)
                    ProgressView(timerInterval: min(start, to)...max(Date(), to), countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
                        .progressViewStyle(.linear)
                        .tint(W.gold)
                        .environment(\.layoutDirection, .rightToLeft)
                }
                .padding(.horizontal, 8).padding(.vertical, 3)
                .background(RoundedRectangle(cornerRadius: 10).fill(Color.black.opacity(0.18)))
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(W.gold, lineWidth: 1.5))
                if showAfter, let a = after {
                    Text(a).font(W.font(h * 0.075)).foregroundColor(W.cream.opacity(0.75))
                        .lineLimit(1).minimumScaleFactor(0.6)
                }
            }
            .frame(width: g.size.width, height: h)
        }
    }
}

struct NearView: View {
    @Environment(\.widgetFamily) var family
    let entry: NearEntry
    var body: some View {
        if family == .systemLarge { large } else { medium }
    }

    /// 18 Dec 2026: large size — prayer card on top, today's times, yellow «أقرب مسجد» bar at the bottom.
    private var large: some View {
        VStack(spacing: 8) {
            Group {
                if let s = entry.state { NearBlock(s: s) } else { NoPlace() }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .layoutPriority(1)
            if let s = entry.state {
                DayList(s: s)
            }
            Link(destination: Go.list) {
                HStack(spacing: 10) {
                    Text("أقرب مسجد").font(W.font(24)).foregroundColor(W.deep)
                        .lineLimit(1).minimumScaleFactor(0.5)
                    Image("LogoPin").resizable().scaledToFit().frame(height: 44)
                        .shadow(color: .black.opacity(0.25), radius: 2, y: 1)
                }
                .frame(maxWidth: .infinity).frame(height: 58)
                .background(RoundedRectangle(cornerRadius: 16).fill(
                    LinearGradient(colors: [W.yellow, W.orange], startPoint: .top, endPoint: .bottom)))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(W.gold, lineWidth: 1.5))
            }
        }
        .padding(4)
        .environment(\.layoutDirection, .rightToLeft)
        .widgetBackground(W.bg)
    }

    private var medium: some View {
        HStack(spacing: 8) {
            // Prayer half: name, adhan, «متبقي على الأذان», countdown (then to the iqama)
            Group {
                if let s = entry.state { NearBlock(s: s, showAfter: false) } else { NoPlace() }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            // Yellow-orange half (11 Dec 2026, like Android): «أقرب مسجد» on top, the app icon under it — opens the map
            Link(destination: Go.list) {
                GeometryReader { g in
                    VStack(spacing: g.size.height * 0.06) {
                        Text("أقرب مسجد").font(W.font(g.size.height * 0.2)).foregroundColor(W.deep)
                            .lineLimit(1).minimumScaleFactor(0.5)
                        Image("LogoPin").resizable().scaledToFit().frame(maxHeight: g.size.height * 0.55)
                            .shadow(color: .black.opacity(0.25), radius: 2, y: 1)
                    }
                    .frame(width: g.size.width, height: g.size.height)
                }
            }
            .padding(8)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(RoundedRectangle(cornerRadius: 16).fill(
                LinearGradient(colors: [W.yellow, W.orange], startPoint: .top, endPoint: .bottom)))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(W.gold, lineWidth: 1.5))
        }
        .padding(2)
        .environment(\.layoutDirection, .rightToLeft)
        .widgetBackground(W.bg)
    }
}

struct NearestMosqueWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "NearestMosque", provider: NearProvider()) { NearView(entry: $0) }
            .configurationDisplayName("أقرب مسجد")
            .description("الصلاة القادمة، وزر أقرب مسجد يفتح الخريطة.")
            .supportedFamilies([.systemMedium, .systemLarge])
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
