package com.aqrabmasjid.app

import android.content.Context

/**
 * Section 15: travel mode (qasr and jam').
 * Home = the user's own town, saved the first time we get a location (changed on the travel page).
 * Mode: "auto" (traveller at 80 km or more from home), "on" (always), "off" (never).
 */
object Travel {
    const val KM = 80.0
    private fun p(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    fun mode(c: Context): String = p(c).getString("travel_mode", "auto") ?: "auto"
    fun home(c: Context): Pair<Double, Double>? {
        val sp = p(c)
        val la = sp.getString("home_lat", null)?.toDoubleOrNull() ?: return null
        val lo = sp.getString("home_lng", null)?.toDoubleOrNull() ?: return null
        return la to lo
    }
    fun save(c: Context, mode: String, lat: Double?, lng: Double?) {
        val e = p(c).edit()
        if (mode in listOf("auto", "on", "off")) e.putString("travel_mode", mode)
        if (lat != null && lng != null && !lat.isNaN() && !lng.isNaN()) e.putString("home_lat", lat.toString()).putString("home_lng", lng.toString())
        e.apply()
    }

    /** Is the user travelling now? Saves home on the first call if it is missing. */
    fun now(c: Context, lat: Double, lng: Double): Boolean {
        when (mode(c)) { "on" -> return true; "off" -> return false }
        val h = home(c) ?: run { save(c, "auto", lat, lng); return false }
        return MosqueRepo.distanceKm(h.first, h.second, lat, lng) >= KM
    }

    /** Short rule for the current / next prayer. */
    fun rule(t: PrayerTime): String = when {
        t.isJumuah -> L.t("المسافر ليس عليه جمعة. إذا صليت الجمعة فلا تجمع معها العصر.", "A traveller does not have to pray Jumuah. If you pray Jumuah, do not combine Asr with it.")
        else -> when (t.prayer) {
            Prayer.FAJR -> L.t("الفجر ركعتان كما هي، لا قصر فيها.", "Fajr stays 2 rak'ahs, not shortened.")
            Prayer.DHUHR -> L.t("الظهر ركعتان، ويجوز جمعها مع العصر.", "Dhuhr is 2 rak'ahs; you may combine it with Asr.")
            Prayer.ASR -> L.t("العصر ركعتان، ويجوز جمعها مع الظهر.", "Asr is 2 rak'ahs; you may combine it with Dhuhr.")
            Prayer.MAGHRIB -> L.t("المغرب ثلاث ركعات بلا قصر، ويجوز جمعها مع العشاء.", "Maghrib stays 3 rak'ahs; you may combine it with Isha.")
            Prayer.ISHA -> L.t("العشاء ركعتان، ويجوز جمعها مع المغرب.", "Isha is 2 rak'ahs; you may combine it with Maghrib.")
        }
    }
}
