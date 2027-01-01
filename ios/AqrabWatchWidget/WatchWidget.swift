import WidgetKit
import SwiftUI

/// Next prayer on the watch face (all four shapes).
struct FaceEntry: TimelineEntry {
    let date: Date
    let state: WidgetState?
}

struct FaceProvider: TimelineProvider {
    private func entry(_ now: Date) -> FaceEntry {
        FaceEntry(date: now, state: WidgetData.times(now: now).flatMap { WidgetData.state(at: now, in: $0) })
    }
    func placeholder(in context: Context) -> FaceEntry {
        // Before the iPhone sends anything: Riyadh, only for the preview in the face gallery
        let now = Date(), all = PrayerCalc.around(lat: 24.67, lng: 46.69, now: now)
        return FaceEntry(date: now, state: WidgetData.state(at: now, in: all))
    }
    func getSnapshot(in context: Context, completion: @escaping (FaceEntry) -> Void) {
        let e = entry(Date())
        completion(e.state == nil && context.isPreview ? placeholder(in: context) : e)
    }
    func getTimeline(in context: Context, completion: @escaping (Timeline<FaceEntry>) -> Void) {
        let now = Date()
        guard let all = WidgetData.times(now: now) else {
            completion(Timeline(entries: [entry(now)], policy: .after(now.addingTimeInterval(1800)))); return
        }
        let points = [now] + WidgetData.changePoints(after: now, in: all)
        completion(Timeline(entries: points.map { FaceEntry(date: $0, state: WidgetData.state(at: $0, in: all)) },
                            policy: .after(now.addingTimeInterval(12 * 3600))))
    }
}

struct FaceView: View {
    @Environment(\.widgetFamily) private var family
    let e: FaceEntry

    var body: some View {
        if let s = e.state {
            switch family {
            case .accessoryRectangular: FaceWide(s: s, now: e.date)
            case .accessoryInline: Text("\(WatchText.name(s.shown)) \(WL.time(s.adhan))")
            case .accessoryCorner:
                Text(WL.time(s.adhan)).font(WL.font(18)).monospacedDigit().minimumScaleFactor(0.5)
                    .widgetLabel { Text(WatchText.name(s.shown)) }
            default:
                ZStack { AccessoryWidgetBackground(); FaceRound(s: s) }
            }
        } else {
            Image(systemName: "iphone")   // open the app on the iPhone once
        }
    }
}

private extension View {
    @ViewBuilder func faceBackground() -> some View {
        if #available(watchOS 10.0, *) { containerBackground(.clear, for: .widget) } else { self }
    }
}

@main
struct AqrabFace: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "AqrabFace", provider: FaceProvider()) { FaceView(e: $0).faceBackground() }
            .configurationDisplayName("الصلاة القادمة")
            .description("الصلاة القادمة والمتبقي عليها")
            .supportedFamilies([.accessoryRectangular, .accessoryCircular, .accessoryCorner, .accessoryInline])
    }
}
