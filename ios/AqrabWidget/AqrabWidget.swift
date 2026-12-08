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

    static func label(_ s: WidgetState) -> String {
        switch s.phase {
        case .normal: return "الصلاة القادمة"
        case .before: return s.jumuah ? "باقي على صلاة الجمعة" : "باقي على دخول صلاة \(s.name)"
        case .after: return "وقت صلاة \(s.name)"
        }
    }

    static func color(_ s: WidgetState) -> Color {
        switch s.phase { case .normal: return cream; case .before: return red; case .after: return lime }
    }

    static func iqamaLine(_ s: WidgetState) -> String {
        s.jumuah ? "خطبة الجمعة" : "الإقامة \(PrayerCalc.fmtTime(s.iqama))"
    }
}

/// Counter: down to the adhan, or up from the adhan (green part).
private struct Counter: View {
    let s: WidgetState
    let size: CGFloat
    var body: some View {
        Group {
            if s.phase == .after {
                Text(s.adhan, style: .timer)
            } else {
                Text(timerInterval: Date()...max(Date(), s.adhan), countsDown: true)
            }
        }
        .font(W.font(size))
        .monospacedDigit()
        .foregroundColor(W.color(s))
        .environment(\.locale, Locale(identifier: "en_US_POSIX"))
        .environment(\.layoutDirection, .leftToRight)
        .multilineTextAlignment(.center)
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

private struct NextBlock: View {
    let s: WidgetState
    var big: CGFloat = 34
    var body: some View {
        VStack(spacing: 3) {
            Text(W.label(s)).font(W.font(12)).foregroundColor(W.cream.opacity(0.85))
                .lineLimit(1).minimumScaleFactor(0.7)
            Text(s.name).font(W.font(big)).foregroundColor(W.gold).lineLimit(1).minimumScaleFactor(0.6)
            Counter(s: s, size: 22)
            Text("الأذان \(PrayerCalc.fmtTime(s.adhan))").font(W.font(12)).foregroundColor(W.cream)
                .lineLimit(1).minimumScaleFactor(0.7)
            Text(W.iqamaLine(s)).font(W.font(11)).foregroundColor(W.cream.opacity(0.8))
                .lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity)
    }
}

private struct DayList: View {
    let s: WidgetState
    var body: some View {
        VStack(spacing: 2) {
            ForEach(Array(s.today.enumerated()), id: \.offset) { i, t in
                let on = i == s.nextIndex
                HStack {
                    Text(WidgetData.name(t)).font(W.font(13))
                    Spacer(minLength: 4)
                    Text(PrayerCalc.fmtTime(t.adhan)).font(W.font(13)).monospacedDigit()
                }
                .foregroundColor(on ? W.deep : W.cream)
                .padding(.horizontal, 8).padding(.vertical, 2)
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
                        NextBlock(s: s, big: 36)
                        Rectangle().fill(W.gold.opacity(0.5)).frame(width: 1).padding(.vertical, 6)
                        DayList(s: s)
                    }
                } else {
                    NextBlock(s: s)
                }
            } else {
                NoPlace()
            }
        }
        .padding(family == .systemMedium ? 4 : 0)
        .environment(\.layoutDirection, .rightToLeft)
        .widgetBackground(W.bg)
    }
}

struct PrayerHomeWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "PrayerHome", provider: PrayerProvider()) { HomeView(entry: $0) }
            .configurationDisplayName("الصلاة القادمة")
            .description("اسم الصلاة القادمة، والعداد، ووقت الأذان والإقامة.")
            .supportedFamilies([.systemSmall, .systemMedium])
    }
}

// MARK: - Lock screen widget

