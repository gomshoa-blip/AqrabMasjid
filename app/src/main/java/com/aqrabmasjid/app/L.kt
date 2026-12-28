package com.aqrabmasjid.app

import android.content.Context
import java.util.Locale

/**
 * App language, saved on the phone: Arabic (default), English, Urdu, Indonesian, Bengali, Turkish,
 * French, Italian, Spanish, Russian, Swahili, Persian, Malay, Hausa.
 * The code gives each text in Arabic and English: L.t(ar, en).
 * Urdu, Indonesian, Bengali and Turkish come from Tr.MAP; French, Italian and Spanish from Tr2.MAP
 * (both looked up by the English text).
 */
object L {
    /** Language codes and their names, in the order shown in the language list. */
    val LANGS = listOf(
        "ar" to "العربية",
        "en" to "English",
        "ur" to "اردو",
        "id" to "Bahasa Indonesia",
        "bn" to "বাংলা",
        "tr" to "Türkçe",
        "fr" to "Français",
        "it" to "Italiano",
        "es" to "Español",
        "ru" to "Русский",
        "sw" to "Kiswahili",
        "fa" to "فارسی",
        "ms" to "Bahasa Melayu",
        "ha" to "Hausa",
        "fil" to "Filipino"
    )

    /** Short code shown on the language button. */
    fun code(): String = lang.uppercase(Locale.ROOT)

    @Volatile var lang = "ar"
        private set

    /** English text is used (English, or a language that falls back to English). */
    val en: Boolean get() = lang != "ar"

    /** Right-to-left languages. */
    val rtl: Boolean get() = lang == "ar" || lang == "ur" || lang == "fa"

    /** Urdu and Bengali letters are not in our Arabic font, so those use the phone's font. */
    val systemFont: Boolean get() = lang == "ur" || lang == "bn" || lang == "tr" || lang == "fr" || lang == "it" || lang == "es" ||
        lang == "ru" || lang == "sw" || lang == "fa" || lang == "ms" || lang == "ha" || lang == "fil"

