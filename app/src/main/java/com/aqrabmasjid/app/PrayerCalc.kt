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

    fun isSaudi(c: Context, lat: Double, lng: Double): Boolean {
        val code = Prefs.country(c)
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
        Calc("TURKEY", "تركيا (الشؤون الدينية)", "Turkey (Diyanet)") { other(18.0, 17.0) },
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
        Calc("FR15", "فرنسا 15°", "France 15°") { CalculationMethod.OTHER.parameters.also { it.fajrAngle = 15.0; it.ishaAngle = 15.0 } },
        Calc("UOIF12", "فرنسا UOIF 12°", "France UOIF 12°") { CalculationMethod.OTHER.parameters.also { it.fajrAngle = 12.0; it.ishaAngle = 12.0 } }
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
        return when (Prefs.country(c)) {
            "YE" -> "UMM_AL_QURA"
            "EG", "SD", "LY", "SY", "LB", "PS", "IQ" -> "EGYPTIAN"
            "JO" -> "JORDAN"; "MA" -> "MOROCCO"; "DZ" -> "ALGERIA"; "TN" -> "TUNISIA"
            "AE" -> "DUBAI"; "OM", "BH" -> "GULF"; "KW" -> "KUWAIT"; "QA" -> "QATAR"; "TR" -> "TURKEY"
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
        p.madhab = Madhab.SHAFI
        // The user's extra minutes for each time (+ or -)
        p.adjustments.fajr = Prefs.adj(c, "fajr"); p.adjustments.sunrise = Prefs.adj(c, "sunrise")
        p.adjustments.dhuhr = Prefs.adj(c, "dhuhr"); p.adjustments.asr = Prefs.adj(c, "asr")
        p.adjustments.maghrib = Prefs.adj(c, "maghrib"); p.adjustments.isha = Prefs.adj(c, "isha")
        return p to key
    }

    /** Saudi official calendar (Umm Al-Qura, 14 Dec 2026): times are for the city, not the exact GPS point.
     *  Within 40 km of an official city we use the city point; nearest-minute rounding (adhan-java default).
     *  Sunrise is 70 s earlier (0.2917 deg east) to match the printed Umm Al-Qura calendar. */
    private val SA_CITIES = arrayOf(
        doubleArrayOf(21.4225, 39.8262), doubleArrayOf(24.4672, 39.6111), doubleArrayOf(24.6877, 46.7219), doubleArrayOf(26.326, 43.975),
        doubleArrayOf(26.4207, 50.0888), doubleArrayOf(18.2164, 42.5053), doubleArrayOf(28.3835, 36.5662), doubleArrayOf(27.5114, 41.7208),
        doubleArrayOf(30.9753, 41.0381), doubleArrayOf(16.8892, 42.5511), doubleArrayOf(17.4924, 44.1277), doubleArrayOf(20.0129, 41.4677),
        doubleArrayOf(29.9697, 40.2064), doubleArrayOf(21.5433, 39.1728), doubleArrayOf(21.2703, 40.4158), doubleArrayOf(25.3833, 49.5867),
        doubleArrayOf(27.0046, 49.646), doubleArrayOf(24.0895, 38.0618), doubleArrayOf(24.1556, 47.3346), doubleArrayOf(28.4328, 45.9708))
    private fun uqPoint(key: String, lat: Double, lng: Double): Coordinates {
        if (key != "UMM_AL_QURA") return Coordinates(lat, lng)
        var best: DoubleArray? = null; var bd = 40.0
        for (c in SA_CITIES) {
            val dy = (c[0] - lat) * 111; val dx = (c[1] - lng) * 111 * Math.cos(Math.toRadians(lat))
            val dk = Math.hypot(dx, dy); if (dk < bd) { bd = dk; best = c }
        }
        return best?.let { Coordinates(it[0], it[1]) } ?: Coordinates(lat, lng)
    }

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
        val pt = PrayerTimes(uqPoint(key, lat, lng), date, params)
        val adhans = listOf(
            Prayer.FAJR to pt.fajr, Prayer.DHUHR to pt.dhuhr, Prayer.ASR to pt.asr,
            Prayer.MAGHRIB to pt.maghrib, Prayer.ISHA to pt.isha
        )
        val list = adhans.map { (p, d) ->
            PrayerTime(p, d.time, d.time + iqamaMinutes(c, lat, lng, p) * MIN)
        }
        return DayTimes(list, name, ramadan)
    }

    /** Sunrise (shuruq) for the day that contains [dayMillis]. */
    fun sunrise(c: Context, lat: Double, lng: Double, dayMillis: Long): Long {
        val (params, key) = params(c, lat, lng)
        val cal = (viewTz?.let { Calendar.getInstance(it) } ?: Calendar.getInstance()).apply { timeInMillis = dayMillis }
        val date = DateComponents(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        val p0 = uqPoint(key, lat, lng)
        val pp = if (key == "UMM_AL_QURA") Coordinates(p0.latitude, p0.longitude + 0.2917) else p0
        return PrayerTimes(pp, date, params).sunrise.time
    }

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
