import SwiftUI
import UIKit
import UserNotifications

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
        // Plain beeps, minutes before adhan etc. are set from the site settings (AppBridge)
        return true
    }

    /// Show the alert (with sound) even when the app is open.
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        // App open: we play the sound ourselves so turning the phone face down stops it
        let file = notification.request.content.userInfo["snd"] as? String ?? ""
        if file.isEmpty {
            completionHandler([.banner, .sound, .list])
        } else {
            AlertPlayer.shared.play(file)
            completionHandler([.banner, .list])
        }
    }
}
