import SwiftUI
import CoreLocation

/// Page shown before the maps app: nearest mosques sorted by driving minutes,
/// with road distance and «أمامك / خلفك» when the car is moving.
struct NearSheet: View {
    let mosques: [Mosque]
    let here: CLLocation?
    let lat: Double
    let lng: Double
    let go: (Mosque) -> Void
    let searchInMaps: () -> Void
    @Environment(\.dismiss) private var dismiss

    struct Row: Identifiable { let m: Mosque; var min: Int?; var km: Double?; var ahead: Bool?; var id: String { m.id } }
    @State private var rows: [Row] = []
    @State private var status = "جاري حساب الوقت بالسيارة..."

    var body: some View {
        NavigationView {
            List {
                if !status.isEmpty { Text(status).font(.footnote).foregroundColor(.secondary) }
                ForEach(rows) { r in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(r.m.name).font(.body.bold())
                            Text(line(r)).font(.subheadline).foregroundColor(.secondary)
                        }
                        Spacer()
                        Button("خذني") { go(r.m) }
                            .font(.body.bold()).foregroundColor(.white)
                            .padding(.horizontal, 18).padding(.vertical, 9)
                            .background(Color.brandGreen).clipShape(RoundedRectangle(cornerRadius: 12))
                            .buttonStyle(.plain)
                    }
                }
                Button("ابحث في الخرائط") { searchInMaps() }
            }
            .navigationTitle("أقرب المساجد")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("إغلاق") { dismiss() } } }
        }
        .environment(\.layoutDirection, .rightToLeft)
        .task { await load() }
    }

    private func line(_ r: Row) -> String {
        var p: [String] = []
        if r.m.near { p.append("✅ أنت قريب من المسجد") }
        else if r.m.walkable { p.append("🚶 \(r.m.walkMin) دقيقة مشي"); p.append(MosqueRepo.fmtDistance(r.m.distKm)) }
        else { if let m = r.min { p.append("\(m) دقيقة") }; p.append(MosqueRepo.fmtDistance(r.km ?? r.m.distKm)) }
        if r.m.name.contains("جامع") { p.append("جامع") }
        if let a = r.ahead { p.append(a ? "أمامك" : "خلفك") }
        return p.joined(separator: " · ")
    }

    private func load() async {
        let list = Array(mosques.prefix(10))
        // Driving direction only when moving (over ~10 km/h) and fresh
        var heading: Double? = nil
        if let h = here, h.course >= 0, h.speed >= 3, Date().timeIntervalSince(h.timestamp) < 120 {
            heading = h.course
            UserDefaults.standard.set(h.course, forKey: "moveBearing"); UserDefaults.standard.set(Date().timeIntervalSince1970, forKey: "moveTime")
        } else if Date().timeIntervalSince1970 - UserDefaults.standard.double(forKey: "moveTime") < 600 {
            heading = UserDefaults.standard.double(forKey: "moveBearing") // stopped at a light: last driving direction
        }
        rows = list.map { m in Row(m: m, min: nil, km: nil, ahead: heading.map { isAhead(m, $0) }) }
        let pts = ([(lat, lng)] + list.map { ($0.lat, $0.lng) }).map { "\($0.1),\($0.0)" }.joined(separator: ";")
        guard let url = URL(string: "https://router.project-osrm.org/table/v1/driving/\(pts)?sources=0&annotations=duration,distance") else { status = ""; return }
        var req = URLRequest(url: url); req.timeoutInterval = 9
        do {
            let (data, _) = try await URLSession.shared.data(for: req)
            if let o = try JSONSerialization.jsonObject(with: data) as? [String: Any], (o["code"] as? String) == "Ok",
               let d = (o["durations"] as? [[Any]])?.first, let k = (o["distances"] as? [[Any]])?.first {
                for i in rows.indices {
                    if let s = d[i + 1] as? Double { rows[i].min = max(1, Int((s / 60).rounded())) }
                    if let m = k[i + 1] as? Double { rows[i].km = m / 1000 }
                }
                // Inside / walkable first by distance; the rest by driving time
                rows.sort { x, y in
                    if x.m.walkable != y.m.walkable { return x.m.walkable }
                    if x.m.walkable { return x.m.distKm < y.m.distKm }
                    return (x.min ?? Int.max, x.m.distKm) < (y.min ?? Int.max, y.m.distKm)
                }
                status = rows.contains { $0.min != nil } ? "مرتّبة حسب وقت الوصول بالسيارة" : ""
                return
            }
        } catch {}
        status = ""
    }

    private func isAhead(_ m: Mosque, _ heading: Double) -> Bool {
        let r = { (x: Double) in x * .pi / 180 }
        let dl = r(m.lng - lng)
        let y = sin(dl) * cos(r(m.lat))
        let x = cos(r(lat)) * sin(r(m.lat)) - sin(r(lat)) * cos(r(m.lat)) * cos(dl)
        let b = (atan2(y, x) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360)
        var diff = abs(b - heading); if diff > 180 { diff = 360 - diff }
        return diff <= 90
    }
}
