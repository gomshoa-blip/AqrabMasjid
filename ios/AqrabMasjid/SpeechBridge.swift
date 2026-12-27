import Foundation
import Speech
import AVFoundation
import WebKit
import UIKit
import AudioToolbox
#if canImport(ActivityKit)
import ActivityKit
#endif

/// «الباقيات الصالحات» voice counting with the iPhone's own speech recognizer.
/// Uses on-device recognition when the iPhone supports it (works without internet).
/// Page sends "start" / "stop"; we call window.spPartial / spFinal / spState like the Android app.
final class SpeechBridge: NSObject, WKScriptMessageHandler {
    weak var webView: WKWebView?
    private let engine = AVAudioEngine()
    private var req: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private var rec: SFSpeechRecognizer?
    private var on = false
    private var restart: Timer?
    // 22 Dec 2026: sound heard between two sessions waits here and goes to the next one, so no word is lost
    private let lock = NSLock()
    private var gap: [AVAudioPCMBuffer] = []
    private var closing = false
    // Screen off: the page cannot run, so heard text waits here and is counted when the app opens again
    private var away = false
    private var held: [String] = []
    private var total = 0
    private var live: Any?
    private var watching = false
    private var quiet = false   // Quran voice search: no Baqiyat lock-screen card

    static let js = "window.IOSSpeech={start:function(){webkit.messageHandlers.speech.postMessage('start')},search:function(){webkit.messageHandlers.speech.postMessage('search')},buzz:function(){webkit.messageHandlers.speech.postMessage({buzz:1})},stop:function(){webkit.messageHandlers.speech.postMessage('stop')},count:function(t,l){webkit.messageHandlers.speech.postMessage({count:t})}};"

