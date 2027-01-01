import SwiftUI

/// Colours, font and small pieces used by the watch app and the watch face.
enum WL {
    static let green = Color(red: 10 / 255, green: 74 / 255, blue: 55 / 255)
    static let deep = Color(red: 0.03, green: 0.20, blue: 0.15)
    static let gold = Color(red: 232 / 255, green: 190 / 255, blue: 64 / 255)
    static let cream = Color(red: 0.96, green: 0.91, blue: 0.69)
    static let red = Color(red: 1.0, green: 0.42, blue: 0.40)

    static func font(_ size: CGFloat) -> Font { .custom("Tajawal-Bold", size: size) }

    /// "5:07", digits 0-9 in every language
    static func time(_ d: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "h:mm"
        return f.string(from: d)
    }

    /// Countdown goal: the adhan, or the iqama after the adhan.
    static func goal(_ s: WidgetState) -> Date { s.phase == .after ? WidgetData.afterEnd(s.shown) : s.adhan }
    static func label(_ s: WidgetState) -> String {
        s.phase == .after ? WatchText.toIqama(jumuah: s.jumuah) : WatchText.toAdhan
    }
}

/// Countdown that runs by itself (also with the wrist down).
struct LeftText: View {
    let now: Date
    let to: Date
    var body: some View {
        Text(timerInterval: min(now, to)...to, countsDown: true)
            .monospacedDigit()
            .environment(\.locale, Locale(identifier: "en_US_POSIX"))
            .environment(\.layoutDirection, .leftToRight)
            .multilineTextAlignment(.center)
    }
}

/// Wide place on the watch face: name and time, then the countdown.
struct FaceWide: View {
    let s: WidgetState
    let now: Date
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(WatchText.name(s.shown)).foregroundColor(WL.gold)
                Spacer(minLength: 4)
                Text(WL.time(s.adhan)).monospacedDigit()
            }
            .font(WL.font(17))
            LeftText(now: now, to: WL.goal(s)).font(WL.font(21))
                .foregroundColor(s.phase == .after ? WL.red : .white)
                .frame(maxWidth: .infinity)
            Text(WL.label(s)).font(WL.font(12)).opacity(0.85).frame(maxWidth: .infinity)
        }
        .lineLimit(1).minimumScaleFactor(0.6)
        .environment(\.layoutDirection, WatchText.rtl ? .rightToLeft : .leftToRight)
    }
}

/// Round place on the watch face: prayer name and adhan time.
struct FaceRound: View {
    let s: WidgetState
    var body: some View {
        VStack(spacing: 0) {
            Text(WatchText.name(s.shown)).font(WL.font(12)).foregroundColor(WL.gold)
            Text(WL.time(s.adhan)).font(WL.font(16)).monospacedDigit()
        }
        .lineLimit(1).minimumScaleFactor(0.5).padding(.horizontal, 5)
    }
}
