import Foundation
import WebKit

/// A saved copy of our pages (main screen, mushaf, Qibla, adhkar counter…), so they open with no internet.
/// First copy comes inside the app (folder "site"); it is renewed from the site when online, once a day.
/// The page scripts, fonts and small pictures are put inside the page, so a page needs nothing from the internet.
enum OfflineCopy {
    /// Pages that work without internet. Others (maps) show the «needs internet» page.
    private static let pages = ["index.html", "quran/index.html", "qibla/index.html", "baqiyat/index.html", "duas/index.html", "rewards/index.html",
                                "cal/index.html", "hijri/index.html", "suqya/index.html", "about/index.html", "privacy/index.html", "offline/index.html"]
    private static let scripts = ["adhan.js", "methods.js", "offline.js"]
    private static let dataFiles = ["quran/mushaf.json", "quran/text.json"]

    private static let support: URL = {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }()
    private static let savedDir: URL = {
        let dir = support.appendingPathComponent("site-copy", isDirectory: true)
        // A new app version brings its own newer copy: drop the old saved one
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? ""
        if UserDefaults.standard.string(forKey: "offline_copy_build") != build {
            try? FileManager.default.removeItem(at: dir)
            try? FileManager.default.removeItem(at: support.appendingPathComponent("offline-main.html"))
            UserDefaults.standard.set(build, forKey: "offline_copy_build")
            UserDefaults.standard.removeObject(forKey: "offline_copy_time")
        }
        return dir
    }()
    private static let bundled = Bundle.main.resourceURL?.appendingPathComponent("site", isDirectory: true)
    @MainActor private static var busy = false

    private static func data(_ name: String) -> Data? {
        if let d = try? Data(contentsOf: savedDir.appendingPathComponent(name)) { return d }
        guard let b = bundled else { return nil }
        return try? Data(contentsOf: b.appendingPathComponent(name))
    }
    private static func text(_ name: String) -> String? { data(name).flatMap { String(data: $0, encoding: .utf8) } }

    /// Text of a data file for the mushaf page.
    static func dataFile(_ name: String) -> String? { dataFiles.contains(name) ? text(name) : nil }

    /// Ready page for this path ("/", "/quran/"…), or the «needs internet» page.
    static func html(path: String) -> String? {
        var p = path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        if !p.hasSuffix(".html") { p += p.isEmpty ? "index.html" : "/index.html" }
        guard let page = text(pages.contains(p) ? p : "offline/index.html") else { return nil }
        return inline(page)
    }

    /// Renew all files together (all or nothing, so pages and scripts always match).
    @MainActor static func refresh() {
        let key = "offline_copy_time"
        _ = savedDir
        if busy || Date().timeIntervalSince1970 - UserDefaults.standard.double(forKey: key) < 24 * 3600 { return }
        busy = true
        Task {
            defer { busy = false }
            let tmp = support.appendingPathComponent("site-copy-new", isDirectory: true)
            try? FileManager.default.removeItem(at: tmp)
            for name in pages + scripts + dataFiles {
                let path = name.hasSuffix("index.html") ? String(name.dropLast("index.html".count)) : name
                guard let u = URL(string: "/" + path, relativeTo: siteURL),
                      let res = try? await URLSession.shared.data(from: u),
                      (res.1 as? HTTPURLResponse)?.statusCode == 200, res.0.count > 500 else { return }
                // A missing page can come back as another page: scripts and data must not be HTML
                let isHTML = res.0.prefix(200).range(of: Data("<!DOCTYPE".utf8)) != nil
                if isHTML != name.hasSuffix(".html") { return }
                let out = tmp.appendingPathComponent(name)
                do {
                    try FileManager.default.createDirectory(at: out.deletingLastPathComponent(), withIntermediateDirectories: true)
                    try res.0.write(to: out)
                } catch { return }
            }
            try? FileManager.default.removeItem(at: savedDir)
            guard (try? FileManager.default.moveItem(at: tmp, to: savedDir)) != nil else { return }
            UserDefaults.standard.set(Date().timeIntervalSince1970, forKey: key)
        }
    }

