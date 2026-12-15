import Foundation
import Speech
import AVFoundation
import WebKit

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

    static let js = "window.IOSSpeech={start:function(){webkit.messageHandlers.speech.postMessage('start')},stop:function(){webkit.messageHandlers.speech.postMessage('stop')}};"

    func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) {
        let cmd = m.body as? String ?? ""
        if cmd == "start" { ask() } else { stop(); send("spState", "stopped") }
    }

    private func send(_ fn: String, _ arg: String) {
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
            try s.setActive(true, options: .notifyOthersOnDeactivation)
            let input = engine.inputNode
            input.removeTap(onBus: 0)
            input.installTap(onBus: 0, bufferSize: 1024, format: input.outputFormat(forBus: 0)) { [weak self] b, _ in
                self?.req?.append(b)
            }
            engine.prepare()
            try engine.start()
        } catch { return send("spState", "none") }
        on = true
        listen()
    }

    /// One recognition session; restarted after each result and every 50 s (Apple's limit is about 1 min).
    private func listen() {
        guard on, let r = rec else { return }
        task?.cancel()
        let q = SFSpeechAudioBufferRecognitionRequest()
        q.shouldReportPartialResults = true
        if r.supportsOnDeviceRecognition { q.requiresOnDeviceRecognition = true }
        req = q
        task = r.recognitionTask(with: q) { [weak self] res, err in
            guard let self = self else { return }
            if let res = res {
                let t = res.bestTranscription.formattedString
                if res.isFinal { self.send("spFinal", t); self.next() } else { self.send("spPartial", t) }
            } else if err != nil {
                self.send("spFinal", ""); self.next(delay: 0.4)
            }
        }
        restart?.invalidate()
        restart = Timer.scheduledTimer(withTimeInterval: 50, repeats: false) { [weak self] _ in self?.req?.endAudio() }
    }

    private func next(delay: Double = 0.05) {
        DispatchQueue.main.asyncAfter(deadline: .now() + delay) { [weak self] in self?.listen() }
    }

    func stop() {
        on = false
        restart?.invalidate()
        task?.cancel(); task = nil
        req?.endAudio(); req = nil
        if engine.isRunning { engine.stop(); engine.inputNode.removeTap(onBus: 0) }
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
    }
}
