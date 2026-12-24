package com.aqrabmasjid.app

import android.content.Context
import android.icu.util.IslamicCalendar
import android.icu.util.ULocale
import com.batoulapps.adhan.CalculationMethod
import com.batoulapps.adhan.CalculationParameters
import com.batoulapps.adhan.Coordinates
import com.batoulapps.adhan.Madhab
import com.batoulapps.adhan.PrayerTimes
import com.batoulapps.adhan.data.DateComponents
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class Prayer(private val arName: String, private val enName: String) {
    FAJR("الفجر", "Fajr"), DHUHR("الظهر", "Dhuhr"), ASR("العصر", "Asr"),
    MAGHRIB("المغرب", "Maghrib"), ISHA("العشاء", "Isha");

    /** Name in the current app language (kept as "ar" so old code still works). */
    val ar: String get() = L.t(arName, enName)
}

data class PrayerTime(val prayer: Prayer, val adhan: Long, val iqama: Long) {
    /** Friday Dhuhr is Jumuah. */
    val isJumuah: Boolean get() = prayer == Prayer.DHUHR &&
        java.util.Calendar.getInstance().apply { timeInMillis = adhan }.get(java.util.Calendar.DAY_OF_WEEK) == java.util.Calendar.FRIDAY
    /** Name to show: "الجمعة" on Friday instead of "الظهر". */
    val pname: String get() = if (isJumuah) L.t("الجمعة", "Jumuah") else prayer.ar
}

data class DayTimes(val list: List<PrayerTime>, val methodName: String, val ramadan: Boolean)

/** What to show now: the current prayer (30 min after adhan, or 5 min after iqama if later) or the next one. */
data class Status(val time: PrayerTime, val isCurrent: Boolean)

object PrayerCalc {
    private const val MIN = 60_000L
    private const val DAY = 24 * 60 * MIN

    /** Saudi fixed iqama (same as Al-Moazin app). */
    private val SAUDI_IQAMA = mapOf(
        Prayer.FAJR to 25, Prayer.DHUHR to 20, Prayer.ASR to 20,
        Prayer.MAGHRIB to 10, Prayer.ISHA to 20
    )
    private const val DEFAULT_IQAMA = 20

    /** Country found from the place; before that, the neighbours of Saudi Arabia are known from the phone's time zone. */
    private val TZ_CC = mapOf("Asia/Kuwait" to "KW", "Asia/Qatar" to "QA", "Asia/Bahrain" to "BH", "Asia/Dubai" to "AE", "Asia/Muscat" to "OM",
        "Asia/Amman" to "JO", "Asia/Baghdad" to "IQ", "Asia/Aden" to "YE", "Africa/Cairo" to "EG", "Africa/Khartoum" to "SD")
    private fun country(c: Context): String? = Prefs.country(c) ?: TZ_CC[java.util.TimeZone.getDefault().id]

    fun isSaudi(c: Context, lat: Double, lng: Double): Boolean {
        val code = country(c)
        if (code != null) return code == "SA"
        // Fallback: rough box around Saudi Arabia
        return lat in 16.0..32.5 && lng in 34.5..55.7
    }

    fun defaultIqama(c: Context, lat: Double, lng: Double, p: Prayer): Int =
        if (isSaudi(c, lat, lng)) SAUDI_IQAMA[p]!! else DEFAULT_IQAMA

    fun iqamaMinutes(c: Context, lat: Double, lng: Double, p: Prayer): Int {
        val user = Prefs.iqama(c, p)
        return if (user >= 0) user else defaultIqama(c, lat, lng, p)
    }

    /** Hijri date fix by the user (-2..+2 days, for local moon sighting). Used everywhere in the app. */
    @Volatile var hijriAdj = 0
    private fun adj(millis: Long) = millis + hijriAdj * 86_400_000L

    private fun islamic(millis: Long) = IslamicCalendar().apply {
        calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
        timeInMillis = adj(millis)
    }

    fun isRamadan(millis: Long): Boolean = islamic(millis).get(IslamicCalendar.MONTH) == IslamicCalendar.RAMADAN

    /** Hijri year, month (1-12) and day. */
    fun hijri(millis: Long): Triple<Int, Int, Int> = islamic(millis).let {
        Triple(it.get(IslamicCalendar.EXTENDED_YEAR), it.get(IslamicCalendar.MONTH) + 1, it.get(IslamicCalendar.DAY_OF_MONTH))
    }

