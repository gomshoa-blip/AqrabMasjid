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
    /// CarPlay listens here: true = sound is playing, false = stopped.
    var onPlaying: ((Bool) -> Void)?
    private var player: AVPlayer?
    private var urls: [URL] = []
    private var idx = 0
    private var gen = 0
    private var title = "", artist = ""
    private var live = false
    private var statusObs: NSKeyValueObservation?
    private var playObs: NSKeyValueObservation?
    private var waitTimer: Timer?
    private var commandsReady = false

    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let body = message.body as? [String: Any], let cmd = body["cmd"] as? String else { return }
        if cmd == "play" {
            let list = (body["urls"] as? [String] ?? []).compactMap { URL(string: $0) }
            guard !list.isEmpty else { return }
            gen = (body["gen"] as? NSNumber)?.intValue ?? 0
            title = body["title"] as? String ?? ""
            artist = body["artist"] as? String ?? ""
            urls = list; idx = 0
            start()
        } else {
            stop(tell: false)
        }
    }

    /// Play from CarPlay (no web page needed).
    func playCar(urls list: [URL], title t: String, artist a: String) {
        guard !list.isEmpty else { return }
        gen = -1                     // the page ignores events with another number
        title = t; artist = a
        urls = list; idx = 0
        start()
    }

    func stopCar() { stop(tell: true) }

    var isPlaying: Bool { player != nil }

    private func start() {
        clear()
        live = false
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
        try? AVAudioSession.sharedInstance().setActive(true)
        setupCommands()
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
        NotificationCenter.default.addObserver(self, selector: #selector(ended), name: .AVPlayerItemFailedToPlayToEndTime, object: item)
        NotificationCenter.default.addObserver(self, selector: #selector(ended), name: .AVPlayerItemDidPlayToEndTime, object: item)
        // No sound after 20 s: try the next link
        waitTimer = Timer.scheduledTimer(withTimeInterval: 20, repeats: false) { [weak self] _ in
            guard let self, !self.live else { return }
            self.next()
        }
        p.play()
        nowPlaying()
    }

    private func changed(_ s: AVPlayer.TimeControlStatus) {
        guard player != nil else { return }
        switch s {
        case .playing:
            waitTimer?.invalidate()
            live = true
            send("live")
            onPlaying?(true)
        case .waitingToPlayAtSpecifiedRate:
            if live { send("lost") }
        default: break
        }
    }

    @objc private func ended() {
        DispatchQueue.main.async {
            if self.live { self.live = false; self.idx = 0; self.send("lost"); self.start() } else { self.next() }
        }
    }

    /// This link did not work: try the next one, or tell the site it failed.
    private func next() {
        guard player != nil else { return }
        if idx + 1 < urls.count { idx += 1; start() } else { stop(tell: false); send("error") }
    }

    private func stop(tell: Bool) {
        clear()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        if tell { send("stopped") }
        onPlaying?(false)
    }

    private func clear() {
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
                                   MPNowPlayingInfoPropertyIsLiveStream: true]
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
            DispatchQueue.main.async { self?.stop(tell: true) }
            return .success
        }
        rc.pauseCommand.addTarget(handler: off)
        rc.stopCommand.addTarget(handler: off)
        rc.togglePlayPauseCommand.addTarget(handler: off)
        // Play from the lock screen: let the site start its selected station (keeps the screen in step)
        rc.playCommand.addTarget { [weak self] _ in
            DispatchQueue.main.async { self?.webView?.evaluateJavaScript("typeof radioPlay==='function'&&radioOn===null&&radioPlay(radioSel)") }
            return .success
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
