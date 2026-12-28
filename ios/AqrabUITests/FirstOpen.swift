import XCTest
final class FirstOpen: XCTestCase {
    func testAllow() {
        let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard"), app = XCUIApplication(); app.launch()
        for _ in 0..<8 { let a = sb.alerts.firstMatch; guard a.waitForExistence(timeout: 8) else { break }
            print("UITEST ASK", a.staticTexts.allElementsBoundByIndex.map(\.label), a.buttons.allElementsBoundByIndex.map(\.label))
            let b = ["Allow While Using App", "Allow", "OK"].lazy.map { a.buttons[$0] }.first { $0.exists } ?? a.buttons.element(boundBy: a.buttons.count - 1); b.tap(); sleep(1) }
        sleep(8); print("UITEST first open", app.state == .runningForeground ? "OK" : "DIED")
        for _ in 0..<12 { XCUIDevice.shared.press(.home); usleep(700_000); app.activate(); usleep(700_000) }
        print("UITEST in-out x12", app.state == .runningForeground ? "OK" : "DIED"); XCTAssertEqual(app.state, .runningForeground)
    }
    func testMic() {
        let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard"), app = XCUIApplication()
        app.launchArguments = ["-openPath", "/baqiyat/", "-td", "20", "-tdmic", "YES"]; app.launch()
        for _ in 0..<12 { let a = sb.alerts.firstMatch; guard a.waitForExistence(timeout: 6) else { continue }
            print("UITEST ASK", a.staticTexts.allElementsBoundByIndex.map(\.label)); let b = ["Allow While Using App", "Allow", "OK"].lazy.map { a.buttons[$0] }.first { $0.exists } ?? a.buttons.element(boundBy: a.buttons.count - 1); b.tap(); sleep(1) }
        print("UITEST mic", app.state == .runningForeground ? "OK" : "DIED") }
}
