import Foundation
import CoreLocation

/// Google Maps link to a mosque (plain directions, no extra stops).
enum Trip {
    static func googleURL(mosqueLat lat: Double, lng: Double, here: CLLocation? = nil) -> URL? {
        URL(string: "comgooglemaps://?daddr=\(lat),\(lng)&directionsmode=driving")
    }
}
