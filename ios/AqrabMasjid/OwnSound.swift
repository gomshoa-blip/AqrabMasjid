import AVFoundation
import UIKit
import UniformTypeIdentifiers
import WebKit

/// «أضف صوتًا من جوالك» (29 Dec 2026): the user picks an audio file from the Files app as an alert sound.
/// Apple plays alert sounds under 30 seconds only, from Library/Sounds, in a few formats: we cut and convert the file.
/// The file stays on this iPhone; nothing is uploaded.
final class OwnSound: NSObject, WKScriptMessageHandlerWithReply, UIDocumentPickerDelegate {
    static let shared = OwnSound()
    private static let maxSecs = 29.5
    private static let dir = FileManager.default.urls(for: .libraryDirectory, in: .userDomainMask)[0].appendingPathComponent("Sounds", isDirectory: true)
    private var reply: ((Any?, String?) -> Void)?

    /// Saved sound with this file name (own_ID.caf), nil for the app's own sounds.
    static func file(_ name: String) -> URL? {
        guard name.hasPrefix("own_"), !name.contains("/") else { return nil }
        let u = dir.appendingPathComponent(name)
        return FileManager.default.fileExists(atPath: u.path) ? u : nil
    }

    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage,
                               replyHandler: @escaping (Any?, String?) -> Void) {
        guard let host = message.frameInfo.request.url?.host ?? message.webView?.url?.host, host == siteURL.host,
              let b = message.body as? [String: Any], let op = b["op"] as? String else { return replyHandler(nil, "bad") }
        switch op {
        case "pick":
            finish(NSNull())   // an older question still open: close it
            var top = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?.rootViewController
            while let p = top?.presentedViewController { top = p }
            guard let top else { return replyHandler(["bad": true], nil) }
            reply = replyHandler
            let vc = UIDocumentPickerViewController(forOpeningContentTypes: [.audio], asCopy: true)
            vc.delegate = self
            top.present(vc, animated: true)
        case "play": replyHandler(FlipStop.shared.play("own_\(b["id"] as? String ?? "").caf"), nil)
        case "stop": FlipStop.shared.stop(); replyHandler(true, nil)
        case "keep":   // delete the sounds no alert uses
            let keep = Set((b["ids"] as? [String] ?? []).map { "own_\($0).caf" })
            for f in (try? FileManager.default.contentsOfDirectory(atPath: Self.dir.path)) ?? [] where f.hasPrefix("own_") && !keep.contains(f) {
                try? FileManager.default.removeItem(at: Self.dir.appendingPathComponent(f))
            }
            replyHandler(true, nil)
        default: replyHandler(nil, "bad")
        }
    }

    private func finish(_ v: Any) { let r = reply; reply = nil; r?(v, nil) }

    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { finish(NSNull()) }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        guard let src = urls.first else { return finish(NSNull()) }
        DispatchQueue.global(qos: .userInitiated).async {
            let id = String(Int(Date().timeIntervalSince1970 * 1000))
            let name = String(src.deletingPathExtension().lastPathComponent.replacingOccurrences(of: "_", with: " ").prefix(40))
            let out = try? Self.convert(src, to: "own_\(id).caf")
            try? FileManager.default.removeItem(at: src)   // the picker's copy
            DispatchQueue.main.async {
                guard let out else { return self.finish(["bad": true]) }
                self.finish(["id": id, "name": name, "secs": out.secs, "cut": out.cut] as [String: Any])
            }
        }
    }

    /// First 29.5 seconds as 16-bit PCM, with a soft end when the file is longer.
    static func convert(_ src: URL, to name: String) throws -> (secs: Double, cut: Bool) {
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let input = try AVAudioFile(forReading: src)
        let f = input.processingFormat, rate = f.sampleRate
        let total = min(input.length, AVAudioFramePosition(maxSecs * rate)), cut = input.length > total
        guard rate > 0, f.channelCount <= 2, Double(total) / rate > 0.2 else { throw CocoaError(.fileReadCorruptFile) }
        let url = dir.appendingPathComponent(name)
        do {
            let output = try AVAudioFile(forWriting: url, settings: [AVFormatIDKey: kAudioFormatLinearPCM, AVSampleRateKey: rate,
                AVNumberOfChannelsKey: f.channelCount, AVLinearPCMBitDepthKey: 16, AVLinearPCMIsFloatKey: false, AVLinearPCMIsBigEndianKey: false],
                commonFormat: f.commonFormat, interleaved: f.isInterleaved)
            guard let buf = AVAudioPCMBuffer(pcmFormat: f, frameCapacity: 32_768) else { throw CocoaError(.fileReadCorruptFile) }
            var done: AVAudioFramePosition = 0
            let fade = rate * 1.5   // frames of the soft end
            while done < total {
                try input.read(into: buf, frameCount: AVAudioFrameCount(min(32_768, total - done)))
                if buf.frameLength == 0 { break }
                if cut, let ch = buf.floatChannelData {
                    for i in 0..<Int(buf.frameLength) {
                        let left = Double(total - done) - Double(i)
                        if left < fade { for c in 0..<Int(f.channelCount) { ch[c][i] *= Float(left / fade) } }
                    }
                }
                try output.write(from: buf)
                done += AVAudioFramePosition(buf.frameLength)
            }
            guard done > 0 else { throw CocoaError(.fileReadCorruptFile) }
            return (Double(done) / rate, cut)
        } catch { try? FileManager.default.removeItem(at: url); throw error }
    }
}
