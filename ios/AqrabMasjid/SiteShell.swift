import SwiftUI
import WebKit
import UserNotifications
import CoreLocation

/// iPhone app main screen: shows the full أقرب مسجد site (same design and features as Android).
/// Native parts stay: prayer alerts (work when the app is closed), Siri, location.
let siteURL = URL(string: "https://masjid.gomshoa.com/")!
private let ownHosts = ["masjid.gomshoa.com", "qirat.gomshoa.com", "gomshoa.com"]
private let siteBg = Color(red: 10 / 255, green: 74 / 255, blue: 55 / 255)

/// Google Analytics for the iPhone's own (not web) parts: CarPlay, app-icon menu, notifications.
/// Events wait on the phone and are sent through the site's GA.ev (ga.js) when a page opens.
/// Same naming as the site and Android: section_button_action. Nothing personal.
enum Ga {
    private static let key = "ga_wait"
    static func ev(_ section: String, _ button: String, _ action: String) {
        let d = UserDefaults.standard
        var a = d.stringArray(forKey: key) ?? []
        if a.count < 200 { a.append([section, button, action].joined(separator: "|")); d.set(a, forKey: key) }
    }
    static func flush(_ w: WKWebView) {
        let d = UserDefaults.standard
        let a = d.stringArray(forKey: key) ?? []
        if a.isEmpty { return }
        d.removeObject(forKey: key)
        let list = a.map { $0.split(separator: "|", omittingEmptySubsequences: false).map { String($0).replacingOccurrences(of: "\"", with: "") } }
        let js = "(function(){if(!window.GA)return;" + list.map { p in
            "GA.ev(\"\(p.first ?? "")\",\"\(p.count > 1 ? p[1] : "")\",\"\(p.last ?? "")\");" }.joined() + "})()"
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { w.evaluateJavaScript(js) }
    }
}

struct SiteShell: View {
    @StateObject private var lm = LocationManager()
    @StateObject private var model = WebModel()
    @Environment(\.scenePhase) private var phase
    @Environment(\.verticalSizeClass) private var vSize   // compact = phone sideways
    @State private var going: String?      // "searching" message while the widget button works
    @State private var goMsg: String?

    var body: some View {
        ZStack {
            siteBg.ignoresSafeArea()
            // Mushaf: the strip under the page takes the page's own color (no green strip under the buttons)
            if let c = model.stripColor {
                VStack(spacing: 0) { siteBg; Color(uiColor: c) }.ignoresSafeArea()
            }
            // Phone sideways (mushaf): use the whole screen; the page itself keeps away from the camera
            WebViewBox(model: model)
                .ignoresSafeArea(.container, edges: vSize == .compact ? .all : [])
            if model.failed {
                VStack(spacing: 18) {
                    Text(Say.t("offline")).font(.title2.bold())
                    Text(Say.t("check")).font(.body)
                    Button(Say.t("retry")) { model.reload() }
                        .font(.title3.bold())
                        .padding(.horizontal, 30).padding(.vertical, 12)
                        .background(Color(red: 0.97, green: 0.84, blue: 0.38))
                        .foregroundColor(siteBg)
                        .cornerRadius(14)
                }
                .foregroundColor(.white)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(siteBg.ignoresSafeArea())
            }
        }
        .overlay {
            if let g = going {
                VStack(spacing: 12) {
                    ProgressView().tint(.white).scaleEffect(1.4)
                    Text(g).font(.title3.bold()).foregroundColor(.white)
                }
                .padding(28)
                .background(RoundedRectangle(cornerRadius: 18).fill(siteBg.opacity(0.95)))
            }
        }
        .alert(goMsg ?? "", isPresented: Binding(get: { goMsg != nil }, set: { if !$0 { goMsg = nil } })) {
            Button(Say.t("ok"), role: .cancel) {}
        }
        // Widget buttons: aqrabmasjid://go?mode=car | walk | list | radio | qibla
        .onOpenURL { url in
            guard url.scheme == "aqrabmasjid", url.host == "go" else { return }
            let mode = URLComponents(url: url, resolvingAgainstBaseURL: false)?
                .queryItems?.first(where: { $0.name == "mode" })?.value ?? "list"
            // Lock-screen circles: radio and qibla, same path as the app-icon menu
            if mode == "radio" || mode == "qibla" {
                QuickActions.pending = mode
                model.runQuickAction()
                return
            }
            // All widget buttons (أقرب مسجد, car, walk) search Google Maps around the phone:
            // our free mosque list misses mosques (e.g. the one in front of a user's house)
            going = Say.t("searching")
            Task {
                let msg = await NearestGo.go(walk: false)
                going = nil
                goMsg = msg
            }
        }
        .onAppear { startNative() }
        .onChange(of: phase) { p in
            if p == .active { model.cameBack(); startNative(); model.runQuickAction() }
            else { RatePrompt.closed(); model.syncMenuLang(); if p == .background { model.wentAway() } }
        }
        .onChange(of: lm.location) { _ in Task { await Alerts.reschedule(nearest: nil) } }
    }

