import SwiftUI
import WidgetKit
import UIKit

func day(_ h: Int, _ m: Int, _ add: Int = 0) -> Date {
    var c = Calendar.current; c.timeZone = .current
    return c.date(byAdding: .day, value: add, to: c.date(bySettingHour: h, minute: m, second: 0, of: Date())!)!
}
// Real Riyadh times, moved so that the wanted prayer is `mins` away
func state(_ idx: Int, _ mins: Double, after: Bool = false, friday: Bool = false) -> WidgetState {
    let raw: [(Prayer, Int, Int, Int)] = [(.fajr,5,13,25),(.dhuhr,11,56,20),(.asr,14,55,20),(.maghrib,17,14,10),(.isha,18,44,20)]   // Riyadh 29 Dec 2026, as shown in the app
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
        let temps = ["16°C","24°C","26°C","25°C","21°C"]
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
        _ = nowH; _ = sizes; _ = sts
        let st = state(1, 0), m = CGSize(width: 364, height: 170), l = CGSize(width: 364, height: 382)
        let p = PrayerEntry(date: Date(), state: st), n = NearEntry(date: Date(), state: st, mosque: nil)
        let page = AnyView(VStack(spacing: 20) { card(NearBody(family: .systemLarge, entry: n), l); card(DayBody(family: .systemMedium, entry: p), m) }
            .frame(width: 400, height: 620).background(Color(red: 1, green: 0, blue: 1)).environment(\.layoutDirection, .leftToRight))
        _ = idx
        let z = CGSize(width: 400, height: 620)
        let h = UIHostingController(rootView: page.ignoresSafeArea())
        window!.frame = CGRect(origin: .zero, size: z); window!.rootViewController = h; h.view.frame = window!.bounds; window!.makeKeyAndVisible()
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        for i in 0..<7 { DispatchQueue.main.asyncAfter(deadline: .now() + 3 + Double(i)) {
            let f = UIGraphicsImageRendererFormat(); f.scale = 4
            let img = UIGraphicsImageRenderer(size: z, format: f).image { _ in h.view.drawHierarchy(in: CGRect(origin: .zero, size: z), afterScreenUpdates: true) }
            try? img.pngData()!.write(to: dir.appendingPathComponent("w\(i).png"))
            if i == 6 { try? "ok".write(to: dir.appendingPathComponent("done"), atomically: true, encoding: .utf8) }
        } }
        return true
    }
}
UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(D.self))