struct LockView: View {
    @Environment(\.widgetFamily) var family
    let entry: PrayerEntry
    var body: some View {
        Group {
            if let s = entry.state {
                switch family {
                case .accessoryCircular:
                    ZStack {
                        AccessoryWidgetBackground()
                        VStack(spacing: 0) {
                            Text(s.name).font(W.font(12)).lineLimit(1).minimumScaleFactor(0.6)
                            Text(PrayerCalc.fmtTime(s.adhan).replacingOccurrences(of: " ص", with: "")
                                .replacingOccurrences(of: " م", with: ""))
                                .font(W.font(14)).monospacedDigit().minimumScaleFactor(0.6)
                        }
                        .padding(4)
                    }
                case .accessoryInline:
                    Text("🕌 \(s.name) \(PrayerCalc.fmtTime(s.adhan))")
                default:
                    VStack(alignment: .leading, spacing: 0) {
                        Text("\(s.name) · \(PrayerCalc.fmtTime(s.adhan))").font(W.font(16)).lineLimit(1)
                        Counter(s: s, size: 18).foregroundColor(.primary)
                        Text(W.iqamaLine(s)).font(W.font(12)).lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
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
            .supportedFamilies([.accessoryCircular, .accessoryRectangular, .accessoryInline])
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

    func getTimeline(in context: Context, completion: @escaping (Timeline<NearEntry>) -> Void) {
        Task {
            let now = Date()
            let loc = WidgetData.location()
            var mosque = Nearest.saved
            // Moved, or old: look up the nearest mosque again (about 10 seconds at most)
            if let l = loc, !(mosque?.isFresh(lat: l.lat, lng: l.lng) ?? false) {
                mosque = await withTimeout(20) { await Nearest.refresh(lat: l.lat, lng: l.lng) } ?? mosque
            }
            let all = WidgetData.times(now: now) ?? []
            var entries = [NearEntry(date: now, state: WidgetData.state(at: now, in: all), mosque: mosque)]
            for d in WidgetData.changePoints(after: now, in: all) {
                entries.append(NearEntry(date: d, state: WidgetData.state(at: d.addingTimeInterval(1), in: all), mosque: mosque))
            }
            // Check the place again in 30 minutes (you may be driving)
            completion(Timeline(entries: entries, policy: .after(now.addingTimeInterval(1800))))
        }
    }

    private func withTimeout<T>(_ sec: Double, _ work: @escaping () async -> T?) async -> T? {
        await withTaskGroup(of: T?.self) { g in
            g.addTask { await work() }
            g.addTask { try? await Task.sleep(nanoseconds: UInt64(sec * 1_000_000_000)); return nil }
            let first = await g.next() ?? nil
            g.cancelAll()
            return first
        }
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

struct NearView: View {
    let entry: NearEntry
    var body: some View {
        HStack(spacing: 8) {
            // Prayer half
            Group {
                if let s = entry.state {
                    VStack(spacing: 2) {
                        Text(W.label(s)).font(W.font(11)).foregroundColor(W.cream.opacity(0.85)).lineLimit(1).minimumScaleFactor(0.7)
                        Text(s.name).font(W.font(30)).foregroundColor(W.gold).lineLimit(1).minimumScaleFactor(0.6)
                        Counter(s: s, size: 20)
                        Text("الأذان \(PrayerCalc.fmtTime(s.adhan))").font(W.font(12)).foregroundColor(W.cream).lineLimit(1).minimumScaleFactor(0.7)
                    }
                    .frame(maxWidth: .infinity)
                } else {
                    NoPlace()
                }
            }
            // Yellow half: nearest mosque, car and walk
            VStack(spacing: 5) {
                Link(destination: Go.list) {
                    HStack(spacing: 4) {
                        Image(systemName: "location.fill").font(.system(size: 12, weight: .bold))
                        Text("أقرب مسجد").font(W.font(15))
                    }
                    .foregroundColor(W.deep)
                    .frame(maxWidth: .infinity)
                }
                if let m = entry.mosque {
                    if m.near {
                        Link(destination: Go.list) {
                            GoCell(icon: "checkmark.circle.fill", top: "أنت قريب", bottom: m.name)
                        }
                    } else {
                        HStack(spacing: 5) {
                            Link(destination: Go.car) {
                                GoCell(icon: "car.fill", top: (m.carMin == nil ? "≈ " : "") + Nearest.mins(m.carGuess),
                                       bottom: MosqueRepo.fmtDistance(m.roadKm ?? m.distKm))
                            }
                            Link(destination: Go.walk) {
                                GoCell(icon: "figure.walk", top: Nearest.mins(m.walkMin),
                                       bottom: MosqueRepo.fmtDistance(m.walkKm))
                            }
                        }
                    }
                } else {
                    Link(destination: Go.car) { GoCell(icon: "magnifyingglass", top: "اضغط", bottom: "للبحث") }
                }
            }
            .padding(6)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(RoundedRectangle(cornerRadius: 16).fill(Go.yellow))
        }
        .environment(\.layoutDirection, .rightToLeft)
        .widgetBackground(W.bg)
    }
}

struct NearestMosqueWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "NearestMosque", provider: NearProvider()) { NearView(entry: $0) }
            .configurationDisplayName("أقرب مسجد")
            .description("الصلاة القادمة، وأقرب مسجد بالسيارة أو مشياً بضغطة.")
            .supportedFamilies([.systemMedium])
    }
}

@main
struct AqrabWidgets: WidgetBundle {
    var body: some Widget {
        NearestMosqueWidget()
        PrayerHomeWidget()
        PrayerLockWidget()
    }
}