    /// Location + prayer alerts (native, so they ring even when the app is closed).
    private func startNative() {
        lm.refresh()
        UserDefaults.standard.set(Date().timeIntervalSince1970, forKey: "lastOpen")   // for the day-5 "we miss you" reminder
        // Apple's rating window: main screen only, and not while the phone is moving fast (driving)
        RatePrompt.opened { model.onMainScreen && going == nil && goMsg == nil && (lm.location?.speed ?? 0) < 3 }
        Task {
            if Prefs.alertsOn {
                await model.waitForFirstGuide()
                _ = await Alerts.requestPermission()
            }
            await Alerts.reschedule(nearest: nil)
            if await UqSync.run() { WidgetSync.reload(force: true); await Alerts.reschedule(nearest: nil) }
        }
    }
}

@MainActor
final class WebModel: NSObject, ObservableObject, WKNavigationDelegate, WKUIDelegate {
    @Published var failed = false
    @Published var stripColor: UIColor?   // mushaf page only, from its theme-color
    private var colorWatch: [NSKeyValueObservation] = []
    let webView: WKWebView
    private let geo = GeoBridge()
    private let radio = RadioBridge.shared
    private let compass = CompassBridge()
    private let speech = SpeechBridge()

    private func syncStrip() {
        let c = webView.url?.path.hasPrefix("/quran") == true ? webView.themeColor : nil
        if c != stripColor { stripColor = c }
    }