    fun init(c: Context) {
        val v = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE).getString("lang", "ar") ?: "ar"
        lang = if (LANGS.any { it.first == v }) v else "ar"
        PrayerCalc.hijriAdj = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE).getInt("hijri_adj", 0)
        PrayerCalc.useFix(c.getSharedPreferences("aqrab", Context.MODE_PRIVATE).getString("uq_fix", null))   // official Umm Al-Qura minutes (UqSync)
        // A city chosen by hand: its times are shown in its own clock (widgets and alerts too, when the app is closed)
        PrayerCalc.viewTz = Prefs.manualTz(c)?.let { java.util.TimeZone.getTimeZone(it) }
    }

    fun setLang(c: Context, code: String) {
        c.getSharedPreferences("aqrab", Context.MODE_PRIVATE).edit().putString("lang", code).apply()
        lang = code
    }

    fun name(code: String = lang): String = LANGS.firstOrNull { it.first == code }?.second ?: code

    private fun idx(): Int = when (lang) { "ur" -> 0; "id" -> 1; "bn" -> 2; "tr" -> 3; "fr" -> 0; "it" -> 1; "es" -> 2;
        "ru" -> 0; "sw" -> 1; "fa" -> 2; "ms" -> 3; "ha" -> 4; "fil" -> 5; else -> -1 }

    private val latin: Boolean get() = lang == "fr" || lang == "it" || lang == "es"
    /** Russian, Swahili, Persian, Malay: texts in Tr3.MAP. */
    private val third: Boolean get() = lang == "ru" || lang == "sw" || lang == "fa" || lang == "ms"

    /** Pick the text in the app language. */
    /** No icons or emoji, and no small arrows beside titles, anywhere in the app texts. */
    private val NO_ICON = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}\\x{203A}\\x{25BE}\\x{25B4}]\\s?")
    fun t(ar: String, english: String): String = clean(tRaw(ar, english))
    fun clean(s: String): String = if (s.isEmpty()) s else s.replace(NO_ICON, "")
    private fun tRaw(ar: String, english: String): String {
        if (lang == "ar") return ar
        val i = idx()
        if (i < 0) return english
        if (lang == "ha") return Tr4.MAP[english] ?: fromHa(english) ?: english
        if (lang == "fil") return Tr5.MAP[english] ?: fromFil(english) ?: english
        if (third) return Tr3.MAP[english]?.get(i) ?: fromTemplate(english, i, templates3) ?: english
        val map = if (latin) Tr2.MAP else Tr.MAP
        return map[english]?.get(i) ?: fromTemplate(english, i, if (latin) templates2 else templates) ?: english
    }

    private fun build(m: Map<String, Array<String>>): List<Pair<Regex, Array<String>>> =
        m.filterKeys { it.contains("{}") }
            .entries.sortedByDescending { it.key.length }
            .map { (k, v) ->
                val parts = k.split("{}").map { Regex.escape(it) }
                // "{}h", "{} m", "{} min": only numbers, else a city like "Riyadh" was read as "Riyad" + hours
                val value = if (parts.size == 2 && k.replace("{}", "").trim().let { it.length <= 3 && it.all { ch -> ch.isLetter() } }) "([^\\p{L}]+?)" else "(.+?)"
                Regex("^" + parts.joinToString(value) + "$", RegexOption.DOT_MATCHES_ALL) to v
            }

    /** Templates like "Adhan {}": the English text has values filled in, so match it by pattern. */
    private val templates: List<Pair<Regex, Array<String>>> by lazy { build(Tr.MAP) }
    private val templates2: List<Pair<Regex, Array<String>>> by lazy { build(Tr2.MAP) }
    private val templates3: List<Pair<Regex, Array<String>>> by lazy { build(Tr3.MAP) }
    private val templatesHa: List<Pair<Regex, Array<String>>> by lazy { build(Tr4.MAP.mapValues { arrayOf(it.value) }) }
    private fun fromHa(s: String): String? = fromTemplate(s, 0, templatesHa)
    private val templatesFil: List<Pair<Regex, Array<String>>> by lazy { build(Tr5.MAP.mapValues { arrayOf(it.value) }) }
    private fun fromFil(s: String): String? = fromTemplate(s, 0, templatesFil)

    private fun fromTemplate(s: String, i: Int, list: List<Pair<Regex, Array<String>>>): String? {
        for ((re, v) in list) {
            val m = re.matchEntire(s) ?: continue
            var out = v[i]
            for (g in m.groupValues.drop(1)) out = out.replaceFirst("{}", g)
            return out
        }
        return null
    }

    @Suppress("DEPRECATION")   // Locale("in", "ID") keeps the old Indonesian code that Android resources use
    val locale: Locale get() = when (lang) {
        "en" -> Locale.ENGLISH
        "ur" -> Locale("ur")
        "id" -> Locale("in", "ID")
        "bn" -> Locale("bn")
        "tr" -> Locale("tr")
        "fr" -> Locale.FRENCH
        "it" -> Locale.ITALIAN
        "es" -> Locale("es")
        "ru" -> Locale("ru")
        "sw" -> Locale("sw")
        "fa" -> Locale("fa")
        "ms" -> Locale("ms")
        "ha" -> Locale("ha")
        "fil" -> Locale("fil", "PH")
        else -> Locale.forLanguageTag("ar-SA-u-nu-latn") // Arabic words, 0-9 digits
    }

    /** ICU locale name for the Hijri date. */
    val icu: String get() = when (lang) {
        "ar" -> "ar_SA@numbers=latn"
        "ur" -> "ur"
        "id" -> "id"
        "bn" -> "bn"
        "tr" -> "tr"
        "fr" -> "fr"
        "it" -> "it"
        "es" -> "es"
        "ru" -> "ru"
        "sw" -> "sw"
        "fa" -> "fa"
        "ms" -> "ms"
        "ha" -> "ha"
        "fil" -> "fil"
        else -> "en"
    }

    /** Always 0-9 digits (never ٠-٩). */
    fun latin(t: String): String = buildString(t.length) { for (c in t) append(if (c in '\u0660'..'\u0669') '0' + (c - '\u0660') else if (c in '\u06F0'..'\u06F9' && lang == "ar") '0' + (c - '\u06F0') else c) }
}
