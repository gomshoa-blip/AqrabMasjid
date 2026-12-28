import XCTest
/// Test only, not for merge: first open, then a picture of each card on the main screen, and the mic after going to the background.
final class RandomTaps: XCTestCase {
    let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    func allow() {
        for _ in 0..<5 { let a = sb.alerts.firstMatch; guard a.waitForExistence(timeout: 3) else { return }
            let b = ["Allow While Using App", "Allow", "OK"].lazy.map { a.buttons[$0] }.first { $0.exists } ?? a.buttons.element(boundBy: max(0, a.buttons.count - 1)); b.tap() }
    }
    var n = 30
    func snap(_ s: String) { n += 1; let f = "/tmp/uishots/\(n)_\(s).png"; try? FileManager.default.createDirectory(atPath: "/tmp/uishots", withIntermediateDirectories: true)
        do { try XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: f)) } catch { print("UITEST snap", error) } }
    func tapText(_ app: XCUIApplication, _ s: String) -> Bool {
        let e = app.webViews.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", s)).allElementsBoundByIndex.first { $0.isHittable }
        guard let e else { print("UITEST not found \(s)"); return false }; e.tap(); sleep(3); return true }
    func test1Cards() {
        continueAfterFailure = true
        let app = XCUIApplication(); app.launch(); sleep(10); allow(); snap("language")
        _ = tapText(app, "العربية"); if !tapText(app, "ابدأ") { _ = tapText(app, "Start") }; sleep(3); allow(); snap("card")
        for _ in 0..<6 { if !tapText(app, "التالي") { break } }; snap("guide"); _ = tapText(app, "ابدأ"); sleep(3); allow(); snap("main")
        _ = tapText(app, "كل الخدمات"); snap("services")
        for c in ["الإذاعات", "أوقات الصلاة", "الأذكار", "التقويم", "تطبيقات ومواقع", "الإعدادات", "تواصل معنا"] {
            app.terminate(); app.launch(); sleep(8); _ = tapText(app, "كل الخدمات")
            for _ in 0..<4 { if app.webViews.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", c)).allElementsBoundByIndex.contains(where: { $0.isHittable }) { break }; app.swipeUp() }
            _ = tapText(app, c); snap("open") ; app.swipeUp(); snap("open2")
            if c == "أوقات الصلاة" { if tapText(app, "تنبيهات الصلاة") { snap("alerts"); app.swipeUp(); snap("alerts2"); app.swipeUp(); snap("alerts3") } }
        }
        print("UITEST cards state \(app.state.rawValue)")
    }
    func test2Mic() {
        let app = XCUIApplication(); app.launchArguments = ["-openPath", "/baqiyat/"]; app.launch(); sleep(10); allow()
        for r in 1...3 { _ = tapText(app, "تشغيل المايك"); allow(); snap("mic\(r)"); XCUIDevice.shared.press(.home); sleep(4); print("UITEST mic \(r) background state \(app.state.rawValue) (1 = closed)"); app.activate(); sleep(6)
            print("UITEST mic \(r) back state \(app.state.rawValue) (4 = open)"); snap("back\(r)"); _ = tapText(app, "إيقاف المايك") }
        XCTAssertEqual(app.state, .runningForeground)
    }
}
