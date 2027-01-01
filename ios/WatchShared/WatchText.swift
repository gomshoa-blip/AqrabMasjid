import Foundation

/// Words on the watch, in the app's 15 languages. Same words as the site (site/index.html).
enum WatchText {
    static var lang: String { Shared.defaults.string(forKey: "appLang") ?? "ar" }
    static var rtl: Bool { ["ar", "ur", "fa"].contains(lang) }
    private static var row: [String] { rows[lang] ?? rows["en"]! }

    static func name(_ t: PrayerTime) -> String {
        WidgetData.isJumuah(t) ? row[5] : row[Prayer.allCases.firstIndex(of: t.prayer)!]
    }
    static var toAdhan: String { row[6] }
    static func toIqama(jumuah: Bool) -> String { jumuah && lang == "ar" ? "تبدأ الخطبة بعد" : row[7] }
    static var adhan: String { row[8] }
    static var iqama: String { row[9] }
    static var openPhone: String {
        lang == "ar" ? "افتح تطبيق أقرب مسجد في الآيفون مرة واحدة" : "Open Aqrab Masjid on your iPhone once"
    }

    // fajr, dhuhr, asr, maghrib, isha, jumuah, to adhan, to iqama, adhan, iqama
    private static let rows: [String: [String]] = [
        "ar": ["الفجر", "الظهر", "العصر", "المغرب", "العشاء", "الجمعة", "متبقي على الأذان", "تقام الصلاة بعد", "الأذان", "الإقامة"],
        "en": ["Fajr", "Dhuhr", "Asr", "Maghrib", "Isha", "Jumuah", "To adhan", "To iqama", "Adhan", "Iqama"],
        "ur": ["فجر", "ظہر", "عصر", "مغرب", "عشاء", "جمعہ", "اذان میں باقی", "اقامت میں باقی", "اذان", "اقامت"],
        "id": ["Subuh", "Dzuhur", "Ashar", "Maghrib", "Isya", "Jumat", "Menuju azan", "Menuju iqamah", "Azan", "Iqamah"],
        "bn": ["ফজর", "যোহর", "আসর", "মাগরিব", "এশা", "জুমা", "আজান পর্যন্ত বাকি", "ইকামত পর্যন্ত বাকি", "আজান", "ইকামত"],
        "tr": ["Sabah", "Öğle", "İkindi", "Akşam", "Yatsı", "Cuma", "Ezana kalan", "Kamete kalan", "Ezan", "Kamet"],
        "fr": ["Fajr", "Dhuhr", "Asr", "Maghrib", "Isha", "Joumouaa", "Avant l'adhan", "Avant l'iqama", "Adhan", "Iqama"],
        "it": ["Fajr", "Dhuhr", "Asr", "Maghrib", "Isha", "Jumu'a", "All'adhan", "All'iqama", "Adhan", "Iqama"],
        "es": ["Fajr", "Dhuhr", "Asr", "Maghrib", "Isha", "Yumu'a", "Para el adhan", "Para la iqama", "Adhan", "Iqama"],
        "ha": ["Asuba", "Azahar", "La'asar", "Magariba", "Isha", "Juma'a", "Zuwa kiran sallah", "Zuwa ikama", "Kiran sallah", "Ikama"],
        "ru": ["Фаджр", "Зухр", "Аср", "Магриб", "Иша", "Джума", "До азана", "До икамы", "Азан", "Икама"],
        "sw": ["Alfajiri", "Adhuhuri", "Alasiri", "Magharibi", "Isha", "Ijumaa", "Hadi adhana", "Hadi iqama", "Adhana", "Iqama"],
        "fa": ["صبح", "ظهر", "عصر", "مغرب", "عشا", "جمعه", "تا اذان", "تا اقامه", "اذان", "اقامه"],
        "ms": ["Subuh", "Zohor", "Asar", "Maghrib", "Isyak", "Jumaat", "Lagi ke azan", "Lagi ke iqamah", "Azan", "Iqamah"],
        "fil": ["Fajr", "Dhuhr", "Asr", "Maghrib", "Isha", "Jumuah", "Hanggang adhan", "Hanggang iqama", "Adhan", "Iqama"],
    ]
}
