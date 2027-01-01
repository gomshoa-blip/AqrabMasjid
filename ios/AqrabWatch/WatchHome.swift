import SwiftUI

struct WatchHome: View {
    @ObservedObject private var link = PhoneLink.shared
    @State private var page = UserDefaults.standard.integer(forKey: "page")

    var body: some View {
        // Redrawn every minute: adhan and iqama always fall on a full minute
        TimelineView(.everyMinute) { t in
            let now = max(t.date, Date())
            if let all = WidgetData.times(now: now), let s = WidgetData.state(at: now, in: all) {
                TabView(selection: $page) {
                    NextPage(s: s, now: now).tag(0)
                    DayPage(s: s).tag(1)
                    #if DEBUG
                    if page == 2 { FacesTest(s: s, now: now).tag(2) }
                    #endif
                }
                .tabViewStyle(.page)
            } else {
                Text(WatchText.openPhone).font(WL.font(16)).foregroundColor(WL.cream)
                    .multilineTextAlignment(.center).padding()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .id(link.version)
        .environment(\.layoutDirection, WatchText.rtl ? .rightToLeft : .leftToRight)
        .background(LinearGradient(colors: [WL.green, WL.deep], startPoint: .top, endPoint: .bottom).ignoresSafeArea())
    }
}

/// Next prayer: name, adhan time, countdown, iqama time.
struct NextPage: View {
    let s: WidgetState
    let now: Date
    var body: some View {
        let after = s.phase == .after
        GeometryReader { g in
            let h = g.size.height
            VStack(spacing: h * 0.02) {
                Text(WatchText.name(s.shown)).font(WL.font(h * 0.20)).foregroundColor(WL.gold)
                Text(WL.time(s.adhan)).font(WL.font(h * 0.17)).monospacedDigit().foregroundColor(.white)
                VStack(spacing: 0) {
                    Text(WL.label(s)).font(WL.font(h * 0.095)).foregroundColor(after ? WL.red : WL.cream)
                    LeftText(now: now, to: WL.goal(s)).font(WL.font(h * 0.21)).foregroundColor(after ? WL.red : .white)
                }
                .frame(maxWidth: .infinity).padding(.top, h * 0.05).padding(.bottom, h * 0.01)   // the font sits high in its line
                .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(WL.gold, lineWidth: 1.5))
                if !s.jumuah {
                    HStack(spacing: 5) { Text(WatchText.iqama); Text(WL.time(s.iqama)).monospacedDigit() }
                        .font(WL.font(h * 0.10)).foregroundColor(WL.cream)
                }
            }
            .lineLimit(1).minimumScaleFactor(0.5)
            .frame(width: g.size.width, height: h)
        }
        .padding(.horizontal, 6)
    }
}

/// Today's five prayers: adhan and iqama, the coming one in gold.
struct DayPage: View {
    let s: WidgetState
    var body: some View {
        GeometryReader { g in
            let row = g.size.height / 6
            VStack(spacing: 0) {
                line("", WatchText.adhan, WatchText.iqama).font(WL.font(row * 0.44)).foregroundColor(WL.cream).frame(height: row)
                ForEach(Array(s.dayList.enumerated()), id: \.offset) { i, t in
                    let on = i == s.dayIndex
                    line(WatchText.name(t), WL.time(t.adhan), WidgetData.isJumuah(t) ? "" : WL.time(t.iqama))
                        .font(WL.font(row * 0.60)).foregroundColor(on ? WL.deep : .white)
                        .frame(height: row)
                        .background(RoundedRectangle(cornerRadius: 7).fill(on ? WL.gold : .clear))
                }
            }
        }
        .padding(.horizontal, 4)
    }

    private func line(_ a: String, _ b: String, _ c: String) -> some View {
        HStack(spacing: 2) {
            Text(a).frame(maxWidth: .infinity, alignment: .leading)
            Text(b).frame(maxWidth: .infinity)
            Text(c).frame(maxWidth: .infinity)
        }
        .monospacedDigit().lineLimit(1).minimumScaleFactor(0.5).padding(.horizontal, 5)
    }
}

#if DEBUG
/// The watch-face pieces, drawn in the app for a picture.
struct FacesTest: View {
    let s: WidgetState
    let now: Date
    var body: some View {
        VStack(spacing: 12) {
            FaceWide(s: s, now: now).frame(width: 160, height: 66)
            FaceRound(s: s).frame(width: 46, height: 46).background(Circle().fill(.black.opacity(0.4)))
        }
    }
}
#endif
