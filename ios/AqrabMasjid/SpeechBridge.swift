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
    private var onCall = false  // a phone call (or Siri) has the microphone now
    private var tapped = false
    private var late: String?   // state to tell the page when the app opens again
    private var quiet = false   // Quran voice search: no Baqiyat lock-screen card

    static let js = "window.IOSSpeech={start:function(){webkit.messageHandlers.speech.postMessage('start')},search:function(){webkit.messageHandlers.speech.postMessage('search')},hush:function(){webkit.messageHandlers.speech.postMessage({hush:1})},buzz:function(){webkit.messageHandlers.speech.postMessage({buzz:1})},stop:function(){webkit.messageHandlers.speech.postMessage('stop')},count:function(t,l){webkit.messageHandlers.speech.postMessage({count:t})}};"

    func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) {
        if let d = m.body as? [String: Any], let t = (d["count"] as? NSNumber)?.intValue {
            total = t; if !away { liveUpdate() }; return
        }
        // «سمّع لي»: vibrate when a word is read wrong
        if let d = m.body as? [String: Any], d["buzz"] != nil {
            try? AVAudioSession.sharedInstance().setAllowHapticsAndSystemSoundsDuringRecording(true)   // the page may hold the microphone
            AudioServicesPlaySystemSound(kSystemSoundID_Vibrate); return
        }
        // «سمّع لي» without internet: the page listens by itself; the radio and the recitation stop first
        if let d = m.body as? [String: Any], d["hush"] != nil { ReciteBridge.shared.pause(); RadioBridge.shared.stopForMic(); return }
        let cmd = m.body as? String ?? ""
        if cmd == "start" || cmd == "search" { quiet = cmd == "search"; ask() } else { stop(); send("spState", "stopped") }
    }

    private func send(_ fn: String, _ arg: String) {
        if away {
            if fn == "spFinal", !arg.isEmpty { held.append(arg); liveUpdate() }
            if fn == "spState" { late = arg }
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
        RadioBridge.shared.stopForMic()  // and not the radio
        onCall = false; late = nil
        do { try openMic() } catch { return lost() }
        on = true
        watchApp()
        if !quiet { liveStart() }
        listen()
    }

    private struct NoMic: Error {}

    /// Opens the microphone. Used at the start, and again after a phone call or a Bluetooth change.
    private func openMic() throws {
        let s = AVAudioSession.sharedInstance()
        try s.setCategory(.playAndRecord, mode: .measurement, options: [.duckOthers, .defaultToSpeaker])
        try? s.setAllowHapticsAndSystemSoundsDuringRecording(true)   // else iPhone does not vibrate while the mic is open
        try s.setActive(true, options: .notifyOthersOnDeactivation)
        let input = engine.inputNode
        if engine.isRunning { engine.stop() }
        input.removeTap(onBus: 0); tapped = false
        // Microphone busy (a call): no real format, and iPhone would close the app at installTap
        let f = input.outputFormat(forBus: 0)
        guard f.sampleRate > 0, f.channelCount > 0 else { throw NoMic() }
        input.installTap(onBus: 0, bufferSize: 1024, format: f) { [weak self] b, _ in
            self?.hear(b)
        }
        tapped = true
        engine.prepare()
        try engine.start()
    }

    /// The microphone cannot be used now: stop, and tell the page, so it does not show that we hear.
    private func lost() { stop(); send("spState", "busy") }

    /// Ends the piece we are hearing; its words are counted, and the next piece starts by itself.
    private func endPiece() {
        lock.lock(); closing = true; gap = []; let q = req; lock.unlock()
        q?.endAudio()
        guard let q else { return }
        // No answer from the recognizer: do not wait for it
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { [weak self] in
            guard let self, self.on, self.req === q else { return }
            self.flush()
            self.listen()
        }
    }

    /// Heard words with no final text: count them now (the page has them already, unless the screen is off).
    private func flush() {
        guard !partial.isEmpty else { return }
        send("spFinal", away ? partial : ""); partial = ""
    }

    /// After a call or a Bluetooth change: open the microphone again.
    private func reopen() {
        guard on else { return }
        do { try openMic() } catch {
            if away { onCall = true } else { lost() }   // screen off: try again when the app opens
            return
        }
        if onCall { onCall = false; flush(); listen() } else { endPiece() }
    }

    private func interrupted(_ n: Notification) {
        guard on, let v = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt else { return }
        if v == AVAudioSession.InterruptionType.began.rawValue {
            onCall = true
            endPiece()
        } else if onCall {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
                guard let self, self.onCall else { return }
                self.reopen()
            }
        }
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
        guard on, !onCall, let r = rec else { return }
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
        nc.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in self?.interrupted(n) }
        // AirPods or car Bluetooth on / off: iPhone stops the engine, so start it again
        nc.addObserver(forName: .AVAudioEngineConfigurationChange, object: engine, queue: .main) { [weak self] _ in
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) {
                guard let self, self.on, !self.onCall, !self.engine.isRunning else { return }
                self.reopen()
            }
        }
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
            if let s = self.late { self.late = nil; self.send("spState", s) }
            // The call ended while the app was closed, or iPhone did not tell us
            if self.on, self.onCall || !self.engine.isRunning { self.reopen() }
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
        on = false; onCall = false
        liveEnd()
        if !held.isEmpty && !away { let l = held; held = []; for t in l { send("spFinal", t) } }
        restart?.invalidate()
        task?.cancel(); task = nil
        lock.lock(); let q = req; req = nil; gap = []; closing = false; lock.unlock()
        q?.endAudio()
        if engine.isRunning { engine.stop() }
        if tapped { engine.inputNode.removeTap(onBus: 0); tapped = false }
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
    }
}
