import SwiftUI
import WidgetKit
import UIKit
var delta: TimeInterval = 0   // real clock minus shown clock, so the countdowns are right
let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
let df: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HH:mm"; return f }()
func logic(_ from: String) -> String {
    let d0 = df.date(from: from + " 00:00")!; var out = "== \(from)\n", last = ""
    let all = WidgetData.times(now: d0)!
    let pts = Set(WidgetData.changePoints(after: d0, in: all).map { Int($0.timeIntervalSince1970 / 60) })
    for m in 0..<(24 * 60) {
        let t = d0.addingTimeInterval(Double(m) * 60 + 1)
        guard let s = WidgetData.state(at: t, in: all), let i = s.dayIndex, s.dayList.count == 5 else { out += "BAD no state \(df.string(from: t))\n"; continue }
        let n = WidgetData.name(s.dayList[i])
        if n != last { let f = PrayerCalc.fmtTime
            let was = i > 0 ? "\(WidgetData.name(s.dayList[i-1])) adhan \(f(s.dayList[i-1].adhan))" : ""
            out += "\(df.string(from: t)) -> \(n)  \(was)  refresh=\(m == 0 || pts.contains(Int(t.timeIntervalSince1970 / 60)))\n"; last = n }
    }
    return out
}
final class D: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    func application(_ a: UIApplication, didFinishLaunchingWithOptions o: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        let env = ProcessInfo.processInfo.environment
        let name = env["SHOT"] ?? "x"
        Prefs.location = (24.7136, 46.6753); Prefs.country = "SA"
        let now = df.date(from: env["AT"] ?? "") ?? Date()
        delta = Date().timeIntervalSince(now)
        if name == "logic" {
window = UIWindow(frame: UIScreen.main.bounds); window!.rootViewController = UIViewController(); window!.makeKeyAndVisible()
            DispatchQueue.global().async {
                let t = ["2026-12-23", "2026-12-25", "2027-02-15"].map(logic).joined()
                try? t.write(to: docs.appendingPathComponent("logic.txt"), atomically: true, encoding: .utf8)
                try? "ok".write(to: docs.appendingPathComponent("done"), atomically: true, encoding: .utf8)
            }
            return true
        }
        let st = WidgetData.state(at: now, in: WidgetData.times(now: now) ?? [])
        let bg = LinearGradient(colors: [Color(red: 10/255, green: 74/255, blue: 55/255), Color(red: 0.03, green: 0.20, blue: 0.15)], startPoint: .topLeading, endPoint: .bottomTrailing)
        func card<V: View>(_ v: V, _ w: CGFloat, _ h: CGFloat) -> some View { v.frame(width: w, height: h).background(bg).clipShape(RoundedRectangle(cornerRadius: 24)) }
        func lock<V: View>(_ v: V, _ w: CGFloat, _ h: CGFloat) -> some View { v.foregroundColor(.white).frame(width: w, height: h) }
        let p = PrayerEntry(date: now, state: st), n = NearEntry(date: now, state: st, mosque: nil)
        let after = st?.phase == .after, time = after ? st!.iqama : st!.adhan
        let page = VStack(spacing: 10) {
            Text(verbatim: "\(name)  shown \(df.string(from: now))").font(.system(size: 13))
            HStack(alignment: .top, spacing: 12) {
                VStack(spacing: 12) { card(NearBody(family: .systemMedium, entry: n), 338, 158); card(NearBody(family: .systemLarge, entry: n), 338, 354) }
                VStack(spacing: 12) { card(HomeBody(family: .systemMedium, entry: p), 338, 158); card(HomeBody(family: .systemLarge, entry: p), 338, 354) }
                VStack(spacing: 12) { card(DayBody(family: .systemMedium, entry: p), 338, 158); card(DayBody(family: .systemLarge, entry: p), 338, 354) }
                VStack(spacing: 12) { card(HomeBody(family: .systemSmall, entry: p), 158, 158)
                    NearOnlyView().frame(width: 158, height: 158).background(Color.yellow).clipShape(RoundedRectangle(cornerRadius: 24)) }
            }
            HStack(spacing: 20) {
                lock(LockNext(name: after ? "إقامة \(st!.name)" : st!.name, time: time, label: after ? "تقام الصلاة بعد" : "متبقي على الأذان", until: time.addingTimeInterval(delta)), 160, 72)
                lock(LockDayView(entry: p), 160, 72)
                lock(LockNextCircle(name: after ? "الإقامة" : st!.name, time: time), 72, 72)
                lock(LockButton(title: "أقرب مسجد") { MosqueIcon() }, 72, 72)
                lock(LockButton(title: "الإذاعة") { Image(systemName: "play.fill").font(.system(size: 22, weight: .bold)) }, 72, 72)
                lock(LockButton(title: "القبلة") { Image(systemName: "location.north.fill").font(.system(size: 22, weight: .bold)) }, 72, 72)
            }.padding(8).background(Color.gray)
        }.padding(12).background(Color(white: 0.93)).environment(\.layoutDirection, .leftToRight)
        let z = CGSize(width: 1240, height: 690)
        window = UIWindow(frame: CGRect(origin: .zero, size: z))
        let h = UIHostingController(rootView: page.ignoresSafeArea())
        window!.rootViewController = h; h.view.frame = window!.bounds; window!.makeKeyAndVisible()
        DispatchQueue.main.asyncAfter(deadline: .now() + 3) {
            let f = UIGraphicsImageRendererFormat(); f.scale = 2
            let img = UIGraphicsImageRenderer(size: z, format: f).image { _ in h.view.drawHierarchy(in: CGRect(origin: .zero, size: z), afterScreenUpdates: true) }
            try? img.pngData()!.write(to: docs.appendingPathComponent(name + ".png"))
            try? "ok".write(to: docs.appendingPathComponent("done"), atomically: true, encoding: .utf8)
        }
        return true
    }
}
UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(D.self))
