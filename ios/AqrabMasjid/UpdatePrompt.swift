import UIKit

/// «يوجد تحديث جديد»: a normal message (never forced) when the App Store has a newer version than this one.
/// Same rules as Android (UpdateAsk.kt). "Later" or "Update": quiet for 7 days.
/// The calm moment is chosen by RatePrompt.
@MainActor
enum UpdatePrompt {
    private static let appID = "6844255373"
    private static let checkGap = 6 * 3600.0
    private static let askGap = 7 * 86400.0
    private static var d: UserDefaults { .standard }

    static var due: Bool {
        let now = Date().timeIntervalSince1970
        return now - d.double(forKey: "upd_check") > checkGap && now - d.double(forKey: "upd_ask") > askGap
    }

    /// True if the App Store has a newer version that this iPhone can install.
    static func hasNew() async -> Bool {
        guard let mine = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String,
              let store = await storeVersion() else { return false }
        d.set(Date().timeIntervalSince1970, forKey: "upd_check")
        return isNewer(store.version, than: mine) && !isNewer(store.minOS, than: UIDevice.current.systemVersion)
    }

    static func isNewer(_ a: String, than b: String) -> Bool {
        let x = a.split(separator: ".").map { Int($0) ?? 0 }, y = b.split(separator: ".").map { Int($0) ?? 0 }
        for i in 0..<max(x.count, y.count) {
            let p = i < x.count ? x[i] : 0, q = i < y.count ? y[i] : 0
            if p != q { return p > q }
        }
        return false
    }

    static func show(in scene: UIWindowScene) {
        var top = scene.keyWindow?.rootViewController
        while let p = top?.presentedViewController { top = p }
        guard let top, !(top is UIAlertController) else { return }
        let x = text[d.string(forKey: "appLang") ?? "ar"] ?? text["en"]!
        let a = UIAlertController(title: x[0], message: x[1], preferredStyle: .alert)
        a.addAction(UIAlertAction(title: x[3], style: .cancel) { _ in Ga.ev("update", "later", "tap") })
        let go = UIAlertAction(title: x[2], style: .default) { _ in
            Ga.ev("update", "update", "tap")
            if let u = URL(string: "https://apps.apple.com/app/id\(appID)") { UIApplication.shared.open(u) }
        }
        a.addAction(go)
        a.preferredAction = go
        top.present(a, animated: true)
        d.set(Date().timeIntervalSince1970, forKey: "upd_ask")
    }

    private struct Answer: Decodable {
        struct App: Decodable { let version: String; let minimumOsVersion: String? }
        let results: [App]
    }

    /// Apple's public page about the app: the user's country first, then Saudi Arabia.
    private static func storeVersion() async -> (version: String, minOS: String)? {
        var countries = ["sa"]
        if let r = Locale.current.region?.identifier.lowercased(), r.count == 2, r != "sa" { countries.insert(r, at: 0) }
        for c in countries {
            guard let u = URL(string: "https://itunes.apple.com/lookup?id=\(appID)&country=\(c)") else { continue }
            let req = URLRequest(url: u, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 10)
            if let (data, _) = try? await URLSession.shared.data(for: req),
               let app = (try? JSONDecoder().decode(Answer.self, from: data))?.results.first {
                return (app.version, app.minimumOsVersion ?? "0")
            }
        }
        return nil
    }

    /// Title, message, update, later. Same texts in UpdateAsk.kt.
    private static let text: [String: [String]] = [
        "ar": ["يوجد تحديث جديد", "نزلت نسخة أحدث من «أقرب مسجد». حدّث التطبيق لتحصل على آخر التحسينات.", "تحديث", "لاحقًا"],
        "en": ["New update available", "A newer version of Aqrab Masjid is out. Update the app to get the latest improvements.", "Update", "Later"],
        "ur": ["نیا اپ ڈیٹ دستیاب ہے", "«أقرب مسجد» کا نیا ورژن آ گیا ہے۔ تازہ ترین بہتری کے لیے ایپ اپ ڈیٹ کریں۔", "اپ ڈیٹ کریں", "بعد میں"],
        "id": ["Pembaruan baru tersedia", "Versi baru Aqrab Masjid sudah ada. Perbarui aplikasi untuk mendapatkan perbaikan terbaru.", "Perbarui", "Nanti"],
        "bn": ["নতুন আপডেট এসেছে", "Aqrab Masjid-এর নতুন সংস্করণ এসেছে। সর্বশেষ উন্নতি পেতে অ্যাপটি আপডেট করুন।", "আপডেট করুন", "পরে"],
        "tr": ["Yeni güncelleme var", "Aqrab Masjid'in yeni sürümü çıktı. Son iyileştirmeler için uygulamayı güncelleyin.", "Güncelle", "Sonra"],
        "fr": ["Nouvelle mise à jour disponible", "Une nouvelle version d'Aqrab Masjid est sortie. Mettez l'application à jour pour profiter des dernières améliorations.", "Mettre à jour", "Plus tard"],
        "it": ["Nuovo aggiornamento disponibile", "È uscita una nuova versione di Aqrab Masjid. Aggiorna l'app per avere gli ultimi miglioramenti.", "Aggiorna", "Più tardi"],
        "es": ["Nueva actualización disponible", "Hay una versión nueva de Aqrab Masjid. Actualice la aplicación para tener las últimas mejoras.", "Actualizar", "Más tarde"],
        "ru": ["Доступно обновление", "Вышла новая версия Aqrab Masjid. Обновите приложение, чтобы получить последние улучшения.", "Обновить", "Позже"],
        "sw": ["Sasisho jipya lipo", "Toleo jipya la Aqrab Masjid limetoka. Sasisha programu upate maboresho mapya.", "Sasisha", "Baadaye"],
        "fa": ["به‌روزرسانی جدید موجود است", "نسخهٔ تازهٔ «أقرب مسجد» آمده است. برای دریافت آخرین بهبودها برنامه را به‌روز کنید.", "به‌روزرسانی", "بعداً"],
        "ms": ["Kemas kini baharu tersedia", "Versi baharu Aqrab Masjid sudah ada. Kemas kini aplikasi untuk mendapatkan penambahbaikan terkini.", "Kemas kini", "Nanti"],
        "ha": ["Akwai sabon sabuntawa", "Sabuwar sigar Aqrab Masjid ta fito. Sabunta manhajar don samun sabbin gyare-gyare.", "Sabunta", "Daga baya"],
        "fil": ["May bagong update", "May mas bagong bersyon ng Aqrab Masjid. I-update ang app para makuha ang mga pinakabagong pagpapahusay.", "I-update", "Mamaya"],
    ]
}
