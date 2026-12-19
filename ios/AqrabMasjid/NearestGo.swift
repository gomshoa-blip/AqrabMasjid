import UIKit
import CoreLocation

/// Widget buttons: car / walk go to the nearest mosque from where you are NOW
/// (the mosque saved in the widget can be from an old place).
@MainActor
enum NearestGo {
    /// Returns a message to show, or nil when the map was opened.
    /// Only a FRESH location is used. An old saved place (another city) sent users
    /// on a 2-hour route, so without a fresh fix we let Google Maps search near the phone.
    /// Free way: Google Maps searches «مسجد» near the phone (Google knows far more mosques
    /// than the free map; a mosque missing there sent a user 2.9 km away).
    static func go(walk: Bool) async -> String? {
        // Center the search on where the phone is NOW, so Google does not search
        // around the last place seen in its map (a user was sent to another city)
        // 14 Dec 2026: fast open — a place from the last 2 min is used at once (no GPS wait);
        // otherwise wait at most 2 s, then open Google Maps anyway (it finds the phone itself)
        if let quick = OneShotLocation.fresh(CLLocationManager().location, maxAge: 120) {
            searchNearby(at: quick)
            return nil
        }
        let here = await OneShotLocation().get(timeout: 2)
        searchNearby(at: here)
        return nil
    }

    /// Go straight only when really close. A far "nearest" means our map is missing
    /// the nearer mosque (user inside مسجد عقيل got 2.9 km) - Google Maps knows it.
    static let walkKm = 0.8
    static let carKm = 1.5

    /// Google Maps (or Apple Maps) searches «مسجد» around the phone's own location.
    static func searchNearby(at here: (lat: Double, lng: Double)? = nil) {
        let q = "مسجد".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? ""
        let c = here.map { "&center=\($0.lat),\($0.lng)&zoom=16" } ?? ""
        let g = URL(string: "comgooglemaps://?q=\(q)\(c)")!
        if UIApplication.shared.canOpenURL(g) { UIApplication.shared.open(g); return }
        let a = here.map { "&sll=\($0.lat),\($0.lng)&z=16" } ?? ""
        UIApplication.shared.open(URL(string: "maps://?q=\(q)\(a)")!)
    }

    /// Google Maps if it is on the phone, else Apple Maps.
    static func open(lat: Double, lng: Double, walk: Bool) {
        let g = Trip.googleURL(mosqueLat: lat, lng: lng) ?? URL(string: "comgooglemaps://?daddr=\(lat),\(lng)")!
        if UIApplication.shared.canOpenURL(g) { UIApplication.shared.open(g); return }
        UIApplication.shared.open(URL(string: "maps://?daddr=\(lat),\(lng)")!)
    }

    /// Keep the widget's nearest mosque fresh when the app learns a new place.
    static func refreshInBackground(lat: Double, lng: Double) {
        Task {
            if await Nearest.refresh(lat: lat, lng: lng) != nil { WidgetSync.reload(force: true) }
        }
    }
}

/// One fresh location, waiting at most `timeout` seconds.
@MainActor
final class OneShotLocation: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var cont: CheckedContinuation<(lat: Double, lng: Double)?, Never>?
    private var me: OneShotLocation?

    func get(timeout: Double = 8) async -> (lat: Double, lng: Double)? {
        let s = manager.authorizationStatus
        guard s == .authorizedWhenInUse || s == .authorizedAlways else { return nil }
        return await withCheckedContinuation { c in
            cont = c
            me = self
            manager.delegate = self
            manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
            manager.requestLocation()
            DispatchQueue.main.asyncAfter(deadline: .now() + timeout) { [weak self] in
                guard let self else { return }
                self.finish(OneShotLocation.fresh(self.manager.location))
            }
        }
    }

    /// Only a location from the last 5 minutes. Older ones can be from another city.
    nonisolated static func fresh(_ l: CLLocation?, maxAge: Double = 300) -> (lat: Double, lng: Double)? {
        guard let l, l.horizontalAccuracy >= 0, -l.timestamp.timeIntervalSinceNow < maxAge else { return nil }
        return (lat: l.coordinate.latitude, lng: l.coordinate.longitude)
    }

    private func finish(_ v: (lat: Double, lng: Double)?) {
        guard let c = cont else { return }
        cont = nil
        me = nil
        c.resume(returning: v)
    }

    nonisolated func locationManager(_ m: CLLocationManager, didUpdateLocations locs: [CLLocation]) {
        // An old cached point: keep waiting for a new one
        guard let c = OneShotLocation.fresh(locs.last) else { return }
        Task { @MainActor in self.finish(c) }
    }

    nonisolated func locationManager(_ m: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor in self.finish(OneShotLocation.fresh(self.manager.location)) }
    }
}
