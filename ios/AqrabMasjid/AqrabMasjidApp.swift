import SwiftUI
import UIKit
import UserNotifications
import BackgroundTasks

@main
struct AqrabMasjidApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

    var body: some Scene {
        WindowGroup {
            // Same screens as the site and Android: the full site inside the app + native alerts
            SiteShell()
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        Shared.migrate()
        WatchLink.shared.start()
        #if DEBUG
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { Self.ownTest() }
        #endif
        WidgetSync.reload(force: true)
        QuickActions.update(lang: nil)
        // Daily background refresh: renew prayer alerts even if the app is not opened
        BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.refreshID, using: nil) { task in
            Self.planRefresh()
            let job = Task { if await UqSync.run() { WidgetSync.reload(force: true) }; await Alerts.reschedule(nearest: nil); task.setTaskCompleted(success: true) }
            task.expirationHandler = { job.cancel(); task.setTaskCompleted(success: false) }
        }
        Self.planRefresh()
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "carTest") { Task { @MainActor in let t = CarPlaySceneDelegate(); await t.selfTest() } }
        #endif
        return true
    }

    /// The mushaf page turns sideways with the phone; every other page stays upright.
    private static var sideways = false
    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        Self.sideways ? .allButUpsideDown : .portrait
    }
    @MainActor
    static func allowSideways(_ on: Bool) {
        guard on != sideways else { return }
        sideways = on
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            for w in scene.windows { w.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations() }
            // Leaving the mushaf with the phone sideways: turn the screen back upright
            if !on { scene.requestGeometryUpdate(.iOS(interfaceOrientations: .portrait)) { _ in } }
        }
    }

    #if DEBUG
    /// Tests: -ownTest /path/file cuts and converts a sound like the Files picker does.
    static func ownTest() {
        guard let p = UserDefaults.standard.string(forKey: "ownTest") else { return }
        let r = try? OwnSound.convert(URL(fileURLWithPath: p), to: "own_test.caf")
        print("OWN", r.map { String(format: "%.1f cut=%@", $0.secs, $0.cut ? "yes" : "no") } ?? "refused",
              "plays=\(r != nil && FlipStop.shared.play("own_test.caf"))"); fflush(stdout)
        if r == nil { print("OWN left-over", OwnSound.file("own_test.caf") != nil); fflush(stdout) }
    }
    #endif

    static let refreshID = "com.aqrabmasjid.refresh"
    static func planRefresh() {
        let r = BGAppRefreshTaskRequest(identifier: refreshID)
        r.earliestBeginDate = Date().addingTimeInterval(12 * 3600)
        try? BGTaskScheduler.shared.submit(r)
    }


    /// App-icon menu: a tap that opens the app from closed, and the scene delegate for later taps.
    func application(_ application: UIApplication, configurationForConnecting connectingSceneSession: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        // CarPlay screen in the car: radio list + Now Playing
        if connectingSceneSession.role == .carTemplateApplication {
            let car = UISceneConfiguration(name: "CarPlay", sessionRole: connectingSceneSession.role)
            car.delegateClass = CarPlaySceneDelegate.self
            return car
        }
        if let item = options.shortcutItem { QuickActions.handle(item) }
        let c = UISceneConfiguration(name: nil, sessionRole: connectingSceneSession.role)
        c.delegateClass = SceneDelegate.self
        return c
    }

    /// Show the alert (with sound) even when the app is open.
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        // Only the newest alert stays (iPhone lets us remove old ones only while the app is running)
        let newest = notification.request.identifier
        center.getDeliveredNotifications { old in
            center.removeDeliveredNotifications(withIdentifiers: old.map(\.request.identifier).filter { $0 != newest })
        }
        // Prayer alert with the app open: we play the sound ourselves, so turning the phone face down can stop it
        if let snd = notification.request.content.userInfo["snd"] as? String, FlipStop.shared.play(snd) {
            completionHandler([.banner, .list]); return
        }
        completionHandler([.banner, .sound, .list])
    }

    /// Tap on an alert that says «اضغط لأقرب مسجد»: Google Maps searches mosques near the phone.
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let toMaps = response.actionIdentifier == UNNotificationDefaultActionIdentifier
            && response.notification.request.content.userInfo["go"] as? String == "mosque"
        center.removeAllDeliveredNotifications()   // one alert tapped: clear the older ones too
        Ga.ev("alert", toMaps ? "mosque" : "notification", "tap")
        completionHandler()
        // Adhkar alert: open its adhkar page (after the main page is ready)
        if response.actionIdentifier == UNNotificationDefaultActionIdentifier,
           let g = response.notification.request.content.userInfo["go"] as? String, g.hasPrefix("dk:") {
            DispatchQueue.main.async {
                QuickActions.pending = g
                NotificationCenter.default.post(name: QuickActions.didRequest, object: nil)
            }
            return
        }
        guard toMaps else { return }
        Task { @MainActor in
            // Another app can be opened only when ours is on the screen (wait up to 5 s)
            for _ in 0..<50 where UIApplication.shared.applicationState != .active {
                try? await Task.sleep(nanoseconds: 100_000_000)
            }
            _ = await NearestGo.go(walk: false)
        }
    }
}
