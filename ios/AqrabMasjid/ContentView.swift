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
    @State private var openCard: String? = nil   // all cards closed at start
    @StateObject private var radio = RadioPlayer()
    @State private var adhkarTab: Int?
    @State private var web: WebPage?

    var body: some View {
        GeometryReader { geo in
        ScrollViewReader { proxy in
        ScrollView {
            VStack(spacing: 12) {
                topCard
                BigButton(title: "أقرب مسجد / جامع", style: .gold) { goNearest() }
                Button {
                    withAnimation(.spring(response: 0.55, dampingFraction: 0.85)) { showAll.toggle() }
                    if showAll { DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { withAnimation { proxy.scrollTo("cards", anchor: .top) } } }
                } label: {
                    // Big, clear gold button with words
                    HStack(spacing: 14) {
                        Image(systemName: showAll ? "chevron.up" : "square.grid.2x2.fill")
                            .font(.system(size: 30, weight: .bold))
                        Text(showAll ? "إخفاء الخدمات" : "كل الخدمات").font(.clear(24))
                    }
                    .foregroundColor(Color.royalGreen)
                    .frame(maxWidth: .infinity, minHeight: 72)
                    .background(LinearGradient(colors: [Color(red: 1, green: 0.95, blue: 0.69), Color(red: 0.97, green: 0.84, blue: 0.38), Color(red: 0.9, green: 0.7, blue: 0.13), Color(red: 0.78, green: 0.57, blue: 0.06)], startPoint: .top, endPoint: .bottom))
                    .clipShape(RoundedRectangle(cornerRadius: 20))
                    .overlay(RoundedRectangle(cornerRadius: 20).stroke(Color(red: 0.66, green: 0.48, blue: 0.03), lineWidth: 1.5))
                    .shadow(color: Color(red: 0.43, green: 0.31, blue: 0.02), radius: 0, y: 5)
                }
                .accessibilityLabel(showAll ? "إخفاء الخدمات" : "كل الخدمات")
                if showAll {
                    VStack(spacing: 10) {
                        // Scrolling back up to the top part closes all the tabs
                        GeometryReader { g in
                            Color.clear.onChange(of: g.frame(in: .global).minY > geo.size.height + 40) { below in
                                if below && openCard != nil { openCard = nil }
                            }
                        }.frame(height: 0)
                        // Royal tabs, one per row; the open tab shows its sub tabs under it
                        ForEach(tabs, id: \.id) { t in
                            tabButton(t).id("tab_" + t.id)
                            if openCard == t.id {
                                ViewThatFits(in: .vertical) {
                                    cardBody(t.id)
                                    GoldScroll { cardBody(t.id) }
                                }
                                // Fills the screen with a small gap showing the cards above and below
                                .frame(minHeight: max(220, geo.size.height - 64 - 34 * 2 - 18), maxHeight: max(220, geo.size.height - 64 - 34 * 2 - 18), alignment: .top)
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
        .onChange(of: openCard) { id in
            guard let id = id else { return }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) {
                withAnimation { proxy.scrollTo("tab_" + id, anchor: UnitPoint(x: 0.5, y: 0.04)) }
            }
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
                    .font(.clear(20)).foregroundColor(Color(red: 1, green: 0.95, blue: 0.79))
                Text(st.time.prayer.ar)
                    .font(.royal(64))
                    .foregroundStyle(LinearGradient(colors: [Color(red: 1, green: 0.96, blue: 0.78), Color(red: 0.96, green: 0.83, blue: 0.42), Color(red: 0.78, green: 0.57, blue: 0.06)], startPoint: .top, endPoint: .bottom))
                    .shadow(color: .black.opacity(0.45), radius: 2, y: 2)
                    .minimumScaleFactor(0.6).lineLimit(1)
                if st.isCurrent {
                    let toIqama = st.time.iqama.timeIntervalSince(now)
                    Text(toIqama > 0 ? "الإقامة بعد \(PrayerCalc.fmtLeft(toIqama))" : "أُقيمت الصلاة")
                        .font(.clear(32)).foregroundColor(.brandGold)
                        .minimumScaleFactor(0.6).lineLimit(1)
                } else {
                    Text("بعد \(PrayerCalc.fmtLeft(st.time.adhan.timeIntervalSince(now)))")
                        .font(.clear(38)).foregroundColor(.brandGold)
                        .minimumScaleFactor(0.6).lineLimit(1)
                }
                HStack(spacing: 18) {
                    labelTime("الأذان", st.time.adhan)
                    Rectangle().fill(Color.brandGold.opacity(0.7)).frame(width: 1, height: 36)
                    labelTime("الإقامة", st.time.iqama)
                }
                .padding(.top, 4)
                Text(PrayerCalc.hijriText(now)).font(.clear(15)).foregroundColor(Color(red: 1, green: 0.95, blue: 0.79).opacity(0.85))
            } else {
                Text("حدّث موقعك لعرض المواقيت").font(.clear(22)).foregroundColor(.white)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 44).padding(.bottom, 28).padding(.horizontal, 20)
        .background(
            RadialGradient(colors: [Color(red: 0.10, green: 0.56, blue: 0.41), Color(red: 0.04, green: 0.29, blue: 0.22), Color(red: 0.02, green: 0.14, blue: 0.10)],
                           center: .top, startRadius: 10, endRadius: 420))
        .overlay(alignment: .top) {
            Text("۞").font(.system(size: 28)).foregroundColor(.brandGold).padding(.top, 10)
                .shadow(color: Color.brandGold.opacity(0.5), radius: 6).accessibilityHidden(true)
        }
        .clipShape(RoundedRectangle(cornerRadius: 26))
        .overlay(RoundedRectangle(cornerRadius: 26).stroke(Color(red: 0.83, green: 0.69, blue: 0.22), lineWidth: 2.5))
        .overlay(RoundedRectangle(cornerRadius: 20).stroke(Color.brandGold, lineWidth: 1.5).padding(7))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.brandGold.opacity(0.6), style: StrokeStyle(lineWidth: 0.9, dash: [6, 4])).padding(11))
        .shadow(color: .black.opacity(0.3), radius: 12, y: 8)
        .accessibilityElement(children: .combine)
    }

    private static let gregFmt: DateFormatter = {
        let f = DateFormatter(); f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "ar_SA@numbers=latn"); f.dateFormat = "d MMMM yyyy"; return f
    }()

    private func labelTime(_ title: String, _ d: Date) -> some View {
        VStack(spacing: 2) {
            Text(title).font(.clear(15)).foregroundColor(Color(red: 1, green: 0.95, blue: 0.79).opacity(0.85))
            Text(PrayerCalc.fmtTime(d)).font(.clear(22)).foregroundColor(.white)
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
        Tab(id: "recommended", icon: "", title: "تطبيقات ومواقع ننصح بها", color: .clear),
        Tab(id: "settings", icon: "", title: "الإعدادات", color: .clear),
        Tab(id: "contact", icon: "", title: "تواصل معنا", color: .clear),
    ]

    /// Royal tab: deep green with gold line and gold words; gold when open.
    private func tabButton(_ t: Tab) -> some View {
        let open = openCard == t.id
        let gold = LinearGradient(colors: [Color(red: 1, green: 0.96, blue: 0.82), Color(red: 0.96, green: 0.84, blue: 0.49), Color(red: 0.89, green: 0.71, blue: 0.29)], startPoint: .top, endPoint: .bottom)
        let green = LinearGradient(colors: [Color(red: 0.04, green: 0.24, blue: 0.18), Color(red: 0.06, green: 0.35, blue: 0.26), Color(red: 0.04, green: 0.24, blue: 0.18)], startPoint: .topLeading, endPoint: .bottomTrailing)
        return Button { withAnimation(.spring(response: 0.4, dampingFraction: 0.85)) { openCard = open ? nil : t.id } } label: {
            HStack(spacing: 14) {
                Text(t.title).font(.custom("ReemKufi-Bold", size: 22))
                    .foregroundColor(open ? Color.royalGreen : Color(red: 0.96, green: 0.91, blue: 0.69))
                    .frame(maxWidth: .infinity)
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
                    BigButton(title: "فتح الإعدادات", style: .outline) {
                        if let u = URL(string: UIApplication.openSettingsURLString) { openURL(u) }
                    }
                }
            }
        case "radio": RadioList(radio: radio)
        case "quran":
            VStack(spacing: 10) {
                SubTab(title: "القرآن الكريم") { web = WebPage(url: Links.quran) }
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    ForEach(Array(["أذكار الصباح", "أذكار المساء", "أذكار بعد الصلاة", "دعاء الركوب"].enumerated()), id: \.offset) { i, t in
                        Button { adhkarTab = i } label: {
                            Text(t).font(.clear(20)).foregroundColor(.royalCream).multilineTextAlignment(.center)
                                .frame(maxWidth: .infinity).aspectRatio(1, contentMode: .fit)
                                .background(LinearGradient(colors: [Color(red: 0.06, green: 0.35, blue: 0.26), .royalGreen], startPoint: .topLeading, endPoint: .bottomTrailing))
                                .clipShape(RoundedRectangle(cornerRadius: 18))
                                .overlay(RoundedRectangle(cornerRadius: 18).stroke(Color.brandGold, lineWidth: 1.5))
                        }
                    }
                }
            }
        case "calendar":
            VStack(spacing: 10) {
                SubTab(title: "التقويم الهجري والميلادي") { web = WebPage(url: Links.calendar) }
            }
        case "recommended":
            VStack(spacing: 10) {
                SubTab(title: "سقيا المساجد: تبرع بالماء لمسجد") { web = WebPage(url: Links.suqya) }
                SubTab(title: "ترتيل") { openURL(Links.tarteel) }
                SubTab(title: "وحي") { openURL(Links.wahy) }
                SubTab(title: "حصن المسلم") { web = WebPage(url: Links.hisn) }
                SubTab(title: "تعرّف على الإسلام") { web = WebPage(url: Links.islam) }
                if inRiyadh { SubTab(title: "قيراط – الجنائز والمقابر في الرياض") { openURL(Config.qiratURL) } }
                SubTab(title: "تبرّع عبر منصة إحسان") { openURL(Config.donateURL) }
                Text("منصة إحسان الرسمية للعمل الخيري. التطبيق لا يجمع أي تبرعات.")
                    .font(.caption).foregroundColor(.secondary)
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
                SubTab(title: "أضف مسجداً") { openURL(Links.addMosque) }
                SubTab(title: "شارك التطبيق - الدال على الخير كفاعله") { share() }
                SubTab(title: "عن أقرب مسجد") { web = WebPage(url: Links.about) }
                SubTab(title: "سياسة الخصوصية") { web = WebPage(url: Links.privacy) }
                Text("الإصدار \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "") (بناء \(Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? ""))")
                    .font(.clear(14)).foregroundColor(.secondary).frame(maxWidth: .infinity).padding(.top, 6)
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
                BigButton(title: "اعرض المساجد القريبة في الخرائط", style: .outline) { searchInMaps() }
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

    @State private var pulse = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Button(action: action) {
            if style == .gold { goldLabel } else { plainLabel }
        }
        .buttonStyle(Press3D(on: style == .gold))
        // Gold button: soft, slow pulse so the eye finds it
        .scaleEffect(style == .gold && pulse ? 1.03 : 1)
        .onAppear {
            guard style == .gold, !reduceMotion else { return }
            withAnimation(.easeInOut(duration: 1.2).repeatForever(autoreverses: true)) { pulse = true }
        }
    }

    /// 3D royal gold: big pin in a raised square on the side, words beside it, dark gold base under the face
    private var goldLabel: some View {
        let edge = Color(red: 0.66, green: 0.48, blue: 0.03)
        return HStack(spacing: 14) {
            MosquePin().frame(width: 44, height: 44)
                .frame(width: 60, height: 60)
                .background(LinearGradient(colors: [Color(red: 1, green: 0.98, blue: 0.90), Color(red: 0.95, green: 0.84, blue: 0.48)], startPoint: .top, endPoint: .bottom))
                .clipShape(Circle())
                .overlay(Circle().stroke(Color(red: 0.72, green: 0.54, blue: 0.06), lineWidth: 1.2))
                .shadow(color: edge.opacity(0.4), radius: 3, y: 2)
                .accessibilityHidden(true)
            Text(title.replacingOccurrences(of: "\u{1F9ED} ", with: ""))
                .font(.clear(28)).foregroundColor(Color.royalGreen)
                .minimumScaleFactor(0.6).lineLimit(1)
                .frame(maxWidth: .infinity)
        }
        .padding(.horizontal, 12)
        .frame(maxWidth: .infinity, minHeight: 84)
        .background(LinearGradient(colors: [Color(red: 1, green: 0.95, blue: 0.69), Color(red: 0.97, green: 0.84, blue: 0.38), Color(red: 0.90, green: 0.70, blue: 0.13), Color(red: 0.78, green: 0.57, blue: 0.06)],
                                   startPoint: .top, endPoint: .bottom))
        .clipShape(RoundedRectangle(cornerRadius: 24))
        .overlay(RoundedRectangle(cornerRadius: 24).stroke(edge, lineWidth: 1.5))
    }

    private var plainLabel: some View {
        Text(title)
            .font(style == .outline ? .body : .body.bold())
            .foregroundColor(style == .green ? .white : .brandGreen)
            .frame(maxWidth: .infinity, minHeight: 54)
            .background(style == .green ? Color.brandGreen : Color.white)
            .clipShape(RoundedRectangle(cornerRadius: 14))
            .overlay(RoundedRectangle(cornerRadius: 14)
                .stroke(style == .outline ? Color.brandGreen : Color.clear, lineWidth: 1.5))
    }
}

/// Raised button: dark gold base shows 7 pt under the face; pressing pushes the face down
private struct Press3D: ButtonStyle {
    let on: Bool
    func makeBody(configuration: Configuration) -> some View {
        let down: CGFloat = configuration.isPressed ? 5 : 0
        if on {
            configuration.label
                .offset(y: down)
                .background(RoundedRectangle(cornerRadius: 24).fill(Color(red: 0.43, green: 0.31, blue: 0.02)).offset(y: 7))
                .padding(.bottom, 7)
                .shadow(color: .black.opacity(0.35), radius: 10, y: 10)
        } else {
            configuration.label
        }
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

/// Card body that scrolls with a short, thick gold handle on the side (no long thin bar).
struct GoldScroll<Content: View>: View {
    @ViewBuilder var content: Content
    @State private var offset: CGFloat = 0
    @State private var contentH: CGFloat = 1
    var body: some View {
        GeometryReader { outer in
            ScrollView(showsIndicators: false) {
                content.background(GeometryReader { g in
                    Color.clear.preference(key: GoldScrollKey.self, value: [g.frame(in: .named("goldScroll")).minY, g.size.height])
                })
            }
            .coordinateSpace(name: "goldScroll")
            .onPreferenceChange(GoldScrollKey.self) { v in offset = -v[0]; contentH = max(1, v[1]) }
            .overlay(alignment: .topTrailing) {
                let viewH = outer.size.height
                let maxOff = contentH - viewH
                if maxOff > 4 {
                    let p = min(1, max(0, offset / maxOff))
                    RoundedRectangle(cornerRadius: 4)
                        .fill(LinearGradient(colors: [Color(red: 0.97, green: 0.84, blue: 0.38), Color(red: 0.78, green: 0.57, blue: 0.06)], startPoint: .top, endPoint: .bottom))
                        .overlay(RoundedRectangle(cornerRadius: 4).stroke(Color(red: 0.55, green: 0.42, blue: 0.05), lineWidth: 1.5))
                        .frame(width: 8, height: 48)
                        .offset(x: -3, y: 6 + p * (viewH - 60))
                        .allowsHitTesting(false)
                        .accessibilityHidden(true)
                }
            }
        }
    }
}

private struct GoldScrollKey: PreferenceKey {
    static var defaultValue: [CGFloat] = [0, 1]
    static func reduce(value: inout [CGFloat], nextValue: () -> [CGFloat]) { value = nextValue() }
}


/// Main button pin: mosque dome inside a green pin with a gold edge
struct MosquePin: View {
    var body: some View {
        GeometryReader { g in
            let k = min(g.size.width, g.size.height) / 48
            ZStack {
                PinShape().fill(LinearGradient(colors: [Color(red: 0.10, green: 0.56, blue: 0.41), .royalGreen], startPoint: .top, endPoint: .bottom))
                PinShape().stroke(Color.brandGold, lineWidth: 1.6 * k)
                Path { p in
                    p.move(to: CGPoint(x: 15.5 * k, y: 28 * k)); p.addLine(to: CGPoint(x: 15.5 * k, y: 22 * k))
                    p.addQuadCurve(to: CGPoint(x: 24 * k, y: 13 * k), control: CGPoint(x: 16 * k, y: 15.5 * k))
                    p.addQuadCurve(to: CGPoint(x: 32.5 * k, y: 22 * k), control: CGPoint(x: 32 * k, y: 15.5 * k))
                    p.addLine(to: CGPoint(x: 32.5 * k, y: 28 * k)); p.closeSubpath()
                }.fill(Color(red: 1, green: 0.96, blue: 0.84))
                Path { p in p.move(to: CGPoint(x: 24 * k, y: 10.5 * k)); p.addLine(to: CGPoint(x: 24 * k, y: 13 * k)) }
                    .stroke(Color(red: 1, green: 0.96, blue: 0.84), style: StrokeStyle(lineWidth: 1.6 * k, lineCap: .round))
                Path { p in p.addRoundedRect(in: CGRect(x: 21.6 * k, y: 22.2 * k, width: 4.8 * k, height: 5.8 * k), cornerSize: CGSize(width: 2.4 * k, height: 2.4 * k)) }
                    .fill(Color.royalGreen)
                Path { p in p.move(to: CGPoint(x: 13.5 * k, y: 28.6 * k)); p.addLine(to: CGPoint(x: 34.5 * k, y: 28.6 * k)) }
                    .stroke(Color.brandGold, style: StrokeStyle(lineWidth: 1.6 * k, lineCap: .round))
            }
        }
        .accessibilityHidden(true)
    }
}

private struct PinShape: Shape {
    func path(in r: CGRect) -> Path {
        let k = min(r.width, r.height) / 48
        var p = Path()
        p.move(to: CGPoint(x: 24 * k, y: 46 * k))
        p.addCurve(to: CGPoint(x: 9 * k, y: 20.5 * k), control1: CGPoint(x: 22 * k, y: 44 * k), control2: CGPoint(x: 9 * k, y: 30 * k))
        p.addArc(center: CGPoint(x: 24 * k, y: 20.5 * k), radius: 15 * k, startAngle: .degrees(180), endAngle: .degrees(0), clockwise: false)
        p.addCurve(to: CGPoint(x: 24 * k, y: 46 * k), control1: CGPoint(x: 39 * k, y: 30 * k), control2: CGPoint(x: 26 * k, y: 44 * k))
        p.closeSubpath()
        return p
    }
}
