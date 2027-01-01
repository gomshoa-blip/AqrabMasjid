import UIKit

/// App-icon long-press menu (Home Screen Quick Actions), 4 items.
/// Labels follow the app language (saved by the site), not the phone language.
enum QuickActions {
    static let didRequest = Notification.Name("QuickActionRequested")
    /// Action waiting to run (set at launch, used once the page is ready).
    static var pending: String?

    private static let ids = ["next", "mosque", "radio", "baqiyat"]
    private static let icons = ["clock", "location", "play.circle", "mic"]
    // Order: ar, en, ur, id, bn, tr, fr, it, es, ru, sw, fa, ms, ha, fil
    private static let langs = ["ar", "en", "ur", "id", "bn", "tr", "fr", "it", "es", "ru", "sw", "fa", "ms", "ha", "fil"]
    private static let labels: [[String]] = [
        ["الصلاة القادمة", "Next prayer", "اگلی نماز", "Sholat berikutnya", "পরবর্তী নামাজ", "Sıradaki namaz",
         "Prochaine prière", "Prossima preghiera", "Próxima oración", "Следующий намаз", "Swala inayofuata", "نماز بعدی", "Solat seterusnya", "Sallah mai zuwa", "Susunod na salah"],
        ["أقرب مسجد", "Nearest mosque", "قریب ترین مسجد", "Masjid terdekat", "নিকটতম মসজিদ", "En yakın cami",
         "Mosquée la plus proche", "Moschea più vicina", "Mezquita más cercana", "Ближайшая мечеть", "Msikiti wa karibu", "نزدیک‌ترین مسجد", "Masjid terdekat", "Masallaci mafi kusa", "Pinakamalapit na masjid"],
        ["تشغيل الإذاعة", "Play radio", "ریڈیو چلائیں", "Putar radio", "রেডিও চালান", "Radyoyu çal",
         "Lancer la radio", "Avvia la radio", "Reproducir radio", "Включить радио", "Cheza redio", "پخش رادیو", "Main radio", "Kunna rediyo", "I-play ang radyo"],
        ["الباقيات الصالحات", "Dhikr counter", "الباقیات الصالحات", "Penghitung dzikir", "জিকির কাউন্টার", "Zikir sayacı",
         "Compteur de dhikr", "Contatore dhikr", "Contador de dhikr", "Счётчик зикра", "Kihesabu cha dhikri", "ذکرشمار", "Pengira zikir", "Ƙidayar zikiri", "Bilangan ng dhikr"]
    ]

    /// Set the 4 menu items in the given app language.
    static func update(lang: String?) {
        let l = lang ?? UserDefaults.standard.string(forKey: "appLang") ?? "ar"
        UserDefaults.standard.set(l, forKey: "appLang")
        WatchLink.shared.send()
        let i = langs.firstIndex(of: l) ?? 0
        UIApplication.shared.shortcutItems = ids.indices.map { n in
            UIApplicationShortcutItem(type: ids[n], localizedTitle: labels[n][i], localizedSubtitle: nil,
                                      icon: UIApplicationShortcutIcon(systemImageName: icons[n]), userInfo: nil)
        }
    }

    @discardableResult
    static func handle(_ item: UIApplicationShortcutItem) -> Bool {
        guard ids.contains(item.type) else { return false }
        Ga.ev("icon_menu", item.type.components(separatedBy: ".").last ?? item.type, "tap")
        pending = item.type
        NotificationCenter.default.post(name: didRequest, object: nil)
        return true
    }
}

/// Gets the menu tap when the app is already open in the background.
final class SceneDelegate: NSObject, UIWindowSceneDelegate {
    func windowScene(_ windowScene: UIWindowScene, performActionFor shortcutItem: UIApplicationShortcutItem,
                     completionHandler: @escaping (Bool) -> Void) {
        completionHandler(QuickActions.handle(shortcutItem))
    }
}
