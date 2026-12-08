import WidgetKit
import SwiftUI
import CoreLocation

/// Home screen widget (same idea as Android): one half = next prayer (name, adhan, iqama, countdown
/// to adhan, then red countdown to iqama); other half = gold «أقرب مسجد» button that opens the mosques page.
private let green = Color(red: 11 / 255, green: 61 / 255, blue: 46 / 255)
private let gold = Color(red: 244 / 255, green: 215 / 255, blue: 126 / 255)
private let red = Color(red: 1, green: 0.42, blue: 0.42)
private let nearURL = URL(string: "aqrabmasjid://near")!

struct PrayerEntry: TimelineEntry {
    let date: Date
    let time: PrayerTime?
    /// true = adhan passed, counting to iqama
    let toIqama: Bool
}

struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> PrayerEntry { PrayerEntry(date: Date(), time: nil, toIqama: false) }

    func getSnapshot(in context: Context, completion: @escaping (PrayerEntry) -> Void) {
        completion(entries(from: Date()).first ?? placeholder(in: context))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<PrayerEntry>) -> Void) {
        let list = entries(from: Date())
        let next = list.last?.date.addingTimeInterval(60) ?? Date().addingTimeInterval(1800)
        completion(Timeline(entries: list.isEmpty ? [placeholder(in: context)] : list, policy: .after(next)))
    }

    /// One entry now, then one at every adhan and every iqama for the next day.
    private func entries(from now: Date) -> [PrayerEntry] {
        guard let loc = location() else { return [] }
        let all = PrayerCalc.around(lat: loc.lat, lng: loc.lng, now: now, days: -1...2)
        var stamps: [Date] = [now]
        for t in all where t.adhan > now && t.adhan < now.addingTimeInterval(86_400) { stamps.append(t.adhan) }
        for t in all where t.iqama > now && t.iqama < now.addingTimeInterval(86_400) { stamps.append(t.iqama) }
        return stamps.sorted().map { d in
            if let cur = all.last(where: { d >= $0.adhan && d < $0.iqama }) {
                return PrayerEntry(date: d, time: cur, toIqama: true)
            }
            return PrayerEntry(date: d, time: all.first(where: { $0.adhan > d }), toIqama: false)
        }
    }

    private func location() -> (lat: Double, lng: Double)? {
        if let l = CLLocationManager().location { return (l.coordinate.latitude, l.coordinate.longitude) }
        return Prefs.location
    }
}

struct WidgetView: View {
    @Environment(\.widgetFamily) private var family
    let e: PrayerEntry

    var body: some View {
        Group {
            if family == .systemSmall {
                prayer.widgetURL(nearURL)
            } else {
                HStack(spacing: 10) {
                    prayer.frame(maxWidth: .infinity)
                    Link(destination: nearURL) {
                        VStack(spacing: 6) {
                            Image(systemName: "mappin.circle.fill").font(.system(size: 30))
                            Text("أقرب مسجد").font(.system(size: 17, weight: .heavy))
                        }
                        .foregroundColor(green)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(gold)
                        .cornerRadius(16)
                    }
                }
            }
        }
        .environment(\.layoutDirection, .rightToLeft)
        .widgetBg(green)
    }

    private var prayer: some View {
        VStack(spacing: 3) {
            if let t = e.time {
                Text(t.prayer.ar).font(.system(size: 22, weight: .heavy)).foregroundColor(gold)
                Text("الأذان " + PrayerCalc.fmtTime(t.adhan)).font(.system(size: 13, weight: .bold)).foregroundColor(.white)
                Text("الإقامة " + PrayerCalc.fmtTime(t.iqama)).font(.system(size: 13, weight: .bold)).foregroundColor(.white.opacity(0.85))
                Text(e.toIqama ? "تبقى على الإقامة" : "متبقي على الأذان")
                    .font(.system(size: 11, weight: .bold)).foregroundColor(e.toIqama ? red : .white)
                Text(e.toIqama ? t.iqama : t.adhan, style: .timer)
                    .font(.system(size: 20, weight: .heavy).monospacedDigit())
                    .foregroundColor(e.toIqama ? red : .white)
                    .multilineTextAlignment(.center)
                    .environment(\.locale, Locale(identifier: "en"))
            } else {
                Text("أقرب مسجد").font(.system(size: 18, weight: .heavy)).foregroundColor(gold)
                Text("افتح التطبيق لتحديد موقعك").font(.system(size: 12, weight: .bold))
                    .foregroundColor(.white).multilineTextAlignment(.center)
            }
        }
    }
}

private extension View {
    @ViewBuilder func widgetBg(_ c: Color) -> some View {
        if #available(iOSApplicationExtension 17.0, *) {
            self.containerBackground(c, for: .widget)
        } else {
            self.padding(12).background(c)
        }
    }
}

@main
struct AqrabWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "AqrabWidget", provider: Provider()) { e in WidgetView(e: e) }
            .configurationDisplayName("أقرب مسجد")
            .description("الصلاة القادمة وزر أقرب مسجد")
            .supportedFamilies([.systemSmall, .systemMedium])
    }
}
