import UIKit
import CoreLocation

/// Widget buttons: car / walk go to the nearest mosque from where you are NOW
/// (the mosque saved in the widget can be from an old place).
@MainActor
enum NearestGo {
    /// Returns a message to show, or nil when the map was opened.
    static func go(walk: Bool) async -> String? {
        let loc = await OneShotLocation().get() ?? Prefs.location
        guard let l = loc else { return "اسمح للتطبيق بمعرفة موقعك ثم حاول مرة ثانية." }
        Prefs.location = l
        var m = Nearest.saved
        if !(m?.isFresh(lat: l.lat, lng: l.lng, maxAge: 1800) ?? false) {
            m = await Nearest.refresh(lat: l.lat, lng: l.lng, force: true)
        }
        WidgetSync.reload(force: true)
        guard let mosque = m else { return "ما قدرنا نجيب المساجد الحين. تأكد من الإنترنت." }
        if mosque.near { return "أنت قريب من المسجد: \(mosque.name)" }
        open(lat: mosque.lat, lng: mosque.lng, walk: walk)
        return nil
    }

    /// Google Maps if it is on the phone, else Apple Maps.
    static func open(lat: Double, lng: Double, walk: Bool) {
        let g = URL(string: "comgooglemaps://?daddr=\(lat),\(lng)&directionsmode=\(walk ? "walking" : "driving")")!
        if UIApplication.shared.canOpenURL(g) { UIApplication.shared.open(g); return }
        UIApplication.shared.open(URL(string: "maps://?daddr=\(lat),\(lng)&dirflg=\(walk ? "w" : "d")")!)
    }

    /// Keep the widget's nearest mosque fresh when the app learns a new place.
    static func refreshInBackground(lat: Double, lng: Double) {
        Task {
            if await Nearest.refresh(lat: lat, lng: lng) != nil { WidgetSync.reload(force: true) }
        }
    }
}

/// One fresh location, waiting at most 8 seconds.
@MainActor
final class OneShotLocation: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var cont: CheckedContinuation<(lat: Double, lng: Double)?, Never>?
    private var me: OneShotLocation?

    func get() async -> (lat: Double, lng: Double)? {
        let s = manager.authorizationStatus
        guard s == .authorizedWhenInUse || s == .authorizedAlways else { return nil }
        return await withCheckedContinuation { c in
            cont = c
            me = self
            manager.delegate = self
            manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
            manager.requestLocation()
            DispatchQueue.main.asyncAfter(deadline: .now() + 8) { [weak self] in
                guard let self else { return }
                let l = self.manager.location?.coordinate
                self.finish(l.map { (lat: $0.latitude, lng: $0.longitude) })
            }
        }
    }

    private func finish(_ v: (lat: Double, lng: Double)?) {
        guard let c = cont else { return }
        cont = nil
        me = nil
        c.resume(returning: v)
    }

    nonisolated func locationManager(_ m: CLLocationManager, didUpdateLocations locs: [CLLocation]) {
        guard let c = locs.last?.coordinate else { return }
        Task { @MainActor in self.finish((lat: c.latitude, lng: c.longitude)) }
    }

    nonisolated func locationManager(_ m: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor in
            let l = self.manager.location?.coordinate
            self.finish(l.map { (lat: $0.latitude, lng: $0.longitude) })
        }
    }
}
