import AVFoundation
import MediaPlayer
import UIKit
import WebKit

/// Quran recitation from the mushaf page with Apple's own player (AVQueuePlayer), so it keeps going
/// with the screen locked or in another app. (If the user swipes the app away, iOS stops it.)
/// The page sends the whole list of ayahs once; after that the page is not needed.
/// List item: "002005" (surah + ayah), "002001b" = the Basmala before ayah 2:1.
/// We answer with window.rcNative({...}). Same messages as Android (ReciteService.kt).
final class ReciteBridge: NSObject, WKScriptMessageHandler {
    static let shared = ReciteBridge()
    weak var webView: WKWebView?

    private var items: [String] = []
    private var idx = 0
    private var loop = -1                 // after the last item go back to this one (-1 = finish)
    private var base = "", rid = "", reciter = "", ui = ""
    private var surahFiles = false
    private var names: [String] = []
    private var gen: Double = 0
    private var until: Double = 0         // sleep timer (ms clock time), 0 = off

    private var q: AVQueuePlayer?
    private var place: [ObjectIdentifier: Int] = [:]    // player item -> place in the list
    private var lastQueued = 0
    private var obs: [NSKeyValueObservation] = []
    private var itemObs: NSKeyValueObservation?
    private var want = false              // the user wants sound (not paused)
    private var resumeAfterCall = false
    private var failed = false
    private var tries = 0
    private var retry: Timer?
    private var sleepTimer: Timer?
    private var tokens: [(MPRemoteCommand, Any)] = []
    private var task: UIBackgroundTaskIdentifier = .invalid

    var isOn: Bool { !items.isEmpty }
    /// The car's first row: what is read, and play / pause from there.
    var onChange: (() -> Void)?
    var isRunning: Bool { isOn && want }
    func toggle() { if want { pause() } else { resume() } }
    var nowTitle: String {
        guard items.indices.contains(idx) else { return "" }
        let k = items[idx]
        let s = Int(k.prefix(3)) ?? 1, a = Int(k.dropFirst(3).prefix(3)) ?? 1
        let t = "سورة " + (names.indices.contains(s - 1) ? names[s - 1] : "")
        return surahFiles ? t : t + " – الآية \(a)"
    }

