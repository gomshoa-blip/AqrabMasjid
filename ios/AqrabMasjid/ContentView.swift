import SwiftUI
import UIKit
import CoreLocation

extension Color {
    static let brandGreen = Color(red: 15 / 255, green: 107 / 255, blue: 79 / 255)
    static let brandGold = Color(red: 201 / 255, green: 162 / 255, blue: 39 / 255)
    static let brandBg = Color(red: 245 / 255, green: 247 / 255, blue: 244 / 255)
    static let rowOn = Color(red: 227 / 255, green: 239 / 255, blue: 232 / 255)
}

struct ContentView: View {
    @StateObject private var lm = LocationManager()
    @Environment(\.scenePhase) private var phase
    @Environment(\.openURL) private var openURL

    @State private var now = Date()
    @State private var mosques: [Mosque]?
    @State private var searching = false
    @State private var searchFailed = false
    @State private var alertsOn = Prefs.alertsOn
    @State private var showIqama = false
    @State private var showNear = false
    @State private var lastSearch: CLLocation?

    private let tick = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    private var loc: (lat: Double, lng: Double)? { Prefs.location }

    // Main screen: top part only at start. The 4 squares open the cards (never saved, so always closed at start).
    @State private var showAll = false
    // Accordion: one card open, the others closed
    @State private var openCard: String? = "times"
    @StateObject private var radio = RadioPlayer()
    @State private var adhkarTab: Int?
    @State private var web: WebPage?

    var body: some View {
        GeometryReader { geo in
        ScrollViewReader { proxy in
        ScrollView {
            VStack(spacing: 12) {
                topCard
                BigButton(title: "🧭 أقرب مسجد - جامع", style: .gold) { goNearest() }
                Button {
                    withAnimation(.spring(response: 0.55, dampingFraction: 0.85)) { showAll.toggle() }
                    if showAll { DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { withAnimation { proxy.scrollTo("cards", anchor: .top) } } }
                } label: {
                    Image(systemName: showAll ? "xmark.circle.fill" : "square.grid.2x2.fill")
                        .font(.system(size: 40)).foregroundColor(.brandGold)
                        .frame(width: 58, height: 58)
                }
                .accessibilityLabel(showAll ? "إخفاء الخدمات" : "كل الخدمات")
                if showAll {
                    VStack(spacing: 10) {
                        // Royal tabs, one per row; the open tab shows its sub tabs under it
                        ForEach(tabs, id: \.id) { t in
                            tabButton(t)
                            if openCard == t.id {
                                ViewThatFits(in: .vertical) {
                                    cardBody(t.id)
                                    ScrollView { cardBody(t.id) }
                                }
                                .frame(maxHeight: max(200, geo.size.height - CGFloat(tabs.count) * 74 - 40))
                                .transition(.move(edge: .top).combined(with: .opacity))
                            }
                        }
                    }
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .id("cards")
                }
            }
            .padding(16)
        }
        }
        }
        .background(Color.brandBg.ignoresSafeArea())
        .onAppear { start() }
        .onReceive(tick) { now = $0 }
        .onChange(of: lm.location) { newLoc in
            guard let l = newLoc else { return }
            if let last = lastSearch, last.distance(from: l) < 300, mosques != nil { return }
            lastSearch = l
            Task { await loadMosques() }
        }
        .onChange(of: phase) { p in
            if p == .active { lm.refresh(); Task { await Alerts.reschedule(nearest: mosques?.first) } }
        }
        .fullScreenCover(item: $web) { p in SafariView(url: p.url).ignoresSafeArea() }
        .sheet(item: Binding(get: { adhkarTab.map { AdhkarSheetID(tab: $0) } }, set: { adhkarTab = $0?.tab })) { a in AdhkarView(tab: a.tab) }
        .sheet(isPresented: $showNear) {
            if let l = loc {
                NearSheet(mosques: mosques ?? [], here: lm.location, lat: l.lat, lng: l.lng,
                          go: { m in showNear = false; navigate(to: m) },
                          searchInMaps: { showNear = false; searchInMaps() })
            }
        }
        .sheet(isPresented: $showIqama) {
            IqamaSettings { Task { await Alerts.reschedule(nearest: mosques?.first) } }
                .environment(\.layoutDirection, .rightToLeft)
        }
    }

