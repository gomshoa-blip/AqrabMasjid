import SwiftUI
import MapKit
import CoreLocation

/// «رحلتي»: the place the user drives to (home, work or any place).
/// Google Maps does not let other apps add a stop to a running trip, so a mosque tap opens
/// ONE new trip: mosque first, then this place. After the prayer Google Maps goes on by itself.
enum Trip {
    struct Place: Codable { var name: String; var lat: Double; var lng: Double }

    private static let d = UserDefaults.standard
    private static let keep: TimeInterval = 6 * 3600   // forgotten after 6 hours

    private static func read(_ k: String) -> Place? {
        guard let data = d.data(forKey: "trip_" + k) else { return nil }
        return try? JSONDecoder().decode(Place.self, from: data)
    }
    private static func write(_ k: String, _ p: Place) {
        d.set(try? JSONEncoder().encode(p), forKey: "trip_" + k)
    }

    static var home: Place? { read("home") }
    static var work: Place? { read("work") }
    static func saveHome(_ p: Place) { write("home", p) }
    static func saveWork(_ p: Place) { write("work", p) }

    /// The trip now, or nil (none, too old, or we are already there).
    static func current(near here: CLLocation? = nil) -> Place? {
        let t = d.double(forKey: "trip_t")
        guard t > 0, Date().timeIntervalSince1970 - t < keep, let p = read("now") else { return nil }
        if let h = here, h.distance(from: CLLocation(latitude: p.lat, longitude: p.lng)) < 300 { clear(); return nil }
        return p
    }
    static func start(_ p: Place) { write("now", p); d.set(Date().timeIntervalSince1970, forKey: "trip_t") }
    static func clear() { d.set(0, forKey: "trip_t") }

    /// Google Maps links. With a trip: mosque first, then the trip's place («+to:» = next stop).
    static func googleURL(mosqueLat lat: Double, lng: Double, here: CLLocation? = nil) -> URL? {
        if let t = current(near: here) {
            return URL(string: "comgooglemaps://?daddr=\(lat),\(lng)+to:\(t.lat),\(t.lng)&directionsmode=driving")
        }
        return URL(string: "comgooglemaps://?daddr=\(lat),\(lng)&directionsmode=driving")
    }
    static func googleURL(place p: Place) -> URL? {
        URL(string: "comgooglemaps://?daddr=\(p.lat),\(p.lng)&directionsmode=driving")
    }
    static func appleURL(place p: Place) -> URL? { URL(string: "maps://?daddr=\(p.lat),\(p.lng)&dirflg=d") }

    /// Opens the drive to the place on the phone (Google Maps, else Apple Maps).
    static func go(_ p: Place) {
        start(p)
        if let g = googleURL(place: p), UIApplication.shared.canOpenURL(g) { UIApplication.shared.open(g) }
        else if let a = appleURL(place: p) { UIApplication.shared.open(a) }
    }
}

/// The «رحلتي» screen: home, work, any place.
struct TripSheet: View {
    @Environment(\.dismiss) private var dismiss
    let here: CLLocation?
    @State private var query = ""
    @State private var results: [MKMapItem] = []
    @State private var busy = false
    @State private var notFound = false
    @State private var refresh = 0

    var body: some View {
        NavigationView {
            List {
                Section {
                    Text("ابدأ الرحلة من هنا. وقت الصلاة اختر المسجد: يكون المسجد أولاً، ثم يكمل Google Maps إلى مكانك.")
                        .font(.callout)
                }
                if let t = Trip.current(near: here) {
                    Section("الرحلة الآن") {
                        Text(t.name).bold()
                        Button("إنهاء الرحلة", role: .destructive) { Trip.clear(); refresh += 1 }
                    }
                }
                Section {
                    placeRow("🏠  البيت", Trip.home, save: { Trip.saveHome($0) }, name: "البيت")
                    placeRow("🏢  العمل", Trip.work, save: { Trip.saveWork($0) }, name: "العمل")
                }
                Section("📍 مكان آخر") {
                    HStack {
                        TextField("اسم المكان", text: $query).onSubmit(search)
                        Button(busy ? "…" : "بحث", action: search).disabled(query.isEmpty || busy)
                    }
                    if notFound { Text("لم أجد المكان. جرّب اسماً آخر.").foregroundColor(.secondary) }
                    ForEach(results, id: \.self) { item in
                        Button {
                            let c = item.placemark.coordinate
                            Trip.go(.init(name: item.name ?? query, lat: c.latitude, lng: c.longitude)); dismiss()
                        } label: {
                            VStack(alignment: .leading) {
                                Text(item.name ?? "").bold()
                                Text(item.placemark.title ?? "").font(.caption).foregroundColor(.secondary)
                            }
                        }
                    }
                }
            }
            .id(refresh)
            .navigationTitle("رحلتي")
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("إغلاق") { dismiss() } } }
        }
        .environment(\.layoutDirection, .rightToLeft)
    }

    /// Tap: go there. Not set yet: save the place where the phone is now. Menu: change it.
    @ViewBuilder
    private func placeRow(_ title: String, _ p: Trip.Place?, save: @escaping (Trip.Place) -> Void, name: String) -> some View {
        if let p = p {
            Button { Trip.go(p); dismiss() } label: { Text(title).font(.title3.bold()) }
                .contextMenu {
                    if let h = here { Button("اجعل مكاني الآن هو \(name)") { save(.init(name: name, lat: h.coordinate.latitude, lng: h.coordinate.longitude)); refresh += 1 } }
                    if let c = results.first?.placemark.coordinate { Button("اجعل نتيجة البحث هي \(name)") { save(.init(name: name, lat: c.latitude, lng: c.longitude)); refresh += 1 } }
                }
        } else {
            VStack(alignment: .leading, spacing: 8) {
                Text(title + " (غير محدد)").font(.title3.bold())
                if let h = here {
                    Button("أنا في \(name) الآن: احفظه") { save(.init(name: name, lat: h.coordinate.latitude, lng: h.coordinate.longitude)); refresh += 1 }
                }
                if let c = results.first?.placemark.coordinate {
                    Button("احفظ نتيجة البحث الأولى كـ \(name)") { save(.init(name: name, lat: c.latitude, lng: c.longitude)); refresh += 1 }
                }
            }
        }
    }

    private func search() {
        guard !query.isEmpty else { return }
        busy = true; notFound = false
        let r = MKLocalSearch.Request()
        r.naturalLanguageQuery = query
        if let h = here { r.region = MKCoordinateRegion(center: h.coordinate, latitudinalMeters: 80_000, longitudinalMeters: 80_000) }
        MKLocalSearch(request: r).start { res, _ in
            busy = false
            results = Array((res?.mapItems ?? []).prefix(6))
            notFound = results.isEmpty
        }
    }
}
