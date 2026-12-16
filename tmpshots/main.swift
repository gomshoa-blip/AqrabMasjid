import SwiftUI
import AppKit
import CoreText
CTFontManagerRegisterFontsForURL(URL(fileURLWithPath: "ios/AqrabMasjid/Tajawal-Bold.ttf") as CFURL, .process, nil)
func at(_ h: Int, _ m: Int) -> Date { Calendar.current.date(bySettingHour: h, minute: m, second: 0, of: Date())! }
struct C<V: View>: View { let s: CGFloat; let v: V
  var body: some View { ZStack { Circle().fill(.white.opacity(0.2)); v }.frame(width: s, height: s) } }
struct Row: View { let h: CGFloat; let w: CGFloat
  var body: some View { VStack(spacing: 14) {
    HStack(spacing: 10) { C(s: h, v: LockButton(title: "الإذاعة") { Image(systemName: "play.fill").font(.system(size: 22, weight: .bold)) })
      C(s: h, v: LockButton(title: "أقرب مسجد") { MosqueIcon() })
      LockNext(name: "الفجر", time: at(5,7), label: "متبقي على الأذان", until: Date().addingTimeInterval(29214)).frame(width: w, height: h) }
    HStack(spacing: 10) { C(s: h, v: LockButton(title: "القبلة") { Image(systemName: "location.north.fill").font(.system(size: 22, weight: .bold)) })
      C(s: h, v: LockNextCircle(name: "المغرب", time: at(17,9)))
      LockDay(items: [.init(name:"الفجر",time:at(5,7)),.init(name:"الجمعة",time:at(11,49)),.init(name:"العصر",time:at(14,48)),.init(name:"المغرب",time:at(17,9)),.init(name:"العشاء",time:at(18,39))], next: 3).frame(width: w, height: h) }
    HStack(spacing: 10) { C(s: h, v: LockNextCircle(name: "الإقامة", time: at(12,9)))
      LockNext(name: "إقامة الظهر", time: at(12,9), label: "تقام الصلاة بعد", until: Date().addingTimeInterval(1140)).frame(width: w, height: h) }
  } } }
MainActor.assumeIsolated {
  _ = NSApplication.shared
  let v = NSHostingView(rootView: VStack(spacing: 30) { Row(h: 76, w: 172); Row(h: 58, w: 138) }.padding(20).foregroundColor(.white).background(Color(red:0.1,green:0.1,blue:0.17)))
  v.frame = CGRect(origin: .zero, size: v.fittingSize)
  let win = NSWindow(contentRect: v.frame, styleMask: .borderless, backing: .buffered, defer: false)
  win.contentView = v; v.layoutSubtreeIfNeeded(); RunLoop.main.run(until: Date().addingTimeInterval(1))
  let w = Int(v.bounds.width), h = Int(v.bounds.height)
  let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: w * 3, pixelsHigh: h * 3, bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
  rep.size = v.bounds.size
  v.cacheDisplay(in: v.bounds, to: rep)
  try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: "shots.png"))
}