    override init() {
        let cfg = WKWebViewConfiguration()
        cfg.allowsInlineMediaPlayback = true
        cfg.mediaTypesRequiringUserActionForPlayback = []
        cfg.applicationNameForUserAgent = "Mobile/15E148 AqrabMasjidiOS/1.2"
        cfg.websiteDataStore = .default()
        // Location from the iPhone (no second "site wants your location" question)
        cfg.userContentController.addUserScript(WKUserScript(source: GeoBridge.js, injectionTime: .atDocumentStart, forMainFrameOnly: false))
        cfg.userContentController.addUserScript(WKUserScript(source: SpeechBridge.js, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        // Tells the site that this build has soft_ring.wav
        cfg.userContentController.addUserScript(WKUserScript(source: "window.__ring = 1;", injectionTime: .atDocumentStart, forMainFrameOnly: true))
        webView = WKWebView(frame: .zero, configuration: cfg)
        super.init()
        colorWatch = [webView.observe(\.themeColor) { [weak self] _, _ in Task { @MainActor in self?.syncStrip() } },
                      webView.observe(\.url) { [weak self] _, _ in Task { @MainActor in self?.syncStrip() } }]
        cfg.userContentController.add(geo, name: "geo")
        // Prayer alerts planned by the site (same times and settings the user sees on screen)
        cfg.userContentController.add(AlertsBridge(), name: "alerts")
        // Daily Quran wird reminder (set from the mushaf page)
        cfg.userContentController.add(WirdBridge(), name: "wird")
        // Share an ayah as a picture card (iPhone share sheet)
        cfg.userContentController.add(ShareImgBridge(), name: "shareimg")
        // Radio with Apple's own player (the web player can not play some stations on iPhone)
        cfg.userContentController.add(radio, name: "radio")
        radio.webView = webView
        // Quran recitation with Apple's own player (keeps going with the screen locked)
        cfg.userContentController.add(ReciteBridge.shared, name: "recite")
        ReciteBridge.shared.webView = webView
        cfg.userContentController.add(compass, name: "compass")
        compass.webView = webView
        cfg.userContentController.add(speech, name: "speech")
        speech.webView = webView
        // Pages and mushaf saved on the iPhone (no internet)
        cfg.userContentController.addScriptMessageHandler(OfflineBridge(), contentWorld: .page, name: "offline")
        // The user's own alert sound, picked from the Files app
        cfg.userContentController.addScriptMessageHandler(OwnSound.shared, contentWorld: .page, name: "ownsnd")
        geo.webView = webView
        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.allowsBackForwardNavigationGestures = true
        webView.isOpaque = false
        webView.backgroundColor = UIColor(red: 10 / 255, green: 74 / 255, blue: 55 / 255, alpha: 1)
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        webView.scrollView.bounces = false
        // Always show the newest site: drop the old saved web pages (HTTP cache only;
        // settings, saved Quran and other data stay)
        let types: Set<String> = [WKWebsiteDataTypeDiskCache, WKWebsiteDataTypeMemoryCache]
        WKWebsiteDataStore.default().removeData(ofTypes: types, modifiedSince: .distantPast) { [weak self] in
            guard let self else { return }
            var first = siteURL
            #if DEBUG
            // Tests open a page directly: -openPath /quran/
            if let p = UserDefaults.standard.string(forKey: "openPath"), let u = URL(string: p, relativeTo: siteURL) { first = u.absoluteURL }
            // Like a tap on an adhkar alert: -tapGo dk:sleep
            if let g = UserDefaults.standard.string(forKey: "tapGo") { QuickActions.pending = g }
            #endif
            self.webView.load(URLRequest(url: first, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 12))
        }
        NotificationCenter.default.addObserver(forName: QuickActions.didRequest, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.runQuickAction() }
        }
    }

    // MARK: App-icon long-press menu

    /// Keep the menu labels in the app language (saved by the site).
    /// First open: the phone's alerts question comes after the language and the short guide, not over them.
    /// Not longer than 3 minutes. Phones that already answered do not wait.
    func waitForFirstGuide() async {
        guard await UNUserNotificationCenter.current().notificationSettings().authorizationStatus == .notDetermined else { return }
        for _ in 0..<90 {
            let r = try? await webView.evaluateJavaScript("(function(){try{return localStorage.getItem('tourDone')==='1'?'yes':'no'}catch(e){return 'yes'}})()")
            if r as? String == "yes" && webView.url != nil && !webView.isLoading { return }
            try? await Task.sleep(nanoseconds: 2_000_000_000)
        }
    }

    func syncMenuLang() {
        webView.evaluateJavaScript("(function(){try{return localStorage.getItem('lang')}catch(e){return null}})()") { v, _ in
            QuickActions.update(lang: v as? String)
        }
    }

    /// Run the menu item the user tapped, once the main page is ready.
    func runQuickAction() {
        guard let a = QuickActions.pending else { return }
        if a == "mosque" {   // Google Maps search (free; Google knows far more mosques)
            QuickActions.pending = nil
            Task { _ = await NearestGo.go(walk: false) }
            return
        }
        if a == "map" {
            QuickActions.pending = nil
            webView.load(URLRequest(url: siteURL.appendingPathComponent("map/")))
            return
        }
        if a == "baqiyat" {   // like the Qibla: after the first page, or that page would replace it
            if webView.url == nil || webView.isLoading { return }
            QuickActions.pending = nil
            if webView.url?.path.hasPrefix("/baqiyat") == true { return }
            webView.load(URLRequest(url: siteURL.appendingPathComponent("baqiyat/")))
            return
        }
        if a == "qibla" {
            // App just opened: wait for the first page (didFinish calls this again), or it would replace the Qibla
            if webView.url == nil || webView.isLoading { return }
            QuickActions.pending = nil
            if webView.url?.path.hasPrefix("/qibla") == true { return }
            var u = URLComponents(url: siteURL.appendingPathComponent("qibla/"), resolvingAgainstBaseURL: false)!
            if let l = Prefs.location {
                u.queryItems = [URLQueryItem(name: "lat", value: String(format: "%.4f", locale: Locale(identifier: "en_US_POSIX"), l.lat)),
                                URLQueryItem(name: "lng", value: String(format: "%.4f", locale: Locale(identifier: "en_US_POSIX"), l.lng))]
            }
            webView.load(URLRequest(url: u.url!))
            return
        }
        let onMain = webView.url?.host == siteURL.host && (webView.url?.path ?? "/") == "/"
        if !onMain { webView.load(URLRequest(url: siteURL)); return }   // runs after the page loads
        if webView.isLoading { return }
        QuickActions.pending = nil
        let step: String
        switch a {
        case "mosque": step = "var b=document.getElementById('goNearest');if(!b)return false;b.click();"
        case "radio": step = "var b=document.getElementById('rPlay');if(!b)return false;if(typeof radioOn!=='undefined'&&radioOn!==null)return true;b.click();"
        case "dk:sabah", "dk:masa", "dk:sleep": step = "if(typeof dkOpen!=='function')return false;dkOpen('\(a.dropFirst(3))');"
        default: step = "var m=document.getElementById('nearModal');if(m)m.hidden=true;"
        }
        // Wait until the page is set up (up to 10 s), then go to the top and do the action.
        let js = "(function(){var n=0;(function go(){try{if(document.readyState==='complete'){window.scrollTo(0,0);if((function(){\(step)return true})()!==false)return}}catch(e){}if(++n<40)setTimeout(go,250)})()})()"
        webView.evaluateJavaScript(js)
    }

    var onMainScreen: Bool {
        !failed && !webView.isLoading && webView.url?.host == siteURL.host && (webView.url?.path ?? "/").count <= 1
    }

    /// Back after a long time away: load the newest main screen (only on the main screen,
    /// so a page the user is using, like the counter or the mushaf, is not lost).
    private var awaySince: Date?
    func wentAway() { awaySince = Date() }
    func cameBack() {
        defer { awaySince = nil }
        guard let t = awaySince, Date().timeIntervalSince(t) > 20 * 60, !webView.isLoading else { return }
        let onMain = webView.url?.host == siteURL.host && (webView.url?.path ?? "/").count <= 1
        if onMain { webView.load(URLRequest(url: siteURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 12)) }
    }

    func reload() {
        failed = false
        webView.load(URLRequest(url: siteURL, timeoutInterval: 12))
    }

    private func isOwn(_ url: URL) -> Bool {
        guard let h = url.host?.lowercased() else { return false }
        return ownHosts.contains(where: { h == $0 || h.hasSuffix("." + $0) })
    }

    // Our pages open inside the app; everything else (Maps, WhatsApp, forms, donations) opens outside.
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = action.request.url else { return decisionHandler(.allow) }
        let scheme = url.scheme?.lowercased() ?? ""
        if scheme == "about" || scheme == "blob" || scheme == "data" { return decisionHandler(.allow) }
        if (scheme == "http" || scheme == "https") && isOwn(url) {
            if action.targetFrame == nil { webView.load(URLRequest(url: url)); return decisionHandler(.cancel) }
            return decisionHandler(.allow)
        }
        if action.targetFrame?.isMainFrame == false && (scheme == "http" || scheme == "https") {
            return decisionHandler(.allow) // embedded frames (maps, video)
        }
        UIApplication.shared.open(url)
        decisionHandler(.cancel)
    }