    // MARK: - Top card

    /// Driver-first: one big card with only the coming prayer, readable at a glance.
    private var topCard: some View {
        VStack(spacing: 8) {
            if let l = loc, let st = PrayerCalc.status(lat: l.lat, lng: l.lng, now: now) {
                Text(st.isCurrent ? "حان الآن وقت" : "الصلاة القادمة")
                    .font(.title3.weight(.semibold)).foregroundColor(.white.opacity(0.9))
                Text(st.time.prayer.ar)
                    .font(.system(size: 64, weight: .heavy)).foregroundColor(.white)
                    .minimumScaleFactor(0.6).lineLimit(1)
                if st.isCurrent {
                    let toIqama = st.time.iqama.timeIntervalSince(now)
                    Text(toIqama > 0 ? "الإقامة بعد \(PrayerCalc.fmtLeft(toIqama))" : "أُقيمت الصلاة")
                        .font(.system(size: 40, weight: .bold)).foregroundColor(.brandGold)
                        .minimumScaleFactor(0.6).lineLimit(1)
                } else {
                    Text("بعد \(PrayerCalc.fmtLeft(st.time.adhan.timeIntervalSince(now)))")
                        .font(.system(size: 48, weight: .bold)).foregroundColor(.brandGold)
                        .minimumScaleFactor(0.6).lineLimit(1)
                }
                HStack(spacing: 18) {
                    labelTime("الأذان", st.time.adhan)
                    Rectangle().fill(Color.white.opacity(0.4)).frame(width: 1, height: 36)
                    labelTime("الإقامة", st.time.iqama)
                }
                .padding(.top, 4)
                Text(PrayerCalc.hijriText(now)).font(.footnote).foregroundColor(.white.opacity(0.75))
            } else {
                Text("حدّث موقعك لعرض المواقيت").font(.title2.bold()).foregroundColor(.white)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 26).padding(.horizontal, 16)
        .background(Color.brandGreen)
        .clipShape(RoundedRectangle(cornerRadius: 22))
        .accessibilityElement(children: .combine)
    }

    private static let gregFmt: DateFormatter = {
        let f = DateFormatter(); f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "ar_SA@numbers=latn"); f.dateFormat = "d MMMM yyyy"; return f
    }()

    private func labelTime(_ title: String, _ d: Date) -> some View {
        VStack(spacing: 2) {
            Text(title).font(.subheadline).foregroundColor(.white.opacity(0.8))
            Text(PrayerCalc.fmtTime(d)).font(.title2.bold()).foregroundColor(.white)
        }
    }

    // MARK: - Times table

