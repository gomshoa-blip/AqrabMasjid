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
        WidgetSync.reload(force: true)
        QuickActions.update(lang: nil)
        // Daily background refresh: renew prayer alerts even if the app is not opened
        BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.refreshID, using: nil) { task in
            Self.planRefresh()
            let job = Task { await Alerts.reschedule(nearest: nil); task.setTaskCompleted(success: true) }
            task.expirationHandler = { job.cancel(); task.setTaskCompleted(success: false) }
        }
        Self.planRefresh()
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "carTest") { Task { @MainActor in let t = CarPlaySceneDelegate(); await t.selfTest() } }
        #endif
        NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { _ in
            Self.planMissYou()
        }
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

    /// «اشتقنا لك»: a gentle reminder if the app is not opened for 5 days (moved forward on every open).
    static func planMissYou() {
        let c = UNUserNotificationCenter.current()
        c.removePendingNotificationRequests(withIdentifiers: ["miss_you"])
        let ar = (UserDefaults.standard.string(forKey: "lang") ?? Locale.preferredLanguages.first ?? "ar").hasPrefix("en") == false
        let n = UNMutableNotificationContent()
        n.title = ar ? "اشتقنا لك 🤍" : "We miss you 🤍"
        n.body = ar ? "افتح «أقرب مسجد» لترى الصلاة القادمة وأقرب مسجد منك." : "Open Aqrab Masjid to see the next prayer and the nearest mosque."
        n.sound = .default
        let t = UNTimeIntervalNotificationTrigger(timeInterval: 5 * 24 * 3600, repeats: false)
        c.add(UNNotificationRequest(identifier: "miss_you", content: n, trigger: t))
    }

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
        completionHandler([.banner, .sound, .list])
    }

    /// Tap on an alert that says «اضغط لأقرب مسجد»: Google Maps searches mosques near the phone.
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let toMaps = response.actionIdentifier == UNNotificationDefaultActionIdentifier
            && response.notification.request.content.userInfo["go"] as? String == "mosque"
        completionHandler()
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