    private override init() {
        super.init()
        let nc = NotificationCenter.default
        nc.addObserver(self, selector: #selector(interrupted(_:)), name: AVAudioSession.interruptionNotification, object: nil)
        nc.addObserver(self, selector: #selector(routeChanged(_:)), name: AVAudioSession.routeChangeNotification, object: nil)
        nc.addObserver(self, selector: #selector(brokeInside(_:)), name: .AVPlayerItemFailedToPlayToEndTime, object: nil)
    }

    // MARK: Commands from the page

    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard message.frameInfo.isMainFrame, let s = message.body as? String, let d = s.data(using: .utf8),
              let o = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any], let cmd = o["c"] as? String else { return }
        if cmd == "play" { begin(o); return }
        if cmd == "stop" { stop(nil); return }
        guard isOn else { tell(["st": "gone"]); return }
        switch cmd {
        case "pause": pause()
        case "resume": resume()
        case "seek": seek((o["t"] as? NSNumber)?.doubleValue ?? 0)
        case "sync": report()
        case "hello":
            gen = (o["gen"] as? NSNumber)?.doubleValue ?? gen
            report("hello")
        case "update": update(o)
        default: break
        }
    }

    private func split(_ o: [String: Any]) -> [String] {
        (o["items"] as? String ?? "").split(separator: ",").map(String.init).filter { $0.count >= 6 }
    }

    private func load(_ o: [String: Any]) {
        items = split(o)
        loop = (o["loop"] as? NSNumber)?.intValue ?? -1
        ui = o["ui"] as? String ?? ""
        until = (o["until"] as? NSNumber)?.doubleValue ?? 0
        sleepTimer?.invalidate(); sleepTimer = nil
        if until > 0 {
            sleepTimer = Timer.scheduledTimer(withTimeInterval: max(0, until / 1000 - Date().timeIntervalSince1970), repeats: false) { [weak self] _ in self?.stop("time") }
        }
    }

    private func begin(_ o: [String: Any]) {
        let b = o["base"] as? String ?? ""
        let host = URL(string: b)?.host ?? ""
        let ok = b.hasPrefix("https://") && ["everyayah.com", "mp3quran.net"].contains { host == $0 || host.hasSuffix("." + $0) }
        load(o)
        guard ok, !items.isEmpty else { stop("error"); return }
        RadioBridge.shared.quiet()        // only one sound
        base = b
        rid = o["rid"] as? String ?? ""; reciter = o["rec"] as? String ?? ""
        surahFiles = (o["sur"] as? NSNumber)?.boolValue ?? false
        names = (o["names"] as? String ?? "").components(separatedBy: "|")
        gen = (o["gen"] as? NSNumber)?.doubleValue ?? 0
        idx = min(max(0, (o["at"] as? NSNumber)?.intValue ?? 0), items.count - 1)
        tries = 0; failed = false; want = true
        commands(true)
        open(at: 0)
    }

    /// New repeat / timer: change what comes next, the ayah playing now is not cut.
    private func update(_ o: [String: Any]) {
        guard items.indices.contains(idx) else { return }
        let now = items[idx], new = split(o)
        var i = max(0, (o["at"] as? NSNumber)?.intValue ?? 0)
        let end = min(new.count, i + 400)
        while i < end, new[i] != now { i += 1 }
        guard i < end else { report("late"); return }   // we moved on meanwhile: the page sends the list again
        load(o)
        idx = i
        guard let q, let cur = q.currentItem else { return }
        for it in q.items() where it !== cur { q.remove(it) }
        place = [ObjectIdentifier(cur): idx]
        lastQueued = idx
        fill()
    }

    // MARK: Player

    private func url(_ key: String) -> URL? {
        if surahFiles { return URL(string: base + key.prefix(3) + ".mp3") }
        return URL(string: base + (key.hasSuffix("b") ? "001001" : String(key.prefix(6))) + ".mp3")
    }

    private func after(_ i: Int) -> Int { i + 1 < items.count ? i + 1 : (items.indices.contains(loop) ? loop : -1) }

    /// Keep the next items ready (no gap between ayahs, and iOS does not stop us in the background).
    private func fill() {
        guard let q else { return }
        while q.items().count < 4 {
            let n = after(lastQueued)
            guard n >= 0, let u = url(items[n]) else { return }
            let it = AVPlayerItem(url: u)
            place[ObjectIdentifier(it)] = n
            q.insert(it, after: nil)
            lastQueued = n
        }
    }

    private func open(at sec: Double) {
        retry?.invalidate(); retry = nil
        closePlayer()
        guard items.indices.contains(idx), let u = url(items[idx]) else { stop("error"); return }
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
        try? AVAudioSession.sharedInstance().setActive(true)
        let first = AVPlayerItem(url: u)
        let p = AVQueuePlayer(playerItem: first)
        p.automaticallyWaitsToMinimizeStalling = true
        place = [ObjectIdentifier(first): idx]
        lastQueued = idx
        q = p
        fill()
        obs = [
            p.observe(\.currentItem) { [weak self] pl, _ in DispatchQueue.main.async { if self?.q === pl { self?.moved() } } },
            p.observe(\.timeControlStatus) { [weak self] pl, _ in DispatchQueue.main.async { if self?.q === pl { self?.changed() } } },
        ]
        watch(first)
        if sec > 0 { first.seek(to: CMTime(seconds: sec, preferredTimescale: 600), completionHandler: nil) }
        if want { p.play() }
        changed()
    }

    private func watch(_ it: AVPlayerItem) {
        itemObs = it.observe(\.status, options: [.initial, .new]) { [weak self] i, _ in
            DispatchQueue.main.async {
                guard let self, self.q?.currentItem === i else { return }
                if i.status == .failed { self.broke() } else if i.status == .readyToPlay { self.changed() }
            }
        }
    }

    /// The player went to the next item (or has nothing left).
    private func moved() {
        guard let q else { return }
        if let it = q.currentItem {
            guard let n = place[ObjectIdentifier(it)] else { return }
            let live = Set(q.items().map { ObjectIdentifier($0) })
            place = place.filter { live.contains($0.key) }
            idx = n
            watch(it)
            fill()
            changed()
        } else if retry == nil {
            let n = after(idx)
            if n < 0 { stop("list") } else { idx = n; broke(at: 0) }   // the next ones could not load: try again
        }
    }

    @objc private func brokeInside(_ n: Notification) {
        guard let it = n.object as? AVPlayerItem else { return }
        DispatchQueue.main.async { if self.q?.currentItem === it { self.broke() } }
    }

    /// The internet is cut: try again from the same place (2 s, 4 s, 8 s …).
    private func broke(at sec: Double? = nil) {
        guard q != nil, retry == nil else { return }
        let t = sec ?? position
        closePlayer()
        guard want, tries < 8 else { failed = want; want = false; endTask(); changed(); return }
        if task == .invalid { task = UIApplication.shared.beginBackgroundTask { [weak self] in self?.endTask() } }
        let wait = min(2.0 * Double(1 << min(tries, 4)), 20)
        tries += 1
        retry = Timer.scheduledTimer(withTimeInterval: wait, repeats: false) { [weak self] _ in self?.open(at: t) }
        changed()
    }

    private func endTask() {
        if task != .invalid { UIApplication.shared.endBackgroundTask(task); task = .invalid }
    }

    private func closePlayer() {
        obs.forEach { $0.invalidate() }; obs = []
        itemObs?.invalidate(); itemObs = nil
        q?.pause(); q?.removeAllItems()
        q = nil
        place = [:]
    }

    private var position: Double {
        let t = q?.currentTime().seconds ?? 0
        return t.isFinite ? max(0, t) : 0
    }
    private var duration: Double {
        let d = q?.currentItem?.duration.seconds ?? 0
        return d.isFinite ? d : 0
    }

    /// Pause (the page, the lock screen, or our microphone starts).
    func pause() {
        guard isOn else { return }
        want = false; resumeAfterCall = false
        retry?.invalidate(); retry = nil; endTask()
        q?.pause()
        changed()
    }

    private func resume() {
        guard isOn else { return }
        want = true; failed = false
        if let q {
            try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
            try? AVAudioSession.sharedInstance().setActive(true)
            q.play(); changed()
        } else { tries = 0; open(at: 0) }
    }

    private func seek(_ t: Double) {
        q?.seek(to: CMTime(seconds: max(0, t), preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            DispatchQueue.main.async { self?.changed() }
        }
    }

    /// Next / previous ayah (or surah) from the lock screen. Repeats of one ayah count as one.
    private func step(_ d: Int) {
        guard items.indices.contains(idx) else { return }
        func v(_ i: Int) -> Substring { items[i].prefix(6) }
        var i = idx
        if d > 0 {
            while i < items.count, v(i) == v(idx) { i += 1 }
            if i >= items.count { if items.indices.contains(loop) { i = loop } else { return } }
        } else {
            while i > 0, v(i - 1) == v(idx) { i -= 1 }
            if i > 0 { i -= 1; while i > 0, v(i - 1) == v(i) { i -= 1 } }
        }
        idx = i; tries = 0; failed = false; want = true
        open(at: 0)
    }

    /// why: nil = the page asked; "list" = finished; "time" = sleep timer; "stop" = closed outside the page.
    func stop(_ why: String?) {
        let had = isOn
        retry?.invalidate(); retry = nil
        sleepTimer?.invalidate(); sleepTimer = nil
        endTask()
        closePlayer()
        items = []; want = false; resumeAfterCall = false; failed = false
        guard had || why == "error" else { return }
        commands(false)
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        if let why { tell(["st": "end", "gen": gen, "why": why]) }
        onChange?()
    }

    // MARK: Phone calls, headphones

    @objc private func interrupted(_ n: Notification) {
        guard let v = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt, let t = AVAudioSession.InterruptionType(rawValue: v) else { return }
        let opt = AVAudioSession.InterruptionOptions(rawValue: n.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0)
        DispatchQueue.main.async {
            guard self.isOn else { return }
            if t == .began { self.resumeAfterCall = self.want; self.want = false; self.changed() }
            else if self.resumeAfterCall {
                self.resumeAfterCall = false
                if opt.contains(.shouldResume) { self.resume() }
            }
        }
    }

    @objc private func routeChanged(_ n: Notification) {
        guard let v = n.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
              AVAudioSession.RouteChangeReason(rawValue: v) == .oldDeviceUnavailable else { return }
        DispatchQueue.main.async { if self.isOn, self.want { self.pause() } }
    }

    // MARK: Tell the page and the lock screen

    private func changed() {
        if q?.timeControlStatus == .playing { tries = 0; failed = false; endTask() }
        report(); nowPlaying()
        onChange?()
    }

    private func report(_ st: String = "now") {
        guard items.indices.contains(idx) else { return }
        tell(["st": st, "gen": gen, "i": idx, "key": items[idx], "pos": position, "dur": duration,
              "run": q?.timeControlStatus == .playing, "paused": !want, "err": failed, "rid": rid, "ui": ui, "until": until])
    }

    private func tell(_ o: [String: Any]) {
        guard let d = try? JSONSerialization.data(withJSONObject: o), let j = String(data: d, encoding: .utf8) else { return }
        DispatchQueue.main.async { self.webView?.evaluateJavaScript("window.rcNative && rcNative(\(j));") }
    }

    private func nowPlaying() {
        guard items.indices.contains(idx) else { return }
        var info: [String: Any] = [MPMediaItemPropertyTitle: nowTitle, MPMediaItemPropertyArtist: reciter,
                                   MPNowPlayingInfoPropertyElapsedPlaybackTime: position,
                                   MPNowPlayingInfoPropertyPlaybackRate: q?.timeControlStatus == .playing ? 1.0 : 0.0]
        if duration > 0 { info[MPMediaItemPropertyPlaybackDuration] = duration }
        if let img = UIImage(named: "AppIcon") ?? UIImage(named: "icon-1024") {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: img.size) { _ in img }
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    /// Lock screen / headphones buttons, only while the recitation is open (the radio has its own).
    private func commands(_ on: Bool) {
        tokens.forEach { $0.0.removeTarget($0.1) }
        tokens = []
        let rc = MPRemoteCommandCenter.shared()
        let mine: [MPRemoteCommand] = [rc.nextTrackCommand, rc.previousTrackCommand, rc.changePlaybackPositionCommand]
        mine.forEach { $0.isEnabled = on }
        guard on else { return }
        func add(_ c: MPRemoteCommand, _ f: @escaping (MPRemoteCommandEvent) -> Void) {
            tokens.append((c, c.addTarget { e in DispatchQueue.main.async { f(e) }; return .success }))
        }
        add(rc.playCommand) { [weak self] _ in self?.resume() }
        add(rc.pauseCommand) { [weak self] _ in self?.pause() }
        add(rc.stopCommand) { [weak self] _ in self?.stop("stop") }
        add(rc.togglePlayPauseCommand) { [weak self] _ in guard let self else { return }; if self.want { self.pause() } else { self.resume() } }
        add(rc.nextTrackCommand) { [weak self] _ in self?.step(1) }
        add(rc.previousTrackCommand) { [weak self] _ in self?.step(-1) }
        add(rc.changePlaybackPositionCommand) { [weak self] e in
            if let p = e as? MPChangePlaybackPositionCommandEvent { self?.seek(p.positionTime) }
        }
    }
}
