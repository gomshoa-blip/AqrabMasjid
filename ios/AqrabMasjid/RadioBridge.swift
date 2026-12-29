import AVFoundation
import MediaPlayer
import UIKit
import WebKit
import CoreLocation

/// Radio with Apple's own player (AVPlayer) instead of the web player.
/// The site sends {cmd:"play", gen, urls, title, artist} or {cmd:"stop"};
/// we answer with window.rNative("live" | "lost" | "error" | "stopped", gen).
/// Each station can have backup links: we try them in order before saying "error".
final class RadioBridge: NSObject, WKScriptMessageHandler {
    /// One player for the phone screen and CarPlay (so they never play two stations at once).
    static let shared = RadioBridge()
    weak var webView: WKWebView?
    /// CarPlay listens here, so the car screen always says what happens (also when there is no sound).
    enum CarState: Equatable { case connecting, live, stopped, failed(String) }
    var onState: ((CarState) -> Void)?
    /// Kept here too: a car that joins late still knows what plays (also when the phone started it).
    private(set) var carState: CarState = .stopped
    private func setState(_ s: CarState) { carState = s; onState?(s) }
    var nowTitle: String { title }
    var nowURLs: [URL] { urls }
    /// Riding dua, then the adhkar: what starts when this recording ends
    private var nextUp: (() -> Void)?
    private var duck = false             // short dua: other apps get quieter, not stopped
    private var giveBack = false         // give the sound back to the other apps at the end
    /// The last station started from the car: the car's own «play» button starts it again.
    private var carAgain: (() -> Void)?
    private var fromCar: Bool { gen == -1 }
    private var startedCarAt = Date.distantPast
    /// Why there was no sound (short code, shown in the car and useful in user reports)
    private var why = ""
    private var player: AVPlayer?
    private var urls: [URL] = []
    private var idx = 0
    private var gen = 0
    private var title = "", artist = ""
    private var live = false
    /// A recording (adhkar in the car), not live radio: it stops at the end.
    private var recording = false
    private var statusObs: NSKeyValueObservation?
    private var playObs: NSKeyValueObservation?
    private var waitTimer: Timer?
    private var commandsReady = false
    private var onCall = false            // a phone call (or Siri, an alarm) took the sound: wait for its end
    private var watching = false

    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let body = message.body as? [String: Any], let cmd = body["cmd"] as? String else { return }
        if cmd == "play" {
            let list = (body["urls"] as? [String] ?? []).compactMap { URL(string: $0) }
            guard !list.isEmpty else { return }
            gen = (body["gen"] as? NSNumber)?.intValue ?? 0
            title = body["title"] as? String ?? ""
            artist = body["artist"] as? String ?? ""
            urls = list; idx = 0; recording = false
            carAgain = nil; nextUp = nil; duck = false; giveBack = false
            if rec.on { rec.finish(); }
            clipStop()
            start()
        } else if cmd.hasPrefix("rec") {
            recCommand(cmd, body)
        } else if !(fromCar && player != nil) {     // the page closes its own radio, never the car's
            stop(tell: false)
        }
    }

    // ---- Recordings: save the playing station to a file on the phone (last 5 kept, 10 min max) ----
    private lazy var rec: RadioClipRecorder = {
        let r = RadioClipRecorder()
        r.onChange = { [weak self] msg in self?.recReply(msg) }
        return r
    }()
    private var clip: AVAudioPlayer?
    private var clipName: String?

    private func recCommand(_ cmd: String, _ body: [String: Any]) {
        switch cmd {
        case "recStart":
            guard player != nil, !urls.isEmpty else { recReply("fail:off"); return }
            // the link that plays now first, then the backups
            let i = min(idx, urls.count - 1)
            rec.start(urls: [urls[i]] + urls.enumerated().filter { $0.offset != i }.map { $0.element },
                      station: body["st"] as? String ?? "radio")
        case "recStop": rec.finish()
        case "recPlay":
            guard let n = body["n"] as? String else { return }
            ReciteBridge.shared.stop("stop")
            if player != nil { stop(tell: true) }
            clipStop()
            try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
            try? AVAudioSession.sharedInstance().setActive(true)
            if let p = try? AVAudioPlayer(contentsOf: RadioClipRecorder.dir.appendingPathComponent(n)) {
                clip = p; clipName = n; p.delegate = self
                if p.play() { recReply(nil); return }
                clipStop()
            }
            recReply("noplay")
        case "recShare":
            guard let n = body["n"] as? String else { return }
            shareClip(n, title: body["title"] as? String ?? "")
        case "recPause": clipStop(); recReply(nil)
        case "recDel":
            if let n = body["n"] as? String {
                if clipName == n { clipStop() }
                try? FileManager.default.removeItem(at: RadioClipRecorder.dir.appendingPathComponent(n))
            }
            recReply(nil)
        default: recReply(nil)
        }
    }

    private func clipStop() { clip?.stop(); clip = nil; clipName = nil }

    /// iPhone share sheet (WhatsApp, Files, AirDrop...). The shared copy gets a readable name.
    private func shareClip(_ n: String, title: String) {
        guard let src = RadioClipRecorder.files().first(where: { $0.lastPathComponent == n }) else { recReply("noshare"); return }
        let parts = src.deletingPathExtension().lastPathComponent.split(separator: "_")
        let when = Date(timeIntervalSince1970: (parts.count > 1 ? Double(parts[1]) ?? 0 : 0) / 1000)
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HH-mm"
        let bad = CharacterSet(charactersIn: "/\\:?%*|\"<>\n")
        let name = title.components(separatedBy: bad).joined(separator: " ").trimmingCharacters(in: .whitespaces)
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("share", isDirectory: true)
        let copy = dir.appendingPathComponent("\(name.isEmpty ? "Radio" : String(name.prefix(60))) \(f.string(from: when)).\(src.pathExtension)")
        do {
            try? FileManager.default.removeItem(at: dir)
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            try FileManager.default.copyItem(at: src, to: copy)
        } catch { recReply("noshare"); return }
        var top = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?.rootViewController
        while let p = top?.presentedViewController { top = p }
        guard let top else { recReply("noshare"); return }
        let vc = UIActivityViewController(activityItems: [copy], applicationActivities: nil)
        if let pop = vc.popoverPresentationController {     // iPad needs an anchor
            pop.sourceView = top.view
            pop.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.midY, width: 1, height: 1)
            pop.permittedArrowDirections = []
        }
        top.present(vc, animated: true)
    }

    private func recReply(_ msg: String?) {
        var o: [String: Any] = ["on": rec.on, "at": rec.startedAt, "list": RadioClipRecorder.list(), "share": true]
        if let c = clipName { o["playing"] = c }
        if let m = msg { o["msg"] = m }
        guard let d = try? JSONSerialization.data(withJSONObject: o), let j = String(data: d, encoding: .utf8) else { return }
        DispatchQueue.main.async { self.webView?.evaluateJavaScript("window.rRecNative && window.rRecNative(\(j));") }
    }

    /// Play from CarPlay (no web page needed).
    func playCar(urls list: [URL], title t: String, artist a: String, recording r: Bool = false,
                 duck d: Bool = false, giveBack g: Bool = false, then: (() -> Void)? = nil) {
        guard !list.isEmpty else { return }
        nextUp = then; duck = d; giveBack = g
        // A sound from the phone page (adhkar) would play under this one
        DispatchQueue.main.async { self.webView?.pauseAllMediaPlayback(completionHandler: nil) }
        if rec.on { rec.finish() }
        clipStop()
        let pageWasOn = player != nil && !fromCar
        gen = -1                     // the page ignores events with another number
        if pageWasOn { send("stopped") }     // the phone page shows its radio as closed
        title = t; artist = a
        urls = list; idx = 0; recording = r
        startedCarAt = Date()
        carAgain = { [weak self] in self?.playCar(urls: list, title: t, artist: a, recording: r) }
        start()
    }

    func stopCar() { stop(tell: true) }

    /// Our microphone starts: the radio and a playing clip stop, and the phone's sound stays with us.
    func stopForMic() {
        giveBack = false
        if clip != nil { clipStop(); recReply(nil) }
        if player != nil { stop(tell: true) }
    }

    /// Same station or recording again, from the car («تشغيل» in the first row).
    var canPlayAgain: Bool { !urls.isEmpty }
    func again() {
        if let carAgain { carAgain() } else { playCar(urls: urls, title: title, artist: artist, recording: recording) }
    }

    var isPlaying: Bool { player != nil }
    var clipOn: Bool { clip != nil }

    /// The Quran recitation starts: close the radio and any recording that plays.
    func quiet() {
        if player != nil { stop(tell: true) }
        if clip != nil { clipStop(); recReply(nil) }
    }

    private func start() {
        ReciteBridge.shared.stop("stop")     // only one sound: close the Quran recitation
        clear()
        live = false
        why = ""
        openSession()
        setupCommands()
        watchSound()
        let item = AVPlayerItem(url: urls[idx])
        let p = AVPlayer(playerItem: item)
        p.automaticallyWaitsToMinimizeStalling = true
        player = p
        statusObs = item.observe(\.status) { [weak self] it, _ in
            DispatchQueue.main.async { if it.status == .failed { self?.next() } }
        }
        playObs = p.observe(\.timeControlStatus) { [weak self] pl, _ in
            DispatchQueue.main.async { self?.changed(pl.timeControlStatus) }
        }
        NotificationCenter.default.addObserver(self, selector: #selector(ended(_:)), name: .AVPlayerItemFailedToPlayToEndTime, object: item)
        NotificationCenter.default.addObserver(self, selector: #selector(ended(_:)), name: .AVPlayerItemDidPlayToEndTime, object: item)
        // No sound after 20 s: try the next link
        waitTimer = Timer.scheduledTimer(withTimeInterval: 20, repeats: false) { [weak self] _ in
            guard let self, !self.live else { return }
            self.next()
        }
        p.play()
        nowPlaying()
        setState(.connecting)
    }

    /// Take the sound. From the car, with the app not open on the phone, iOS can refuse to stop the sound of
    /// other apps (error 560557684, cannotInterruptOthers) and then nothing plays: play next to them instead.
    private func openSession() {
        let s = AVAudioSession.sharedInstance()
        do {
            try s.setCategory(.playback, mode: .default, options: duck ? [.duckOthers] : [])
            try s.setActive(true)
        } catch {
            why = "S\((error as NSError).code)"
            do {
                try s.setCategory(.playback, mode: .default, options: [.mixWithOthers])
                try s.setActive(true)
            } catch { why += "/\((error as NSError).code)" }
        }
    }

    /// Phone calls and headphones (kept for the whole life of the app).
    private func watchSound() {
        guard !watching else { return }
        watching = true
        let nc = NotificationCenter.default
        nc.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in self?.interrupted(n) }
        nc.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] n in
            // Headphones out or car left: iOS stops the sound, so the buttons must say stopped
            guard let self, self.player != nil,
                  (n.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt) == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue,
                  !(self.fromCar && Date().timeIntervalSince(self.startedCarAt) < 3) else { return }
            self.stop(tell: true)
        }
    }

    private func interrupted(_ n: Notification) {
        guard player != nil, let v = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt else { return }
        if v == AVAudioSession.InterruptionType.began.rawValue {
            onCall = true
            waitTimer?.invalidate()
            send("call")
            setState(.connecting)
        } else if onCall {
            onCall = false
            let opt = AVAudioSession.InterruptionOptions(rawValue: n.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0)
            guard opt.contains(.shouldResume) else { stop(tell: true); return }
            // Live radio starts again now; a recording goes on from the same place
            let at = recording ? player?.currentTime() : nil
            start()
            if let at { player?.seek(to: at) }
        }
    }

    private func changed(_ s: AVPlayer.TimeControlStatus) {
        guard player != nil else { return }
        switch s {
        case .playing:
            onCall = false
            waitTimer?.invalidate()
            live = true
            send("live")
            setState(.live)
        case .waitingToPlayAtSpecifiedRate:
            if live { send("lost") }
        default: break
        }
    }

    @objc private func ended(_ n: Notification) {
        let finished = n.name == .AVPlayerItemDidPlayToEndTime
        DispatchQueue.main.async {
            if self.onCall { return }        // started again after the call
            if self.recording, self.live {
                if finished {
                    if let go = self.nextUp { self.nextUp = nil; go() } else { self.stop(tell: true) }
                    return
                }
                // The internet dropped: go on from the same place
                let at = self.player?.currentTime() ?? .zero
                self.live = false; self.start()
                self.player?.seek(to: at)
                return
            }
            if self.live { self.live = false; self.idx = 0; self.send("lost"); self.start() } else { self.next() }
        }
    }

    /// This link did not work: try the next one, or tell the site it failed.
    private func next() {
        guard player != nil, !onCall else { return }
        if idx + 1 < urls.count { idx += 1; start(); return }
        if let go = nextUp { nextUp = nil; go(); return }
        let e = player?.currentItem?.error as NSError?
        let code = [why, e.map { "P\($0.code)" } ?? "T"].filter { !$0.isEmpty }.joined(separator: " ")
        stop(tell: false); send("error")
        setState(.failed(code))
    }

    private func stop(tell: Bool) {
        if rec.on { rec.finish() }
        nextUp = nil
        clear()
        if giveBack {
            giveBack = false
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) {
                guard self.player == nil, self.clip == nil, !ReciteBridge.shared.isOn else { return }
                try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            }
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        if tell { send("stopped") }
        setState(.stopped)
    }

    private func clear() {
        onCall = false
        waitTimer?.invalidate(); waitTimer = nil
        statusObs = nil; playObs = nil
        NotificationCenter.default.removeObserver(self)
        player?.pause()
        player = nil
    }

    private func send(_ ev: String) {
        let js = "window.rNative && window.rNative('\(ev)', \(gen));"
        DispatchQueue.main.async { self.webView?.evaluateJavaScript(js) }
    }

    // Lock screen and headphones: show the station, allow stop.
    private func nowPlaying() {
        var info: [String: Any] = [MPMediaItemPropertyTitle: title, MPMediaItemPropertyArtist: artist,
                                   MPNowPlayingInfoPropertyIsLiveStream: !recording]
        if let img = UIImage(named: "AppIcon") ?? UIImage(named: "icon-1024") {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: img.size) { _ in img }
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
        // Live radio: no 10-second skip buttons and no seek bar on the lock screen
        let rc = MPRemoteCommandCenter.shared()
        for c in [rc.skipForwardCommand, rc.skipBackwardCommand, rc.seekForwardCommand, rc.seekBackwardCommand,
                  rc.changePlaybackPositionCommand, rc.nextTrackCommand, rc.previousTrackCommand] as [MPRemoteCommand] {
            c.removeTarget(nil)
            c.isEnabled = false
        }
    }

    private func setupCommands() {
        guard !commandsReady else { return }
        commandsReady = true
        let rc = MPRemoteCommandCenter.shared()
        let off: (MPRemoteCommandEvent) -> MPRemoteCommandHandlerStatus = { [weak self] _ in
            // The recitation uses the same lock-screen buttons: not for the radio then
            DispatchQueue.main.async {
                guard let self, !ReciteBridge.shared.isOn else { return }
                // Some cars send pause / toggle by themselves when the sound moves to the iPhone
                if self.fromCar, self.player != nil, Date().timeIntervalSince(self.startedCarAt) < 3 { return }
                self.stop(tell: true)
            }
            return .success
        }
        rc.pauseCommand.addTarget(handler: off)
        rc.stopCommand.addTarget(handler: off)
        rc.togglePlayPauseCommand.addTarget { [weak self] e in
            // One button for both: start the car's last station again if nothing plays
            guard let self, self.player == nil, !ReciteBridge.shared.isOn, let again = self.carAgain else { return off(e) }
            DispatchQueue.main.async { again() }
            return .success
        }
        // Play from the lock screen: let the site start its selected station (keeps the screen in step)
        rc.playCommand.addTarget { [weak self] _ in
            DispatchQueue.main.async {
                guard let self, !ReciteBridge.shared.isOn else { return }
                if self.fromCar, self.player != nil { return }            // the car's station already plays
                if let again = self.carAgain { again(); return }
                self.webView?.evaluateJavaScript("typeof radioPlay==='function'&&radioOn===null&&radioPlay(radioSel)")
            }
            return .success
        }
    }
}

