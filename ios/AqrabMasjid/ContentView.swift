import SwiftUI
import UIKit
import CoreLocation
import UserNotifications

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
    /// 18 Dec: true when iPhone settings hide the banner (Banners off, or Time Sensitive off)
    @State private var bannerOff = false
    @State private var mosques: [Mosque]?
    @State private var searching = false
    @State private var searchStart = Date()
    @State private var searchFailed = false
    @State private var alertsOn = Prefs.alertsOn
    @AppStorage("beeps") private var beeps = true
    @AppStorage("voice") private var voice = false
    @State private var showIqama = false
    @State private var showNear = false
    @State private var showTrip = false
    @State private var nearMsg = false
    @State private var lastSearch: CLLocation?

    private let tick = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    private var loc: (lat: Double, lng: Double)? { Prefs.location }

    // Main screen: top part only at start. The 4 squares open the cards (never saved, so always closed at start).
    @State private var showAll = false
    // Accordion: one card open, the others closed
    @State private var openCard: String? = nil   // all cards closed at start
    @StateObject private var radio = RadioPlayer()
    @StateObject private var weather = WeatherStore()
    @State private var adhkarTab: Int?
    @State private var web: WebPage?

    var body: some View {
        GeometryReader { geo in
        ScrollViewReader { proxy in
        ScrollView {
            VStack(spacing: 12) {
                topCard
                BigButton(title: "أقرب مسجد / جامع", style: .gold) { goNearest() }
                BigButton(title: "🧭 رحلتي: البيت، العمل، أي مكان", style: .outline) { showTrip = true }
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
        .alert("أنت قريب من المسجد", isPresented: $nearMsg) { Button("حسناً", role: .cancel) {} }
        .sheet(isPresented: $showTrip) { TripSheet(here: lm.location) }
        .sheet(isPresented: $showNear) {
            if let l = loc {
                NearSheet(mosques: mosques ?? [], here: lm.location, lat: l.lat, lng: l.lng,
                          go: { m in showNear = false
                              // wait for the sheet to close, then show the message or open maps
                              DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { navigate(to: m) } },
                          searchInMaps: { showNear = false; searchInMaps() })
            }
        }
        .sheet(isPresented: $showIqama) {
            IqamaSettings { Task { await Alerts.reschedule(nearest: mosques?.first) } }
                .environment(\.layoutDirection, .rightToLeft)
        }
    }

    // MARK: - Top card

    /// Top row: qibla on the right, name + gold pin logo in the middle.
    private var topBar: some View {
        HStack {
            Button { web = WebPage(url: Links.qibla) } label: {
                HStack(spacing: 6) {
                    Image(systemName: "location.fill").font(.system(size: 14, weight: .bold)).scaleEffect(x: -1, y: 1)
                    Text("القبلة").font(.clear(16))
                }
                .foregroundColor(.white).padding(.horizontal, 13).frame(height: 38)
                .background(Capsule().fill(Color.black.opacity(0.25)))
                .overlay(Capsule().stroke(Color(red: 0.89, green: 0.75, blue: 0.39), lineWidth: 1.5))
            }
            Spacer(minLength: 4)
            HStack(spacing: 6) {
                VStack(spacing: 4) {
                    Text("أقرب مسجد").font(.clear(24)).foregroundColor(.white).lineLimit(1)
                    LinearGradient(colors: [.clear, .brandGold, .clear], startPoint: .leading, endPoint: .trailing)
                        .frame(height: 3).clipShape(Capsule())
                }.fixedSize()
                MosquePin().frame(width: 36, height: 40)
            }
            Spacer(minLength: 4)
            Color.clear.frame(width: 84, height: 38)
        }
        .padding(.horizontal, 10).padding(.top, 10).padding(.bottom, 14)
        .background(RoundedRectangle(cornerRadius: 20).fill(Color(red: 0.04, green: 0.29, blue: 0.20)))
        .overlay(alignment: .bottom) { Capsule().fill(Color(red: 0.89, green: 0.75, blue: 0.39)).frame(height: 3).padding(.horizontal, 6) }
    }

    /// Prayer card: name on the right, adhan time on the left, countdown box under them.
    private var topCard: some View {
        VStack(spacing: 12) {
            topBar
            VStack(spacing: 12) {
                if let l = loc, let st = PrayerCalc.status(lat: l.lat, lng: l.lng, now: now) {
                    nameRow(isCurrent: st.isCurrent, name: st.time.prayer.ar, adhan: st.time.adhan)
                    countdownBox(isCurrent: st.isCurrent, adhan: st.time.adhan, iqama: st.time.iqama, name: st.time.prayer.ar)
                } else {
                    Text("حدّث موقعك لعرض المواقيت").font(.clear(22)).foregroundColor(.white)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(16)
            .background(LinearGradient(colors: [Color(red: 0.05, green: 0.35, blue: 0.25), Color(red: 0.03, green: 0.22, blue: 0.15), Color(red: 0.02, green: 0.16, blue: 0.11)],
                                       startPoint: .topLeading, endPoint: .bottomTrailing))
            .clipShape(RoundedRectangle(cornerRadius: 22))
            .overlay(RoundedRectangle(cornerRadius: 22).stroke(Color.brandGold.opacity(0.55), lineWidth: 1.5))
            .shadow(color: .black.opacity(0.3), radius: 12, y: 8)
            .accessibilityElement(children: .combine)
        }
    }

    /// Label tag, then the prayer name and its adhan time in one row.
    private func nameRow(isCurrent: Bool, name: String, adhan: Date) -> some View {
        let tag = RoundedRectangle(cornerRadius: 12)
        let cream = Color(red: 1, green: 0.95, blue: 0.79)
        return VStack(spacing: 12) {
            Text(isCurrent ? "دخل وقت صلاة" : "الصلاة القادمة")
                .font(.clear(17)).foregroundColor(cream)
                .padding(.horizontal, 14).padding(.vertical, 4)
                .background(tag.fill(Color.black.opacity(0.2)))
                .overlay(tag.stroke(Color.brandGold.opacity(0.7), lineWidth: 1.5))
            HStack(spacing: 16) {
                Text(name).font(.royal(60)).foregroundColor(.white).minimumScaleFactor(0.5).lineLimit(1)
                Rectangle().fill(Color.brandGold.opacity(0.5)).frame(width: 1.5, height: 60)
                timeText(adhan)
            }
        }
    }

    /// Countdown box: white to the adhan, red to the iqama.
    private func countdownBox(isCurrent: Bool, adhan: Date, iqama: Date, name: String = "") -> some View {
        let red: Bool = isCurrent
        let toIq: TimeInterval = iqama.timeIntervalSince(now)
        let label: String
        let value: String
        if !red { label = "متبقي على الأذان"; value = clock(adhan.timeIntervalSince(now)) }
        else if toIq > 0 { label = "تقام الصلاة بعد"; value = clock(toIq) }
        else { label = "أقيمت الصلاة"; value = "" }
        let fg: Color = red ? Color(red: 1, green: 0.30, blue: 0.31) : Color.white
        let bg: Color = red ? Color(red: 0.67, green: 0.08, blue: 0.12).opacity(0.18) : Color.white.opacity(0.08)
        let edge: Color = red ? Color(red: 1, green: 0.35, blue: 0.37) : Color.brandGold.opacity(0.6)
        let shape = RoundedRectangle(cornerRadius: 12)
        return HStack(spacing: 16) {
            Text(label)
            if !value.isEmpty { Text(value).environment(\.layoutDirection, .leftToRight) }
        }
        .font(.clear(22)).monospacedDigit().foregroundColor(fg)
        .lineLimit(1).minimumScaleFactor(0.6)
        .frame(maxWidth: .infinity).padding(.vertical, 8)
        .background(shape.fill(bg))
        .overlay(shape.stroke(edge, lineWidth: 1.5))
    }

    /// Adhan time in gold, with a small ص / م.
    private func timeText(_ d: Date) -> some View {
        let s = PrayerCalc.fmtTime(d)
        let parts = s.split(separator: " ", maxSplits: 1).map(String.init)
        return HStack(alignment: .firstTextBaseline, spacing: 4) {
            Text(parts.first ?? s).font(.clear(52))
            if parts.count > 1 { Text(parts[1]).font(.clear(24)) }
        }
        .foregroundColor(.brandGold).lineLimit(1).minimumScaleFactor(0.5)
        .environment(\.layoutDirection, .leftToRight)
    }

    /// h:mm:ss countdown.
    private func clock(_ t: TimeInterval) -> String {
        let s = max(0, Int(t)), h = s / 3600, m = (s / 60) % 60, x = s % 60
        return h > 0 ? String(format: "%d:%02d:%02d", h, m, x) : String(format: "%02d:%02d", m, x)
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

    private func timeRow(_ t: PrayerTime, on: Bool) -> some View {
        let bg: Color = on ? Color.rowOn : Color.clear
        return HStack {
            cell(weather.label(t.adhan).isEmpty ? t.prayer.ar : t.prayer.ar + "  " + weather.label(t.adhan), bold: on)
            cell(PrayerCalc.fmtTime(t.adhan), bold: on)
            cell(PrayerCalc.fmtTime(t.iqama), bold: on)
        }
        .padding(.vertical, 8)
        .background(bg)
        .clipShape(RoundedRectangle(cornerRadius: 10))
    }

    private var timesCard: some View {
        VStack(spacing: 6) {
            if let l = loc, let day = PrayerCalc.day(lat: l.lat, lng: l.lng, day: now) {
                let hl = PrayerCalc.status(lat: l.lat, lng: l.lng, now: now)?.time.prayer
                HStack {
                    cell("الصلاة", header: true); cell("الأذان", header: true); cell("الإقامة", header: true)
                }
                ForEach(day.list) { t in timeRow(t, on: t.prayer == hl) }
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
                // Open / close arrow on every card
                Image(systemName: open ? "chevron.up" : "chevron.down")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundColor(open ? Color.royalGreen : Color(red: 0.90, green: 0.70, blue: 0.13))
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
                    .onAppear { if let l = loc { weather.load(lat: l.lat, lng: l.lng) } }
                Button { weather.cycle(); if let l = loc { weather.load(lat: l.lat, lng: l.lng) } } label: {
                    Text("درجة الحرارة: \(weather.modeName) · اضغط للتغيير").font(.footnote).foregroundColor(.secondary)
                }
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
                // Same look as the adhkar squares
                Button { web = WebPage(url: Links.quran) } label: {
                    Text("القرآن الكريم").font(.clear(22)).foregroundColor(.royalCream)
                        .frame(maxWidth: .infinity, minHeight: 96)
                        .background(LinearGradient(colors: [Color(red: 0.06, green: 0.35, blue: 0.26), .royalGreen], startPoint: .topLeading, endPoint: .bottomTrailing))
                        .clipShape(RoundedRectangle(cornerRadius: 18))
                        .overlay(RoundedRectangle(cornerRadius: 18).stroke(Color.brandGold, lineWidth: 1.5))
                }
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    ForEach(Array(["أذكار الصباح", "أذكار المساء", "أذكار بعد الصلاة", "أذكار النوم", "دعاء الركوب"].enumerated()), id: \.offset) { i0, t in
                        let i = [0, 1, 2, 4, 3][i0]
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
                SubTab(title: "قيراط – الجنائز والمقابر في الرياض") { openURL(Config.qiratURL) }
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
                // Same reviewed form: choose «مصلى» and write «مصلى نساء» with its features
                SubTab(title: "أضف مصلى نساء") { openURL(Links.addMosque) }
                Text("في النموذج اختر «مصلى» واكتب «مصلى نساء» ومميزاته، وأرفق صورة والموقع. نراجعه قبل إضافته.")
                    .font(.footnote).foregroundColor(.secondary).multilineTextAlignment(.center)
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
                TimelineView(.periodic(from: .now, by: 1)) { ctx in
                    let left = max(0, 30 - Int(ctx.date.timeIntervalSince(searchStart)))
                    HStack { ProgressView(); Text("جاري البحث عن أقرب مسجد...  \(left)").foregroundColor(.secondary) }
                }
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

    @ViewBuilder private var alertsSection: some View {
        Toggle(isOn: $alertsOn) {
            Text("تشغيل تنبيهات الصلوات الخمس: قبل الأذان، مع الأذان، بعد الأذان، عند الإقامة").font(.body)
        }
        .tint(.brandGold)
        .padding(.top, 8)
        .task(id: alertsOn) {
            let st = await UNUserNotificationCenter.current().notificationSettings()
            var off = st.authorizationStatus == .authorized && st.alertSetting != .enabled
            if #available(iOS 15.0, *), st.authorizationStatus == .authorized, st.timeSensitiveSetting == .disabled { off = true }
            bannerOff = off
        }
        .onChange(of: alertsOn) { on in
            Prefs.alertsOn = on
            Task {
                if on { _ = await Alerts.requestPermission() }
                await Alerts.reschedule(nearest: mosques?.first)
            }
        }
        if alertsOn && bannerOff {
            // The alert can only pop up on top of the screen if the user allows it in iPhone settings
            Text("حتى يظهر التنبيه أعلى الشاشة: افتح الإعدادات ← الإشعارات، وفعّل «الشعارات» (Banners) و«الإشعارات الحساسة للوقت».")
                .font(.footnote).foregroundColor(.red).multilineTextAlignment(.center)
            BigButton(title: "فتح الإعدادات", style: .outline) {
                if let u = URL(string: UIApplication.openSettingsURLString) { openURL(u) }
            }
        }
        if alertsOn {
            Toggle(isOn: $beeps) {
                Text("صفارة تصاعدية بدون موسيقى (1 قبل الأذان، 2 عنده، 3 بعده، 4 عند الإقامة)").font(.body)
            }
            .tint(.brandGold)
            .onChange(of: beeps) { _ in Task { await Alerts.reschedule(nearest: mosques?.first) } }
            Toggle(isOn: $voice) {
                Text("صوت «إقتربت الصلاة» قبل الأذان و«قوموا إلى صلاتكم» عند الإقامة").font(.body)
            }
            .tint(.brandGold)
            .onChange(of: voice) { _ in Task { await Alerts.reschedule(nearest: mosques?.first) } }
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
        searching = true; searchFailed = false; searchStart = Date()
        let result = await MosqueRepo.nearby(lat: l.lat, lng: l.lng)
        searching = false
        if let r = result { mosques = r } else { searchFailed = true; mosques = nil }
        await Alerts.reschedule(nearest: mosques?.first)
    }

    private func goNearest() {
        // Google Maps search (free; Google knows far more mosques than the free map)
        Task { _ = await NearestGo.go(walk: false) }
    }

    private func navigate(to m: Mosque) {
        // Already at the mosque: maps would send you around it to a far road
        if m.near { nearMsg = true; return }
        let walk = m.distKm <= 0.5   // close: walking directions
        // With a trip on: mosque first, then the trip's place
        if let g = Trip.googleURL(mosqueLat: m.lat, lng: m.lng, here: lm.location),
           UIApplication.shared.canOpenURL(g) {
            openURL(g)
        } else if let a = URL(string: "http://maps.apple.com/?daddr=\(m.lat),\(m.lng)") {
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
