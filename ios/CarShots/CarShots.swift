import XCTest

/// Opens the app on the simulator's car screen (TEMP branch: pictures only, never merged).
final class CarShots: XCTestCase {
    func testOpen() {
        continueAfterFailure = true
        for id in ["com.apple.CarPlayApp", "com.apple.CarPlay", "com.apple.CarPlayTemplateUIHost", "com.apple.CarPlaySplashScreen", "com.apple.springboard", "com.aqrabmasjid.app"] {
            print("CARUI \(id) state \(XCUIApplication(bundleIdentifier: id).state.rawValue)")
        }
        print("CARUI screens \(XCUIScreen.screens.count)")
        for id in ["com.apple.CarPlayApp", "com.apple.CarPlay", "com.apple.springboard"] {
            let home = XCUIApplication(bundleIdentifier: id)
            guard home.state.rawValue >= 2 else { continue }
            print("CARUI tree \(id) \(home.debugDescription.prefix(12000))")
            if id == "com.apple.springboard" { continue }
            let icon = home.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'أقرب' OR label CONTAINS 'Aqrab' OR label CONTAINS 'AqrabMasjid' OR identifier CONTAINS 'aqrabmasjid'")).firstMatch
            for n in 0..<3 {
                guard icon.waitForExistence(timeout: 8) else { print("CARUI no icon, swipe"); home.swipeLeft(); sleep(2); continue }
                print("CARUI icon frame \(icon.frame) hittable \(icon.isHittable)")
                if n != 1 && icon.isHittable { icon.tap() } else { icon.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).tap() }
                sleep(6)
                if XCUIApplication(bundleIdentifier: "com.aqrabmasjid.app").state.rawValue >= 2 { break }
                let host = XCUIApplication(bundleIdentifier: "com.apple.CarPlayTemplateUIHost")
                print("CARUI try \(n) host \(host.state.rawValue) app \(XCUIApplication(bundleIdentifier: "com.aqrabmasjid.app").state.rawValue)")
                if host.state == .runningForeground { print("CARUI opened"); break }
            }
            break
        }
        sleep(110)   // the app turns its own tabs; the pictures are taken from outside
    }
}
