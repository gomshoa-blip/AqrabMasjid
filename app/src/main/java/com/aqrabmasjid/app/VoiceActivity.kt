package com.aqrabmasjid.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/**
 * Section 17: voice (Google Assistant / Gemini app shortcuts, and long-press on the app icon).
 * "Hey Google, <feature> in Aqrab Masjid" → this screen shows the answer in big text and says it.
 * Feature comes as extra "feature" (App Actions OPEN_APP_FEATURE) or as the shortcut id in "f".
 */
class VoiceActivity : Activity(), TextToSpeech.OnInitListener {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(Look.wrap(base)) }
    private var tts: TextToSpeech? = null
    private var say = ""
    private val MIN = 60_000L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        val f = key(intent.getStringExtra("f") ?: intent.getStringExtra("feature") ?: "next")
        Ga.ev(this, if (intent.getStringExtra("src") == "alert") "alert" else "voice", f, "ask")
        say = answer(f) ?: run { finish(); return }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B100D")); setPadding(48, 48, 48, 48)
        }
        box.addView(TextView(this).apply {
            text = say; textSize = 26f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setLineSpacing(0f, 1.25f)
        })
        box.addView(TextView(this).apply {
            text = L.t("المس للإغلاق", "Tap to close"); textSize = 14f; setTextColor(Color.parseColor("#9FE3C4"))
            gravity = Gravity.CENTER; setPadding(0, 40, 0, 0)
        })
        box.setOnClickListener { finish() }
        setContentView(box)
        Edge.fit(this)
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) return
        t.language = if (L.en) Locale.ENGLISH else Locale("ar")
        t.speak(say.replace("·", "،").replace(Regex("(\\d+) س"), "$1 ساعة").replace(Regex("(\\d+) د"), "$1 دقيقة"), TextToSpeech.QUEUE_FLUSH, null, "v")
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }

    /** Shortcut id or a spoken feature name → our key. */
    private fun key(s: String): String {
        val x = s.lowercase(Locale.ROOT)
        val p = listOf("fajr" to "الفجر", "dhuhr" to "الظهر", "asr" to "العصر", "maghrib" to "المغرب", "isha" to "العشاء")
            .firstOrNull { (en, ar) -> x.contains(en) || s.contains(ar) || (en == "dhuhr" && (x.contains("zuhr") || s.contains("الجمعة"))) }
        return when {
            p != null -> "p_" + p.first
            x.startsWith("p_") -> x
            x == "map" || x.contains("map") || s.contains("خريطة") -> "map"
            x.contains("mosque") || s.contains("مسجد") || s.contains("جامع") -> "mosque"
            x.contains("qibla") || s.contains("قبلة") || s.contains("القبلة") -> "qibla"
            x.contains("baqiyat") || s.contains("الباقيات") || s.contains("تسبيح") -> "baqiyat"
            x.contains("radio") || s.contains("إذاعة") || s.contains("اذاعة") -> "radio"
            x.contains("wird") || x.contains("quran") || s.contains("ورد") || s.contains("قرآن") || s.contains("صفحات") -> "wird"
            x.contains("dua") || s.contains("دعاء") || s.contains("الركوب") -> "dua"
            x.contains("adhkar") || s.contains("أذكار") || s.contains("اذكار") -> "adhkar"
            x.contains("hijri") || x.contains("date") || s.contains("هجري") || s.contains("التاريخ") || s.contains("مناسبة") -> "hijri"
            else -> "next"
        }
    }

    /** Builds the spoken answer. Actions that open something return null (screen closes). */
    private fun answer(f: String): String? {
        val now = System.currentTimeMillis()
        when (f) {
            "mosque" -> { MapsSearch.mosques(this); return null }
            "map" -> { startActivity(MosquesMapActivity.intent(this)); return null }
            "qibla" -> { startActivity(Intent(this, QiblaActivity::class.java)); return null }
            "adhkar" -> { startActivity(Intent(this, AdhkarActivity::class.java)); return null }
            "baqiyat" -> { startActivity(Intent(this, BaqiyatActivity::class.java)); return null }
            "radio" -> {
                val id = Prefs.favRadio(this, 0)
                RadioService.play(this, id)
                val st = RadioService.station(id)
                return L.t("تشغيل ", "Playing ") + (st?.let { if (L.en) it.en else it.ar } ?: "")
            }
            "dua" -> return AdhkarData.RIDING_DUA
            "wird" -> {
                val k = Khatma.read(this)
                startActivity(Intent(this, QuranActivity::class.java).putExtra("page", k.page))
                return null
            }
            "hijri" -> {
                var s = "" + PrayerCalc.hijriText(now)
                Occasions.upcoming().firstOrNull { it.first.id != "monthu" }?.let { (o, d) ->
                    s += "\n" + o.title + " · " + when (d) { 0 -> L.t("اليوم", "today"); 1 -> L.t("غدًا", "tomorrow"); else -> L.t("بعد $d يوم", "in $d days") }
                }
                return s
            }
        }
        val (lat, lng) = Prefs.location(this)
            ?: return L.t("افتح التطبيق مرة ليعرف موقعك، ثم اسأل مرة ثانية.", "Open the app once so it knows your location, then ask again.")
        val t = if (f.startsWith("p_")) {
            val p = Prayer.valueOf(f.removePrefix("p_").uppercase(Locale.ROOT))
            PrayerCalc.upcoming(this, lat, lng, now - 3 * 60 * MIN).firstOrNull { it.prayer == p && it.iqama + 10 * MIN > now }
        } else PrayerCalc.status(this, lat, lng, now).time
        t ?: return null
        val name = if (t.isJumuah) L.t("الجمعة", "Jumuah") else t.prayer.ar
        return when {
            now < t.adhan -> L.t("أذان $name الساعة ${PrayerCalc.fmtTime(t.adhan)}، بعد ${PrayerCalc.fmtLeft(t.adhan - now)}.\nالإقامة ${PrayerCalc.fmtTime(t.iqama)}.",
                "$name adhan at ${PrayerCalc.fmtTime(t.adhan)}, in ${PrayerCalc.fmtLeft(t.adhan - now)}.\nIqama ${PrayerCalc.fmtTime(t.iqama)}.")
            now < t.iqama -> L.t("دخل وقت $name. باقي على الإقامة ${PrayerCalc.fmtLeft(t.iqama - now)} (${PrayerCalc.fmtTime(t.iqama)}).",
                "$name time has started. Iqama in ${PrayerCalc.fmtLeft(t.iqama - now)} (${PrayerCalc.fmtTime(t.iqama)}).")
            else -> L.t("أقيمت صلاة $name.", "$name prayer has started.")
        }
    }
}
