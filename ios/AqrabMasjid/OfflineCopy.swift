import Foundation

/// A saved copy of the main screen, so the app opens with no internet.
/// The page scripts (adhan.js, methods.js) are put inside the page, so the copy needs nothing from the internet.
/// First copy comes inside the app; it is renewed from the site when online (not more than every 6 hours).
enum OfflineCopy {
    private static let file: URL = {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("offline-main.html")
    }()
    private static var busy = false
    private static let baqiyatFile = file.deletingLastPathComponent().appendingPathComponent("offline-baqiyat.html")

    /// «الباقيات الصالحات» page: saved copy, or the copy inside the app (the page needs no other files).
    static func baqiyat() -> String? {
        if let s = try? String(contentsOf: baqiyatFile, encoding: .utf8), s.count > 1000 { return s }
        return Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "baqiyat")
            .flatMap { try? String(contentsOf: $0, encoding: .utf8) }
    }

    /// Saved copy, or the copy inside the app.
    static func html() -> String? {
        if let s = try? String(contentsOf: file, encoding: .utf8), s.count > 1000 { return s }
        guard let u = Bundle.main.url(forResource: "index", withExtension: "html"),
              let page = try? String(contentsOf: u, encoding: .utf8) else { return nil }
        let js = { (n: String) in Bundle.main.url(forResource: n, withExtension: "js").flatMap { try? String(contentsOf: $0, encoding: .utf8) } }
        return inline(page, adhan: js("adhan"), methods: js("methods"))
    }

    static func refresh() {
        let key = "offline_copy_time"
        let last = UserDefaults.standard.double(forKey: key)
        if busy || Date().timeIntervalSince1970 - last < 6 * 3600 { return }
        busy = true
        Task {
            defer { busy = false }
            func get(_ p: String) async -> String? {
                guard let u = URL(string: p, relativeTo: siteURL),
                      let res = try? await URLSession.shared.data(from: u),
                      (res.1 as? HTTPURLResponse)?.statusCode == 200 else { return nil }
                return String(data: res.0, encoding: .utf8)
            }
            if let b = await get("/baqiyat/"), b.count > 1000 { try? b.write(to: baqiyatFile, atomically: true, encoding: .utf8) }
            guard let page = await get("/"), let a = await get("/adhan.js"), let m = await get("/methods.js") else { return }
            try? inline(page, adhan: a, methods: m).write(to: file, atomically: true, encoding: .utf8)
            UserDefaults.standard.set(Date().timeIntervalSince1970, forKey: key)
        }
    }

    private static func inline(_ page: String, adhan: String?, methods: String?) -> String {
        var s = page
        if let a = adhan { s = s.replacingOccurrences(of: "<script src=\"adhan.js\"></script>", with: "<script>\n\(a)\n</script>") }
        if let m = methods { s = s.replacingOccurrences(of: "<script src=\"/methods.js\"></script>", with: "<script>\n\(m)\n</script>") }
        return s
    }
}
