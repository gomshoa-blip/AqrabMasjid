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
        return true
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
}
