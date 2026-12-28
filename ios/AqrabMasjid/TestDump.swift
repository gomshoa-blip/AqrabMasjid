#if DEBUG
import UIKit
import WebKit
import AVFoundation
import UserNotifications
/// Test branch only, not for merge.
@MainActor enum TestDump {
    static func log(_ s: String) { print("TD", s); fflush(stdout) }
    static func start() {
        let d = UserDefaults.standard
        guard d.object(forKey: "td") != nil else { return }
        let js = (d.string(forKey: "tdjs") ?? "").components(separatedBy: "@@").filter { !$0.isEmpty }
        let secs = max(20, d.integer(forKey: "td"))
        Task {
            try? await Task.sleep(nanoseconds: 14_000_000_000)
            for s in js {
                let r = try? await RadioBridge.shared.webView?.evaluateJavaScript("(function(){try{var r=(function(){\(s)})();return String(r)}catch(e){return 'ERR '+e}})()")
                log("JS \(r ?? "nil")"); try? await Task.sleep(nanoseconds: 4_000_000_000)
            }
            if d.bool(forKey: "tdalert") { for i in 0..<3 {
                let c = UNMutableNotificationContent(); c.title = "T\(i)"; c.userInfo = ["go": "mosque", "snd": "tone_beep2.wav"]
                try? await UNUserNotificationCenter.current().add(.init(identifier: "t\(i)", content: c, trigger: UNTimeIntervalNotificationTrigger(timeInterval: Double(2 + i), repeats: false))) } }
            if d.bool(forKey: "tdmic") { await mic() }
            for i in 0..<(secs / 5) {
                let w = RadioBridge.shared.webView
                log("S\(i) app=\(UIApplication.shared.applicationState.rawValue) url=\(w?.url?.absoluteString ?? "-") radio=\(RadioBridge.shared.carState) quran=\(ReciteBridge.shared.isRunning) \(ReciteBridge.shared.nowTitle) flip=\(FlipStop.shared.isOn) clips=\(RadioClipRecorder.list().count)")
                try? await Task.sleep(nanoseconds: 5_000_000_000)
            }
            if d.bool(forKey: "tdcal") {
                let at = Date().addingTimeInterval(3600), c = UNMutableNotificationContent(); c.title = "cal"
                var g = Calendar(identifier: .gregorian); g.timeZone = .current
                var gc = g.dateComponents([.year, .month, .day, .hour, .minute, .second], from: at); gc.calendar = g
                let u = UNUserNotificationCenter.current()
                for (n, x) in [("asnow", Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: at)), ("fixed", gc)] {
                    do { try await u.add(.init(identifier: n, content: c, trigger: UNCalendarNotificationTrigger(dateMatching: x, repeats: false))) } catch { log("CAL \(n) ERR \(error)") } }
                try? await Task.sleep(nanoseconds: 2_000_000_000)
                let ids = await u.pendingNotificationRequests().map(\.identifier); log("CAL asnow=\(ids.contains("asnow")) fixed=\(ids.contains("fixed")) total=\(ids.count)")
            }
            await alerts(); log("END")
        }
    }
    static func mic() async {
        func w(_ s: Double) async { try? await Task.sleep(nanoseconds: UInt64(s * 1e9)) }
        func say(_ n: String) async {
            let p = try? await RadioBridge.shared.webView?.evaluateJavaScript("typeof listening=='undefined'?'-':String(listening)")
            log("MIC \(n): \(SpeechBridge.last?.dbg ?? "nil") radio=\(RadioBridge.shared.carState) page=\(p ?? "-")") }
        func post(_ n: Notification.Name, _ t: UInt? = nil, _ o: Any? = nil) { NotificationCenter.default.post(name: n, object: o ?? AVAudioSession.sharedInstance(), userInfo: t.map { [AVAudioSessionInterruptionTypeKey: $0] }) }
        let I = AVAudioSession.interruptionNotification
        RadioBridge.shared.playCar(urls: [URL(string: "https://stream.radiojar.com/0tpy1h0kxtzuv")!], title: "t", artist: "a"); await w(10); await say("radio on")
        _ = try? await RadioBridge.shared.webView?.evaluateJavaScript("document.getElementById('mic').click();1"); await w(20); await say("start")
        await w(5); await say("start+5")
        post(I, 1); SpeechBridge.last?.dbgStop(); await w(4); await say("call began")
        post(I, 0); await w(3); await say("call ended")
        await w(4); await say("call ended+4")
        if let e = SpeechBridge.last?.dbgEngine { e.stop(); post(.AVAudioEngineConfigurationChange, nil, e) }; await w(4); await say("bluetooth change")
        post(UIApplication.didEnterBackgroundNotification); post(I, 1); SpeechBridge.last?.dbgStop(); SpeechBridge.fail = true; await w(1); post(I, 0); await w(3); await say("screen off, mic refused")
        SpeechBridge.fail = false; post(UIApplication.willEnterForegroundNotification); await w(3); await say("app open again")
        post(I, 1); SpeechBridge.last?.dbgStop(); SpeechBridge.fail = true; await w(1); post(I, 0); await w(3); await say("mic refused")
        SpeechBridge.fail = false
        for _ in 0..<8 { _ = try? await RadioBridge.shared.webView?.evaluateJavaScript("IOSSpeech.start();1"); await w(0.4); _ = try? await RadioBridge.shared.webView?.evaluateJavaScript("IOSSpeech.stop();1"); await w(0.2) }
        await w(2); await say("8 fast on/off")
    }
    static func alerts() async {
        let c = UNUserNotificationCenter.current()
        let st = await c.notificationSettings()
        let p = await c.pendingNotificationRequests()
        log("ALERTS perm=\(st.authorizationStatus.rawValue) n=\(p.count) cal=\(Calendar.current.identifier) lang=\(UserDefaults.standard.string(forKey: "appLang") ?? "-") delivered=\(await c.deliveredNotifications().count)")
        let f = DateFormatter(); f.calendar = Calendar(identifier: .gregorian); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "MM-dd EEE HH:mm:ss"
        var bad = 0, dead = 0
        let l = p.map { r -> (Date?, UNNotificationRequest) in ((r.trigger as? UNCalendarNotificationTrigger)?.nextTriggerDate(), r) }.sorted { ($0.0 ?? .distantFuture) < ($1.0 ?? .distantFuture) }
        for (at, r) in l { if at == nil { dead += 1 }
            if let e = Double(r.identifier.split(separator: "-").last ?? ""), e > 1e9, let at, abs(at.timeIntervalSince1970 - e) > 1 { bad += 1 } }
        log("ALERTCHECK wrongTime=\(bad) neverRing=\(dead)")
        for (i, x) in l.enumerated() where i < 34 || i > l.count - 5 {
            log("A \(x.0.map(f.string) ?? "NEVER") [\(x.1.identifier.split(separator: "-").first ?? "")] \(x.1.content.title) | \(x.1.content.body.prefix(40)) | sound=\(x.1.content.sound != nil)") }
    }
}
#endif
