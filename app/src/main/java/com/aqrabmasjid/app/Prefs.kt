package com.aqrabmasjid.app

import android.content.Context

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    fun location(c: Context): Pair<Double, Double>? {
        val sp = p(c)
        val lat = sp.getString("lat", null)?.toDoubleOrNull() ?: return null
        val lng = sp.getString("lng", null)?.toDoubleOrNull() ?: return null
        return lat to lng
    }

    /** The two top buttons: d = date and day, c = city, q = Qibla, l = language. Slot "a" is on the right, "b" on the left. */
    fun top(c: Context, slot: String): String =
        p(c).getString("top_$slot", null)?.takeIf { it in listOf("d", "c", "q", "l") } ?: if (slot == "a") "d" else "c"
    /** Picking what the other button already shows swaps the two (never the same button twice). */
    fun setTop(c: Context, slot: String, kind: String) {
        val o = if (slot == "a") "b" else "a"
        val was = top(c, slot); val other = top(c, o)
        p(c).edit().putString("top_$slot", kind).putString("top_$o", if (other == kind) was else other).apply()
    }
    /** First open: the language was asked (or chosen before). */
    fun langAsked(c: Context): Boolean = p(c).contains("lang")

    fun saveLocation(c: Context, lat: Double, lng: Double) {
        p(c).edit().putString("lat", lat.toString()).putString("lng", lng.toString())
            .putLong("loc_t", System.currentTimeMillis()).apply()
    }

    /** Suhoor alert before Fajr, all year. Not set yet: on only in Ramadan (as before). */
    fun suhoorOn(c: Context): Boolean =
        if (p(c).contains("suhoor_all")) p(c).getBoolean("suhoor_all", false)
        else p(c).getBoolean("suhoor_on", true) && PrayerCalc.isRamadan(System.currentTimeMillis() + 12 * 3600_000L)
    fun setSuhoor(c: Context, on: Boolean) = p(c).edit().putBoolean("suhoor_all", on).apply()
    /** Minutes before Fajr for the suhoor alert (5 min to 4 hours). */
    fun suhoorMin(c: Context): Int = p(c).getInt("suhoor_min", 45)
    fun setSuhoorMin(c: Context, m: Int) = p(c).edit().putInt("suhoor_min", m).apply()

    /** City chosen by hand (name), or null when the phone location is used. */
    fun manualCity(c: Context): String? = p(c).getString("man_city", null)
    /** Time zone of the city chosen by hand (like "Europe/Paris"), or null. */
    fun manualTz(c: Context): String? = p(c).getString("man_tz", null)
    fun setManual(c: Context, name: String?, tz: String?) {
        p(c).edit().putString("man_city", name).putString("man_tz", tz).apply()
        PrayerCalc.viewTz = tz?.let { java.util.TimeZone.getTimeZone(it) }
    }

    /** When the location was last updated (0 = not known). */
    fun locationTime(c: Context): Long = p(c).getLong("loc_t", 0L)

    /** ISO country code like "SA", "EG". Null if not known yet. */
    fun country(c: Context): String? = p(c).getString("country", null)

    /** City of the last location (Arabic and English names), for the prayer table title. */
    fun saveCity(c: Context, ar: String, en: String, lat: Double, lng: Double) {
        p(c).edit().putString("city_ar", ar).putString("city_en", en)
            .putString("city_lat", lat.toString()).putString("city_lng", lng.toString()).apply()
    }

    /** Place name (district, city) in the app language, only if it was found near the place used now (about 3 km). */
    fun city(c: Context, lat: Double, lng: Double): String? {
        val sp = p(c)
        val la = sp.getString("city_lat", null)?.toDoubleOrNull() ?: return null
        val lo = sp.getString("city_lng", null)?.toDoubleOrNull() ?: return null
        if (MosqueRepo.distanceKm(lat, lng, la, lo) > 3) return null
        val ar = sp.getString("city_ar", null); val en = sp.getString("city_en", null)
        return (if (L.lang == "ar") ar ?: en else en ?: ar)?.takeIf { it.isNotBlank() }   // a name: never translated
    }
    fun saveCountry(c: Context, code: String) = p(c).edit().putString("country", code).apply()

    /** Calculation method chosen by the user (null = the method of the user's country). */
    fun calcMethod(c: Context): String? = p(c).getString("calc_method", null)
    fun setCalcMethod(c: Context, key: String?) = p(c).edit().putString("calc_method", key).apply()
    /** Extra minutes (+ or -) the user adds to a time: fajr, sunrise, dhuhr, asr, maghrib, isha. */
    fun adj(c: Context, k: String): Int = p(c).getInt("adj_$k", 0)
    fun setAdj(c: Context, k: String, m: Int) = p(c).edit().putInt("adj_$k", m).apply()

    /** User iqama minutes for a prayer, or -1 if not set. */
    fun iqama(c: Context, prayer: Prayer): Int = p(c).getInt("iq_${prayer.name}", -1)
    fun setIqama(c: Context, prayer: Prayer, min: Int) =
        p(c).edit().putInt("iq_${prayer.name}", min).apply()

    /** Smart watch: silent vibration at adhan and a few minutes before iqama (mirrored to the watch). */
    fun watchOn(c: Context): Boolean = p(c).getBoolean("watch_on", true)
    fun setWatchOn(c: Context, on: Boolean) = p(c).edit().putBoolean("watch_on", on).apply()
    fun watchAdhan(c: Context): Boolean = p(c).getBoolean("watch_adhan", true)
    fun setWatchAdhan(c: Context, on: Boolean) = p(c).edit().putBoolean("watch_adhan", on).apply()
    fun watchNear(c: Context): Boolean = p(c).getBoolean("watch_near", true)
    fun setWatchNear(c: Context, on: Boolean) = p(c).edit().putBoolean("watch_near", on).apply()
    fun watchNearMin(c: Context): Int = p(c).getInt("watch_near_min", 3)
    fun setWatchNearMin(c: Context, m: Int) = p(c).edit().putInt("watch_near_min", m).apply()

    fun alertsOn(c: Context): Boolean = p(c).getBoolean("alerts", true)
    fun setAlerts(c: Context, on: Boolean) = p(c).edit().putBoolean("alerts", on).apply()

    /** Minutes before adhan for the "adhan soon" alert: 5, 10, 15 or 20. */
    fun preMin(c: Context): Int = p(c).getInt("pre_min", 15)
    fun setPreMin(c: Context, m: Int) = p(c).edit().putInt("pre_min", m).apply()

    /** Alerts page: each prayer has its own setting in 5 parts (OUT = after prayer: dua for leaving the mosque). */
    enum class Sec { PRE, ADHAN, AFTER, IQAMA, OUT }
    fun alOn(c: Context, s: Sec, pr: Prayer): Boolean = p(c).getBoolean("al_${s}_${pr}", true)
    fun setAlOn(c: Context, s: Sec, pr: Prayer, on: Boolean) = p(c).edit().putBoolean("al_${s}_${pr}", on).apply()
    /** Minutes: before adhan (PRE) after adhan (AFTER) or after iqama (OUT). Iqama minutes use [iqama]. */
    fun alMin(c: Context, s: Sec, pr: Prayer): Int {
        val m = p(c).getInt("alm_${s}_${pr}", -1)
        if (m >= 0) return m
        return when (s) {
            Sec.PRE -> if (p(c).contains("pre_min")) preMin(c) else 10
            Sec.AFTER -> Config.IQAMA_ALERT_AFTER_MIN
            Sec.OUT -> 15
            else -> 0
        }
    }
    fun setAlMin(c: Context, s: Sec, pr: Prayer, m: Int) = p(c).edit().putInt("alm_${s}_${pr}", m).apply()
    /** Sound for one alert; null = the main alert sound. */
    fun alTone(c: Context, s: Sec, pr: Prayer): Alerts.Tone? {
        val n = p(c).getString("alt_${s}_${pr}", null)
        // Nothing chosen: the main sound (one soft ring by default)
        // After prayer people may still be in the mosque: only a buzz, no sound
        if (n == null && s == Sec.OUT) return Alerts.Tone.VIBRATE
        if (n == null || n == "MAIN") return null
        return runCatching { Alerts.Tone.valueOf(n) }.getOrNull()
    }
    /** null = the main sound (saved as "MAIN"). */
    fun setAlTone(c: Context, s: Sec, pr: Prayer, t: Alerts.Tone?) =
        p(c).edit().putString("alt_${s}_${pr}", t?.name ?: "MAIN").apply()

    /** Countdown in the notification bar before adhan: per prayer on/off and minutes (60 by default). */
    fun cdOn(c: Context, pr: Prayer): Boolean = p(c).getBoolean("cd_on_$pr", true)
    fun setCdOn(c: Context, pr: Prayer, on: Boolean) = p(c).edit().putBoolean("cd_on_$pr", on).apply()
    fun cdMin(c: Context, pr: Prayer): Int = p(c).getInt("cd_min_$pr", 60)
    fun setCdMin(c: Context, pr: Prayer, m: Int) = p(c).edit().putInt("cd_min_$pr", m).apply()
    /** Countdown stays on top and can not be removed until adhan (on by default, user can turn it off). */
    fun cdPin(c: Context): Boolean = p(c).getBoolean("cd_pin", true)
    fun setCdPin(c: Context, on: Boolean) = p(c).edit().putBoolean("cd_pin", on).apply()
    /** Sound for Duha / night prayer alerts (key "duha" or "third"); null = the main sound. */
    fun extraTone(c: Context, k: String): Alerts.Tone? =
        p(c).getString("xt_$k", null)?.let { n -> runCatching { Alerts.Tone.valueOf(n) }.getOrNull() }
    fun setExtraTone(c: Context, k: String, t: Alerts.Tone?) =
        p(c).edit().apply { if (t == null) remove("xt_$k") else putString("xt_$k", t.name) }.apply()

    /** Look: "auto" (follow the phone), "day" or "night". */
    fun theme(c: Context): String = p(c).getString("theme", "auto") ?: "auto"
    fun setTheme(c: Context, t: String) = p(c).edit().putString("theme", t).apply()
    /** Font of card titles: "clear" (default, easy to read, like the site) or "kufi". */
    fun font(c: Context): String = p(c).getString("font", "clear") ?: "clear"
    fun setFont(c: Context, f: String) = p(c).edit().putString("font", f).apply()

    /** Favorite radio stations (at most 3) shown in the quick player. */
    const val MAX_FAV = 2
    fun favRadios(c: Context): List<String> {
        val ok = RadioService.STATIONS.map { it.id }
        val saved = p(c).getString("fav_radios", null)
        val list = if (saved != null) saved.split(",").filter { it.isNotBlank() }
            else listOf(p(c).getString("fav_radio_0", null) ?: "quran",
                        p(c).getString("fav_radio_1", null) ?: "sunnah")
        return list.filter { it in ok }.distinct().take(MAX_FAV)
    }
    fun setFavRadios(c: Context, ids: List<String>) =
        p(c).edit().putString("fav_radios", ids.distinct().take(MAX_FAV).joinToString(",")).apply()
    /** Favorite number [slot] (first = 0); falls back to the Quran radio. */
    fun favRadio(c: Context, slot: Int): String = favRadios(c).getOrNull(slot) ?: "quran"

    fun saveNearest(c: Context, m: Mosque) {
        p(c).edit()
            .putString("n_name", m.name)
            .putString("n_lat", m.lat.toString())
            .putString("n_lng", m.lng.toString())
            .apply()
    }

    /**
     * Driving time and road distance to the nearest mosque (fastest by car), for the prayer widget.
     * Saved with the place it was worked out from, so the widget only uses it while you are still there.
     */
    fun saveNearestRoute(c: Context, lat: Double, lng: Double, minutes: Int?, roadKm: Double?) {
        p(c).edit()
            .putString("nr_lat", lat.toString()).putString("nr_lng", lng.toString())
            .putInt("nr_min", minutes ?: -1)
            .putString("nr_km", roadKm?.toString() ?: "")
            .putLong("nr_t", System.currentTimeMillis())
            .apply()
    }

    /** (minutes, road km) if worked out within 300 m of [lat],[lng] in the last 2 hours. */
    fun nearestRoute(c: Context, lat: Double, lng: Double): Pair<Int?, Double?>? {
        val sp = p(c)
        if (System.currentTimeMillis() - sp.getLong("nr_t", 0L) > 2 * 60 * 60 * 1000L) return null
        val la = sp.getString("nr_lat", null)?.toDoubleOrNull() ?: return null
        val ln = sp.getString("nr_lng", null)?.toDoubleOrNull() ?: return null
        if (MosqueRepo.distanceKm(lat, lng, la, ln) > 0.3) return null
        val m = sp.getInt("nr_min", -1).takeIf { it > 0 }
        val km = sp.getString("nr_km", "")?.toDoubleOrNull()
        return m to km
    }

    /** When the widget last searched for the nearest mosque by itself. */
    fun widgetSearchTime(c: Context): Long = p(c).getLong("nr_ws", 0L)
    fun setWidgetSearchTime(c: Context) = p(c).edit().putLong("nr_ws", System.currentTimeMillis()).apply()

    fun nearest(c: Context): Mosque? {
        val sp = p(c)
        val name = sp.getString("n_name", null) ?: return null
        val lat = sp.getString("n_lat", null)?.toDoubleOrNull() ?: return null
        val lng = sp.getString("n_lng", null)?.toDoubleOrNull() ?: return null
        val here = location(c)
        val d = if (here != null) MosqueRepo.distanceKm(here.first, here.second, lat, lng) else 0.0
        return Mosque(name, lat, lng, d)
    }
}