extension RadioBridge: AVAudioPlayerDelegate {
    func audioPlayerDidFinishPlaying(_ p: AVAudioPlayer, successfully flag: Bool) {
        DispatchQueue.main.async { self.clipStop(); self.recReply(nil) }
    }
}

/// Writes the live stream (MP3/AAC) to a file while it plays. Files stay on the phone only.
/// File name: rec_<start ms>_<seconds>_<station>.<mp3|aac>
final class RadioClipRecorder: NSObject, URLSessionDataDelegate {
    static let maxFiles = 5
    static let maxSeconds: TimeInterval = 600
    static var dir: URL {
        let d = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("clips", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }
    var onChange: ((String?) -> Void)?
    private(set) var on = false
    private(set) var startedAt: Double = 0     // ms, for the timer on the page
    private var session: URLSession?
    private var out: FileHandle?
    private var part: URL?
    private var station = "radio"
    private var ext = "mp3"
    private var bytes = 0
    private var limit: Timer?

    private var links: [URL] = []
    private var linkI = 0

    func start(urls: [URL], station st: String) {
        guard !on, !urls.isEmpty else { return }
        links = urls; linkI = 0
        station = st.filter { $0.isLetter || $0.isNumber }
        let f = Self.dir.appendingPathComponent("rec_now.part")
        try? FileManager.default.removeItem(at: f)
        FileManager.default.createFile(atPath: f.path, contents: nil)
        guard let h = try? FileHandle(forWritingTo: f) else { onChange?("fail:file"); return }
        out = h; part = f; bytes = 0; ext = "mp3"
        on = true; startedAt = Date().timeIntervalSince1970 * 1000
        connect()
        limit = Timer.scheduledTimer(withTimeInterval: Self.maxSeconds, repeats: false) { [weak self] _ in self?.finish() }
        onChange?(nil)
    }

    /// Open the stream. Like a browser, so old Shoutcast servers answer HTTP (not "ICY", which iOS refuses).
    private func connect() {
        session?.invalidateAndCancel()
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 20
        let s = URLSession(configuration: cfg, delegate: self, delegateQueue: OperationQueue.main)
        session = s
        var r = URLRequest(url: links[linkI])
        r.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1", forHTTPHeaderField: "User-Agent")
        r.setValue("0", forHTTPHeaderField: "Icy-MetaData")
        r.setValue("*/*", forHTTPHeaderField: "Accept")
        s.dataTask(with: r).resume()
    }

    private var why = ""

    /// Stop and keep the file (nothing is kept if almost nothing was recorded).
    func finish() {
        guard on else { return }
        on = false
        limit?.invalidate(); limit = nil
        session?.invalidateAndCancel(); session = nil
        try? out?.close(); out = nil
        let secs = Int((Date().timeIntervalSince1970 * 1000 - startedAt) / 1000)
        var msg: String? = "fail:" + (why.isEmpty ? "short" : why)
        why = ""
        if let p = part, bytes > 16_000, secs >= 2 {
            let name = "rec_\(Int64(startedAt))_\(secs)_\(station).\(ext)"
            try? FileManager.default.moveItem(at: p, to: Self.dir.appendingPathComponent(name))
            msg = "saved"
        } else if let p = part { try? FileManager.default.removeItem(at: p) }
        part = nil
        Self.prune()
        onChange?(msg)
    }

    func urlSession(_ s: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        guard s === session else { completionHandler(.cancel); return }
        if let h = response as? HTTPURLResponse, !(200...299).contains(h.statusCode) {
            why = "http\(h.statusCode)"; completionHandler(.cancel); return
        }
        let t = (response.mimeType ?? "").lowercased()
        if t.contains("aac") || t.contains("mp4") { ext = "aac" }
        completionHandler(.allow)
    }

    func urlSession(_ s: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        guard on, s === session, let h = out else { return }
        h.write(data); bytes += data.count
    }

    func urlSession(_ s: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard on, s === session else { return }     // an old link we closed
        // Nothing came from this link: try the next one before giving up
        if bytes == 0, linkI + 1 < links.count { linkI += 1; why = ""; connect(); return }
        if bytes == 0, why.isEmpty { why = "net" + ((error as NSError?).map { String($0.code) } ?? "") }
        finish()               // the stream dropped: keep what we have
    }

    static func files() -> [URL] {
        let all = (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? []
        return all.filter { $0.lastPathComponent.hasPrefix("rec_") && $0.pathExtension != "part" }
            .sorted { $0.lastPathComponent > $1.lastPathComponent }
    }

    static func prune() { for f in files().dropFirst(maxFiles) { try? FileManager.default.removeItem(at: f) } }

    static func list() -> [[String: Any]] {
        files().prefix(maxFiles).map { f in
            let p = f.deletingPathExtension().lastPathComponent.split(separator: "_")
            let t = p.count > 1 ? Double(p[1]) ?? 0 : 0
            let d = p.count > 2 ? Int(p[2]) ?? 0 : 0
            let st = p.count > 3 ? String(p[3]) : ""
            return ["n": f.lastPathComponent, "t": t, "d": d, "st": st]
        }
    }
}

/// Compass for the Qibla page from the iPhone itself (the web compass does not work inside the app).
/// The page posts "start" / "stop"; we answer window.__heading(magnetic heading), like Safari's webkitCompassHeading.
final class CompassBridge: NSObject, WKScriptMessageHandler, CLLocationManagerDelegate {
    weak var webView: WKWebView?
    private let manager = CLLocationManager()

    override init() {
        super.init()
        manager.delegate = self
        manager.headingFilter = 1
    }

    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard CLLocationManager.headingAvailable() else { return }
        if (message.body as? String) == "stop" { manager.stopUpdatingHeading() } else { manager.startUpdatingHeading() }
    }

    /// Called when a new page opens: stop until the Qibla page asks again.
    func userContentController(_ c: WKUserContentController, didReceiveStop: Void) { manager.stopUpdatingHeading() }

    func locationManager(_ m: CLLocationManager, didUpdateHeading h: CLHeading) {
        guard h.headingAccuracy >= 0 else { return }
        let js = "window.__heading && window.__heading(\(h.magneticHeading));"
        DispatchQueue.main.async { self.webView?.evaluateJavaScript(js) }
    }

    func locationManagerShouldDisplayHeadingCalibration(_ m: CLLocationManager) -> Bool { true }
}