    private var timesCard: some View {
        VStack(spacing: 6) {
            if let l = loc, let day = PrayerCalc.day(lat: l.lat, lng: l.lng, day: now) {
                let hl = PrayerCalc.status(lat: l.lat, lng: l.lng, now: now)?.time.prayer
                HStack {
                    cell("الصلاة", header: true); cell("الأذان", header: true); cell("الإقامة", header: true)
                }
                ForEach(day.list) { t in
                    HStack {
                        cell(t.prayer.ar, bold: t.prayer == hl)
                        cell(PrayerCalc.fmtTime(t.adhan), bold: t.prayer == hl)
                        cell(PrayerCalc.fmtTime(t.iqama), bold: t.prayer == hl)
                    }
                    .padding(.vertical, 8)
                    .background(t.prayer == hl ? Color.rowOn : Color.clear)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }
                // Hijri date, Gregorian date, then the calculation method (before the iqama button)
                Text(PrayerCalc.hijriText(now)).font(.subheadline.bold()).foregroundColor(.brandGreen).padding(.top, 6)
                Text(Self.gregFmt.string(from: now) + " م").font(.subheadline.bold()).foregroundColor(.primary)
                Text("طريقة الحساب المعتمدة: \(day.methodName)").font(.caption.bold()).foregroundColor(.secondary)
                Button("⏱ تعديل وقت الإقامة") { showIqama = true }
                    .font(.footnote.bold()).foregroundColor(.brandGreen).padding(.top, 4)
            }
        }
        .padding(10)
        .background(Color.white)
        .clipShape(RoundedRectangle(cornerRadius: 18))
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(Color(white: 0.88), lineWidth: 1))
    }

    private func cell(_ s: String, header: Bool = false, bold: Bool = false) -> some View {
        Text(s)
            .font(header ? .footnote : (bold ? .body.bold() : .body))
            .foregroundColor(header ? .secondary : .primary)
            .frame(maxWidth: .infinity)
    }

    // MARK: - Mosques

    private struct Tab { let id: String; let icon: String; let title: String; let color: Color }
    private let tabs: [Tab] = [
        Tab(id: "radio", icon: "", title: "الإذاعات", color: .clear),
        Tab(id: "times", icon: "", title: "أوقات الصلاة", color: .clear),
        Tab(id: "quran", icon: "", title: "القرآن والأذكار", color: .clear),
        Tab(id: "calendar", icon: "", title: "التقويم", color: .clear),
        Tab(id: "rewards", icon: "", title: "فضائل وأجور", color: .clear),
        Tab(id: "recommended", icon: "", title: "تطبيقات ومواقع ننصح بها", color: .clear),
        Tab(id: "settings", icon: "", title: "الإعدادات", color: .clear),
        Tab(id: "contact", icon: "", title: "تواصل معنا", color: .clear),
    ]

    /// Royal tab: deep green with gold line and gold words; gold when open.
    private func tabButton(_ t: Tab) -> some View {
        let open = openCard == t.id
        let gold = LinearGradient(colors: [Color(red: 0.78, green: 0.57, blue: 0.06), Color(red: 0.97, green: 0.84, blue: 0.38), Color(red: 0.66, green: 0.48, blue: 0.03)], startPoint: .topLeading, endPoint: .bottomTrailing)
        let green = LinearGradient(colors: [Color(red: 0.04, green: 0.24, blue: 0.18), Color(red: 0.06, green: 0.35, blue: 0.26), Color(red: 0.04, green: 0.24, blue: 0.18)], startPoint: .topLeading, endPoint: .bottomTrailing)
        return Button { withAnimation(.spring(response: 0.4, dampingFraction: 0.85)) { openCard = open ? nil : t.id } } label: {
            HStack(spacing: 14) {
                Text(t.title).font(.custom("ReemKufi-Bold", size: 22))
                    .foregroundColor(open ? Color(red: 0.16, green: 0.12, blue: 0) : Color(red: 0.96, green: 0.91, blue: 0.69))
                    .frame(maxWidth: .infinity)
                Image(systemName: open ? "chevron.up" : "chevron.down")
                    .foregroundColor(open ? Color(red: 0.16, green: 0.12, blue: 0) : .brandGold)
            }
            .padding(.horizontal, 16)
            .frame(maxWidth: .infinity, minHeight: 64)
            .background(open ? gold : green)
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.brandGold, lineWidth: 1.5))
            .shadow(color: .black.opacity(0.3), radius: 6, y: 4)
        }
    }

    @ViewBuilder private func cardBody(_ id: String) -> some View {
        switch id {
        case "times":
            VStack(spacing: 12) {
                timesCard
                SubTab(title: "حدّث موقعي") { lm.refresh() }
                if lm.failed {
                    Text("اسمح للتطبيق بالموقع من الإعدادات لعرض المواقيت الدقيقة وأقرب المساجد.")
                        .font(.footnote).foregroundColor(.secondary).multilineTextAlignment(.center)
                    BigButton(title: "⚙️ فتح الإعدادات", style: .outline) {
                        if let u = URL(string: UIApplication.openSettingsURLString) { openURL(u) }
                    }
                }
            }
        case "radio": RadioList(radio: radio)
        case "quran":
            VStack(spacing: 10) {
                SubTab(title: "القرآن الكريم") { web = WebPage(url: Links.quran) }
                SubTab(title: "أذكار الصباح") { adhkarTab = 0 }
                SubTab(title: "أذكار المساء") { adhkarTab = 1 }
                SubTab(title: "الأذكار بعد الصلاة") { adhkarTab = 2 }
            }
        case "calendar":
            VStack(spacing: 10) {
                SubTab(title: "التقويم الهجري والميلادي") { web = WebPage(url: Links.calendar) }
            }
        case "rewards":
            VStack(spacing: 10) {
                SubTab(title: "فضائل وأجور") { web = WebPage(url: Links.rewards) }
                SubTab(title: "أضف مسجداً") { openURL(Links.addMosque) }
                SubTab(title: "تبرّع عبر منصة إحسان") { openURL(Config.donateURL) }
                Text("منصة إحسان الرسمية للعمل الخيري. التطبيق لا يجمع أي تبرعات.")
                    .font(.caption).foregroundColor(.secondary)
            }
        case "recommended":
            VStack(spacing: 10) {
                SubTab(title: "سقيا المساجد: تبرع بالماء لمسجد") { web = WebPage(url: Links.suqya) }
                SubTab(title: "ترتيل") { openURL(Links.tarteel) }
                SubTab(title: "وحي") { openURL(Links.wahy) }
                SubTab(title: "حصن المسلم") { web = WebPage(url: Links.hisn) }
                SubTab(title: "تعرّف على الإسلام") { web = WebPage(url: Links.islam) }
                if inRiyadh { SubTab(title: "قيراط – الجنائز والمقابر في الرياض") { openURL(Config.qiratURL) } }
            }
        case "settings":
            VStack(spacing: 10) {
                alertsSection
                SubTab(title: "إعدادات التطبيق في الآيفون") {
                    if let u = URL(string: UIApplication.openSettingsURLString) { openURL(u) }
                }
            }
        default:
            VStack(spacing: 10) {
                SubTab(title: "واتساب") { openURL(Links.whatsapp) }
                SubTab(title: "تيليجرام") { openURL(Links.telegram) }
                SubTab(title: "البريد الإلكتروني") { openURL(Links.email) }
                SubTab(title: "شارك التطبيق - الدال على الخير كفاعله") { share() }
                SubTab(title: "عن أقرب مسجد") { web = WebPage(url: Links.about) }
                SubTab(title: "سياسة الخصوصية") { web = WebPage(url: Links.privacy) }
            }
        }
    }

    private var mosquesSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("أقرب المساجد").font(.title3.bold()).foregroundColor(.brandGreen).frame(maxWidth: .infinity, alignment: .center)
            if searching && mosques == nil {
                HStack { ProgressView(); Text("جاري البحث...").foregroundColor(.secondary) }
            } else if let list = mosques, !list.isEmpty {
                ForEach(list.prefix(3)) { m in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(m.name).font(.body)
                            Text(MosqueRepo.fmtDistance(m.distKm)).font(.caption).foregroundColor(.secondary)
                        }
                        Spacer()
                        Button("خذني") { navigate(to: m) }
                            .font(.body.bold()).foregroundColor(.white)
                            .padding(.horizontal, 18).padding(.vertical, 9)
                            .background(Color.brandGreen).clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .background(Color.white).clipShape(RoundedRectangle(cornerRadius: 18))
                    .overlay(RoundedRectangle(cornerRadius: 18).stroke(Color(white: 0.88), lineWidth: 1))
                }
            } else if mosques != nil || searchFailed {
                Text(searchFailed ? "ما قدرنا نجيب المساجد الحين. اضغط «حدّث موقعي» للمحاولة مرة ثانية."
                                  : "ما لقينا مساجد قريبة. اعرضها في الخرائط، أو أضف مسجداً.")
                    .font(.footnote).foregroundColor(.secondary)
                BigButton(title: "🔎 اعرض المساجد القريبة في الخرائط", style: .outline) { searchInMaps() }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.top, 6)
    }

    // MARK: - Alerts

    private var alertsSection: some View {
        Toggle(isOn: $alertsOn) {
            Text("تنبيه عند الأذان، وبعده بـ 10 دقائق للإقامة").font(.body)
        }
        .tint(.brandGold)
        .padding(.top, 8)
        .onChange(of: alertsOn) { on in
            Prefs.alertsOn = on
            Task {
                if on { _ = await Alerts.requestPermission() }
                await Alerts.reschedule(nearest: mosques?.first)
            }
        }
    }

    // MARK: - Actions

    private var inRiyadh: Bool {
        guard lm.location != nil, let l = loc else { return false }
        return MosqueRepo.distanceKm(l.lat, l.lng, Config.riyadh.lat, Config.riyadh.lng) < 70
    }

    private func start() {
        lm.refresh()
        if loc != nil { Task { await loadMosques() } }
        Task {
            if Prefs.alertsOn { _ = await Alerts.requestPermission() }
            await Alerts.reschedule(nearest: mosques?.first)
        }
    }

    private func loadMosques() async {
        guard let l = loc else { return }
        searching = true; searchFailed = false
        let result = await MosqueRepo.nearby(lat: l.lat, lng: l.lng)
        searching = false
        if let r = result { mosques = r } else { searchFailed = true; mosques = nil }
        await Alerts.reschedule(nearest: mosques?.first)
    }

    private func goNearest() {
        // Our list first (driving minutes, ahead / behind), then the maps app
        if let l = mosques, !l.isEmpty { showNear = true } else { searchInMaps() }
    }

    private func navigate(to m: Mosque) {
        if let g = URL(string: "comgooglemaps://?daddr=\(m.lat),\(m.lng)&directionsmode=driving"),
           UIApplication.shared.canOpenURL(g) {
            openURL(g)
        } else if let a = URL(string: "http://maps.apple.com/?daddr=\(m.lat),\(m.lng)&dirflg=d") {
            openURL(a)
        }
    }

    private func searchInMaps() {
        let q = "مسجد".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? "masjid"
        let near = loc.map { "&sll=\($0.lat),\($0.lng)" } ?? ""
        if let u = URL(string: "http://maps.apple.com/?q=\(q)\(near)") { openURL(u) }
    }

    private func share() {
        let items: [Any] = [Config.shareText + "\n" + Config.siteURL.absoluteString]
        let vc = UIActivityViewController(activityItems: items, applicationActivities: nil)
        let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene
        guard let root = scene?.windows.first(where: { $0.isKeyWindow })?.rootViewController else { return }
        vc.popoverPresentationController?.sourceView = root.view
        root.present(vc, animated: true)
    }
}