    func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) {
        if let d = m.body as? [String: Any], let t = (d["count"] as? NSNumber)?.intValue {
            total = t; if !away { liveUpdate() }; return
        }
        // «سمّع لي»: vibrate when a word is read wrong
        if let d = m.body as? [String: Any], d["buzz"] != nil { AudioServicesPlaySystemSound(kSystemSoundID_Vibrate); return }
        let cmd = m.body as? String ?? ""
        if cmd == "start" || cmd == "search" { quiet = cmd == "search"; ask() } else { stop(); send("spState", "stopped") }
    }

    private func send(_ fn: String, _ arg: String) {
        if away {
            if fn == "spFinal", !arg.isEmpty { held.append(arg); liveUpdate() }
            return          // partial text is not needed: the final text of each piece is kept
        }
        let a = (try? String(data: JSONSerialization.data(withJSONObject: [arg]), encoding: .utf8)) ?? "[\"\"]"
        DispatchQueue.main.async { self.webView?.evaluateJavaScript("window.\(fn)&&window.\(fn).apply(null,\(a))") }
    }

    private func ask() {
        SFSpeechRecognizer.requestAuthorization { st in
            guard st == .authorized else { return self.send("spState", "denied") }
            AVAudioSession.sharedInstance().requestRecordPermission { ok in
                DispatchQueue.main.async { ok ? self.begin() : self.send("spState", "denied") }
            }
        }
    }

    private func begin() {
        ReciteBridge.shared.pause()      // the microphone must not hear the recitation
        rec = SFSpeechRecognizer(locale: Locale(identifier: "ar-SA"))
        guard let r = rec, r.isAvailable || r.supportsOnDeviceRecognition else { return send("spState", "none") }
        do {
            let s = AVAudioSession.sharedInstance()
            try s.setCategory(.playAndRecord, mode: .measurement, options: [.duckOthers, .defaultToSpeaker])
            try? s.setAllowHapticsAndSystemSoundsDuringRecording(true)   // else iPhone does not vibrate while the mic is open
            try s.setActive(true, options: .notifyOthersOnDeactivation)
            let input = engine.inputNode
            input.removeTap(onBus: 0)
            input.installTap(onBus: 0, bufferSize: 1024, format: input.outputFormat(forBus: 0)) { [weak self] b, _ in
                self?.hear(b)
            }
            engine.prepare()
            try engine.start()
        } catch { return send("spState", "none") }
        on = true
        watchApp()
        if !quiet { liveStart() }
        listen()
    }

    private func hear(_ b: AVAudioPCMBuffer) {
        lock.lock(); defer { lock.unlock() }
        if !closing, let q = req { q.append(b); return }
        gap.append(b)
        if gap.count > 250 { gap.removeFirst(gap.count - 250) }   // a few seconds at most
    }

    private func close() { lock.lock(); closing = true; lock.unlock() }

    /// One recognition session; restarted after each result and every 50 s (Apple's limit is about 1 min).
    private func listen() {
        guard on, let r = rec else { return }
        task?.cancel()
        let q = SFSpeechAudioBufferRecognitionRequest()
        q.shouldReportPartialResults = true
        if r.supportsOnDeviceRecognition { q.requiresOnDeviceRecognition = true }
        lock.lock()
        gap.forEach { q.append($0) }
        gap = []; closing = false; req = q
        lock.unlock()
        var done = false
        task = r.recognitionTask(with: q) { [weak self] res, err in
            guard let self = self, self.req === q, !done else { return }   // an older or finished session: ignore
            if res?.isFinal == true || err != nil { done = true; self.close() }
            if let res = res {
                let t = res.bestTranscription.formattedString
                if res.isFinal { self.partial = ""; self.send("spFinal", t); self.next() } else {
                    // Screen off: after a pause iPhone may start the text again from zero; keep the old text (the page does the same when open)
                    if self.away, !t.isEmpty, t.count * 2 <= self.partial.count, Date().timeIntervalSince(self.partialAt) >= 0.7 { self.send("spFinal", self.partial) }
                    if t != self.partial { self.partialAt = Date() }
                    self.partial = t; self.send("spPartial", t)
                }
            } else if err != nil {
                // No final text: in the background keep the last partial (the page does the same)
                self.send("spFinal", self.away ? self.partial : ""); self.partial = ""; self.next(delay: 0.4)
            }
        }
        restart?.invalidate()
        restart = Timer.scheduledTimer(withTimeInterval: 50, repeats: false) { [weak self] _ in self?.close(); self?.req?.endAudio() }
    }

    private func next(delay: Double = 0.05) {
        DispatchQueue.main.asyncAfter(deadline: .now() + delay) { [weak self] in self?.listen() }
    }

    private var partial = ""
    private var partialAt = Date()

    private func watchApp() {
        guard !watching else { return }
        watching = true
        let nc = NotificationCenter.default
        nc.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
            guard let self, self.on else { return }
            self.away = true
        }
        nc.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
            guard let self else { return }
            self.away = false
            let list = self.held; self.held = []
            // Count what was heard with the screen off, one piece at a time, as if it came now
            for t in list { self.send("spFinal", t) }
            self.liveUpdate()
        }
    }

    private func liveStart() {
        #if canImport(ActivityKit)
        guard #available(iOS 16.2, *), ActivityAuthorizationInfo().areActivitiesEnabled else { return }
        liveEnd()
        live = try? Activity.request(attributes: BaqiyatAttributes(start: Date()),
                                     content: .init(state: .init(total: total, heard: 0), staleDate: nil))
        #endif
    }

    private func liveUpdate() {
        #if canImport(ActivityKit)
        guard #available(iOS 16.2, *), let a = live as? Activity<BaqiyatAttributes> else { return }
        let st = BaqiyatAttributes.ContentState(total: total, heard: held.count)
        Task { await a.update(.init(state: st, staleDate: nil)) }
        #endif
    }

    private func liveEnd() {
        #if canImport(ActivityKit)
        guard #available(iOS 16.2, *) else { return }
        for a in Activity<BaqiyatAttributes>.activities { Task { await a.end(nil, dismissalPolicy: .immediate) } }
        live = nil
        #endif
    }

    func stop() {
        on = false
        liveEnd()
        if !held.isEmpty && !away { let l = held; held = []; for t in l { send("spFinal", t) } }
        restart?.invalidate()
        task?.cancel(); task = nil
        lock.lock(); let q = req; req = nil; gap = []; closing = false; lock.unlock()
        q?.endAudio()
        if engine.isRunning { engine.stop(); engine.inputNode.removeTap(onBus: 0) }
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
    }
}
