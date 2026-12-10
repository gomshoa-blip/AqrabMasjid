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
        else if r.m.walkable { p.append(MosqueRepo.fmtDistance(r.m.distKm)) }
        else { p.append(MosqueRepo.fmtDistance(r.m.distKm)) }
        if r.m.name.contains("جامع") { p.append("جامع") }
        return p.joined(separator: " · ")
    }

    /// No drive mode: nearest by distance; the user picks the mosque and the way to go
    private func load() async {
        rows = mosques.prefix(10).sorted { $0.distKm < $1.distKm }.map { Row(m: $0, min: nil, km: nil, ahead: nil) }
        status = "مرتّبة حسب المسافة"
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