    private static func inline(_ page: String) -> String {
        var s = page
        for n in scripts {
            guard let js = text(n) else { continue }
            for src in ["\"\(n)\"", "\"/\(n)\""] {
                s = s.replacingOccurrences(of: "<script src=\(src)></script>", with: "<script>\n\(js)\n</script>")
            }
        }
        for f in ["reem-kufi-400", "reem-kufi-700", "tajawal-ar-500", "tajawal-ar-800", "tajawal-la-500", "tajawal-la-800"] {
            let url = "url(/fonts/\(f).woff2)"
            if s.contains(url), let d = data("fonts/\(f).woff2") {
                s = s.replacingOccurrences(of: url, with: "url(data:font/woff2;base64,\(d.base64EncodedString()))")
            }
        }
        for f in ["qr.png", "qr-islam.png", "icon-192.png"] {
            for src in ["src=\"\(f)\"", "src=\"/\(f)\""] where s.contains(src) {
                if let d = data(f) { s = s.replacingOccurrences(of: src, with: "src=\"data:image/png;base64,\(d.base64EncodedString())\"") }
            }
        }
        return s
    }
}

/// Mushaf page fonts (about 38 MB) kept on the iPhone: each one the first time it is used,
/// or all together when the user taps «حمّل الآن» / «التحميلات».
actor MushafPack {
    static let shared = MushafPack()
    static let names = (1...47).map { String(format: "QCF4_Hafs_%02d_W.woff2", $0) } + ["QCF4_QBSML.woff2"]
    private let bases = ["https://cdn.jsdelivr.net/npm/quran-qcf4@1.1.0/fonts-woff2/", "https://unpkg.com/quran-qcf4@1.1.0/fonts-woff2/"]
    private let dir: URL = {
        var d = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("quran-fonts", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        var v = URLResourceValues(); v.isExcludedFromBackup = true   // can be downloaded again: not in iCloud backup
        try? d.setResourceValues(v)
        return d
    }()
    private var busy = false, stopped = false, failed = 0

    private func file(_ n: String) -> URL { dir.appendingPathComponent(n) }
    private func has(_ n: String) -> Bool { FileManager.default.fileExists(atPath: file(n).path) }

    func status() -> [String: Any] {
        ["have": Self.names.filter { has($0) }.count, "total": Self.names.count, "busy": busy, "failed": failed]
    }

    func font(_ n: String) async -> Data? {
        guard Self.names.contains(n) else { return nil }
        if let d = try? Data(contentsOf: file(n)) { return d }
        for b in bases {
            guard let u = URL(string: b + n),
                  let res = try? await URLSession.shared.data(for: URLRequest(url: u, timeoutInterval: 20)),
                  (res.1 as? HTTPURLResponse)?.statusCode == 200,
                  res.0.prefix(4) == Data("wOF2".utf8) else { continue }
            try? res.0.write(to: file(n), options: .atomic)
            return res.0
        }
        return nil
    }

    func start() {
        if busy { return }
        busy = true; stopped = false; failed = 0
        Task {
            for n in Self.names {
                if stopped || failed >= 4 { break }
                if !has(n), await font(n) == nil { failed += 1 }
            }
            busy = false
        }
    }
    func stop() { stopped = true }
    func remove() {
        stopped = true
        for n in Self.names { try? FileManager.default.removeItem(at: file(n)) }
    }
}

/// The site pages ask the iPhone for saved files: {op: status | start | stop | remove | font | file}. Answers as a JS Promise.
final class OfflineBridge: NSObject, WKScriptMessageHandlerWithReply {
    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage,
                               replyHandler: @escaping (Any?, String?) -> Void) {
        guard let host = message.frameInfo.request.url?.host ?? message.webView?.url?.host, host == siteURL.host,
              let b = message.body as? [String: Any], let op = b["op"] as? String else { return replyHandler(nil, "bad") }
        let name = b["name"] as? String ?? "", path = b["path"] as? String ?? ""
        Task { @MainActor in
            let pack = MushafPack.shared
            switch op {
            case "start": await pack.start(); replyHandler(true, nil)
            case "stop": await pack.stop(); replyHandler(true, nil)
            case "remove": await pack.remove(); replyHandler(true, nil)
            case "font":
                let d = await pack.font(name)
                replyHandler((d?.base64EncodedString() as Any?) ?? NSNull(), nil)
            case "file": replyHandler((OfflineCopy.dataFile(path) as Any?) ?? NSNull(), nil)
            default: replyHandler(await pack.status(), nil)
            }
        }
    }
}