    // target=_blank links
    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if let url = action.request.url {
            if isOwn(url) { webView.load(URLRequest(url: url)) } else { UIApplication.shared.open(url) }
        }
        return nil
    }

    func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
        watch?.cancel()
        #if DEBUG
        print("NAV show", webView.url?.path ?? "-"); fflush(stdout)
        #endif
        compass.userContentController(webView.configuration.userContentController, didReceiveStop: ())
        // Mushaf: turns sideways with the phone
        AppDelegate.allowSideways(webView.url?.path.hasPrefix("/quran") ?? false)
        // الباقيات الصالحات: keep the screen on while the counter page is open
        UIApplication.shared.isIdleTimerDisabled = webView.url?.path.contains("/baqiyat") ?? false
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        failed = false
        if webView.url?.host == siteURL.host && (webView.url?.path ?? "/") == "/" { OfflineCopy.refresh() }
        syncMenuLang()
        runQuickAction()
        Ga.flush(webView)
        #if DEBUG
        // Tests turn the phone sideways: -sideways YES
        if UserDefaults.standard.bool(forKey: "sideways") {
            for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
                scene.requestGeometryUpdate(.iOS(interfaceOrientations: .landscapeRight)) { e in print("TURN refused", e) }
            }
        }
        // Tests read the page text from the console
        if UserDefaults.standard.string(forKey: "openPath") != nil {
            DispatchQueue.main.asyncAfter(deadline: .now() + 6) {
                let js = "JSON.stringify({u:location.href,dk:(function(){var m=document.getElementById('dkModal');return m&&!m.hidden?document.getElementById('dkTitle').textContent:''})(),turned:innerWidth>innerHeight,size:innerWidth+'x'+innerHeight,side:getComputedStyle(document.querySelector('.top')||document.body).paddingLeft,ls:(function(){try{localStorage.setItem('t','1');return localStorage.getItem('t')}catch(e){return 'no'}})(),fonts:[...document.fonts].filter(f=>f.status==='loaded').map(f=>f.family),lines:document.querySelectorAll('#sheet *').length,d:(typeof D!=='undefined'&&!!D),t:document.body.innerText.slice(0,300)})"
                webView.evaluateJavaScript(js) { v, e in print("PAGE", v ?? "nil", e.map { "\($0)" } ?? ""); fflush(stdout) }
            }
        }
        #endif
    }
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        let e = error as NSError
        #if DEBUG
        print("NAV fail", e.code, webView.url?.path ?? "-"); fflush(stdout)
        #endif
        if e.code == NSURLErrorCancelled { return }
        // No internet: open the saved copy of the page (main screen, mushaf, Qibla, adhkar…)
        let failing = (e.userInfo[NSURLErrorFailingURLErrorKey] as? URL) ?? webView.url
        if !openSaved(failing ?? siteURL) { failed = true }
    }

    /// Open our saved copy of this page. The address stays the same, so settings and saved places are kept.
    @discardableResult
    private func openSaved(_ url: URL) -> Bool {
        watch?.cancel()
        guard isOwn(url), let html = OfflineCopy.html(path: url.host == siteURL.host ? url.path : "/offline/") else { return false }
        webView.loadSimulatedRequest(URLRequest(url: url), responseHTML: html)
        return true
    }

    /// Weak internet: if one of our pages does not start to show in 12 seconds, open the saved copy.
    private var watch: Task<Void, Never>?
    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        watch?.cancel()
        #if DEBUG
        print("NAV start", webView.url?.path ?? "-"); fflush(stdout)
        #endif
        guard let url = webView.url, isOwn(url) else { return }
        watch = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 12_000_000_000)
            guard !Task.isCancelled, let self else { return }
            self.webView.stopLoading()
            if !self.openSaved(url) { self.failed = true }
        }
    }
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { webView.reload() }

    // Camera for the Qibla page (our own pages only): no second "site wants the camera" question
    @available(iOS 15.0, *)
    func webView(_ webView: WKWebView, requestMediaCapturePermissionFor origin: WKSecurityOrigin,
                 initiatedByFrame frame: WKFrameInfo, type: WKMediaCaptureType,
                 decisionHandler: @escaping (WKPermissionDecision) -> Void) {
        let own = ownHosts.contains { origin.host == $0 || origin.host.hasSuffix("." + $0) }
        decisionHandler(own && (type == .camera || type == .microphone) ? .grant : .prompt)
    }

    // Motion sensors for the Qibla page (our own pages only): answer at once, no extra question
    @available(iOS 15.0, *)
    func webView(_ webView: WKWebView, requestDeviceOrientationAndMotionPermissionFor origin: WKSecurityOrigin,
                 initiatedByFrame frame: WKFrameInfo, decisionHandler: @escaping (WKPermissionDecision) -> Void) {
        let own = ownHosts.contains { origin.host == $0 || origin.host.hasSuffix("." + $0) }
        decisionHandler(own ? .grant : .prompt)
    }

    // Simple alert / confirm from the site
    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping () -> Void) {
        present(message, cancel: false) { _ in completionHandler() }
    }
    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        present(message, cancel: true, completionHandler)
    }
    // Question with a text box (map page: «ما الخطأ؟» when a visitor reports a mosque)
    func webView(_ webView: WKWebView, runJavaScriptTextInputPanelWithPrompt prompt: String, defaultText: String?,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
        let a = UIAlertController(title: nil, message: prompt, preferredStyle: .alert)
        a.addTextField { $0.text = defaultText }
        a.addAction(UIAlertAction(title: Say.t("cancel"), style: .cancel) { _ in completionHandler(nil) })
        a.addAction(UIAlertAction(title: Say.t("done"), style: .default) { [weak a] _ in completionHandler(a?.textFields?.first?.text ?? "") })
        if let top = topController() { top.present(a, animated: true) } else { completionHandler(nil) }
    }
    private func topController() -> UIViewController? {
        var top = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?.rootViewController
        while let p = top?.presentedViewController { top = p }
        return top
    }
    private func present(_ msg: String, cancel: Bool, _ done: @escaping (Bool) -> Void) {
        let a = UIAlertController(title: nil, message: msg, preferredStyle: .alert)
        if cancel { a.addAction(UIAlertAction(title: Say.t("cancel"), style: .cancel) { _ in done(false) }) }
        a.addAction(UIAlertAction(title: Say.t("done"), style: .default) { _ in done(true) })
        if let top = topController() { top.present(a, animated: true) } else { done(false) }
    }
}

