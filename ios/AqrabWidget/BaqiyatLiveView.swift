import ActivityKit
import SwiftUI
import WidgetKit

@available(iOS 16.1, *)
struct BaqiyatLiveWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: BaqiyatAttributes.self) { ctx in
            HStack(spacing: 12) {
                Text("🎙").font(.title)
                VStack(alignment: .leading, spacing: 2) {
                    Text("عداد الأذكار · المايك يعمل").font(.headline).foregroundColor(.white)
                    Text(ctx.state.heard > 0 ? "سمعت \(ctx.state.heard) مقطعًا وهو مقفل" : "يعدّ والشاشة مقفلة")
                        .font(.subheadline).foregroundColor(.white.opacity(0.85))
                }
                Spacer()
                VStack(spacing: 0) {
                    Text("\(ctx.state.total)").font(.system(size: 30, weight: .bold)).foregroundColor(Color(red: 0.96, green: 0.84, blue: 0.49))
                    Text("المجموع").font(.caption2).foregroundColor(.white.opacity(0.8))
                }
            }
            .padding(14)
            .environment(\.layoutDirection, .rightToLeft)
            .activityBackgroundTint(Color(red: 0.04, green: 0.24, blue: 0.17))
        } dynamicIsland: { ctx in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Text("🎙") }
                DynamicIslandExpandedRegion(.trailing) { Text("\(ctx.state.total)").bold() }
                DynamicIslandExpandedRegion(.bottom) { Text("عداد الأذكار يعمل") }
            } compactLeading: { Text("🎙") } compactTrailing: { Text("\(ctx.state.total)") } minimal: { Text("🎙") }
        }
    }
}