// MARK: - Big button

struct BigButton: View {
    enum Style { case gold, green, outline }
    let title: String
    let style: Style
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(style == .outline ? .body : (style == .gold ? .title3.bold() : .body.bold()))
                .foregroundColor(style == .gold ? Color(white: 0.12) : (style == .green ? .white : .brandGreen))
                .frame(maxWidth: .infinity, minHeight: style == .gold ? 64 : 54)
                .background(style == .gold ? Color.brandGold : (style == .green ? Color.brandGreen : Color.white))
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .overlay(RoundedRectangle(cornerRadius: 14)
                    .stroke(style == .outline ? Color.brandGreen : Color.clear, lineWidth: 1.5))
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Iqama settings

struct IqamaSettings: View {
    var onSave: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var values: [Prayer: Int] = [:]
    private let options = [5, 10, 15, 20, 25, 30, 40]

    var body: some View {
        NavigationView {
            Form {
                Section(footer: Text("كم دقيقة بعد الأذان تقام الصلاة في مسجدك؟")) {
                    ForEach(Prayer.allCases) { p in
                        Picker(p.ar, selection: Binding(
                            get: { values[p] ?? Prefs.iqama(p) ?? PrayerCalc.iqamaMinutes(p, lat: Prefs.location?.lat ?? 24.7, lng: Prefs.location?.lng ?? 46.7) },
                            set: { values[p] = $0 })) {
                            ForEach(options, id: \.self) { Text("\($0) د").tag($0) }
                        }
                    }
                }
            }
            .navigationTitle("وقت الإقامة")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("حفظ") {
                        for (p, v) in values { Prefs.setIqama(p, v) }
                        onSave(); dismiss()
                    }
                }
                ToolbarItem(placement: .cancellationAction) { Button("إلغاء") { dismiss() } }
            }
        }
    }
}

private struct AdhkarSheetID: Identifiable { let tab: Int; var id: Int { tab } }