struct WebViewBox: UIViewRepresentable {
    @ObservedObject var model: WebModel
    func makeUIView(context: Context) -> WKWebView { model.webView }
    func updateUIView(_ uiView: WKWebView, context: Context) {}
}

/// Gives the site the iPhone location through the app (replaces navigator.geolocation).
final class GeoBridge: NSObject, WKScriptMessageHandler, CLLocationManagerDelegate {
    weak var webView: WKWebView?
    private let manager = CLLocationManager()
    private var waiting: [Int] = []
    private var watches = Set<Int>()

    static let js = """
    (function(){
      var cbs = {}, n = 0;
      window.__geoOk = function(id, lat, lng, acc, keep){ var c = cbs[id]; if(!c) return;
        try { c.ok({coords:{latitude:lat, longitude:lng, accuracy:acc, altitude:null, altitudeAccuracy:null, heading:null, speed:null}, timestamp:Date.now()}); } catch(e){}
        if(!keep) delete cbs[id]; };
      window.__geoErr = function(id, code, msg){ var c = cbs[id]; if(!c) return;
        if(c.err) try { c.err({code:code, message:msg, PERMISSION_DENIED:1, POSITION_UNAVAILABLE:2, TIMEOUT:3}); } catch(e){}
        delete cbs[id]; };
      var post = function(m){ window.webkit.messageHandlers.geo.postMessage(m); };
      var g = {
        getCurrentPosition: function(ok, err){ var id = ++n; cbs[id] = {ok:ok, err:err}; post({op:"get", id:id}); },
        watchPosition: function(ok, err){ var id = ++n; cbs[id] = {ok:ok, err:err}; post({op:"watch", id:id}); return id; },
        clearWatch: function(id){ delete cbs[id]; post({op:"clear", id:id}); }
      };
      try { Object.defineProperty(navigator, "geolocation", {get: function(){ return g; }, configurable: true}); } catch(e){}
    })();
    """

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
    }

    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let body = message.body as? [String: Any], let op = body["op"] as? String,
              let id = (body["id"] as? NSNumber)?.intValue else { return }
        switch op {
        case "clear":
            watches.remove(id)
            if watches.isEmpty { manager.stopUpdatingLocation() }
            return
        case "watch": watches.insert(id)
        default: waiting.append(id)
        }
        switch manager.authorizationStatus {
        case .denied, .restricted: fail(1, "denied")
        case .notDetermined: manager.requestWhenInUseAuthorization()
        default:
            if let l = manager.location, Date().timeIntervalSince(l.timestamp) < 60, op == "get" { send(l) }
            manager.startUpdatingLocation()
        }
    }

    func locationManagerDidChangeAuthorization(_ m: CLLocationManager) {
        switch m.authorizationStatus {
        case .authorizedWhenInUse, .authorizedAlways:
            if !waiting.isEmpty || !watches.isEmpty { m.startUpdatingLocation() }
        case .denied, .restricted: fail(1, "denied")
        default: break
        }
    }

    func locationManager(_ m: CLLocationManager, didUpdateLocations locs: [CLLocation]) {
        guard let l = locs.last else { return }
        send(l)
        if watches.isEmpty { m.stopUpdatingLocation() }
    }

    func locationManager(_ m: CLLocationManager, didFailWithError error: Error) {
        if (error as NSError).code == CLError.locationUnknown.rawValue { return }
        fail(2, "unavailable")
    }

    private func send(_ l: CLLocation) {
        let lat = l.coordinate.latitude, lng = l.coordinate.longitude, acc = l.horizontalAccuracy
        Prefs.location = (lat, lng)
        WidgetSync.reload()
        Task { @MainActor in NearestGo.refreshInBackground(lat: lat, lng: lng) }
        var js = ""
        for id in waiting { js += "window.__geoOk(\(id),\(lat),\(lng),\(acc),false);" }
        for id in watches { js += "window.__geoOk(\(id),\(lat),\(lng),\(acc),true);" }
        waiting.removeAll()
        DispatchQueue.main.async { self.webView?.evaluateJavaScript(js) }
    }

    private func fail(_ code: Int, _ msg: String) {
        var js = ""
        for id in waiting + Array(watches) { js += "window.__geoErr(\(id),\(code),'\(msg)');" }
        waiting.removeAll(); watches.removeAll()
        DispatchQueue.main.async { self.webView?.evaluateJavaScript(js) }
    }
}


