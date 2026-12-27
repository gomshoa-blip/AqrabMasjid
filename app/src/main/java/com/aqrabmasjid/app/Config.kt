package com.aqrabmasjid.app

/** Change these links in one place. */
object Config {
    const val SITE_URL = "https://masjid.gomshoa.com"

    /** Page where people suggest a missing mosque (Google Form or site form). */
    /** "Add a mosque" requests arrive by email at the app address. */
    const val FORM_URL = "https://formsubmit.co/ajax/464125ee5a4034b0c2544da67eed0df3"
    const val ADD_MOSQUE_FORM = "https://docs.google.com/forms/d/e/1FAIpQLSdANI9qCeeqVszr2_4jF8vAd7WAoFgpJnjYIf2Wi7mDCr2y0Q/viewform"   // Google Form: type, name, Google Maps link
    const val CONTACT_EMAIL = "aqrabmasjid.app@gmail.com"
    const val ADD_MOSQUE_URL = "https://masjid.gomshoa.com/#add"

    /** Donate opens official platforms only. */
    const val DONATE_URL = "https://ehsan.sa"

    /**
     * Optional list of mosques you added yourself (from the requests you review).
     * Format: [{"name":"مسجد ...","lat":24.7,"lng":46.6}]
     * If the file does not exist, the app just skips it.
     */
    const val CUSTOM_MOSQUES_URL = "https://masjid.gomshoa.com/mosques.json"

    val OVERPASS_URLS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
    )

    const val SHARE_TEXT =
        "تطبيق مجاني يذكرك بالصلاة ويدلك على أقرب مسجد وأنت تسوق. شاركه والدال على الخير كفاعله\n$SITE_URL"

    /** قيراط: Riyadh funeral prayers and cemeteries (shown in Riyadh only). */
    const val QIRAT_URL = "https://qirat.gomshoa.com"

    /** Privacy policy page (needed for Google Play and App Store). */
    const val PRIVACY_URL = "https://masjid.gomshoa.com/privacy/"

    /** About the project page. */
    const val ABOUT_URL = "https://masjid.gomshoa.com/about/"

    /** WhatsApp contact. */
    const val WHATSAPP_URL = "https://wa.me/966556512678"

    /**
     * Telegram channel for news and updates (support center).
     * Put the channel link here, e.g. "https://t.me/aqrabmasjid". Empty = the button says "coming soon".
     */
    const val TELEGRAM_URL = "https://t.me/+966556512678"

    /** Discover Islam (many languages): link and QR in the support center. */
    const val DISCOVER_ISLAM_URL = "https://byenah.com/en/discover-islam"

    /** Mosques map: nearby mosques, women's prayer rooms, cemeteries, Qibla line, search by city. */
    const val MAP_URL = "$SITE_URL/map/"

    /** "Rajhi funerals": today's funeral count in Riyadh mosques (Rajhi first), public Telegram page. Riyadh only. */

    /** Our simple mushaf page (King Fahd Complex text and Hafs font), shown full screen in the app. */
    const val QURAN_URL = "https://masjid.gomshoa.com/quran/"

    /** Adhkar to read on Atheer Radio, and the Atheer Radio app on Google Play. */
    const val ATHEER_ADHKAR_URL = "https://www.atheer-radio.com/library/2/10904"
    const val ATHEER_APP_URL = "https://play.google.com/store/apps/details?id=atheer.mp3quran.net"

    /** Recommended Quran apps. */
    const val TARTEEL_PKG = "com.mmmoussa.iqra"
    const val WAHY_PKG = "com.logicdev.quran_reader"
    const val MOBASHER_PKG = "maknoon.student"   // القرآن مباشر (Quran Mobasher)
    const val HISN_PKG = "com.arabiait.hisnmuslim"

    /** Minutes after adhan for the iqama alert. */
    const val IQAMA_ALERT_AFTER_MIN = 7
}
