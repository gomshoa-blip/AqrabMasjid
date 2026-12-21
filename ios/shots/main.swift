import SwiftUI
import WidgetKit
import UIKit

func day(_ h: Int, _ m: Int, _ add: Int = 0) -> Date {
    var c = Calendar.current; c.timeZone = .current
    return c.date(byAdding: .day, value: add, to: c.date(bySettingHour: h, minute: m, second: 0, of: Date())!)!
}
// Real Riyadh times, moved so that the wanted prayer is `mins` away
func state(_ idx: Int, _ mins: Double, after: Bool = false, friday: Bool = false) -> WidgetState {
    let raw: [(Prayer, Int, Int, Int)] = [(.fajr,5,10,25),(.dhuhr,11,52,40),(.asr,14,50,20),(.maghrib,17,10,10),(.isha,18,40,20)]
    let list = raw.map { PrayerTime(prayer: $0.0, adhan: day($0.1,$0.2), iqama: day($0.1,$0.2).addingTimeInterval(Double($0.3)*60)) }
    let t = list[idx]
    // countdown target only: shown times stay real in the table
    let a = after ? t.adhan : t.adhan
    _ = mins
    return WidgetState(name: friday ? "الجمعة" : t.prayer.ar, adhan: a, iqama: t.iqama, jumuah: friday, phase: after ? .after : .normal,
                       today: list, nextIndex: idx, dayList: list, dayIndex: idx)
}
final class D: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    func application(_ a: UIApplication, didFinishLaunchingWithOptions o: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        let temps = ["5°C","14°C","15°C","14°C","13°C"]
        Shared.siteTimes = zip(state(0,0).today, temps).map { .init(k: $0.prayer.rawValue, a: $0.adhan.timeIntervalSince1970*1000, i: $0.iqama.timeIntervalSince1970*1000, w: $1) }
        window = UIWindow(frame: UIScreen.main.bounds)
        // simulator clock is set to 01:00 by the workflow through TZ, so Fajr is hours away
        let sizes: [(String, CGSize, CGSize, CGSize)] = [("se", .init(width:148,height:148), .init(width:321,height:148), .init(width:321,height:324)),
                     ("std", .init(width:158,height:158), .init(width:338,height:158), .init(width:338,height:354)),
                     ("max", .init(width:170,height:170), .init(width:364,height:170), .init(width:364,height:382))]
        let nowH = Calendar.current.component(.hour, from: Date())
        let idx = [5,11,14,17,18].firstIndex { $0 > nowH } ?? 4
        let sts = [("a", state(idx, 0)), ("b", state(3, 0, after: true)), ("c", state(1, 0, friday: true))]
        let bg = LinearGradient(colors: [Color(red: 10/255, green: 74/255, blue: 55/255), Color(red: 0.03, green: 0.20, blue: 0.15)], startPoint: .topLeading, endPoint: .bottomTrailing)
        func card<V: View>(_ v: V, _ z: CGSize) -> AnyView { AnyView(v.frame(width: z.width, height: z.height).background(bg).clipShape(RoundedRectangle(cornerRadius: 24))) }
        var pages: [(String, AnyView)] = []
        for (sn, s, m, l) in sizes { for (tn, st) in sts {
            if tn != "a" && sn != "std" { continue }
            let p = PrayerEntry(date: Date(), state: st), n = NearEntry(date: Date(), state: st, mosque: nil)
            pages.append(("\(sn)_\(tn)", AnyView(HStack(alignment: .top, spacing: 12) {
                VStack(spacing: 12) { card(NearBody(family: .systemMedium, entry: n), m); card(NearBody(family: .systemLarge, entry: n), l) }
                VStack(spacing: 12) { card(HomeBody(family: .systemMedium, entry: p), m); card(HomeBody(family: .systemLarge, entry: p), l) }
                VStack(spacing: 12) { card(DayBody(family: .systemMedium, entry: p), m); card(DayBody(family: .systemLarge, entry: p), l) }
                card(HomeBody(family: .systemSmall, entry: p), s)
            }.padding(12).background(Color(white: 0.93)).environment(\.layoutDirection, .leftToRight))))
        } }
        func go(_ i: Int) {
            guard i < pages.count else { print("DONE"); try? "ok".write(to: FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("done"), atomically: true, encoding: .utf8); return }
            let h = UIHostingController(rootView: pages[i].1.ignoresSafeArea())
            let z = CGSize(width: 1330, height: 600)
            window!.frame = CGRect(origin: .zero, size: z); window!.rootViewController = h; h.view.frame = window!.bounds; window!.makeKeyAndVisible()
            DispatchQueue.main.asyncAfter(deadline: .now() + 2) {
                let f = UIGraphicsImageRendererFormat(); f.scale = 2
                let img = UIGraphicsImageRenderer(size: z, format: f).image { _ in h.view.drawHierarchy(in: CGRect(origin: .zero, size: z), afterScreenUpdates: true) }
                try? img.pngData()!.write(to: FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent(pages[i].0 + ".png"))
                go(i + 1)
            }
        }
        go(0); return true
    }
}
UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(D.self))