/// The site sends the alert list: {on: Bool, items: [{t: ms, title, body, kind}]}.
/// We keep it and plan the iPhone alerts from it, so they match the screen exactly.
/// Daily Quran wird reminder from the mushaf page: {on, t: "HH:MM"}. Repeats every day.
final class WirdBridge: NSObject, WKScriptMessageHandler {
    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let b = message.body as? [String: Any] else { return }
        UserDefaults.standard.set(b["on"] as? Bool ?? false, forKey: "wird_on")
        UserDefaults.standard.set(b["t"] as? String ?? "20:00", forKey: "wird_t")
        Task {
            if UserDefaults.standard.bool(forKey: "wird_on") { _ = await Alerts.requestPermission() }
            await WirdBridge.add()
        }
    }
    /// Plan (or remove) the daily reminder. Also called after prayer alerts are re-planned.
    static func add() async {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: ["quran_wird"])
        let t = (UserDefaults.standard.string(forKey: "wird_t") ?? "20:00").split(separator: ":").compactMap { Int($0) }
        guard UserDefaults.standard.bool(forKey: "wird_on"), t.count == 2 else { return }
        let c = UNMutableNotificationContent()
        c.title = Say.t("wirdT")
        c.body = Say.t("wirdB")
        c.sound = .default
        c.threadIdentifier = "prayer"   // one group with the prayer alerts
        var d = DateComponents(); d.hour = t[0]; d.minute = t[1]
        try? await center.add(UNNotificationRequest(identifier: "quran_wird", content: c,
                                                    trigger: UNCalendarNotificationTrigger(dateMatching: d, repeats: true)))
    }
}

