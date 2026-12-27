import StoreKit
import UIKit

/// Apple's own "rate this app" window, at a calm moment.
/// Apple decides if it really shows (at most 3 times a year, never in TestFlight builds).
@MainActor
enum RatePrompt {
    private static let needDays = 4          // days the app was opened before the first ask
    private static let gapDays = 90.0        // days between two asks
    private static var d: UserDefaults { .standard }
    private static var wait: Task<Void, Never>?

    /// Call each time the app comes on the screen. Counts one time per day.
    static func opened(isCalm: @escaping @MainActor () -> Bool) {
        let c = Calendar(identifier: .gregorian).dateComponents([.year, .month, .day], from: Date())
        let today = "\(c.year ?? 0)-\(c.month ?? 0)-\(c.day ?? 0)"
        if d.string(forKey: "rate_day") != today {
            d.set(today, forKey: "rate_day")
            d.set(d.integer(forKey: "rate_days") + 1, forKey: "rate_days")
        }
        wait?.cancel()
        let upd = UpdatePrompt.due
        guard upd || due else { return }
        // Give the user time to see the prayer time first
        wait = Task {
            // One message at a time: «يوجد تحديث جديد» first; with no update, the rating as before
            if upd {
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                guard !Task.isCancelled, !nearPrayer, !carOn, isCalm() else { return }
                let new = await UpdatePrompt.hasNew()
                guard !Task.isCancelled, isCalm(), let scene = activeScene else { return }
                if new { UpdatePrompt.show(in: scene); return }
                guard due else { return }
            }
            try? await Task.sleep(nanoseconds: upd ? 10_000_000_000 : 15_000_000_000)
            guard !Task.isCancelled, due, !nearPrayer, !carOn, isCalm(), let scene = activeScene else { return }
            d.set(Date().timeIntervalSince1970, forKey: "rate_last")
            AppStore.requestReview(in: scene)
        }
    }

    /// The app left the screen: do not ask.
    static func closed() { wait?.cancel() }

    private static var due: Bool {
        d.integer(forKey: "rate_days") >= needDays
            && Date().timeIntervalSince1970 - d.double(forKey: "rate_last") > gapDays * 86400
    }

    /// From 15 min before the adhan to 15 min after the iqama.
    private static var nearPrayer: Bool {
        let now = Date().timeIntervalSince1970 * 1000, m = 15.0 * 60_000
        return Shared.siteTimes.contains { now > $0.a - m && now < max($0.a, $0.i) + m }
    }

    private static var carOn: Bool {
        UIApplication.shared.connectedScenes.contains { $0.session.role == .carTemplateApplication }
    }

    private static var activeScene: UIWindowScene? {
        UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first { $0.activationState == .foregroundActive }
    }
}
