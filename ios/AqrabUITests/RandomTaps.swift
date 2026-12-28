import XCTest
/// Test only, not for merge: random taps and swipes, and fast mic on/off.
final class RandomTaps: XCTestCase {
    struct Rng: RandomNumberGenerator { var s: UInt64; mutating func next() -> UInt64 { s = s &* 6364136223846793005 &+ 1442695040888963407; return (s >> 33) ^ (s << 31) } }
    let sb = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    func allow() {
        for _ in 0..<6 {
            let a = sb.alerts.firstMatch
            guard a.waitForExistence(timeout: 2) else { return }
            let good = ["Allow While Using App", "Allow", "OK", "السماح أثناء استخدام التطبيق", "السماح", "موافق", "حسنًا"]
            let b = good.lazy.map { a.buttons[$0] }.first { $0.exists } ?? a.buttons.element(boundBy: max(0, a.buttons.count - 1))
            b.tap()
        }
    }
    override func setUp() { continueAfterFailure = true }
    func run(_ path: String, seed: UInt64, taps: Int) {
        let app = XCUIApplication(); app.launchArguments = ["-openPath", path]; app.launch(); sleep(8); allow()
        var g = Rng(s: seed); var died = 0; let t0 = Date()
        for i in 0..<taps {
            if Date().timeIntervalSince(t0) > 420 { break }
            if i % 15 == 0, sb.alerts.firstMatch.exists { allow() }
            if app.state == .notRunning { died += 1; print("UITEST DIED \(path) seed \(seed) at \(i)"); app.launch(); sleep(6) }
            else if app.state != .runningForeground { app.activate(); sleep(1) }
            let p = app.coordinate(withNormalizedOffset: CGVector(dx: Double.random(in: 0.04...0.96, using: &g), dy: Double.random(in: 0.06...0.95, using: &g)))
            if Int.random(in: 0..<10, using: &g) < 7 { p.tap() } else {
                p.press(forDuration: 0.03, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: Double.random(in: 0.1...0.9, using: &g)))) }
        }
        print("UITEST DONE \(path) seed \(seed) died \(died)")
        XCTAssertEqual(died, 0)
    }
    func test1Main() { run("/", seed: 11, taps: 250) }
    func test2Main() { run("/", seed: 77, taps: 250) }
    func test3Quran() { run("/quran/", seed: 5, taps: 200) }
    func test4Baqiyat() { run("/baqiyat/", seed: 9, taps: 150) }
    func test5Mic() {
        let app = XCUIApplication(); app.launchArguments = ["-openPath", "/baqiyat/"]; app.launch(); sleep(10); allow()
        let all = app.webViews.descendants(matching: .button).allElementsBoundByIndex.map(\.label); print("UITEST buttons", all.prefix(25))
        let m = app.webViews.descendants(matching: .button).matching(NSPredicate(format: "label CONTAINS 'مايك' OR label CONTAINS[c] 'mic'")).firstMatch
        guard m.exists else { print("UITEST no mic button"); return }
        for i in 0..<16 { if m.isHittable { m.tap() }; if i < 2 { allow() }; if i % 3 == 0 { usleep(300_000) } }
        sleep(3); print("UITEST MIC state \(app.state == .runningForeground ? "OK" : "DIED")"); XCTAssertEqual(app.state, .runningForeground)
        XCUIDevice.shared.press(.home); sleep(3); app.activate(); sleep(3)
        print("UITEST MIC back \(app.state == .runningForeground ? "OK" : "DIED")")
    }
}