final class AlertsBridge: NSObject, WKScriptMessageHandler {
    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let body = message.body as? [String: Any] else { return }
        let on = body["on"] as? Bool ?? true
        Prefs.alertsOn = on
        if let items = body["items"] as? [[String: Any]],
           let data = try? JSONSerialization.data(withJSONObject: items) {
            UserDefaults.standard.set(data, forKey: "site_alerts")
        }
        // Adhan alerts for the coming 30 days (only the prayers the user left on)
        if let far = body["far"] as? [[String: Any]],
           let data = try? JSONSerialization.data(withJSONObject: far) {
            UserDefaults.standard.set(data, forKey: "site_far")
        }
        // Prayer times for the widgets (same as the screen)
        if let times = body["times"] as? [[String: Any]] {
            let list = times.compactMap { t -> Shared.SiteTime? in
                guard let k = t["k"] as? String, let a = (t["a"] as? NSNumber)?.doubleValue,
                      let i = (t["i"] as? NSNumber)?.doubleValue else { return nil }
                return Shared.SiteTime(k: k, a: a, i: i, w: t["w"] as? String)
            }
            if !list.isEmpty { Shared.siteTimes = list }
        }
        WidgetSync.reload()
        Task {
            if on { _ = await Alerts.requestPermission() }
            await Alerts.reschedule(nearest: nil)
        }
    }
}

/// 21 Dec 2026: the mushaf page sends an ayah card (PNG, base64) to share with the iPhone share sheet.
final class ShareImgBridge: NSObject, WKScriptMessageHandler {
    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let b = message.body as? [String: Any], let s = b["img"] as? String,
              let d = Data(base64Encoded: s), let img = UIImage(data: d) else { return }
        let text = b["text"] as? String ?? ""
        var top = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?.rootViewController
        while let p = top?.presentedViewController { top = p }
        guard let top else { return }
        let vc = UIActivityViewController(activityItems: text.isEmpty ? [img] : [img, text], applicationActivities: nil)
        if let pop = vc.popoverPresentationController {     // iPad needs an anchor
            pop.sourceView = top.view
            pop.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.midY, width: 1, height: 1)
            pop.permittedArrowDirections = []
        }
        top.present(vc, animated: true)
    }
}