    /** Gregorian time (noon) for a Hijri date, with the user's fix. */
    fun fromHijri(y: Int, m: Int, d: Int): Long {
        val cal = IslamicCalendar()
        cal.calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
        cal.clear()
        cal.set(IslamicCalendar.EXTENDED_YEAR, y); cal.set(IslamicCalendar.MONTH, m - 1); cal.set(IslamicCalendar.DAY_OF_MONTH, d)
        cal.set(IslamicCalendar.HOUR_OF_DAY, 12)
        return cal.timeInMillis - hijriAdj * 86_400_000L
    }

    fun hijriMonthName(m: Int): String = L.t(
        listOf("محرم", "صفر", "ربيع الأول", "ربيع الآخر", "جمادى الأولى", "جمادى الآخرة", "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة")[m - 1],
        listOf("Muharram", "Safar", "Rabi I", "Rabi II", "Jumada I", "Jumada II", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhul-Qadah", "Dhul-Hijjah")[m - 1])

    fun hijriText(millis: Long): String {
        val f = android.icu.text.DateFormat.getDateInstance(
            android.icu.text.DateFormat.LONG,
            ULocale(L.icu + (if ('@' in L.icu) ";" else "@") + "calendar=islamic-umalqura")
        )
        return f.format(Date(adj(millis)))
    }

    /** Hijri day and month only, like "15 رجب" (top button). */
    fun hijriShort(millis: Long): String {
        val loc = ULocale(L.icu + (if ('@' in L.icu) ";" else "@") + "calendar=islamic-umalqura")
        val c = islamic(millis)
        val month = android.icu.text.SimpleDateFormat("LLLL", loc).format(Date(adj(millis)))
        return "${c.get(IslamicCalendar.DAY_OF_MONTH)} $month"
    }

    /** A calculation method the user can choose. */
    class Calc(val key: String, val ar: String, val en: String, val make: () -> CalculationParameters)
    val METHODS = listOf(
        Calc("UMM_AL_QURA", "أم القرى", "Umm Al-Qura") { CalculationMethod.UMM_AL_QURA.parameters },
        Calc("MWL", "رابطة العالم الإسلامي", "Muslim World League") { CalculationMethod.MUSLIM_WORLD_LEAGUE.parameters },
        Calc("EGYPTIAN", "الهيئة المصرية العامة للمساحة", "Egyptian General Authority") { CalculationMethod.EGYPTIAN.parameters },
        Calc("KARACHI", "جامعة كراتشي", "Karachi") { CalculationMethod.KARACHI.parameters },
        Calc("NORTH_AMERICA", "أمريكا الشمالية (ISNA)", "North America (ISNA)") { CalculationMethod.NORTH_AMERICA.parameters },
        Calc("DUBAI", "دبي", "Dubai") { CalculationMethod.DUBAI.parameters },
        Calc("KUWAIT", "الكويت", "Kuwait") { CalculationMethod.KUWAIT.parameters },
        Calc("QATAR", "قطر", "Qatar") { CalculationMethod.QATAR.parameters },
        Calc("SINGAPORE", "سنغافورة", "Singapore") { CalculationMethod.SINGAPORE.parameters },
        Calc("TURKEY", "تركيا (الشؤون الدينية)", "Turkey (Diyanet)") {
            other(18.0, 17.0).also { it.methodAdjustments = com.batoulapps.adhan.PrayerAdjustments(0, -7, 5, 4, 7, 0) } },
        Calc("TEHRAN", "طهران (معهد الجيوفيزياء)", "Tehran (Institute of Geophysics)") { other(17.7, 14.0).also { it.methodAdjustments.dhuhr = 0 } },
        Calc("JORDAN", "وزارة الأوقاف الأردنية", "Jordan Ministry of Awqaf") { other(18.0, 18.0, 0, 5) },
        Calc("MOROCCO", "وزارة الأوقاف المغربية", "Morocco Ministry of Awqaf") { other(19.0, 17.0) },
        Calc("ALGERIA", "وزارة الشؤون الدينية الجزائرية", "Algeria") { other(18.0, 17.0) },
        Calc("TUNISIA", "تونس", "Tunisia") { other(18.0, 18.0) },
        Calc("JAKIM", "ماليزيا (JAKIM)", "Malaysia (JAKIM)") { other(20.0, 18.0) },
        Calc("KEMENAG", "إندونيسيا (KEMENAG)", "Indonesia (KEMENAG)") { other(20.0, 18.0) },
        Calc("RUSSIA", "الإدارة الدينية لمسلمي روسيا", "Russia (Spiritual Administration)") { other(16.0, 15.0) },
        Calc("GULF", "منطقة الخليج (عُمان والبحرين)", "Gulf region (Oman, Bahrain)") { other(19.5, 0.0, 90) },
        Calc("LISBON", "البرتغال (لشبونة)", "Portugal (Lisbon)") { other(18.0, 0.0, 77, 3) },
        Calc("MOONSIGHTING", "لجنة رؤية الهلال", "Moonsighting Committee") { CalculationMethod.MOON_SIGHTING_COMMITTEE.parameters },
        Calc("FR15", "فرنسا 15°", "France 15°") { other(15.0, 15.0) },
        Calc("UOIF12", "فرنسا UOIF 12°", "France UOIF 12°") { other(12.0, 12.0) }
    )
    /** Official country methods (angles from the AlAdhan methods list, 11 Dec 2026). */
    private fun other(fajr: Double, isha: Double, ishaMin: Int = 0, maghribMin: Int = 0): CalculationParameters =
        CalculationMethod.OTHER.parameters.also {
            it.fajrAngle = fajr; it.ishaAngle = isha
            if (ishaMin > 0) it.ishaInterval = ishaMin
            it.methodAdjustments.maghrib = maghribMin; it.methodAdjustments.dhuhr = 1
        }
    /** The method of the user's country (the default). */
    fun countryKey(c: Context, lat: Double, lng: Double): String {
        if (isSaudi(c, lat, lng)) return "UMM_AL_QURA"
        return when (country(c)) {
            "YE" -> "UMM_AL_QURA"
            "EG", "SD", "LY", "SY", "LB", "PS", "IQ" -> "EGYPTIAN"
            "JO" -> "JORDAN"; "MA" -> "MOROCCO"; "DZ" -> "ALGERIA"; "TN" -> "TUNISIA"
            "AE" -> "DUBAI"; "OM", "BH" -> "GULF"; "KW" -> "KUWAIT"; "QA" -> "QATAR"; "TR" -> "TURKEY"; "IR" -> "TEHRAN"
            "PK", "IN", "BD", "AF" -> "KARACHI"
            "SG", "BN" -> "SINGAPORE"; "MY" -> "JAKIM"; "ID" -> "KEMENAG"; "RU" -> "RUSSIA"; "PT" -> "LISBON"
            "US", "CA" -> "NORTH_AMERICA"
            "FR" -> "FR15"   // most mosques in France use 15° for Fajr and Isha
            else -> "MWL"
        }
    }
    /** The method in use: the user's choice if any, else the country's. */
    fun calcKey(c: Context, lat: Double, lng: Double): String =
        Prefs.calcMethod(c)?.takeIf { k -> METHODS.any { it.key == k } } ?: countryKey(c, lat, lng)
    fun calcName(key: String): String = METHODS.first { it.key == key }.let { L.t(it.ar, it.en) }
    private fun params(c: Context, lat: Double, lng: Double): Pair<CalculationParameters, String> {
        val key = calcKey(c, lat, lng)
        val p = METHODS.first { it.key == key }.make()
        p.madhab = if (country(c) == "PK") Madhab.HANAFI else Madhab.SHAFI   // Pakistan: Asr is Hanafi
        // The user's extra minutes for each time (+ or -)
        p.adjustments.fajr = Prefs.adj(c, "fajr"); p.adjustments.sunrise = Prefs.adj(c, "sunrise")
        p.adjustments.dhuhr = Prefs.adj(c, "dhuhr"); p.adjustments.asr = Prefs.adj(c, "asr")
        p.adjustments.maghrib = Prefs.adj(c, "maghrib"); p.adjustments.isha = Prefs.adj(c, "isha")
        return p to key
    }

    /** One time for the whole city (14 Dec 2026), like each country's official calendar: within 50 km of a
     *  listed city we use the city point (Saudi official cities first).
     *  Umm Al-Qura: see [uqMinutes]. */
    private val CITIES = arrayOf(doubleArrayOf(21.426666, 39.831666), doubleArrayOf(24.54, 39.63), doubleArrayOf(24.67, 46.69), doubleArrayOf(26.35, 43.96), doubleArrayOf(26.44, 50.1), doubleArrayOf(18.22, 42.51), doubleArrayOf(28.4, 36.58), doubleArrayOf(27.52, 41.7), doubleArrayOf(30.99, 41.02), doubleArrayOf(16.89, 42.54), doubleArrayOf(17.52, 44.2), doubleArrayOf(20.01, 41.47), doubleArrayOf(29.97, 40.2), doubleArrayOf(21.5, 39.17), doubleArrayOf(21.25, 40.4), doubleArrayOf(25.408, 49.6132), doubleArrayOf(27.0, 49.66), doubleArrayOf(24.09, 38.07), doubleArrayOf(24.15, 47.32), doubleArrayOf(28.4, 45.97), doubleArrayOf(26.084, 43.994), doubleArrayOf(18.31, 42.73), doubleArrayOf(25.9, 45.35), doubleArrayOf(24.5, 44.39), doubleArrayOf(20.46, 44.78), doubleArrayOf(20.0, 42.6), doubleArrayOf(19.13, 41.08), doubleArrayOf(22.8, 39.03), doubleArrayOf(26.6, 37.92), doubleArrayOf(31.33, 37.34), doubleArrayOf(31.67, 38.65), doubleArrayOf(29.63, 43.5), doubleArrayOf(17.47, 47.1), doubleArrayOf(20.15, 40.27), doubleArrayOf(27.35, 35.69), doubleArrayOf(25.02, 37.27), doubleArrayOf(26.23, 36.47), doubleArrayOf(17.15, 42.63), doubleArrayOf(25.25, 45.25), doubleArrayOf(26.3, 44.8), doubleArrayOf(28.42, 48.5), doubleArrayOf(29.3759, 47.9774), doubleArrayOf(26.2235, 50.5876), doubleArrayOf(25.2854, 51.531), doubleArrayOf(24.4539, 54.3773), doubleArrayOf(25.2048, 55.2708), doubleArrayOf(25.3463, 55.4209), doubleArrayOf(24.2075, 55.7447), doubleArrayOf(23.588, 58.3829), doubleArrayOf(17.0151, 54.0924), doubleArrayOf(24.347, 56.709), doubleArrayOf(15.3694, 44.191), doubleArrayOf(12.7855, 45.0187), doubleArrayOf(31.9454, 35.9284), doubleArrayOf(32.5556, 35.85), doubleArrayOf(32.0728, 36.088), doubleArrayOf(29.532, 35.0063), doubleArrayOf(30.0444, 31.2357), doubleArrayOf(31.2001, 29.9187), doubleArrayOf(25.6872, 32.6396), doubleArrayOf(24.0889, 32.8998), doubleArrayOf(31.2653, 32.3019), doubleArrayOf(29.9668, 32.5498), doubleArrayOf(31.0409, 31.3785), doubleArrayOf(30.7865, 31.0004), doubleArrayOf(27.181, 31.1837), doubleArrayOf(15.5007, 32.5599), doubleArrayOf(33.3152, 44.3661), doubleArrayOf(30.5085, 47.7804), doubleArrayOf(36.3489, 43.1577), doubleArrayOf(36.1911, 44.0092), doubleArrayOf(32.028, 44.3419), doubleArrayOf(32.616, 44.0249), doubleArrayOf(33.5138, 36.2765), doubleArrayOf(36.2021, 37.1343), doubleArrayOf(34.7324, 36.7137), doubleArrayOf(33.8938, 35.5018), doubleArrayOf(31.7781, 35.2354), doubleArrayOf(31.5017, 34.4668), doubleArrayOf(31.5326, 35.0998), doubleArrayOf(32.2211, 35.2544), doubleArrayOf(41.0082, 28.9784), doubleArrayOf(39.9334, 32.8597), doubleArrayOf(38.4237, 27.1428), doubleArrayOf(40.1885, 29.061), doubleArrayOf(37.8746, 32.4932), doubleArrayOf(35.6892, 51.389), doubleArrayOf(36.2605, 59.6168), doubleArrayOf(24.8607, 67.0011), doubleArrayOf(31.5204, 74.3587), doubleArrayOf(33.6844, 73.0479), doubleArrayOf(34.0151, 71.5249), doubleArrayOf(31.4504, 73.135), doubleArrayOf(30.1575, 71.5249), doubleArrayOf(30.1798, 66.975), doubleArrayOf(34.5553, 69.2075), doubleArrayOf(28.6139, 77.209), doubleArrayOf(19.076, 72.8777), doubleArrayOf(17.385, 78.4867), doubleArrayOf(12.9716, 77.5946), doubleArrayOf(13.0827, 80.2707), doubleArrayOf(22.5726, 88.3639), doubleArrayOf(26.8467, 80.9462), doubleArrayOf(23.8103, 90.4125), doubleArrayOf(22.3569, 91.7832), doubleArrayOf(3.139, 101.6869), doubleArrayOf(-6.2088, 106.8456), doubleArrayOf(-7.2575, 112.7521), doubleArrayOf(-6.9175, 107.6191), doubleArrayOf(3.5952, 98.6722), doubleArrayOf(-5.1477, 119.4327), doubleArrayOf(1.3521, 103.8198), doubleArrayOf(34.0209, -6.8416), doubleArrayOf(33.5731, -7.5898), doubleArrayOf(34.0181, -5.0078), doubleArrayOf(31.6295, -7.9811), doubleArrayOf(35.7595, -5.834), doubleArrayOf(36.7538, 3.0588), doubleArrayOf(35.6971, -0.6308), doubleArrayOf(36.365, 6.6147), doubleArrayOf(36.8065, 10.1815), doubleArrayOf(34.7406, 10.7603), doubleArrayOf(32.8872, 13.1913), doubleArrayOf(32.1167, 20.0667), doubleArrayOf(18.0735, -15.9582), doubleArrayOf(14.7167, -17.4677), doubleArrayOf(6.5244, 3.3792), doubleArrayOf(12.0022, 8.592), doubleArrayOf(9.0765, 7.3986), doubleArrayOf(2.0469, 45.3182), doubleArrayOf(11.588, 43.145), doubleArrayOf(-1.2921, 36.8219), doubleArrayOf(-6.7924, 39.2083), doubleArrayOf(40.4093, 49.8671), doubleArrayOf(41.2995, 69.2401), doubleArrayOf(43.222, 76.8512), doubleArrayOf(55.7558, 37.6173), doubleArrayOf(55.7963, 49.1088), doubleArrayOf(51.5074, -0.1278), doubleArrayOf(52.4862, -1.8904), doubleArrayOf(53.4808, -2.2426), doubleArrayOf(48.8566, 2.3522), doubleArrayOf(43.2965, 5.3698), doubleArrayOf(45.764, 4.8357), doubleArrayOf(43.6047, 1.4442), doubleArrayOf(52.52, 13.405), doubleArrayOf(53.5511, 9.9937), doubleArrayOf(48.1351, 11.582), doubleArrayOf(50.1109, 8.6821), doubleArrayOf(50.9375, 6.9603), doubleArrayOf(50.8503, 4.3517), doubleArrayOf(52.3676, 4.9041), doubleArrayOf(51.9244, 4.4777), doubleArrayOf(40.4168, -3.7038), doubleArrayOf(41.3874, 2.1686), doubleArrayOf(38.7223, -9.1393), doubleArrayOf(41.9028, 12.4964), doubleArrayOf(45.4642, 9.19), doubleArrayOf(48.2082, 16.3738), doubleArrayOf(59.3293, 18.0686), doubleArrayOf(59.9139, 10.7522), doubleArrayOf(55.6761, 12.5683), doubleArrayOf(40.7128, -74.006), doubleArrayOf(41.8781, -87.6298), doubleArrayOf(34.0522, -118.2437), doubleArrayOf(29.7604, -95.3698), doubleArrayOf(32.7767, -96.797), doubleArrayOf(42.3314, -83.0458), doubleArrayOf(38.9072, -77.0369), doubleArrayOf(43.6532, -79.3832), doubleArrayOf(45.5017, -73.5673), doubleArrayOf(-33.8688, 151.2093), doubleArrayOf(-37.8136, 144.9631))
    private fun cityPoint(lat: Double, lng: Double): Coordinates {
        var best: DoubleArray? = null; var bd = 50.0
        for (c in CITIES) {
            val dy = (c[0] - lat) * 111; val dx = (c[1] - lng) * 111 * Math.cos(Math.toRadians(lat))
            val dk = Math.hypot(dx, dy); if (dk < bd) { bd = dk; best = c }
        }
        return best?.let { Coordinates(it[0], it[1]) } ?: Coordinates(lat, lng)
    }

    /** Umm Al-Qura, the same formula in the site (methods.js), Android and iPhone (PrayerCalc.swift): change all three together.
     *  Checked 24 Dec 2026 with ummulqura.org.sa (16 cities, 2026 and 2027) and the printed calendar: see the notes in methods.js.
     *  The sun is taken at the time of the prayer itself (sunrise, Dhuhr, Maghrib) and at the end of the day for Fajr and Asr.
     *  Prayers are rounded UP to the next minute, sunrise DOWN.
     *  Returns minutes after 00:00 UTC of that date: fajr, sunrise, dhuhr, asr, maghrib (null where the sun does not reach the angle). */
    fun uqMinutes(lat: Double, lng: Double, y: Int, m: Int, d: Int): IntArray? {
        val r = Math.PI / 180
        val tz = if (lng > 30 && lng < 62) 3.0 else lng / 15
        val f = lat * r
        val n0 = utcDay(y, m, d) / 86_400_000.0 + 2440587.5 - 2451545
        // Sun at hour ut (UTC): declination, equation of time in hours
        fun sun(ut: Double): DoubleArray {
            val n = n0 + ut / 24
            val g = (357.529 + 0.98560028 * n) * r
            val q = 280.459 + 0.98564736 * n
            val l = (q + 1.915 * Math.sin(g) + 0.02 * Math.sin(2 * g)) * r
            val e = (23.439 - 0.00000036 * n) * r
            val ra = Math.atan2(Math.cos(e) * Math.sin(l), Math.cos(l)) / r / 15
            var eq = (q / 15 - ra + 12) % 24; if (eq < 0) eq += 24.0
            return doubleArrayOf(Math.asin(Math.sin(e) * Math.sin(l)), eq - 12)
        }
        fun mid(ut: Double) = 12 - lng / 15 - sun(ut)[1]
        fun hour(a: Double, dec: Double) =
            Math.acos((Math.sin(a * r) - Math.sin(f) * Math.sin(dec)) / (Math.cos(f) * Math.cos(dec))) / r / 15
        val noon = mid(mid(12 - tz))
        var rise = noon - 6; var set = noon + 6
        repeat(3) { rise = mid(rise) - hour(-0.8333, sun(rise)[0]); set = mid(set) + hour(-0.8333, sun(set)[0]) }
        val da = sun(24 - tz)[0]
        val asr = Math.atan(1 / (1 + Math.tan(Math.abs(f - da)))) / r
        val t = listOf(noon - hour(-18.5, sun(24.5 - tz)[0]), rise, noon, noon + hour(asr, da), set).map { it * 60 }
        if (t.any { it.isNaN() || it.isInfinite() }) return null
        return IntArray(5) { i -> Math.floor(t[i] + if (i == 1) 0.03 else 1.01).toInt() }
    }
    private fun utcDay(y: Int, m: Int, d: Int): Long =
        java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")).apply { clear(); set(y, m - 1, d) }.timeInMillis

    /** Prayer times for the day that contains [dayMillis]. */
    fun day(c: Context, lat: Double, lng: Double, dayMillis: Long): DayTimes {
        val (params, key) = params(c, lat, lng)
        val name = calcName(key)
        val ramadan = isRamadan(dayMillis)
        // Saudi: in Ramadan, Isha is 2 hours after Maghrib
        if (key == "UMM_AL_QURA" && ramadan) params.ishaInterval = 120

        val cal = (viewTz?.let { Calendar.getInstance(it) } ?: Calendar.getInstance()).apply { timeInMillis = dayMillis }
        val date = DateComponents(
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
        )
        val p0 = cityPoint(lat, lng)
        val uq = if (key == "UMM_AL_QURA") uqMinutes(p0.latitude, p0.longitude, date.year, date.month, date.day) else null
        val adhans = if (uq != null) {
            val base = utcDay(date.year, date.month, date.day); val a = params.adjustments
            fun at(min: Int) = Date(base + min * MIN)
            listOf(Prayer.FAJR to at(uq[0] + a.fajr), Prayer.DHUHR to at(uq[2] + a.dhuhr), Prayer.ASR to at(uq[3] + a.asr),
                Prayer.MAGHRIB to at(uq[4] + a.maghrib), Prayer.ISHA to at(uq[4] + params.ishaInterval + a.isha))
        } else {
            val pt = libTimes(libPoint(key, p0), date, params)
            val maghrib = if (key == "TEHRAN") tehranMaghrib(p0, date, params) else pt.maghrib
            listOf(Prayer.FAJR to pt.fajr, Prayer.DHUHR to pt.dhuhr, Prayer.ASR to pt.asr,
                Prayer.MAGHRIB to maghrib, Prayer.ISHA to pt.isha)
        }
        val list = adhans.map { (p, d) ->
            PrayerTime(p, d.time, d.time + iqamaMinutes(c, lat, lng, p) * MIN)
        }
        return DayTimes(list, name, ramadan)
    }

    /** Singapore rounds up (like the site and iPhone); this library only rounds to the nearest minute: 0.125 deg of longitude = 30 s. */
    private fun libPoint(key: String, p: Coordinates) = if (key == "SINGAPORE") Coordinates(p.latitude, p.longitude - 0.125) else p
    /** Tehran: Maghrib is when the sun is 4.5 deg below the horizon (this library has no such setting, so we ask it for an Isha of 4.5). */
    private fun tehranMaghrib(p: Coordinates, date: DateComponents, params: CalculationParameters): Date {
        val isha = params.ishaAngle; val adj = params.adjustments.isha
        params.ishaAngle = 4.5; params.adjustments.isha = params.adjustments.maghrib
        return libTimes(p, date, params).isha.also { params.ishaAngle = isha; params.adjustments.isha = adj }
    }

    /** Sunrise (shuruq) for the day that contains [dayMillis]. */
    fun sunrise(c: Context, lat: Double, lng: Double, dayMillis: Long): Long {
        val (params, key) = params(c, lat, lng)
        val cal = (viewTz?.let { Calendar.getInstance(it) } ?: Calendar.getInstance()).apply { timeInMillis = dayMillis }
        val date = DateComponents(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        val p0 = cityPoint(lat, lng)
        if (key == "UMM_AL_QURA") uqMinutes(p0.latitude, p0.longitude, date.year, date.month, date.day)?.let {
            return utcDay(date.year, date.month, date.day) + (it[1] + params.adjustments.sunrise) * MIN
        }
        return libTimes(libPoint(key, p0), date, params).sunrise.time
    }

    /** Far north / south: on days with no sunrise or sunset the library gives no times (null).
     *  Then use the nearest latitude, on the same longitude, that has them. */
    private fun libTimes(p: Coordinates, date: DateComponents, params: CalculationParameters): PrayerTimes {
        var la = p.latitude
        while (true) {
            val t = PrayerTimes(Coordinates(la, p.longitude), date, params)
            if (t.fajr != null || Math.abs(la) <= 45) return t
            la -= Math.signum(la) * 0.5
        }
    }

    /** Yesterday + today + tomorrow: in north Europe in summer, yesterday's Isha can be after midnight. */
    fun around(c: Context, lat: Double, lng: Double, now: Long = System.currentTimeMillis()): List<PrayerTime> =
        day(c, lat, lng, now - DAY).list + upcoming(c, lat, lng, now)

    /** Today + tomorrow, sorted. */
    fun upcoming(c: Context, lat: Double, lng: Double, now: Long = System.currentTimeMillis()): List<PrayerTime> =
        day(c, lat, lng, now).list + day(c, lat, lng, now + DAY).list

    fun status(c: Context, lat: Double, lng: Double, now: Long = System.currentTimeMillis()): Status {
        val all = day(c, lat, lng, now - DAY).list + upcoming(c, lat, lng, now)
        // Stay on the current prayer until 10 min after iqama ("أقيمت الصلاة"), then the next prayer
        val current = all.lastOrNull { now >= it.adhan && now < maxOf(it.adhan, it.iqama) + 10 * MIN }
        if (current != null) return Status(current, true)
        return Status(all.first { it.adhan > now }, false)
    }

    /** Time zone of a city chosen by hand (null = the phone's zone). */
    @Volatile var viewTz: java.util.TimeZone? = null
    fun fmtTime(millis: Long): String = L.latin(
        SimpleDateFormat("h:mm a", L.locale).also { f -> viewTz?.let { f.timeZone = it } }.format(Date(millis)))

    fun fmtLeft(ms: Long): String {
        val totalMin = ((ms + MIN - 1) / MIN).coerceAtLeast(0)
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 && m > 0 -> L.t("$h س $m د", "${h}h ${m}m")
            h > 0 -> L.t("$h س", "${h}h")
            else -> L.t("$m د", "$m min")
        }
    }
}
