package com.aqrabmasjid.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/**
 * Gentle reminders (تذكيرات لطيفة):
 * - a short authentic dhikr / hadith on the main screen, a new one every day
 * - phone notifications the user can turn on or off: daily reminder, Duha prayer,
 *   the last hour of Friday, the last third of the night.
 */
object Gentle {
    private const val MIN = 60_000L
    private fun sp(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    /** Arabic text, English text, source. */
    data class Item(val ar: String, val en: String, val src: String, val srcEn: String)

    val ITEMS = listOf(
        Item("«كلمتان خفيفتان على اللسان، ثقيلتان في الميزان، حبيبتان إلى الرحمن: سبحان الله وبحمده، سبحان الله العظيم»",
            "“Two words light on the tongue, heavy on the scale, loved by the Most Merciful: SubhanAllahi wa bihamdihi, SubhanAllahil-Azim.”",
            "رواه البخاري ومسلم", "Bukhari and Muslim"),
        Item("«من صلّى عليّ صلاةً صلّى الله عليه بها عشرًا»",
            "“Whoever sends one blessing on me, Allah sends ten blessings on him.”",
            "رواه مسلم", "Muslim"),
        Item("«أحب الأعمال إلى الله أدومها وإن قلّ»",
            "“The deeds most loved by Allah are those done regularly, even if small.”",
            "رواه البخاري ومسلم", "Bukhari and Muslim"),
        Item("«الكلمة الطيبة صدقة»",
            "“A good word is charity.”",
            "رواه البخاري ومسلم", "Bukhari and Muslim"),
        Item("«من قال: سبحان الله وبحمده، في يوم مائة مرة، حُطّت خطاياه وإن كانت مثل زبد البحر»",
            "“Whoever says SubhanAllahi wa bihamdihi a hundred times a day, his sins are wiped away even if they are like the foam of the sea.”",
            "رواه البخاري ومسلم", "Bukhari and Muslim"),
        Item("«تبسّمك في وجه أخيك لك صدقة»",
            "“Your smile in the face of your brother is charity.”",
            "رواه الترمذي وصححه الألباني", "At-Tirmidhi, graded authentic by Al-Albani"),
        Item("«لا يزال لسانك رطبًا من ذكر الله»",
            "“Keep your tongue moist with the remembrance of Allah.”",
            "رواه الترمذي وابن ماجه وصححه الألباني", "At-Tirmidhi and Ibn Majah, graded authentic by Al-Albani"),
        Item("«قل: لا حول ولا قوة إلا بالله، فإنها كنز من كنوز الجنة»",
            "“Say: La hawla wa la quwwata illa billah, for it is one of the treasures of Paradise.”",
            "رواه البخاري ومسلم", "Bukhari and Muslim"),
        Item("«اتق الله حيثما كنت، وأتبع السيئة الحسنة تمحها، وخالق الناس بخلق حسن»",
            "“Fear Allah wherever you are, follow a bad deed with a good one to wipe it out, and treat people with good manners.”",
            "رواه الترمذي وقال: حسن صحيح", "At-Tirmidhi (hasan sahih)"),
        Item("«من سلك طريقًا يلتمس فيه علمًا سهّل الله له به طريقًا إلى الجنة»",
            "“Whoever takes a path seeking knowledge, Allah makes easy for him a path to Paradise.”",
            "رواه مسلم", "Muslim")
    )

    /** Today's item (changes every day). */
    fun today(): Item = ITEMS[(Calendar.getInstance().get(Calendar.DAY_OF_YEAR)) % ITEMS.size]
    fun text(i: Item) = L.t(i.ar, i.en)
    fun source(i: Item) = L.t(i.src, i.srcEn)

    // ---- Choices (on by default, except the night one) ----
    /** Gentle reminders removed (10 Dec 2026): daily and last hour of Friday are always off. */
    fun dailyOn(c: Context) = false
    fun dailyTime(c: Context) = sp(c).getString("g_daily_t", "10:00") ?: "10:00"
    fun duhaOn(c: Context) = sp(c).getBoolean("g_duha", true)
    /** Duha = sunrise + these minutes (15 by default; the user can make it longer). */
    fun duhaMin(c: Context) = sp(c).getInt("g_duha_min", 15)
    /** Show the Sunrise / Duha row in the prayer table (on by default). */
    fun duhaRow(c: Context) = sp(c).getBoolean("g_duha_row", true)
    fun setDuhaMin(c: Context, m: Int) = sp(c).edit().putInt("g_duha_min", m).apply()
    // 31 Dec 2026: last hour of Friday (frih = minutes before Maghrib), sleep adhkar (sleep = minutes from midnight of the
    // evening, 24:30 = 1470) and Witr (witr = minutes after Isha; a minus value = minutes before Fajr). All off by default.
    fun friHourOn(c: Context) = xOn(c, "frih")
    val WITR = listOf(15, 30, 45, 60, 90, 120, 150, 180, -120, -90, -60, -45, -30)
    fun thirdOn(c: Context) = sp(c).getBoolean("g_third", false)
    /** Night prayer (قيام الليل): 0 = start of the last third, else minutes before Fajr. */
    fun thirdMin(c: Context) = sp(c).getInt("g_third_min", 0)
    fun setThirdMin(c: Context, m: Int) { sp(c).edit().putInt("g_third_min", m).apply(); schedule(c) }
    // Friday and adhkar alerts (off by default)
    fun xOn(c: Context, k: String) = sp(c).getBoolean("g_$k", false)
    fun xMin(c: Context, k: String) = sp(c).getInt("g_${k}_min", when (k) { "kahf" -> 9; "jum", "frih", "witr" -> 60; "sleep" -> 23 * 60; "adua" -> 3; else -> 30 })
    fun setXMin(c: Context, k: String, m: Int) { sp(c).edit().putInt("g_${k}_min", m).apply(); schedule(c) }
    fun set(c: Context, key: String, on: Boolean) { sp(c).edit().putBoolean(key, on).apply(); schedule(c) }
    /** Daily Quran wird reminder (set from the mushaf page). */
    fun wirdOn(c: Context) = sp(c).getBoolean("g_wird", false)
    fun wirdTime(c: Context) = sp(c).getString("g_wird_t", "20:00") ?: "20:00"
    fun setWird(c: Context, on: Boolean, t: String) { sp(c).edit().putBoolean("g_wird", on).putString("g_wird_t", t).apply(); schedule(c) }
    fun setDailyTime(c: Context, t: String) { sp(c).edit().putString("g_daily_t", t).apply(); schedule(c) }

    private fun pi(c: Context, kind: String, code: Int) = PendingIntent.getBroadcast(c, code,
        Intent(c, GentleReceiver::class.java).putExtra("k", kind),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun schedule(c: Context) {
        val app = c.applicationContext
        val am = app.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val pd = pi(app, "daily", 120); val pu = pi(app, "duha", 121); val pf = pi(app, "frihour", 122); val pt = pi(app, "third", 123); val pw = pi(app, "wird", 124)
        val pk = pi(app, "kahf", 125); val pj = pi(app, "jum", 126); val ps = pi(app, "sabah", 127); val pm = pi(app, "masa", 128)
        val pn = pi(app, "sleep", 129); val pq = pi(app, "witr", 130)
        listOf(pd, pu, pf, pt, pw, pk, pj, ps, pm, pn, pq).forEach { am.cancel(it) }
        fun at(t: Long, p: PendingIntent) = am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p)
        if (dailyOn(app)) {
            val (h, m) = dailyTime(app).split(":").map { it.toIntOrNull() ?: 10 }
            at(Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= now + 2_000) add(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis, pd)
        }
        if (wirdOn(app)) {
            val (h, m) = wirdTime(app).split(":").map { it.toIntOrNull() ?: 20 }
            at(Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= now + 2_000) add(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis, pw)
        }
        val (lat, lng) = Prefs.location(app) ?: return
        val day = 24 * 60 * MIN
        // Duha: sunrise + the user's minutes (15 by default)
        if (duhaOn(app)) {
            val t = listOf(0L, day).map { PrayerCalc.sunrise(app, lat, lng, now + it) + duhaMin(app) * MIN }.firstOrNull { it > now + 2_000 }
            if (t != null) at(t, pu)
        }
        fun isFri(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY
        fun adhan(ms: Long, p: Prayer) = PrayerCalc.day(app, lat, lng, ms).list.first { it.prayer == p }.adhan
        // Surat Al-Kahf: Friday at the user's hour (9 AM by default)
        if (xOn(app, "kahf")) for (d in 0..7) { val ms = now + d * day; if (!isFri(ms)) continue
            val t = Calendar.getInstance().apply { timeInMillis = ms; set(Calendar.HOUR_OF_DAY, xMin(app, "kahf")); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            if (t > now + 2_000) { at(t, pk); break } }
        // Go early to Friday prayer: minutes before the Friday adhan
        if (xOn(app, "jum")) for (d in 0..7) { val ms = now + d * day; if (!isFri(ms)) continue
            val t = adhan(ms, Prayer.DHUHR) - xMin(app, "jum") * MIN; if (t > now + 2_000) { at(t, pj); break } }
        // Morning adhkar after Fajr, evening adhkar after Asr
        if (xOn(app, "sabah")) listOf(0L, day).map { adhan(now + it, Prayer.FAJR) + xMin(app, "sabah") * MIN }.firstOrNull { it > now + 2_000 }?.let { at(it, ps) }
        if (xOn(app, "masa")) listOf(0L, day).map { adhan(now + it, Prayer.ASR) + xMin(app, "masa") * MIN }.firstOrNull { it > now + 2_000 }?.let { at(it, pm) }
        // Last hour of Friday: the user's minutes before Maghrib (60 by default)
        if (friHourOn(app)) {
            for (d in 0..7) {
                val ms = now + d * day
                if (Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.DAY_OF_WEEK) != Calendar.FRIDAY) continue
                val mg = PrayerCalc.day(app, lat, lng, ms).list.first { it.prayer == Prayer.MAGHRIB }.adhan
                val t = mg - xMin(app, "frih") * MIN; if (t > now + 2_000) { at(t, pf); break }
            }
        }
        // Sleep adhkar: the user's clock time (after midnight still belongs to the evening before)
        if (xOn(app, "sleep")) for (d in -1..1) {
            val t = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_MONTH, d)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, xMin(app, "sleep")); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            if (t > now + 2_000) { at(t, pn); break }
        }
        // Witr: after Isha or before Fajr; on short nights never later than 30 minutes before Fajr
        if (xOn(app, "witr")) for (d in -1..1) {
            val ms = now + d * day; val w = xMin(app, "witr"); val fj = adhan(ms + day, Prayer.FAJR); val ish = adhan(ms, Prayer.ISHA)
            val t = maxOf(ish, if (w < 0) fj + w * MIN else minOf(ish + w * MIN, fj - 30 * MIN))
            if (t > now + 2_000) { at(t, pq); break }
        }
        // Last third of the night: from Maghrib to the next Fajr, the last third starts here
        if (thirdOn(app)) {
            for (d in -1..1) {
                val ms = now + d * day
                val mg = PrayerCalc.day(app, lat, lng, ms).list.first { it.prayer == Prayer.MAGHRIB }.adhan
                val fj = PrayerCalc.day(app, lat, lng, ms + day).list.first { it.prayer == Prayer.FAJR }.adhan
                // 0 = start of the last third; otherwise the user's minutes before Fajr
                val t = if (thirdMin(app) > 0) fj - thirdMin(app) * MIN else fj - (fj - mg) / 3
                if (t > now + 2_000) { at(t, pt); break }
            }
        }
    }

