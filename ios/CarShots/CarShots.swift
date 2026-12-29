import XCTest

/// Opens the app on the simulator's car screen (TEMP branch: pictures only, never merged).
final class CarShots: XCTestCase {
    func testOpen() {
        let home = XCUIApplication(bundleIdentifier: "com.apple.CarPlayApp")
        print("CARUI state \(home.state.rawValue) screens \(XCUIScreen.screens.count)")
        print("CARUI tree \(home.debugDescription.prefix(9000))")
        for n in 0..<4 {
            let icon = home.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'أقرب' OR label CONTAINS 'AqrabMasjid' OR identifier CONTAINS 'aqrabmasjid'")).firstMatch
            if icon.waitForExistence(timeout: 10) {
                print("CARUI icon \(icon.debugDescription.prefix(300)) frame \(icon.frame) hittable \(icon.isHittable)")
                if n % 2 == 0 { icon.tap() } else { icon.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).tap() }
                sleep(6)
            } else { print("CARUI no icon, swipe"); home.swipeLeft(); sleep(2) }
            let host = XCUIApplication(bundleIdentifier: "com.apple.CarPlayTemplateUIHost")
            print("CARUI try \(n) host \(host.state.rawValue) app \(XCUIApplication(bundleIdentifier: "com.aqrabmasjid.app").state.rawValue)")
            if host.state == .runningForeground { print("CARUI host tree \(host.debugDescription.prefix(4000))"); break }
        }
        sleep(110)   // the app turns its own tabs; the pictures are taken from outside
    }
}
