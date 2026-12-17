import SwiftUI

// Lock-screen pictures (16 Dec 2026). Plain views with plain values, so they can be drawn in a test without WidgetKit.
// The lock screen has 4 places under the clock: a rectangle takes 2, a circle takes 1.
// iOS draws them in one colour (the wallpaper's), so shape and size matter, not colour.

enum LockText {
    static func font(_ size: CGFloat) -> Font { .custom("Tajawal-Bold", size: size) }
    /// "5:07" without ص / م (short text for small places)
    static func short(_ d: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "h:mm"
        return f.string(from: d)
    }
    /// Right-to-left text even when the phone language is English
    static func rtl(_ s: String) -> String { "\u{2067}\(s)\u{2069}" }
}

/// Rectangle 1: prayer name right, time left, then a big countdown, all starting from the right.
struct LockNext: View {
    let name: String
    let time: Date
    let label: String
    let until: Date
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 4) {
                Text(name)
                Spacer(minLength: 4)
                Text(LockText.short(time)).monospacedDigit()
            }
            .font(LockText.font(17)).lineLimit(1).minimumScaleFactor(0.6)
            Text(timerInterval: Date()...max(Date(), until), countsDown: true)
                .font(LockText.font(23)).monospacedDigit()
                .lineLimit(1).minimumScaleFactor(0.6)
                .multilineTextAlignment(.trailing)          // right side (digits are left-to-right)
                .frame(maxWidth: .infinity, alignment: .trailing)
                .environment(\.locale, Locale(identifier: "en_US_POSIX"))
                .environment(\.layoutDirection, .leftToRight)
            Text(label).font(LockText.font(12)).lineLimit(1).minimumScaleFactor(0.7).opacity(0.85)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .environment(\.layoutDirection, .rightToLeft)
    }
}

/// Rectangle 2: the five prayers, the coming one in a frame.
struct LockDay: View {
    struct Item { let name: String; let time: Date }
    let items: [Item]
    let next: Int?
    var body: some View {
        HStack(spacing: 1) {
            ForEach(Array(items.enumerated()), id: \.offset) { i, t in
                let on = i == next
                VStack(spacing: 5) {
                    Text(t.name).font(LockText.font(12))
                    Text(LockText.short(t.time)).font(LockText.font(13)).monospacedDigit()
                }
                .lineLimit(1).minimumScaleFactor(0.5)
                .padding(.horizontal, 1.5)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(RoundedRectangle(cornerRadius: 8).fill(Color.white.opacity(on ? 0.22 : 0)))
                .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Color.white.opacity(on ? 1 : 0), lineWidth: 1.5))
                .opacity(on ? 1 : 0.85)
            }
        }
        .environment(\.layoutDirection, .rightToLeft)
    }
}

/// Circle: prayer name and time.
struct LockNextCircle: View {
    let name: String
    let time: Date
    var body: some View {
        VStack(spacing: 1) {
            Text(name).font(LockText.font(13))
            Text(LockText.short(time)).font(LockText.font(18)).monospacedDigit()
        }
        .lineLimit(1).minimumScaleFactor(0.5)
        .padding(.horizontal, 7)
    }
}

/// Circle: a picture with a short name under it (mosque, radio, qibla).
struct LockButton<Icon: View>: View {
    let title: String
    @ViewBuilder let icon: Icon
    var body: some View {
        VStack(spacing: 2) {
            icon.frame(height: 25)
            Text(title).font(LockText.font(11)).lineLimit(1).minimumScaleFactor(0.6)
                .padding(.horizontal, 10)
        }
        .padding(.top, 2)
    }
}

/// A simple mosque: dome, two minarets and a door (iPhone has no ready mosque icon on iOS 16).
struct MosqueShape: Shape {
    func path(in r: CGRect) -> Path {
        let k = min(r.width, r.height) / 100
        let ox = r.midX - 50 * k, oy = r.midY - 50 * k
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: ox + x * k, y: oy + y * k) }
        func box(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) -> CGRect {
            CGRect(origin: p(x, y), size: CGSize(width: w * k, height: h * k))
        }
        var s = Path()
        s.addEllipse(in: box(46, 3, 8, 8))                       // top of the dome
        s.move(to: p(26, 52))                                     // dome
        s.addCurve(to: p(50, 14), control1: p(20, 32), control2: p(45, 28))
        s.addCurve(to: p(74, 52), control1: p(55, 28), control2: p(80, 32))
        s.closeSubpath()
        s.addRect(box(22, 57, 56, 38))                            // hall
        s.move(to: p(41, 95))                                     // door (cut out)
        s.addLine(to: p(41, 78))
        s.addQuadCurve(to: p(50, 66), control: p(41, 70))
        s.addQuadCurve(to: p(59, 78), control: p(59, 70))
        s.addLine(to: p(59, 95))
        s.closeSubpath()
        for x in [CGFloat(4), 84] {                               // minarets
            s.move(to: p(x + 6, 18)); s.addLine(to: p(x + 12, 34)); s.addLine(to: p(x, 34)); s.closeSubpath()
            s.addRect(box(x + 1, 38, 10, 57))
        }
        return s
    }
}

struct MosqueIcon: View {
    var body: some View { MosqueShape().fill(style: FillStyle(eoFill: true)).aspectRatio(1, contentMode: .fit) }
}