    fun notify(c: Context, kind: String) {
        L.init(c)
        val it = today()
        val (title, text) = when (kind) {
            "duha" -> L.t("☀️ دخل وقت صلاة الضحى", "☀️ Time for the Duha prayer") to
                L.t("«يُصبح على كل سُلامى من أحدكم صدقة… ويُجزئ من ذلك ركعتان يركعهما من الضحى» رواه مسلم",
                    "“Every joint of yours owes a charity each morning… two rak'ahs of Duha are enough for that.” (Muslim)")
            "frihour" -> L.t("🤲 آخر ساعة من يوم الجمعة", "🤲 The last hour of Friday") to
                L.t("«…فالتمسوها آخر ساعة بعد العصر» رواه أبو داود والنسائي وصححه الألباني. أكثِر من الدعاء.",
                    "“…seek it in the last hour after Asr.” (Abu Dawud, An-Nasa'i; graded authentic by Al-Albani). Make much du'a.")
            "third" -> L.t("🌙 قيام الليل", "🌙 Night prayer (Qiyam)") to
                L.t("«ينزل ربنا تبارك وتعالى كل ليلة إلى السماء الدنيا حين يبقى ثلث الليل الآخر، يقول: من يدعوني فأستجيب له» رواه البخاري ومسلم",
                    "“Our Lord descends every night to the lowest heaven when the last third of the night remains, saying: Who calls on Me, that I may answer him?” (Bukhari, Muslim)")
            "wird" -> L.t("📖 وردك اليومي من القرآن", "📖 Your daily Quran reading") to
                L.t("«اقرؤوا القرآن فإنه يأتي يوم القيامة شفيعًا لأصحابه» رواه مسلم",
                    "“Read the Quran, for it will come on the Day of Resurrection as an intercessor for its companions.” (Muslim)")
            "kahf" -> L.t("📖 سورة الكهف يوم الجمعة", "📖 Surat Al-Kahf on Friday") to
                L.t("«من قرأ سورة الكهف في يوم الجمعة أضاء له من النور ما بين الجمعتين» رواه الحاكم والبيهقي وصححه الألباني",
                    "“Whoever reads Surat Al-Kahf on Friday, a light will shine for him between the two Fridays.” (Al-Hakim, Al-Bayhaqi; graded authentic by Al-Albani)")
            "jum" -> L.t("🕌 صلاة الجمعة بعد ${xMin(c, "jum")} دقيقة", "🕌 Friday prayer in ${xMin(c, "jum")} min") to
                L.t("بكّر إلى صلاة الجمعة. اضغط لأقرب جامع", "Go early to the Friday prayer. Tap for the nearest mosque")
            "sabah" -> L.t("🌅 أذكار الصباح", "🌅 Morning adhkar") to L.t("اضغط لفتح أذكار الصباح", "Tap to open the morning adhkar")
            "masa" -> L.t("🌇 أذكار المساء", "🌇 Evening adhkar") to L.t("اضغط لفتح أذكار المساء", "Tap to open the evening adhkar")
            "sleep" -> L.t("🌙 أذكار النوم", "🌙 Sleep adhkar") to L.t("اضغط لفتح أذكار النوم", "Tap to open the sleep adhkar")
            "witr" -> L.t("🌙 صلاة الوتر", "🌙 Witr prayer") to
                L.t("«اجعلوا آخر صلاتكم بالليل وترًا» رواه البخاري ومسلم", "“Make Witr your last prayer at night.” (Bukhari, Muslim)")
            else -> L.t("🌿 تذكير لطيف", "🌿 A gentle reminder") to (text(it) + "\n" + source(it))
        }
        Alerts.createChannel(c)
        // Adhkar alerts open their own adhkar page
        val tab = when (kind) { "sabah" -> 0; "masa" -> 1; "sleep" -> 4; else -> -1 }
        val go = if (tab >= 0) Intent(c, AdhkarActivity::class.java).putExtra("tab", tab)
            else Intent(c, if (kind == "wird") QuranActivity::class.java else MainActivity::class.java)
        val open = PendingIntent.getActivity(c, if (tab >= 0) 2070 + tab else 207, go,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val xt = Prefs.extraTone(c, if (kind == "third") "third" else "duha")
        val n = NotificationCompat.Builder(c, if (kind == "duha" || kind == "third") Alerts.channelFor(c, false, xt ?: Alerts.tone(c)) else Alerts.channelFor(c))
            .setSmallIcon(R.drawable.ic_stat_mosque)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open).setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setTimeoutAfter(if (kind == "frihour") xMin(c, "frih") * MIN else 3 * 60 * MIN)
            .build()
        val id = when (kind) { "kahf" -> 345; "jum" -> 346; "sabah" -> 347; "masa" -> 348; "sleep" -> 349; "witr" -> 350; "duha" -> 341; "frihour" -> 342; "third" -> 343; "wird" -> 344; else -> 340 }
        try { NotificationManagerCompat.from(c).notify(id, n); Alerts.onlyLatest(c, id) } catch (_: SecurityException) {}
    }
}

class GentleReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Gentle.notify(c, i.getStringExtra("k") ?: "daily")
        Gentle.schedule(c)
    }
}
